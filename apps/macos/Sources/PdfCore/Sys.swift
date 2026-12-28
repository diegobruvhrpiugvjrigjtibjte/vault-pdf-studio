import CoreGraphics
import CoreText
import Foundation
import ImageIO

/// A picture in memory: red, green, blue, opacity (not premultiplied).
public struct Pixels { public let w: Int, h: Int; public var rgba: Bytes }

/// What the operating system does for the engine: pictures, letters that the standard fonts do not have, and the drawing of the pages.
public enum Sys {
    static let space = CGColorSpace(name: CGColorSpace.sRGB)!
    public static func context(_ w: Int, _ h: Int) -> CGContext? {
        guard w > 0, h > 0, w <= 32768, h <= 32768, w * h <= 400_000_000 else { return nil }
        return CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
    }
    /// The picture of a file, already turned the right way; nil when it cannot be read.
    public static func image(_ b: Bytes, turn: Bool = true, most: Int = 0) -> CGImage? {
        guard let s = CGImageSourceCreateWithData(Data(b) as CFData, nil), CGImageSourceGetCount(s) > 0, let p = CGImageSourceCopyPropertiesAtIndex(s, 0, nil) as? [CFString: Any] else { return nil }
        let w = p[kCGImagePropertyPixelWidth] as? Int ?? 0, h = p[kCGImagePropertyPixelHeight] as? Int ?? 0; if w < 1 || h < 1 || w * h > 200_000_000 { return nil }
        let o = p[kCGImagePropertyOrientation] as? Int ?? 1; if (o == 1 || !turn) && most == 0 { return CGImageSourceCreateImageAtIndex(s, 0, nil) }
        return CGImageSourceCreateThumbnailAtIndex(s, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: turn, kCGImageSourceThumbnailMaxPixelSize: most > 0 ? most : max(w, h)] as CFDictionary)
    }
    static func decode(_ b: Bytes, turn: Bool = true) -> Pixels? { image(b, turn: turn).flatMap { pixels($0, $0.width, $0.height) } }
    public static func pixels(_ i: CGImage, _ w: Int, _ h: Int) -> Pixels? {
        guard let c = context(w, h) else { return nil }; c.interpolationQuality = .high; c.setBlendMode(.copy); c.draw(i, in: CGRect(x: 0, y: 0, width: w, height: h)); return pixels(c)
    }
    static func pixels(_ c: CGContext) -> Pixels {
        let w = c.width, h = c.height; var o = Bytes(repeating: 0, count: w * h * 4)
        o.withUnsafeMutableBytes { d in
            memcpy(d.baseAddress!, c.data!, w * h * 4); let p = d.bindMemory(to: UInt8.self)
            for i in stride(from: 0, to: w * h * 4, by: 4) { let a = Int(p[i + 3]); if a != 255, a != 0 { for k in 0..<3 { p[i + k] = UInt8(min(255, (Int(p[i + k]) * 255 + a / 2) / a)) } } }
        }
        return Pixels(w: w, h: h, rgba: o)
    }
    public static func image(_ p: Pixels) -> CGImage? {
        CGDataProvider(data: Data(p.rgba) as CFData).flatMap { CGImage(width: p.w, height: p.h, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: p.w * 4, space: space, bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.last.rawValue), provider: $0, decode: nil, shouldInterpolate: true, intent: .defaultIntent) }
    }
    static func scale(_ p: Pixels, _ w: Int, _ h: Int) -> Pixels { if w == p.w && h == p.h { return p }; return image(p).flatMap { pixels($0, max(1, w), max(1, h)) } ?? p }
    private static func write(_ i: CGImage, _ type: String, _ o: [CFString: Any]) -> Bytes {
        let d = NSMutableData(); guard let t = CGImageDestinationCreateWithData(d, type as CFString, 1, nil) else { return [] }; CGImageDestinationAddImage(t, i, o as CFDictionary); return CGImageDestinationFinalize(t) ? Bytes(d as Data) : []
    }
    static func jpeg(_ p: Pixels, _ q: Double) -> Bytes { image(p).map { jpeg($0, q) } ?? [] }
    /// Without any description of the program or of the moment.
    public static func jpeg(_ i: CGImage, _ q: Double) -> Bytes {
        guard let c = CGContext(data: nil, width: i.width, height: i.height, bitsPerComponent: 8, bytesPerRow: i.width * 4, space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return [] }
        let r = CGRect(x: 0, y: 0, width: i.width, height: i.height); c.setFillColor(gray: 1, alpha: 1); c.fill(r); c.draw(i, in: r); return c.makeImage().map { Core.cleanJpeg(write($0, "public.jpeg", [kCGImageDestinationLossyCompressionQuality: q])) } ?? []
    }
    public static func png(_ i: CGImage) -> Bytes { write(i, "public.png", [:]) }

    // ---------------------------------------------------------------- letters
    public static func font(_ fam: String, _ size: Double, bold: Bool = false, italic: Bool = false) -> CTFont {
        let names = ["sans": "Helvetica", "serif": "Times New Roman", "mono": "Courier New"], f = CTFontCreateWithName((names[fam] ?? fam) as CFString, size, nil); var t: CTFontSymbolicTraits = []; if bold { t.insert(.traitBold) }; if italic { t.insert(.traitItalic) }
        return t.isEmpty ? f : CTFontCreateCopyWithSymbolicTraits(f, size, nil, t, t) ?? f
    }
    public static func line(_ s: String, _ font: CTFont, _ color: CGColor) -> CTLine { CTLineCreateWithAttributedString(CFAttributedStringCreate(nil, s as CFString, [kCTFontAttributeName: font, kCTForegroundColorAttributeName: color] as CFDictionary)) }
    public static func color(_ h: String, _ a: Double = 1) -> CGColor { let n = h.hasPrefix("#") && h.utf8.count == 7 ? Int(h.dropFirst(), radix: 16) ?? 0 : 0; return CGColor(colorSpace: space, components: [Double(n >> 16) / 255, Double(n >> 8 & 255) / 255, Double(n & 255) / 255, a])! }
    /// The text of an item around its centre, y down.
    public static func draw(_ it: Item, _ c: CGContext) {
        let rows = it.text.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n"), f = font(it.font, it.size, bold: it.bold), col = color(it.color)
        for (k, r) in rows.enumerated() where !r.isEmpty {
            let l = line(r, f, col), w = CTLineGetTypographicBounds(l, nil, nil, nil), x = it.align == "right" ? it.w / 2 - w : it.align == "center" ? -w / 2 : -it.w / 2
            c.saveGState(); c.translateBy(x: x, y: -it.h / 2 + Double(k) * it.size * 1.2 + it.size * 0.95); c.scaleBy(x: 1, y: -1); c.textMatrix = .identity; c.textPosition = .zero; CTLineDraw(l, c); c.restoreGState()
        }
    }
    /// The text of an item drawn k times bigger.
    static func text(_ it: Item, _ k: Double) throws -> Pixels {
        guard let c = context(max(1, Int((it.w * k).rounded(.up))), max(1, Int((it.h * k).rounded(.up)))) else { throw PdfFail("picture") }
        c.translateBy(x: Double(c.width) / 2, y: Double(c.height) / 2); c.scaleBy(x: k, y: -k); draw(it, c); return pixels(c)
    }
}

/// Draws the pages of a document. One page at a time, from any thread.
public final class Paper: @unchecked Sendable {
    private let doc: CGPDFDocument, lock = NSLock()
    public init?(_ b: Bytes, _ password: String = "") {
        guard let p = CGDataProvider(data: Data(b) as CFData), let d = CGPDFDocument(p) else { return nil }
        if !d.isUnlocked, !d.unlockWithPassword(password) { return nil }; doc = d; if d.numberOfPages < 1 { return nil }
    }
    public var count: Int { doc.numberOfPages }
    /// The page i as it is seen, on white, in a picture of w x h points.
    public func draw(_ i: Int, _ w: Int, _ h: Int) -> CGImage? {
        lock.lock(); defer { lock.unlock() }
        guard let p = doc.page(at: i + 1), let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: Sys.space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
        c.setFillColor(gray: 1, alpha: 1); c.fill(CGRect(x: 0, y: 0, width: w, height: h)); c.interpolationQuality = .high
        let b = p.getBoxRect(.cropBox), r = Core.turn(Int(p.rotationAngle)), pw = Core.flat(r) ? b.height : b.width, ph = Core.flat(r) ? b.width : b.height; if pw <= 0 || ph <= 0 { return nil }
        c.scaleBy(x: Double(w) / pw, y: Double(h) / ph)
        switch r { case 90: c.translateBy(x: 0, y: ph); c.rotate(by: -.pi / 2); case 180: c.translateBy(x: pw, y: ph); c.rotate(by: .pi); case 270: c.translateBy(x: pw, y: 0); c.rotate(by: .pi / 2); default: break }
        c.translateBy(x: -b.minX, y: -b.minY); c.clip(to: b); c.drawPDFPage(p); return c.makeImage()
    }
}
