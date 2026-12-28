using System.Security.Cryptography;
using System.Text;

namespace PdfStudio;

/// <summary>A PDF in memory. Reading repairs what can be repaired; writing keeps only what the pages really use.</summary>
public sealed class Doc
{
    public readonly Dictionary<int, object?> Objs = [];
    public Dict Trailer = [];
    /// <summary>The file asked for a password.</summary>
    public bool Locked;
    /// <summary>Earlier versions of the document still inside the file.</summary>
    public int Old;
    int _next = 1;

    // ---------------------------------------------------------------- values
    public object? Of(object? v) { for (int i = 0; v is Ref r && i < 40; i++) v = Objs.TryGetValue(r.N, out var x) ? x : null; return v is Ref ? null : v; }
    public object? Get(Dict? d, string k) => d != null && d.TryGetValue(k, out var v) ? Of(v) : null;
    public Dict? D(object? v) => Of(v) switch { Dict d => d, PdfStream s => s.D, _ => null };
    public Dict? Sub(Dict? d, string k) => D(d?.Raw(k));
    public Arr? A(Dict? d, string k) => Get(d, k) as Arr;
    public string Nm(Dict? d, string k) => Get(d, k) is Name n ? n.V : "";
    public string Text(Dict? d, string k) => Get(d, k) switch { Str s => s.Text, Name n => n.V, _ => "" };
    public long Int(Dict? d, string k, long def = 0) => Get(d, k) switch { long n => n, double f => (long)f, _ => def };
    public double Num(object? v, double def = 0) => Of(v) switch { long n => n, double f => f, int i => i, _ => def };
    public double[]? Nums(object? v, int n) => Of(v) is Arr a && a.Count >= n ? [.. a.Take(n).Select(x => Num(x))] : null;
    public Ref Add(object? v) { while (Objs.ContainsKey(_next)) _next++; Objs[_next] = v; return new Ref(_next++, 0); }
    public Dict Root => D(Trailer.Raw("Root")) ?? throw new PdfFail("damaged");

    /// <summary>Every dictionary of the file, also those written inside another one. own: the object, when it is not inside another.</summary>
    public void Every(Action<Dict, object?> f)
    {
        void Walk(object? o, object? own, int deep)
        {
            if (deep > 40) return;
            var d = o as Dict ?? (o as PdfStream)?.D;
            if (d != null) { f(d, own); foreach (var v in d.Values.ToArray()) if (v is Dict or Arr) Walk(v, null, deep + 1); }
            else if (o is Arr a) foreach (var v in a.ToArray()) if (v is Dict or Arr) Walk(v, null, deep + 1);
        }
        foreach (var o in Objs.Values.ToArray()) Walk(o, o, 0);
    }

    // ---------------------------------------------------------------- streams
    /// <summary>The content without its compression, or null when it is a picture format (JPEG, fax…).</summary>
    public byte[]? Data(PdfStream s)
    {
        var f = Get(s.D, "Filter") ?? Get(s.D, "F"); var p = Get(s.D, "DecodeParms") ?? Get(s.D, "DP");
        var fl = f is Arr a ? a.Select(x => (Of(x) as Name)?.V ?? "").ToArray() : f is Name n ? [n.V] : [];
        if (fl.Length == 0) return s.Raw.ToArray();
        ReadOnlyMemory<byte> b = s.Raw;
        for (int i = 0; i < fl.Length; i++)
        {
            var d = p is Arr q ? (i < q.Count ? D(q[i]) : null) : i == 0 ? D(p) : null; byte[] o;
            switch (fl[i])
            {
                case "FlateDecode" or "Fl": o = Filters.Inflate(b); break;
                case "LZWDecode" or "LZW": o = Filters.Lzw(b.Span, (int)Int(d, "EarlyChange", 1)); break;
                case "ASCII85Decode" or "A85": o = Filters.A85(b.Span); break;
                case "ASCIIHexDecode" or "AHx": o = Filters.AHex(b.Span); break;
                case "RunLengthDecode" or "RL": o = Filters.RunLength(b.Span); break;
                case "Crypt": continue;
                default: return null;
            }
            if (fl[i] is "FlateDecode" or "Fl" or "LZWDecode" or "LZW") o = Filters.Unpredict(o, (int)Int(d, "Predictor", 1), (int)Int(d, "Colors", 1), (int)Int(d, "BitsPerComponent", 8), (int)Int(d, "Columns", 1));
            b = o;
        }
        return b.ToArray();
    }
    public static PdfStream Pack(Dict d, byte[] data) { d.Remove("DecodeParms"); d["Filter"] = new Name("FlateDecode"); return new PdfStream(d, Filters.Deflate(data)); }

    // ---------------------------------------------------------------- reading
    byte[] _b = [];
    readonly Dictionary<int, (byte kind, long at, int gen)> _where = [];
    readonly HashSet<long> _seenX = [];
    readonly HashSet<int> _open = [];
    Crypt? _crypt;
    int _lockObj;

    public static Doc Load(byte[] bytes, string password = "")
    {
        int start = Find(bytes, "%PDF-"u8, 0, Math.Min(bytes.Length, 4096)); if (start < 0) throw new PdfFail("damaged");
        if (start > 0) bytes = bytes[start..]; // something was written before the document
        var d = new Doc(); int marks = 0; for (int i = 0; (i = Find(bytes, "startxref"u8, i, bytes.Length)) >= 0; i += 9) marks++;
        bool lin = Find(bytes, "/Linearized"u8, 0, Math.Min(2048, bytes.Length)) >= 0;
        try { d.ReadAll(bytes, password, false); if (d.PageList().Count == 0) throw new PdfFail("damaged"); }
        catch (Exception e) when (e is not PdfFail { Code: "password" or "memory" })
        {
            d = new Doc(); d.ReadAll(bytes, password, true); if (d.PageList().Count == 0) throw new PdfFail("damaged");
        }
        d.Old = Math.Max(0, marks - 1 - (lin ? 1 : 0)); d._b = []; return d;
    }
    static int Find(byte[] b, ReadOnlySpan<byte> w, int from, int to) { if (from >= to) return -1; int i = b.AsSpan(from, to - from).IndexOf(w); return i < 0 ? -1 : from + i; }

    void ReadAll(byte[] b, string password, bool repair)
    {
        _b = b; if (repair) Scan(); else { int s = b.AsSpan().LastIndexOf("startxref"u8); if (s < 0) throw new PdfFail("damaged"); if (new Lexer(b, s + 9).Read() is not long at) throw new PdfFail("damaged"); Table(at); }
        if (Trailer.Raw("Root") is not Ref) throw new PdfFail("damaged");
        if (Trailer.TryGetValue("Encrypt", out var enc) && enc != null)
        {
            if (enc is Ref r) { _lockObj = r.N; Fetch(r.N); } var e = D(enc);
            if (e != null) { Locked = true; if (e.Values.FirstOrDefault(v => v is Ref) != null) foreach (var x in e.Values.OfType<Ref>()) Fetch(x.N); _crypt = Crypt.Open(this, e, A(Trailer, "ID") is { Count: > 0 } id && Of(id[0]) is Str i0 ? i0.B : [], password); }
        }
        foreach (var n in _where.Keys.ToArray()) if (_where[n].kind == 1) Fetch(n);
        foreach (var n in _where.Keys.ToArray()) if (_where[n].kind == 2) Fetch(n);
        Trailer.Remove("Encrypt"); if (_lockObj > 0) Objs.Remove(_lockObj);
        foreach (var k in new[] { "Prev", "XRefStm", "W", "Index", "Filter", "DecodeParms", "Length", "Type", "Size" }) Trailer.Remove(k);
        foreach (var n in Objs.Keys.ToArray()) if (Objs[n] is PdfStream s && s.D.Raw("Type") is Name { V: "ObjStm" or "XRef" }) Objs.Remove(n);
        _next = Objs.Count == 0 ? 1 : Objs.Keys.Max() + 1;
    }

    void Table(long at)
    {
        if (at < 0 || at >= _b.Length || !_seenX.Add(at)) { if (Trailer.Count == 0) throw new PdfFail("damaged"); return; }
        var l = new Lexer(_b, (int)at); Dict t;
        if (l.Read() is Lexer.Word { V: "xref" })
        {
            for (;;)
            {
                var v = l.Read(); if (v is Lexer.Word { V: "trailer" }) break;
                if (v is not long first || l.Read() is not long n || n is < 0 or > 10_000_000) throw new PdfFail("damaged");
                for (long i = 0; i < n; i++)
                {
                    if (l.Read() is not long off || l.Read() is not long g || l.Read() is not Lexer.Word w) throw new PdfFail("damaged");
                    if (w.V == "n") _where.TryAdd((int)(first + i), (1, off, (int)g)); else _where.TryAdd((int)(first + i), (0, 0, 0));
                }
            }
            t = l.Read() as Dict ?? throw new PdfFail("damaged"); foreach (var (k, v) in t) Trailer.TryAdd(k, v);
            if (t.Raw("XRefStm") is long xs) Table(xs);
        }
        else
        {
            var s = ObjAt((int)at, -1, out _) as PdfStream ?? throw new PdfFail("damaged"); t = s.D;
            var w = Nums(t.Raw("W"), 3) ?? throw new PdfFail("damaged"); int a = (int)w[0], bb = (int)w[1], c = (int)w[2], row = a + bb + c; if (row <= 0 || a < 0 || bb < 0 || c < 0) throw new PdfFail("damaged");
            var data = Data(s) ?? throw new PdfFail("damaged"); var ix = A(t, "Index") ?? new Arr { 0L, Int(t, "Size") }; int q = 0;
            foreach (var (k, v) in t) Trailer.TryAdd(k, v);
            for (int j = 0; j + 1 < ix.Count; j += 2)
                for (long i = 0, first = (long)Num(ix[j]), n = (long)Num(ix[j + 1]); i < n && q + row <= data.Length; i++, q += row)
                {
                    long F(int from, int len) { long v = 0; for (int k = 0; k < len; k++) v = (v << 8) | data[from + k]; return v; }
                    long kind = a == 0 ? 1 : F(q, a), x = F(q + a, bb), y = F(q + a + bb, c); _where.TryAdd((int)(first + i), kind is 1 or 2 ? ((byte)kind, x, (int)y) : ((byte)0, 0, 0));
                }
        }
        if (t.Raw("Prev") is { } p && Num(p, -1) is >= 0 and var prev) Table((long)prev);
    }

    /// <summary>No usable table: the objects are looked for one by one.</summary>
    void Scan()
    {
        var b = _b; Dict? last = null;
        for (int i = 0; (i = Find(b, "obj"u8, i, b.Length)) >= 0; i += 3)
        {
            if (i > 2 && b[i - 1] == 'd') continue; // endobj
            int p = i - 1; while (p >= 0 && Lexer.White(b[p])) p--; int g1 = p; while (p >= 0 && b[p] is >= (byte)'0' and <= (byte)'9') p--; if (p == g1 || p < 0 || !Lexer.White(b[p])) continue;
            while (p >= 0 && Lexer.White(b[p])) p--; int n1 = p; while (p >= 0 && b[p] is >= (byte)'0' and <= (byte)'9') p--; if (p == n1 || n1 - p > 9) continue;
            _where[int.Parse(Encoding.ASCII.GetString(b, p + 1, n1 - p))] = (1, p + 1, 0);
        }
        for (int i = 0; (i = Find(b, "trailer"u8, i, b.Length)) >= 0; i += 7) { try { if (new Lexer(b, i + 7).Read() is Dict t) { foreach (var (k, v) in t) Trailer[k] = v; last = t; } } catch (PdfFail) { } }
        var packed = new List<int>();
        foreach (var (n, w) in _where.ToArray())
        {
            object? o; try { o = ObjAt((int)w.at, n, out _); } catch (Exception e) when (e is PdfFail or InvalidDataException) { continue; }
            var d = o as Dict ?? (o as PdfStream)?.D; if (d?.Raw("Type") is not Name t) continue;
            if (t.V == "XRef") foreach (var k in new[] { "Root", "Info", "ID", "Encrypt" }) if (d.TryGetValue(k, out var v)) Trailer[k] = v;
            if (t.V == "Catalog" && last?.Raw("Root") == null && !Trailer.ContainsKey("Root")) Trailer["Root"] = new Ref(n, 0);
            if (t.V == "ObjStm") packed.Add(n);
        }
        if (Trailer.TryGetValue("Encrypt", out var enc) && enc != null) { _pending = packed; return; }
        foreach (var n in packed) Unpack(n);
        if (!Trailer.ContainsKey("Root")) foreach (var n in _where.Keys.ToArray()) if (Fetch(n) is Dict d && d.Raw("Type") is Name { V: "Catalog" }) Trailer["Root"] = new Ref(n, 0);
    }
    List<int>? _pending;
    void Unpack(int n)
    {
        if (Fetch(n) is not PdfStream s) return; var l = new Lexer(Data(s) ?? []); long k = Int(s.D, "N");
        for (int i = 0; i < k; i++) if (l.Read() is long num && l.Read() is long) { if (!_where.TryGetValue((int)num, out var w) || w.kind != 1) _where[(int)num] = (2, n, i); } else break;
    }

    object? Fetch(int n)
    {
        if (_pending != null && _crypt != null) { var l = _pending; _pending = null; foreach (var p in l) Unpack(p); }
        if (Objs.TryGetValue(n, out var have)) return have;
        if (!_where.TryGetValue(n, out var w) || w.kind == 0 || !_open.Add(n)) return null;
        object? v = null;
        try
        {
            if (w.kind == 1) { v = ObjAt((int)Math.Clamp(w.at, 0, _b.Length - 1), n, out int num); if (num != n) throw new PdfFail("damaged"); if (_crypt != null && n != _lockObj) v = Unlock(v, n, w.gen); }
            else if (Fetch((int)w.at) is PdfStream s)
            {
                if (!_packs.TryGetValue((int)w.at, out var pk))
                {
                    var data = Data(s) ?? []; var l = new Lexer(data); long first = Int(s.D, "First"); pk = (data, []);
                    for (long i = 0, k = Int(s.D, "N"); i < k; i++) if (l.Read() is long num && l.Read() is long off) pk.at[(int)num] = (int)(first + off); else break;
                    _packs[(int)w.at] = pk;
                }
                if (pk.at.TryGetValue(n, out int at)) { v = new Lexer(pk.data, at).Read(); if (v is Lexer.Word || v == Lexer.End) v = null; }
            }
        }
        finally { _open.Remove(n); }
        Objs[n] = v; return v;
    }
    readonly Dictionary<int, (byte[] data, Dictionary<int, int> at)> _packs = [];

    object? ObjAt(int at, int want, out int num)
    {
        var l = new Lexer(_b, at); num = -1;
        if (l.Read() is not long n || l.Read() is not long || l.Read() is not Lexer.Word { V: "obj" }) throw new PdfFail("damaged", $"object {want} not found");
        num = (int)n; var v = l.Read(); if (v is Lexer.Word || v == Lexer.End) return null; if (v is not Dict d) return v;
        l.Skip(); int i = l.I; if (Find(_b, "stream"u8, i, Math.Min(_b.Length, i + 6)) != i) return d;
        i += 6; if (i < _b.Length && _b[i] == 13) i++; if (i < _b.Length && _b[i] == 10) i++;
        long len = d.Raw("Length") switch { long x => x, Ref r when _where.TryGetValue(r.N, out var w) => Length(r.N, w), _ => -1 };
        if (len >= 0 && i + len <= _b.Length) { int e = i + (int)len; while (e < _b.Length && Lexer.White(_b[e])) e++; if (Find(_b, "endstream"u8, e, Math.Min(_b.Length, e + 9)) != e) len = -1; } else len = -1;
        if (len < 0) { int e = Find(_b, "endstream"u8, i, _b.Length); if (e < 0) e = Find(_b, "endobj"u8, i, _b.Length); if (e < 0) e = _b.Length; if (e > i && _b[e - 1] == 10) e--; if (e > i && _b[e - 1] == 13) e--; len = e - i; }
        d.Remove("Length"); return new PdfStream(d, _b.AsMemory(i, (int)len));
    }
    long Length(int n, (byte kind, long at, int gen) w)
    {
        if (Objs.TryGetValue(n, out var v)) return v is long x ? x : -1;
        if (w.kind == 1) { var l = new Lexer(_b, (int)Math.Clamp(w.at, 0, _b.Length - 1)); return l.Read() is long q && q == n && l.Read() is long && l.Read() is Lexer.Word { V: "obj" } && l.Read() is long k ? k : -1; }
        return -1; // inside another stream: the end is looked for
    }
    object? Unlock(object? v, int n, int g)
    {
        switch (v)
        {
            case Str s: s.B = _crypt!.Decrypt(s.B, n, g, true); return s;
            case Arr a: for (int i = 0; i < a.Count; i++) a[i] = Unlock(a[i], n, g); return a;
            case Dict d: foreach (var k in d.Keys.ToArray()) d[k] = Unlock(d[k], n, g); return d;
            case PdfStream s:
                if (s.D.Raw("Type") is Name { V: "XRef" }) return s; Unlock(s.D, n, g);
                if (s.D.Raw("Type") is Name { V: "Metadata" } && _crypt!.PlainMeta) return s;
                if (s.D.Raw("Filter") is Name { V: "Crypt" } || s.D.Raw("Filter") is Arr { Count: > 0 } f && f[0] is Name { V: "Crypt" }) return s;
                s.Raw = _crypt!.Decrypt(s.Raw.Span, n, g, false); return s;
            default: return v;
        }
    }

    // ---------------------------------------------------------------- pages
    /// <summary>The pages in order, each with the values it takes from its parents.</summary>
    public List<(Ref R, Dict P)> PageList()
    {
        var o = new List<(Ref, Dict)>(); var seen = new HashSet<int>();
        void Walk(object? v, Dict up, int deep)
        {
            if (v is not Ref r || deep > 60 || !seen.Add(r.N) || Of(r) is not Dict d) return;
            var mine = new Dict(up); foreach (var k in Inherited) if (d.TryGetValue(k, out var x) && x != null) mine[k] = x;
            if (d.Raw("Kids") != null && Get(d, "Kids") is Arr kids) { foreach (var k in kids.ToArray()) Walk(k, mine, deep + 1); return; }
            foreach (var (k, x) in mine) d.TryAdd(k, x); o.Add((r, d));
        }
        Walk(Root.Raw("Pages"), [], 0); return o;
    }
    static readonly string[] Inherited = ["Resources", "MediaBox", "CropBox", "Rotate"];
    /// <summary>The visible part of a page: left, bottom, width, height.</summary>
    public (double x, double y, double w, double h) Area(Dict p)
    {
        static double[] Fix(double[] b) => [Math.Min(b[0], b[2]), Math.Min(b[1], b[3]), Math.Max(b[0], b[2]), Math.Max(b[1], b[3])];
        var m = Fix(Nums(p.Raw("MediaBox"), 4) ?? [0, 0, 612, 792]); if (m[2] - m[0] <= 0 || m[3] - m[1] <= 0) m = [0, 0, 612, 792];
        var c = Fix(Nums(p.Raw("CropBox"), 4) ?? m); double x = Math.Max(m[0], c[0]), y = Math.Max(m[1], c[1]), w = Math.Min(m[2], c[2]) - x, h = Math.Min(m[3], c[3]) - y;
        return w > 0 && h > 0 ? (x, y, w, h) : (m[0], m[1], m[2] - m[0], m[3] - m[1]);
    }
    public int Turn(Dict p) => Core.Turn((int)Math.Round(Num(p.Raw("Rotate")) / 90) * 90);
    public byte[] Content(Dict p)
    {
        var o = new MemoryStream(); var l = Of(p.Raw("Contents")) switch { Arr a => a.Select(Of), PdfStream s => new object?[] { s }, _ => [] };
        foreach (var s in l.OfType<PdfStream>()) { o.Write(Data(s) ?? []); o.WriteByte(10); }
        return o.ToArray();
    }

    // ---------------------------------------------------------------- writing
    public byte[] Save(bool best = false, (Crypt c, Dict d)? key = null)
    {
        var num = new Dictionary<int, int>(); var order = new List<object?>(); var refs = new List<int>(); var good = PageList().Select(x => x.R.N).ToHashSet();
        object? Map(object? v) // only what can be reached from the pages gets a number
        {
            switch (v)
            {
                case Ref r:
                    if (!Objs.TryGetValue(r.N, out var o) || o == null) return null; if (o is Ref) return Map(o);
                    if (num.TryGetValue(r.N, out int k)) return new Ref(k, 0);
                    if (o is Dict pd && pd.Raw("Type") is Name { V: "Page" } && !good.Contains(r.N)) return null; // a page that was taken out
                    order.Add(o); num[r.N] = k = order.Count; return new Ref(k, 0);
                case Arr a: return new Arr(a.Select(Map));
                case Dict d: { var n = new Dict(); foreach (var (q, x) in d) { var y = Map(x); if (y != null) n[q] = y; } return n; }
                default: return v;
            }
        }
        var top = new Dict { ["Root"] = Map(Trailer.Raw("Root")) }; if (Trailer.Raw("Info") is { } info && Map(info) is { } mi) top["Info"] = mi;
        for (int i = 0; i < order.Count; i++) order[i] = order[i] is PdfStream s ? new PdfStream((Dict)Map(s.D)!, s.Raw) : Map(order[i]);
        var file = new MemoryStream(); void W(string s) => file.Write(Encoding.Latin1.GetBytes(s)); W("%PDF-1.7\n%"); file.Write([0xBF, 0xF7, 0xA2, 0xFE, 10]);
        int total = order.Count, count = total + 1, packs; var at = new List<(byte, long, int)>(new (byte, long, int)[count]); var small = new List<int>();
        if (key != null && order[((Ref)top["Root"]!).N - 1] is Dict cat) cat["Extensions"] = new Dict { ["ADBE"] = new Dict { ["BaseVersion"] = new Name("1.7"), ["ExtensionLevel"] = 8L } };
        void Obj(int n, Dict d, ReadOnlySpan<byte> raw, bool plain = false)
        {
            while (at.Count <= n) at.Add((0, 0, 0)); at[n] = (1, file.Position, 0); var body = raw; if (key != null && !plain) body = key.Value.c.Encrypt(raw); d["Length"] = (long)body.Length;
            W($"{n} 0 obj\n"); Put.Value(file, d, key == null || plain ? null : b => key.Value.c.Encrypt(b)); W("\nstream\n"); file.Write(body); W("\nendstream\nendobj\n");
        }
        for (int i = 0; i < total; i++)
        {
            if (order[i] is not PdfStream s) { small.Add(i + 1); continue; }
            var f = s.D.Raw("Filter"); bool none = f == null || f is Arr { Count: 0 }; ReadOnlyMemory<byte> raw = s.Raw; bool flate = f is Name { V: "FlateDecode" } || f is Arr { Count: 1 } fa && fa[0] is Name { V: "FlateDecode" };
            if (none) { var z = Filters.Deflate(raw.Span, best); if (z.Length < raw.Length) { raw = z; s.D["Filter"] = new Name("FlateDecode"); s.D.Remove("DecodeParms"); } else s.D.Remove("Filter"); }
            else if (best && flate) { var plain = Filters.Inflate(raw); var z = Filters.Deflate(plain, true); if (plain.Length > 0 && z.Length < raw.Length) raw = z; }
            else if (!flate && f is Name { V: "LZWDecode" or "ASCII85Decode" or "ASCIIHexDecode" or "RunLengthDecode" } or Arr) { var plain = Data(s); if (plain != null) { raw = Filters.Deflate(plain, best); s.D["Filter"] = new Name("FlateDecode"); s.D.Remove("DecodeParms"); } }
            Obj(i + 1, s.D, raw.Span);
        }
        for (packs = 0; packs < small.Count; packs += 100)
        {
            var body = new MemoryStream(); var head = new StringBuilder(); int n = count++, k = 0;
            foreach (var x in small.Skip(packs).Take(100)) { head.Append(x).Append(' ').Append(body.Position).Append(' '); Put.Value(body, order[x - 1]); body.WriteByte(10); at[x] = (2, n, k++); }
            var h = Encoding.ASCII.GetBytes(head.ToString()); Obj(n, new Dict { ["Type"] = new Name("ObjStm"), ["N"] = (long)k, ["First"] = (long)h.Length, ["Filter"] = new Name("FlateDecode") }, Filters.Deflate([.. h, .. body.ToArray()], best));
        }
        if (key != null) { int n = count++; while (at.Count <= n) at.Add((0, 0, 0)); at[n] = (1, file.Position, 0); W($"{n} 0 obj\n"); Put.Value(file, key.Value.d); W("\nendobj\n"); top["Encrypt"] = new Ref(n, 0); }
        int xn = count++; long xref = file.Position; while (at.Count <= xn) at.Add((0, 0, 0)); at[xn] = (1, xref, 0); at[0] = (0, 0, 65535); var tab = new byte[count * 7];
        for (int i = 0; i < count; i++) { var (t, a, g) = at[i]; int q = i * 7; tab[q] = t; tab[q + 1] = (byte)(a >> 24); tab[q + 2] = (byte)(a >> 16); tab[q + 3] = (byte)(a >> 8); tab[q + 4] = (byte)a; tab[q + 5] = (byte)(g >> 8); tab[q + 6] = (byte)g; }
        var id = RandomNumberGenerator.GetBytes(16); top["Type"] = new Name("XRef"); top["Size"] = (long)count; top["W"] = new Arr { 1L, 4L, 2L }; top["ID"] = new Arr { new Str(id), new Str(id) }; top["Filter"] = new Name("FlateDecode");
        Obj(xn, top, Filters.Deflate(tab, best), true); W($"startxref\n{xref}\n%%EOF\n"); return file.ToArray();
    }

    /// <summary>An empty document with its list of pages.</summary>
    public static Doc Blank() { var d = new Doc(); d.Trailer["Root"] = d.Add(new Dict { ["Type"] = new Name("Catalog") }); d.SetPages([]); return d; }
    /// <summary>Writes the list of the pages again, in branches so that long documents open quickly.</summary>
    public void SetPages(List<Ref> pages)
    {
        var tops = new Dict { ["Type"] = new Name("Pages"), ["Count"] = (long)pages.Count }; var top = Add(tops); var kids = new Arr();
        void Up(Ref r, Ref to) { ((Dict)Of(r)!)["Parent"] = to; }
        if (pages.Count <= 64) foreach (var p in pages) { Up(p, top); kids.Add(p); }
        else foreach (var g in pages.Chunk(64)) { var b = Add(new Dict { ["Type"] = new Name("Pages"), ["Parent"] = top, ["Count"] = (long)g.Length, ["Kids"] = new Arr(g) }); foreach (var p in g) Up(p, b); kids.Add(b); }
        tops["Kids"] = kids; Root["Pages"] = top;
    }
}

/// <summary>Brings pages and what they need from a document into another.</summary>
public sealed class Importer(Doc from, Doc to, HashSet<int> pages)
{
    readonly HashSet<int> _all = from.PageList().Select(x => x.R.N).ToHashSet();
    public readonly Dictionary<int, Ref> Map = [];
    public object? Copy(object? v)
    {
        switch (v)
        {
            case Ref r:
                if (Map.TryGetValue(r.N, out var have)) return have; var o = from.Of(r); if (o == null) return null;
                if (_all.Contains(r.N) && !pages.Contains(r.N)) return null; // a page that stays out must not come in through a link
                if (o is Dict pd && pd.Raw("Type") is Name { V: "Pages" }) return null;
                var n = to.Add(null); Map[r.N] = n; to.Objs[n.N] = Copy(o); return n;
            case Arr a: { var x = new Arr(); foreach (var q in a) x.Add(Copy(q)); return x; }
            case Dict d: { var x = new Dict(); bool page = d.Raw("Type") is Name { V: "Page" }; foreach (var (k, q) in d) { if (page && k == "Parent") continue; var y = Copy(q); if (y != null) x[k] = y; } return x; }
            case PdfStream s: return new PdfStream((Dict)Copy(s.D)!, s.Raw);
            case Str s: return new Str(s.B);
            default: return v;
        }
    }
}
