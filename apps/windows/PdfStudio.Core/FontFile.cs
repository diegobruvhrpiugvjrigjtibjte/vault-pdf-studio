using System.Buffers.Binary;
using System.Text;

namespace PdfStudio;

/// <summary>The font kept inside a document, made into one that a program can use: a PDF leaves out the names, the measures and the table of letters.</summary>
public static class FontFile
{
    // the first 229 names every CFF font knows, as letters (\u0001 and \u0002 are fi and fl)
    const string Std = " !\"#$%&’()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_‘abcdefghijklmnopqrstuvwxyz{|}~¡¢£⁄¥ƒ§¤'“«‹›\u0001\u0002–†‡·¶•‚„”»…‰¿`´ˆ˜¯˘˙¨˚¸˝˛ˇ—ÆªŁØŒºæıłøœß¹¬µ™Ð½±Þ¼÷¦°þ¾²®−ð×³©ÁÂÄÀÅÃÇÉÊËÈÍÎÏÌÑÓÔÖÒÕŠÚÛÜÙÝŸŽáâäàåãçéêëèíîïìñóôöòõšúûüùýÿž";
    static int U2(byte[] b, int i) => i >= 0 && i + 2 <= b.Length ? b[i] << 8 | b[i + 1] : 0; static long U4(byte[] b, int i) => i >= 0 && i + 4 <= b.Length ? BinaryPrimitives.ReadUInt32BigEndian(b.AsSpan(i)) : 0;
    sealed class Out { public readonly MemoryStream S = new(); public Out U2(params int[] l) { foreach (var v in l) { S.WriteByte((byte)(v >> 8)); S.WriteByte((byte)v); } return this; } public Out U4(params long[] l) { foreach (var v in l) U2((int)(v >> 16) & 0xFFFF, (int)v & 0xFFFF); return this; } public Out B(byte[] b) { S.Write(b); return this; } public byte[] Done => S.ToArray(); }

    /// <summary>A complete OpenType font called name, or null when it cannot be made.</summary>
    public static byte[]? Make(PdfFont f, string name) { try { return f.Src == null || f.D == null || f.Type3 || f.Missing ? null : Build(f, f.Src, f.D, name); } catch (Exception e) when (e is IndexOutOfRangeException or ArgumentException or OverflowException or InvalidOperationException or PdfFail) { return null; } }

    static Dictionary<string, byte[]> Tables(byte[] b) { var t = new Dictionary<string, byte[]>(); int n = U2(b, 4); for (int i = 0; i < n; i++) { int o = 12 + i * 16; long at = U4(b, o + 8), len = U4(b, o + 12); if (at < b.Length) t[Encoding.Latin1.GetString(b, o, 4)] = b[(int)at..(int)Math.Min(b.Length, at + len)]; } return t; }

    static byte[]? Build(PdfFont f, Doc doc, Dict d, string name)
    {
        var kid = f.Wide && doc.A(d, "DescendantFonts") is { Count: > 0 } k ? doc.D(k[0]) : null; var fd = doc.Sub(kid ?? d, "FontDescriptor"); var two = doc.Get(fd, "FontFile2") as PdfStream; var three = doc.Get(fd, "FontFile3") as PdfStream; var raw = two != null ? doc.Data(two) : three != null ? doc.Data(three) : null; if (raw == null || raw.Length < 20) return null;
        bool sfnt = U4(raw, 0) is 0x00010000 or 0x4F54544F or 0x74727565; var t = sfnt ? Tables(raw) : []; var cff = sfnt ? t.GetValueOrDefault("CFF ") : raw; Cff? c = cff != null ? new Cff(cff) : null; if (c == null && !t.ContainsKey("glyf")) return null;
        int glyphs = c?.Count ?? U2(t["maxp"], 4), em = c != null ? c.Em : U2(t["head"], 18); if (glyphs < 1 || em < 16) return null; long flags = doc.Int(fd, "Flags");
        // ---- which drawing every code is
        Func<int, string, int> gid; var gids = kid != null && doc.Get(kid, "CIDToGIDMap") is PdfStream g ? doc.Data(g) : null;
        if (f.Wide) gid = (code, _) => { int cid = f.CidOf(code); return gids != null ? U2(gids, cid * 2) : c is { Cid: true } ? c.OfCid.GetValueOrDefault(cid) : cid; };
        else if (c != null) { var named = new Dictionary<int, string>(); if (doc.Sub(d, "Encoding") is { } ed && doc.A(ed, "Differences") is { } df) { int i = 0; foreach (var q in df) { var v = doc.Of(q); if (v is Name nm) named[i++] = nm.V; else i = (int)doc.Num(v); } } gid = (code, u) => named.TryGetValue(code, out var nm) && c.OfName.TryGetValue(nm, out var a) ? a : c.OfLetter.TryGetValue(u, out var b) ? b : c.OfCode.GetValueOrDefault(code); }
        else { var m = t.TryGetValue("cmap", out var cm) ? Maps(cm) : []; int One((int, int) key, int v) => m.GetValueOrDefault(key)?.GetValueOrDefault(v) ?? 0; gid = (code, u) => { int uni = One((3, 1), char.ConvertToUtf32(u, 0)), sym = One((3, 0), 0xF000 + code) is > 0 and var a ? a : One((3, 0), code), mac = One((1, 0), code); return (flags & 4) != 0 ? sym > 0 ? sym : mac > 0 ? mac : uni : uni > 0 ? uni : mac > 0 ? mac : sym; }; }
        var list = new SortedDictionary<int, int>(); var wide = new Dictionary<int, double>(); foreach (var (u, code) in f.Map.Select(x => (x.Key, x.Value)).Concat(f.Seen.Select(x => (x.Key, x.Value.code)))) { if (u.Length == 0 || u.Length != char.ConvertFromUtf32(char.ConvertToUtf32(u, 0)).Length) continue; int q = gid(code, u); if (q <= 0 || q >= glyphs) continue; list[char.ConvertToUtf32(u, 0)] = q; wide[q] = f.Width(code); } if (list.Count == 0) return null;
        // ---- the tables
        var o = new Dictionary<string, byte[]>(); foreach (var n in new[] { "glyf", "loca", "cvt ", "fpgm", "prep", "head", "hhea", "hmtx", "maxp" }) if (c == null && t.TryGetValue(n, out var b)) o[n] = b;
        if (c != null) { o["CFF "] = cff!; o["head"] = new Out().U4(0x10000, 0x10000, 0, 0x5F0F3CF5).U2(3, em).U4(0, 0, 0, 0).U2(0, -em / 4, em, em, 0, 6, 2, 0, 0).Done; o["maxp"] = new Out().U4(0x5000).U2(glyphs).Done; o["hhea"] = new Out().U4(0x10000).U2(em * 4 / 5, -em / 5, 0, em, 0, 0, em, 1, 0, 0, 0, 0, 0, 0, 0, glyphs).Done; var h = new Out(); for (int i = 0; i < glyphs; i++) h.U2((int)Math.Round((wide.TryGetValue(i, out var w) ? w : 500) * em / 1000), 0); o["hmtx"] = h.Done; }
        if (!o.ContainsKey("head") || !o.ContainsKey("hhea") || !o.ContainsKey("hmtx") || !o.ContainsKey("loca") && c == null) return null; if (o["head"].Length < 54 || o["hhea"].Length < 36) return null;
        int up = (short)U2(o["hhea"], 4), down = (short)U2(o["hhea"], 6); if (up <= 0 || up > em * 3 || down < -em * 2 || down > 0) { up = em * 4 / 5; down = -em / 5; var h = (byte[])o["hhea"].Clone(); BinaryPrimitives.WriteInt16BigEndian(h.AsSpan(4), (short)up); BinaryPrimitives.WriteInt16BigEndian(h.AsSpan(6), (short)down); o["hhea"] = h; }
        if (list.TryGetValue(32, out _) == false && c == null && t.TryGetValue("cmap", out var cm2)) { foreach (var m in Maps(cm2)) if (m.Value.GetValueOrDefault(32) is > 0 and var sp && sp < glyphs) { list[32] = sp; break; } }
        var four = list.Where(x => x.Key < 0xFFFF).ToList(); int seg = four.Count + 1, pow = 1, lg = 0; while (pow * 2 <= seg) { pow *= 2; lg++; } var f4 = new Out().U2(4, 16 + seg * 8, 0, seg * 2, pow * 2, lg, seg * 2 - pow * 2); foreach (var x in four) f4.U2(x.Key); f4.U2(0xFFFF, 0); foreach (var x in four) f4.U2(x.Key); f4.U2(0xFFFF); foreach (var x in four) f4.U2(x.Value - x.Key & 0xFFFF); f4.U2(1); for (int i = 0; i < seg; i++) f4.U2(0); var b4 = f4.Done;
        var f12 = new Out().U2(12, 0).U4(16 + list.Count * 12, 0, list.Count); foreach (var x in list) f12.U4(x.Key, x.Key, x.Value); o["cmap"] = new Out().U2(0, 2, 3, 1).U4(20).U2(3, 10).U4(20 + b4.Length).B(b4).B(f12.Done).Done;
        var nt = new Out(); var data = new Out(); var ids = new[] { (1, name), (2, "Regular"), (3, name), (4, name), (5, "Version 1.0"), (6, name) }; nt.U2(0, ids.Length, 6 + ids.Length * 12); foreach (var (id, s) in ids) { var b = Encoding.BigEndianUnicode.GetBytes(s); nt.U2(3, 1, 0x409, id, b.Length, (int)data.S.Length); data.B(b); } o["name"] = nt.B(data.Done).Done; o["post"] = new Out().U4(0x30000, 0).U2(-em / 10, em / 20).U4(0, 0, 0, 0, 0).Done;
        o["OS/2"] = new Out().U2(3, em / 2, 400, 5, 0, em / 2, em / 2, 0, em / 10, em / 2, em / 2, 0, em / 3, em / 20, em / 4, 0).B(new byte[10]).U4(1, 0, 0, 0).B("    "u8.ToArray()).U2(0x40, Math.Min(0xFFFF, list.Keys.First()), Math.Min(0xFFFF, list.Keys.Last()), up, down, 0, Math.Max(0, up), Math.Max(0, -down)).U4(1, 0).U2(em / 2, em * 7 / 10, 0, 32, 1).Done;
        // ---- one file
        var tags = o.Keys.OrderBy(x => x, StringComparer.Ordinal).ToList(); int count = tags.Count; pow = 1; lg = 0; while (pow * 2 <= count) { pow *= 2; lg++; } var r = new Out().U4(c != null ? 0x4F54544F : 0x10000).U2(count, pow * 16, lg, count * 16 - pow * 16); int at = 12 + count * 16; foreach (var x in tags) { var b = o[x]; uint sum = 0; for (int i = 0; i < b.Length; i += 4) sum += (uint)((b[i] << 24) | (i + 1 < b.Length ? b[i + 1] << 16 : 0) | (i + 2 < b.Length ? b[i + 2] << 8 : 0) | (i + 3 < b.Length ? b[i + 3] : 0)); r.B(Encoding.Latin1.GetBytes(x)).U4(sum, at, b.Length); at += b.Length + 3 & ~3; } foreach (var x in tags) { r.B(o[x]); r.B(new byte[(4 - o[x].Length % 4) % 4]); } return r.Done;
    }

    static Dictionary<(int, int), Dictionary<int, int>> Maps(byte[] c)
    {
        var all = new Dictionary<(int, int), Dictionary<int, int>>(); for (int i = 0; i < U2(c, 2); i++)
        {
            var m = new Dictionary<int, int>(); int s = (int)U4(c, 8 + i * 8), kind = U2(c, s); all[(U2(c, 4 + i * 8), U2(c, 6 + i * 8))] = m; if (kind == 0) for (int u = 0; u < 256 && s + 6 + u < c.Length; u++) m[u] = c[s + 6 + u]; else if (kind == 6) { int a = U2(c, s + 6); for (int u = 0; u < U2(c, s + 8); u++) m[a + u] = U2(c, s + 10 + u * 2); }
            else if (kind == 4) { int n = U2(c, s + 6) / 2; for (int q = 0; q < n; q++) { int z = U2(c, s + 14 + q * 2), a = U2(c, s + 16 + n * 2 + q * 2), d = U2(c, s + 16 + n * 4 + q * 2), ro = s + 16 + n * 6 + q * 2, r = U2(c, ro); for (int u = a; u <= z && u < 0xFFFF; u++) { int id = r != 0 ? U2(c, ro + r + (u - a) * 2) : u; if (id != 0 || r == 0) m[u] = id + d & 0xFFFF; } } }
            else if (kind == 12) for (long q = 0; q < Math.Min(U4(c, s + 12), 20000); q++) { int p = s + 16 + (int)q * 12; long a = U4(c, p), z = U4(c, p + 4), d = U4(c, p + 8); for (long u = a; u <= z && u - a < 70000; u++) m[(int)u] = (int)(d + u - a); }
        }
        return all;
    }

    /// <summary>What is needed of a font in the compact format: how many drawings, their names, numbers and codes.</summary>
    sealed class Cff
    {
        readonly byte[] _b; public int Count, Em = 1000; public bool Cid; public readonly Dictionary<int, int> OfCid = [], OfCode = []; public readonly Dictionary<string, int> OfName = [], OfLetter = [];
        (List<(int a, int z)> l, int end) Index(int p) { int n = U2(_b, p); if (n == 0) return ([], p + 2); int s = _b[p + 2]; int Off(int i) { int v = 0; for (int k = 0; k < s; k++) v = v << 8 | _b[p + 3 + i * s + k]; return v; } int at = p + 2 + (n + 1) * s; var l = new List<(int, int)>(); for (int i = 0; i < n; i++) l.Add((at + Off(i), at + Off(i + 1))); return (l, at + Off(n)); }
        static Dictionary<int, List<double>> Words(ReadOnlySpan<byte> b)
        {
            var d = new Dictionary<int, List<double>>(); var a = new List<double>(); for (int i = 0; i < b.Length;)
            {
                int x = b[i++]; if (x <= 21) { if (x == 12) x = 1200 + b[i++]; d[x] = a; a = []; } else if (x == 28) { a.Add((short)(b[i] << 8 | b[i + 1])); i += 2; } else if (x == 29) { a.Add(b[i] << 24 | b[i + 1] << 16 | b[i + 2] << 8 | b[i + 3]); i += 4; }
                else if (x == 30) { var s = new StringBuilder(); for (bool on = true; on;) { int v = b[i++]; foreach (var q in new[] { v >> 4, v & 15 }) { if (q == 15) { on = false; break; } s.Append(q < 10 ? ((char)('0' + q)).ToString() : q == 10 ? "." : q == 11 ? "E" : q == 12 ? "E-" : q == 14 ? "-" : ""); } } a.Add(double.TryParse(s.ToString(), System.Globalization.CultureInfo.InvariantCulture, out var r) ? r : 0); }
                else if (x >= 32 && x <= 246) a.Add(x - 139); else if (x >= 247 && x <= 250) a.Add((x - 247) * 256 + b[i++] + 108); else if (x >= 251 && x <= 254) a.Add(-(x - 251) * 256 - b[i++] - 108);
            }
            return d;
        }
        public Cff(byte[] b)
        {
            _b = b; var names = Index(b[2]); var top = Index(names.end); var str = Index(top.end); var w = Words(b.AsSpan(top.l[0].a, top.l[0].z - top.l[0].a)); int One(int k) => w.TryGetValue(k, out var v) && v.Count > 0 ? (int)v[0] : 0; Cid = w.ContainsKey(1230); if (w.TryGetValue(1207, out var m) && m.Count > 0 && m[0] > 0) Em = (int)Math.Clamp(Math.Round(1 / m[0]), 16, 16384); Count = U2(b, One(17));
            var sid = new int[Count]; int p = One(15); if (p <= 2) for (int g = 0; g < Count; g++) sid[g] = g; else { int kind = b[p++]; for (int g = 1; g < Count;) { int v = U2(b, p); p += 2; int left = kind == 0 ? 0 : kind == 1 ? b[p++] : U2(b, (p += 2) - 2); for (int k = 0; k <= left && g < Count; k++) sid[g++] = v + k; } }
            for (int g = 1; g < Count; g++) { if (Cid) { OfCid[sid[g]] = g; continue; } if (sid[g] >= 391 && sid[g] - 391 < str.l.Count) { var (a, z) = str.l[sid[g] - 391]; var n = Encoding.Latin1.GetString(b, a, z - a); OfName.TryAdd(n, g); if (PdfFont.ByName(n) is { Length: > 0 } u) OfLetter.TryAdd(u, g); } else if (sid[g] <= Std.Length && sid[g] > 0) OfLetter.TryAdd(Std[sid[g] - 1].ToString(), g); }
            int e = One(16); if (Cid || e <= 1) return; int fmt = b[e] & 127, cnt = b[e + 1]; e += 2; if (fmt == 0) for (int g = 1; g <= cnt; g++) OfCode[b[e++]] = g; else for (int g = 1, r = 0; r < cnt; r++) { int first = b[e++], left = b[e++]; for (int k2 = 0; k2 <= left; k2++) OfCode[first + k2] = g++; }
        }
    }
}
