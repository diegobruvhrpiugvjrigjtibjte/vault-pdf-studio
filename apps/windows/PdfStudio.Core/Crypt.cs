using System.Security.Cryptography;
using System.Text;

namespace PdfStudio;

/// <summary>Password protection of PDFs: reads every version (RC4, AES-128, AES-256), writes only AES-256 (revision 6).</summary>
public sealed class Crypt
{
    byte[] _key = [];
    bool _old; // key made again for each object
    string _stm = "RC4", _str = "RC4";
    public bool PlainMeta { get; private set; }
    static readonly byte[] Pad = Convert.FromHexString("28BF4E5E4E758A4164004E56FFFA01082E2E00B6D0683E802F0CA9FE6453697A");

    static byte[] Rc4(byte[] key, ReadOnlySpan<byte> d)
    {
        var s = new byte[256]; for (int i = 0; i < 256; i++) s[i] = (byte)i;
        for (int i = 0, j = 0; i < 256; i++) { j = (j + s[i] + key[i % key.Length]) & 255; (s[i], s[j]) = (s[j], s[i]); }
        var o = new byte[d.Length]; int a = 0, b = 0;
        for (int k = 0; k < d.Length; k++) { a = (a + 1) & 255; b = (b + s[a]) & 255; (s[a], s[b]) = (s[b], s[a]); o[k] = (byte)(d[k] ^ s[(s[a] + s[b]) & 255]); }
        return o;
    }
    static byte[] Cbc(byte[] key, byte[] iv, byte[] d, bool enc, bool pad)
    {
        using var a = Aes.Create(); a.Key = key; var p = pad ? PaddingMode.PKCS7 : PaddingMode.None;
        return enc ? a.EncryptCbc(d, iv, p) : a.DecryptCbc(d, iv, p);
    }

    /// <summary>The key of the file, or an exception with code "password" when the password is wrong.</summary>
    public static Crypt Open(Doc doc, Dict e, byte[] id, string password)
    {
        if (doc.Get(e, "Filter") is Name { V: not "Standard" }) throw new PdfFail("password", "unknown protection");
        int V = (int)doc.Int(e, "V"), R = (int)doc.Int(e, "R"), bits = (int)doc.Int(e, "Length", 40); if (bits < 40) bits *= 8;
        byte[] B(string k) => doc.Get(e, k) is Str s ? s.B : [];
        byte[] O = B("O"), U = B("U"); int P = unchecked((int)doc.Int(e, "P")); bool meta = doc.Get(e, "EncryptMetadata") is not false;
        var c = new Crypt { PlainMeta = !meta };
        if (V >= 4)
        {
            string M(string k) { var n = doc.Get(e, k) is Name x ? x.V : "Identity"; if (n == "Identity") return n; var f = doc.D(doc.Get(doc.D(doc.Get(e, "CF")), n)); return doc.Get(f, "CFM") is Name m ? m.V switch { "AESV2" => "AES", "AESV3" => "AES", "None" => "Identity", _ => "RC4" } : "RC4"; }
            c._stm = M("StmF"); c._str = M("StrF"); if (V == 4) bits = 128;
        }
        if (V == 1) bits = 40;
        if (R >= 5)
        {
            if (U.Length < 48 || O.Length < 48) throw new PdfFail("damaged");
            foreach (var pw in new[] { Utf8(password), Utf8(password.Normalize(NormalizationForm.FormKC)) })
            {
                if (Hash(R, pw, U[32..40], []).AsSpan().SequenceEqual(U.AsSpan(0, 32))) { c._key = Cbc(Hash(R, pw, U[40..48], []), new byte[16], B("UE")[..32], false, false); return c; }
                if (Hash(R, pw, O[32..40], U[..48]).AsSpan().SequenceEqual(O.AsSpan(0, 32))) { c._key = Cbc(Hash(R, pw, O[40..48], U[..48]), new byte[16], B("OE")[..32], false, false); return c; }
            }
            throw new PdfFail("password");
        }
        c._old = true; if (O.Length < 32 || U.Length < 16) throw new PdfFail("damaged"); int n = Math.Clamp(bits / 8, 5, 16);
        byte[] KeyOf(byte[] pw)
        {
            var k = MD5.HashData([.. pw, .. O[..32], (byte)P, (byte)(P >> 8), (byte)(P >> 16), (byte)(P >> 24), .. id, .. (R >= 4 && !meta ? new byte[] { 255, 255, 255, 255 } : [])]);
            if (R >= 3) for (int i = 0; i < 50; i++) k = MD5.HashData(k.AsSpan(0, n)); return k[..n];
        }
        bool Good(byte[] k)
        {
            if (R == 2) return Rc4(k, Pad).AsSpan().SequenceEqual(U.AsSpan(0, 32));
            var x = Rc4(k, MD5.HashData([.. Pad, .. id])); for (int i = 1; i <= 19; i++) x = Rc4([.. k.Select(q => (byte)(q ^ i))], x); return x.AsSpan().SequenceEqual(U.AsSpan(0, 16));
        }
        foreach (var raw in new[] { Encoding.Latin1.GetBytes(password), Encoding.UTF8.GetBytes(password) })
        {
            byte[] pw = [.. raw.Take(32), .. Pad.Take(32 - Math.Min(32, raw.Length))], k = KeyOf(pw); if (Good(k)) { c._key = k; return c; }
            var h = MD5.HashData(pw); if (R >= 3) for (int i = 0; i < 50; i++) h = MD5.HashData(h); h = h[..n]; // owner password: it hides the one of the user
            var u = O[..32]; if (R == 2) u = Rc4(h, u); else for (int i = 19; i >= 0; i--) u = Rc4([.. h.Select(q => (byte)(q ^ i))], u);
            k = KeyOf(u); if (Good(k)) { c._key = k; return c; }
        }
        throw new PdfFail("password");
    }
    static byte[] Utf8(string s) { var b = Encoding.UTF8.GetBytes(s); return b.Length > 127 ? b[..127] : b; }
    static byte[] Hash(int r, byte[] pw, byte[] salt, byte[] u)
    {
        var k = SHA256.HashData([.. pw, .. salt, .. u]); if (r < 6) return k;
        for (int i = 0; ; i++)
        {
            byte[] one = [.. pw, .. k, .. u], all = new byte[one.Length * 64]; for (int j = 0; j < 64; j++) one.CopyTo(all, j * one.Length);
            var e = Cbc(k[..16], k[16..32], all, true, false); int m = 0; for (int j = 0; j < 16; j++) m += e[j]; m %= 3;
            k = m == 0 ? SHA256.HashData(e) : m == 1 ? SHA384.HashData(e) : SHA512.HashData(e);
            if (i >= 63 && e[^1] <= i - 31) return k[..32];
        }
    }

    public byte[] Decrypt(ReadOnlySpan<byte> d, int num, int gen, bool text)
    {
        var how = text ? _str : _stm; if (how == "Identity") return d.ToArray(); var k = _key;
        if (_old) { byte[] x = [.. _key, (byte)num, (byte)(num >> 8), (byte)(num >> 16), (byte)gen, (byte)(gen >> 8), .. (how == "AES" ? "sAlT"u8.ToArray() : [])]; k = MD5.HashData(x)[..Math.Min(16, _key.Length + 5)]; }
        if (how == "RC4") return Rc4(k, d);
        if (d.Length < 32) return []; int len = 16 + (d.Length - 16) / 16 * 16; var body = d[16..len].ToArray(); var iv = d[..16].ToArray();
        try { return Cbc(k, iv, body, false, true); } catch (CryptographicException) { return Cbc(k, iv, body, false, false); }
    }
    public byte[] Encrypt(ReadOnlySpan<byte> d) { var iv = RandomNumberGenerator.GetBytes(16); return [.. iv, .. Cbc(_key, iv, d.ToArray(), true, true)]; }

    /// <summary>A new AES-256 protection: the key and the dictionary that goes in the file.</summary>
    public static (Crypt, Dict) Create(string open, string owner, bool print, bool copy, bool edit)
    {
        byte[] key = RandomNumberGenerator.GetBytes(32), us = RandomNumberGenerator.GetBytes(16), os = RandomNumberGenerator.GetBytes(16), up = Utf8(open.Normalize(NormalizationForm.FormKC)), op = Utf8(owner.Normalize(NormalizationForm.FormKC)), zero = new byte[16];
        byte[] U = [.. Hash(6, up, us[..8], []), .. us], UE = Cbc(Hash(6, up, us[8..], []), zero, key, true, false), O = [.. Hash(6, op, os[..8], U), .. os], OE = Cbc(Hash(6, op, os[8..], U), zero, key, true, false);
        int P = -4; if (!print) P &= ~(4 | 2048); if (!copy) P &= ~16; if (!edit) P &= ~(8 | 32 | 256 | 1024); P |= 512; // reading aloud is always allowed
        byte[] perm = [(byte)P, (byte)(P >> 8), (byte)(P >> 16), (byte)(P >> 24), 255, 255, 255, 255, (byte)'T', (byte)'a', (byte)'d', (byte)'b', .. RandomNumberGenerator.GetBytes(4)];
        using var ecb = Aes.Create(); ecb.Key = key;
        var d = new Dict { ["Filter"] = new Name("Standard"), ["V"] = 5L, ["R"] = 6L, ["Length"] = 256L, ["P"] = (long)P, ["U"] = new Str(U), ["UE"] = new Str(UE), ["O"] = new Str(O), ["OE"] = new Str(OE), ["Perms"] = new Str(ecb.EncryptEcb(perm, PaddingMode.None)),
            ["CF"] = new Dict { ["StdCF"] = new Dict { ["CFM"] = new Name("AESV3"), ["AuthEvent"] = new Name("DocOpen"), ["Length"] = 32L } }, ["StmF"] = new Name("StdCF"), ["StrF"] = new Name("StdCF") };
        return (new Crypt { _key = key, _stm = "AES", _str = "AES" }, d);
    }
}
