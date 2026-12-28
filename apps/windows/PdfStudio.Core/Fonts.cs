using System.Text;
using System.Text.RegularExpressions;

namespace PdfStudio;

/// <summary>A font of the document: what its codes mean, how wide they are and which letters it can write.</summary>
public sealed class PdfFont
{
    public string Id = "", Name = "?", Fam = "sans";
    public bool Bold, Italic, Missing, Wide, Vertical, Type3;
    /// <summary>Number of the first instruction that uses it; -1 when not known.</summary>
    public int Op = -1;
    /// <summary>Bytes for each letter when writing; 0 = only the letters already seen on the page.</summary>
    public int Unit;
    public readonly Dictionary<string, int> Map = [];
    public readonly Dictionary<string, (int code, double w)> Seen = [];
    readonly Dictionary<int, string> _uni = [];
    readonly Dictionary<int, double> _w = [];
    double _def; readonly List<(int len, long a, long z)> _space = []; readonly List<(long a, long z, int cid)> _cid = []; bool _identity = true, _ucs;

    public double Width(int code) => _w.TryGetValue(Wide ? Cid(code) : code, out var w) ? w : _def;
    public Doc? Src; public Dict? D; public int CidOf(int code) => Cid(code);
    int Cid(int code) { if (_identity) return code; foreach (var (a, z, c) in _cid) if (code >= a && code <= z) return c + (int)(code - a); return 0; }
    public string Letter(int code) => _uni.TryGetValue(code, out var u) ? u : _ucs ? Plain(((char)code).ToString()) : "";

    public IEnumerable<(int code, int len)> Codes(byte[] b)
    {
        if (!Wide) { foreach (var c in b) yield return (c, 1); yield break; }
        for (int i = 0; i < b.Length;)
        {
            int n = 0; if (_space.Count > 0) { long v = 0; for (int l = 1; l <= 4 && i + l <= b.Length && n == 0; l++) { v = (v << 8) | b[i + l - 1]; foreach (var s in _space) if (s.len == l && v >= s.a && v <= s.z) { n = l; break; } } }
            if (n == 0) n = Math.Min(2, b.Length - i); int c = 0; for (int k = 0; k < n; k++) c = (c << 8) | b[i + k]; yield return (c, n); i += n;
        }
    }

    public static string Plain(string s) => s.Length == 0 ? s : Regex.Replace(s.IsNormalized() ? s : s.Normalize(), "[\ufb00-\ufb06]", m => m.Value.Normalize(NormalizationForm.FormKC)).Replace('\u00a0', ' ').Replace('\u00ad', '-');

    const string HighWin = "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008dŽ\u008f\u0090‘’“”•–—˜™š›œ\u009džŸ";
    const string HighMac = "ÄÅÇÉÑÖÜáàâäãåçéèêëíìîïñóòôöõúùûü†°¢£§•¶ß®©™´¨≠ÆØ∞±≤≥¥µ∂∑∏π∫ªºΩæø¿¡¬√ƒ≈∆«»…\u00a0ÀÃÕŒœ–—“”‘’÷◊ÿŸ⁄€‹›ﬁﬂ‡·‚„‰ÂÊÁËÈÍÎÏÌÓÔ\uf8ffÒÚÛÙıˆ˜¯˘˙˚¸˝˛ˇ";
    static readonly Dictionary<string, string> Names = MakeNames(), Mark = new() { ["grave"] = "\u0300", ["acute"] = "\u0301", ["circumflex"] = "\u0302", ["tilde"] = "\u0303", ["dieresis"] = "\u0308", ["ring"] = "\u030a", ["caron"] = "\u030c", ["cedilla"] = "\u0327", ["ogonek"] = "\u0328", ["macron"] = "\u0304", ["breve"] = "\u0306", ["dotaccent"] = "\u0307", ["hungarumlaut"] = "\u030b" };
    static Dictionary<string, string> MakeNames()
    {
        var l = "exclam ! quotedbl \" numbersign # dollar $ percent % ampersand & quotesingle ' parenleft ( parenright ) asterisk * plus + comma , hyphen - period . slash / colon : semicolon ; less < equal = greater > question ? at @ bracketleft [ backslash \\ bracketright ] asciicircum ^ underscore _ grave ` braceleft { bar | braceright } asciitilde ~ zero 0 one 1 two 2 three 3 four 4 five 5 six 6 seven 7 eight 8 nine 9 Euro € quoteleft ‘ quoteright ’ quotedblleft “ quotedblright ” quotesinglbase ‚ quotedblbase „ bullet • endash – emdash — ellipsis … trademark ™ fi fi fl fl ff ff ffi ffi ffl ffl degree ° section § copyright © registered ® guillemotleft « guillemotright » guilsinglleft ‹ guilsinglright › germandbls ß ae æ AE Æ oe œ OE Œ oslash ø Oslash Ø dotlessi ı sterling £ yen ¥ cent ¢ plusminus ± multiply × divide ÷ mu µ onesuperior ¹ twosuperior ² threesuperior ³ ordfeminine ª ordmasculine º periodcentered · exclamdown ¡ questiondown ¿ minus − paragraph ¶ dagger † daggerdbl ‡ onehalf ½ onequarter ¼ threequarters ¾ logicalnot ¬ macron ¯ acute ´ dieresis ¨ cedilla ¸".Split(' ');
        var d = new Dictionary<string, string> { ["space"] = " ", ["nbspace"] = " " }; for (int i = 0; i + 1 < l.Length; i += 2) d[l[i]] = l[i + 1]; return d;
    }
    public static string ByName(string n)
    {
        if (Names.TryGetValue(n, out var v)) return v; if (n.Length == 1 && char.IsAsciiLetter(n[0])) return n; int dot = n.IndexOf('.'); if (dot > 0) return ByName(n[..dot]);
        var m = Regex.Match(n, "^(?:uni([0-9A-F]{4})|u([0-9A-F]{4,6}))$"); if (m.Success) { int c = Convert.ToInt32(m.Groups[1].Success ? m.Groups[1].Value : m.Groups[2].Value, 16); return c is > 0x10FFFF or (>= 0xD800 and <= 0xDFFF) ? "" : char.ConvertFromUtf32(c); }
        m = Regex.Match(n, "^([A-Za-z])([a-z]+)$"); return m.Success && Mark.TryGetValue(m.Groups[2].Value, out var k) ? (m.Groups[1].Value + k).Normalize() : "";
    }

    public static string StdKey(string fam, bool b, bool i) => fam + (b ? "B" : "") + (i && fam == "serif" ? "I" : "");
    /// <summary>Width of a letter in a standard font, in thousandths; 0 when the font does not have it.</summary>
    public static int StdWidth(string fam, bool b, bool i, string ch) { if (ch.Length != 1) return 0; int k = Metrics.Set.IndexOf(ch[0]); return k < 0 ? 0 : fam == "mono" ? 600 : Metrics.W[StdKey(fam, b, i)][k]; }
    public static byte[] WinAnsi(string s) => [.. s.Select(c => { int k = HighWin.IndexOf(c); return k >= 0 ? (byte)(128 + k) : c < 256 ? (byte)c : (byte)'?'; })];
    public static bool Latin(string s) => s.All(c => c is >= ' ' and <= '~' or >= '\u00a1' and <= '\u00ac' or >= '\u00ae' and <= '\u00ff' || (c > 255 && HighWin.Contains(c)));

    public static PdfFont Read(Doc doc, Dict d, string id)
    {
        var f = new PdfFont { Id = id, Src = doc, D = d }; string type = doc.Nm(d, "Subtype"), full = doc.Nm(d, "BaseFont"), n = Regex.Replace(full, "^[A-Z]{6}\\+", ""); bool subset = n != full; f.Wide = type == "Type0"; f.Type3 = type == "Type3";
        var kid = f.Wide && doc.A(d, "DescendantFonts") is { Count: > 0 } k0 ? doc.D(k0[0]) : null; var fd = doc.Sub(kid ?? d, "FontDescriptor"); long flags = doc.Int(fd, "Flags");
        f.Missing = !f.Type3 && (fd == null || !(fd.ContainsKey("FontFile") || fd.ContainsKey("FontFile2") || fd.ContainsKey("FontFile3")));
        f.Fam = Regex.IsMatch(n, "cour|mono|consol|code|typewriter", RegexOptions.IgnoreCase) || (flags & 1) != 0 ? "mono" : Regex.IsMatch(n, "sans|arial|helv|calibri|verdana|segoe|tahoma", RegexOptions.IgnoreCase) ? "sans" : (flags & 2) != 0 || Regex.IsMatch(n, "times|serif|roman|georgia|garamond|cambria|book|palat|minion|^cm[rbt]|^lm", RegexOptions.IgnoreCase) ? "serif" : "sans";
        f.Bold = Regex.IsMatch(n, "bold|black|heavy|semib", RegexOptions.IgnoreCase) || doc.Int(fd, "FontWeight") >= 600 || (flags & 262144) != 0; f.Italic = Regex.IsMatch(n, "ital|obli", RegexOptions.IgnoreCase) || (flags & 64) != 0;
        n = Regex.Replace(n, "[-,](Regular|Roman|Normal)$", "", RegexOptions.IgnoreCase); n = Regex.Replace(n, @"(PS)?MT\b", ""); f.Name = n.Replace('-', ' ').Replace(',', ' ') is { Length: > 0 } x ? x : "?";
        void Can(int c, string u) { u = Plain(u); if (u.Length > 0 && !u.Any(q => q < 32 || q == '\ufffd')) f.Map.TryAdd(u, c); }
        // ---- the table that says which letter every code is
        bool table = false;
        if (doc.Get(d, "ToUnicode") is PdfStream tu) try
        {
            var s = Encoding.Latin1.GetString(doc.Data(tu) ?? []); string Uni(string h) { h = Regex.Replace(h, @"\s", ""); var o = new StringBuilder(); for (int i = 0; i + 3 < h.Length; i += 4) o.Append((char)Convert.ToInt32(h.Substring(i, 4), 16)); if (h.Length == 2) o.Append((char)Convert.ToInt32(h, 16)); return o.ToString(); }
            void Add(int c, string u) { table = true; f._uni.TryAdd(c, Plain(u)); Can(c, u); } int Hx(string h) => Convert.ToInt32(Regex.Replace(h, @"\s", ""), 16);
            foreach (Match b in Regex.Matches(s, @"beginbfchar([\s\S]*?)endbfchar")) foreach (Match m in Regex.Matches(b.Groups[1].Value, @"<([0-9a-fA-F\s]{1,12})>\s*<([0-9a-fA-F\s]*)>")) Add(Hx(m.Groups[1].Value), Uni(m.Groups[2].Value));
            foreach (Match b in Regex.Matches(s, @"beginbfrange([\s\S]*?)endbfrange")) foreach (Match m in Regex.Matches(b.Groups[1].Value, @"<([0-9a-fA-F]{1,8})>\s*<([0-9a-fA-F]{1,8})>\s*(?:<([0-9a-fA-F\s]+)>|\[([^\]]*)\])"))
            {
                int a = Hx(m.Groups[1].Value), z = Math.Min(Hx(m.Groups[2].Value), a + 65535); if (m.Groups[4].Success) { int i = 0; foreach (Match q in Regex.Matches(m.Groups[4].Value, "<([0-9a-fA-F]*)>")) Add(a + i++, Uni(q.Groups[1].Value)); continue; }
                var u = Uni(m.Groups[3].Value); if (u != "") for (int c = a; c <= z; c++) Add(c, u[..^1] + (char)(u[^1] + c - a));
            }
        }
        catch (Exception e) when (e is FormatException or OverflowException or ArgumentException) { } // damaged table: the letters seen are enough
        // ---- widths and encoding
        if (f.Wide)
        {
            f.Unit = 2; f._def = doc.Num(kid?.Raw("DW"), 1000); var enc = doc.Get(d, "Encoding");
            if (doc.A(kid, "W") is { } w) for (int i = 0; i + 1 < w.Count;) { int a = (int)doc.Num(w[i]); if (doc.Of(w[i + 1]) is Arr l) { for (int j = 0; j < l.Count; j++) f._w[a + j] = doc.Num(l[j]); i += 2; } else { if (i + 2 >= w.Count) break; int z = Math.Min((int)doc.Num(w[i + 1]), a + 70000); double v = doc.Num(w[i + 2]); for (int c = a; c <= z; c++) f._w[c] = v; i += 3; } }
            if (enc is Name e) { f.Vertical = e.V.EndsWith("-V"); if (e.V is not ("Identity-H" or "Identity-V")) { f.Unit = 0; f._ucs = !table && (e.V.Contains("UCS2") || e.V.Contains("UTF16")); } }
            else if (enc is PdfStream cm)
            {
                f.Unit = 0; f._identity = false; f.Vertical = doc.Int(cm.D, "WMode") == 1; var s = Encoding.Latin1.GetString(doc.Data(cm) ?? []);
                foreach (Match b in Regex.Matches(s, @"begincodespacerange([\s\S]*?)endcodespacerange")) foreach (Match m in Regex.Matches(b.Groups[1].Value, "<([0-9a-fA-F]{2,8})>\\s*<([0-9a-fA-F]{2,8})>")) f._space.Add((m.Groups[1].Length / 2, Convert.ToInt64(m.Groups[1].Value, 16), Convert.ToInt64(m.Groups[2].Value, 16)));
                foreach (Match b in Regex.Matches(s, @"begincidrange([\s\S]*?)endcidrange")) foreach (Match m in Regex.Matches(b.Groups[1].Value, "<([0-9a-fA-F]{2,8})>\\s*<([0-9a-fA-F]{2,8})>\\s*([0-9]{1,6})")) f._cid.Add((Convert.ToInt64(m.Groups[1].Value, 16), Convert.ToInt64(m.Groups[2].Value, 16), int.Parse(m.Groups[3].Value)));
                foreach (Match b in Regex.Matches(s, @"begincidchar([\s\S]*?)endcidchar")) foreach (Match m in Regex.Matches(b.Groups[1].Value, "<([0-9a-fA-F]{2,8})>\\s*([0-9]{1,6})")) { long c = Convert.ToInt64(m.Groups[1].Value, 16); f._cid.Add((c, c, int.Parse(m.Groups[2].Value))); }
                if (f._cid.Count == 0) f._identity = true;
            }
            return f;
        }
        f.Unit = f.Type3 ? 0 : 1; f._def = doc.Num(fd?.Raw("MissingWidth")); double k3 = f.Type3 && doc.Nums(d.Raw("FontMatrix"), 6) is { } fm ? Math.Abs(fm[0]) * 1000 : 1;
        var en = doc.Get(d, "Encoding"); var ed = en as Dict; string bas = ed != null ? doc.Nm(ed, "BaseEncoding") : (en as Name)?.V ?? ""; bool symbolic = (flags & 4) != 0; var own = new Dictionary<int, string>();
        if (doc.A(ed, "Differences") is { } df) { int c = 0; foreach (var q in df) { var v = doc.Of(q); if (v is Name nm) own[c++] = ByName(nm.V); else c = (int)doc.Num(v); } }
        if (!Regex.IsMatch(full, "Symbol|Dingbats"))
        {
            if (bas != "" || !symbolic || !table) for (int c = 32; c < 127; c++) own.TryAdd(c, ((char)c).ToString());
            if (bas.Contains("Mac")) for (int i = 0; i < HighMac.Length; i++) own.TryAdd(128 + i, HighMac[i].ToString()); else if (bas.Contains("WinAnsi") || (!table && type == "TrueType")) { for (int i = 0; i < 32; i++) own.TryAdd(128 + i, HighWin[i].ToString()); for (int c = 160; c < 256; c++) own.TryAdd(c, ((char)c).ToString()); }
        }
        foreach (var (c, u) in own) { if (u == "") continue; f._uni.TryAdd(c, Plain(u)); if (!subset || f.Missing) Can(c, u); } // a font cut down to the letters it uses must not be trusted for the others
        if (f.Type3) { f.Map.Clear(); }
        if (doc.A(d, "Widths") is { } ws) { int first = (int)doc.Int(d, "FirstChar"); for (int i = 0; i < ws.Count; i++) f._w[first + i] = doc.Num(ws[i]) * k3; }
        else foreach (var (c, u) in f._uni) { int w = StdWidth(f.Fam, f.Bold, f.Italic, u); if (w > 0) f._w[c] = w; }
        return f;
    }
}
