using System.Globalization;
using System.Text;

namespace PdfStudio;

/// <summary>Something that went wrong, with a code the interface turns into words.</summary>
public sealed class PdfFail(string code, string? detail = null) : Exception(detail ?? code) { public string Code { get; } = code; }

// The values of a PDF: null, bool, long, double, Name, Str, Arr, Dict, Stream, Ref.
public sealed record Name(string V) { public override string ToString() => V; }
public sealed record Ref(int N, int G);
public sealed class Str(byte[] b)
{
    public byte[] B = b;
    /// <summary>The text of a string: UTF-16, UTF-8 or the encoding of PDF documents.</summary>
    public string Text => B.Length >= 2 && B[0] == 0xFE && B[1] == 0xFF ? Encoding.BigEndianUnicode.GetString(B, 2, B.Length - 2)
        : B.Length >= 2 && B[0] == 0xFF && B[1] == 0xFE ? Encoding.Unicode.GetString(B, 2, B.Length - 2)
        : B.Length >= 3 && B[0] == 0xEF && B[1] == 0xBB && B[2] == 0xBF ? Encoding.UTF8.GetString(B, 3, B.Length - 3) : DocEncoding(B);
    public static Str Of(string s) => new(s.All(c => c < 127) ? Encoding.Latin1.GetBytes(s) : [0xFE, 0xFF, .. Encoding.BigEndianUnicode.GetBytes(s)]);
    const string High = "•†‡…—–ƒ⁄‹›−‰„“”‘’‚™ﬁﬂŁŒŠŸŽıłœšž\ufffd€";
    const string Low = "˘ˇˆ˙˝˛˚˜";
    static string DocEncoding(byte[] b) => string.Create(b.Length, b, (s, v) => { for (int i = 0; i < v.Length; i++) s[i] = v[i] is >= 0x80 and <= 0xA0 ? High[v[i] - 0x80] : v[i] is >= 0x18 and <= 0x1F ? Low[v[i] - 0x18] : (char)v[i]; });
}
public sealed class Arr : List<object?>
{
    public Arr() { }
    public Arr(IEnumerable<object?> x) : base(x) { }
    public static Arr Nums(params double[] n) => new(n.Select(x => (object?)x));
}
public sealed class Dict : Dictionary<string, object?>
{
    public Dict() { }
    public Dict(Dict d) : base(d) { }
    public object? Raw(string k) => TryGetValue(k, out var v) ? v : null;
}
public sealed class PdfStream(Dict d, ReadOnlyMemory<byte> raw)
{
    public Dict D = d;
    public ReadOnlyMemory<byte> Raw = raw;
}

/// <summary>Reads the pieces of a PDF from its bytes.</summary>
public sealed class Lexer(byte[] b, int at = 0)
{
    public readonly byte[] B = b;
    public int I = at;
    public static bool White(int c) => c is 0 or 9 or 10 or 12 or 13 or 32;
    public static bool Delim(int c) => c is '(' or ')' or '<' or '>' or '[' or ']' or '{' or '}' or '/' or '%';
    public sealed record Word(string V);
    public static readonly object End = new();
    static readonly object CloseArr = new(), CloseDict = new();

    public void Skip()
    {
        while (I < B.Length)
        {
            if (White(B[I])) I++;
            else if (B[I] == '%') { while (I < B.Length && B[I] != 10 && B[I] != 13) I++; }
            else return;
        }
    }

    /// <summary>The next value. Words that are not values (obj, endobj, stream…) come back as Word.</summary>
    public object? Read(int deep = 0)
    {
        if (deep > 400) throw new PdfFail("damaged", "nested too deep");
        Skip();
        if (I >= B.Length) return End;
        int c = B[I];
        switch (c)
        {
            case '/': I++; return ReadName();
            case '(': return ReadString();
            case '[':
            {
                I++; var a = new Arr();
                for (;;)
                {
                    var v = Read(deep + 1);
                    if (v == CloseArr || v == End) return a;
                    if (v == CloseDict) continue;
                    if (v is Word w) { if (w.V == "R") { Fold(a); continue; } if (w.V is "endobj" or "obj" or "stream") { I -= w.V.Length; return a; } continue; }
                    a.Add(v);
                }
            }
            case ']': I++; return CloseArr;
            case '<':
                if (I + 1 < B.Length && B[I + 1] == '<')
                {
                    I += 2; var d = new Dict(); var l = new Arr();
                    for (;;)
                    {
                        var v = Read(deep + 1);
                        if (v == CloseDict || v == End) break;
                        if (v == CloseArr) continue;
                        if (v is Word w) { if (w.V == "R") { Fold(l); continue; } if (w.V is "endobj" or "obj" or "stream") { I -= w.V.Length; break; } continue; }
                        l.Add(v);
                    }
                    for (int i = 0; i < l.Count;) { if (l[i] is not Name k) { i++; continue; } d[k.V] = i + 1 < l.Count ? l[i + 1] : null; i += 2; }
                    return d;
                }
                return ReadHex();
            case '>':
                if (I + 1 < B.Length && B[I + 1] == '>') { I += 2; return CloseDict; }
                I++; return Read(deep);
            case ')' or '{' or '}': I++; return Read(deep);
        }
        int s = I;
        while (I < B.Length && !White(B[I]) && !Delim(B[I])) I++;
        if (c is (>= '0' and <= '9') or '+' or '-' or '.') { var n = Number(B.AsSpan(s, I - s)); if (n != null) return n; }
        var t = Encoding.Latin1.GetString(B, s, I - s);
        return t switch { "true" => true, "false" => false, "null" => null, _ => new Word(t) };
    }
    static void Fold(Arr a) { if (a.Count >= 2 && a[^2] is long n && a[^1] is long g) { a.RemoveRange(a.Count - 2, 2); a.Add(new Ref((int)n, (int)g)); } }

    public static object? Number(ReadOnlySpan<byte> s)
    {
        int i = 0; bool neg = false, dot = false, any = false; long v = 0; double f = 0, k = 1;
        while (i < s.Length && s[i] is (byte)'+' or (byte)'-') { neg = s[i] == '-'; i++; if (i >= s.Length) return null; }
        for (; i < s.Length; i++)
        {
            int c = s[i];
            if (c == '.') { if (dot) break; dot = true; f = v; }
            else if (c is >= '0' and <= '9') { any = true; if (dot) { k /= 10; f += (c - '0') * k; } else if (v < long.MaxValue / 20) v = v * 10 + (c - '0'); }
            else if (c == '-') break; // "12-3", written by some old programs
            else return null;
        }
        if (!any) return dot ? 0L : null;
        return dot ? (object)(neg ? -f : f) : neg ? -v : v;
    }

    Name ReadName()
    {
        var o = new StringBuilder();
        while (I < B.Length && !White(B[I]) && !Delim(B[I]))
        {
            int c = B[I++];
            if (c == '#' && I + 1 < B.Length && Hex(B[I]) >= 0 && Hex(B[I + 1]) >= 0) { c = Hex(B[I]) * 16 + Hex(B[I + 1]); I += 2; }
            o.Append((char)c);
        }
        return new Name(o.ToString());
    }
    public static int Hex(int c) => c is >= '0' and <= '9' ? c - '0' : c is >= 'a' and <= 'f' ? c - 87 : c is >= 'A' and <= 'F' ? c - 55 : -1;
    Str ReadHex()
    {
        I++; var o = new List<byte>(); int h = -1;
        while (I < B.Length && B[I] != '>') { int x = Hex(B[I++]); if (x < 0) continue; if (h < 0) h = x; else { o.Add((byte)(h * 16 + x)); h = -1; } }
        I++; if (h >= 0) o.Add((byte)(h * 16));
        return new Str([.. o]);
    }
    Str ReadString()
    {
        I++; int d = 1; var o = new List<byte>();
        while (I < B.Length)
        {
            int c = B[I++];
            if (c == '\\')
            {
                if (I >= B.Length) break;
                int e = B[I++];
                if (e is >= '0' and <= '7') { int v = e - '0'; for (int k = 0; k < 2 && I < B.Length && B[I] is >= (byte)'0' and <= (byte)'7'; k++) v = v * 8 + B[I++] - '0'; o.Add((byte)v); }
                else if (e == 13) { if (I < B.Length && B[I] == 10) I++; }
                else if (e != 10) o.Add((byte)(e switch { 'n' => 10, 'r' => 13, 't' => 9, 'b' => 8, 'f' => 12, _ => e }));
            }
            else if (c == '(') { d++; o.Add((byte)c); }
            else if (c == ')') { if (--d == 0) break; o.Add((byte)c); }
            else if (c == 13) { if (I < B.Length && B[I] == 10) I++; o.Add(10); }
            else o.Add((byte)c);
        }
        return new Str([.. o]);
    }
}

/// <summary>Writes values the way a PDF wants them.</summary>
public static class Put
{
    public static string Num(double n)
    {
        if (double.IsNaN(n) || double.IsInfinity(n)) return "0";
        n = Math.Round(n, 5);
        return n == Math.Floor(n) && Math.Abs(n) < 1e15 ? ((long)n).ToString(CultureInfo.InvariantCulture) : n.ToString("0.#####", CultureInfo.InvariantCulture);
    }
    static void Asc(Stream o, string s) { foreach (var c in s) o.WriteByte((byte)c); }
    public static void Value(Stream o, object? v, Func<byte[], byte[]>? hide = null)
    {
        switch (v)
        {
            case null: Asc(o, "null"); break;
            case bool b: Asc(o, b ? "true" : "false"); break;
            case long n: Asc(o, n.ToString(CultureInfo.InvariantCulture)); break;
            case int n: Asc(o, n.ToString(CultureInfo.InvariantCulture)); break;
            case double n: Asc(o, Num(n)); break;
            case Name n: Nm(o, n.V); break;
            case Ref r: Asc(o, $"{r.N} {r.G} R"); break;
            case Str s: Text(o, hide == null ? s.B : hide(s.B)); break;
            case Arr a:
                o.WriteByte((byte)'[');
                for (int i = 0; i < a.Count; i++) { if (i > 0) o.WriteByte(32); Value(o, a[i], hide); }
                o.WriteByte((byte)']'); break;
            case Dict d:
                Asc(o, "<<");
                foreach (var (k, x) in d) { if (x == null) continue; Nm(o, k); if (x is not (Name or Str or Arr or Dict)) o.WriteByte(32); Value(o, x, hide); }
                Asc(o, ">>"); break;
            default: throw new InvalidOperationException("not a PDF value: " + v.GetType().Name);
        }
    }
    static void Nm(Stream o, string s)
    {
        o.WriteByte((byte)'/');
        foreach (var c in s) if (c <= 32 || c >= 127 || c == '#' || Lexer.Delim(c)) Asc(o, "#" + ((int)c & 255).ToString("X2")); else o.WriteByte((byte)c);
    }
    static void Text(Stream o, byte[] b)
    {
        if (b.Any(c => c < 32 || c > 126)) { Asc(o, "<" + Convert.ToHexStringLower(b) + ">"); return; }
        o.WriteByte((byte)'(');
        foreach (var c in b) { if (c is (byte)'(' or (byte)')' or (byte)'\\') o.WriteByte((byte)'\\'); o.WriteByte(c); }
        o.WriteByte((byte)')');
    }
}
