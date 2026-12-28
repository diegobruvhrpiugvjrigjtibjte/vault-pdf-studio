// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "PdfStudio",
    platforms: [.macOS(.v13)],
    targets: [
        .systemLibrary(name: "CZlib"),
        .target(name: "PdfCore", dependencies: ["CZlib"]),
        .executableTarget(name: "PdfTests", dependencies: ["PdfCore"]),
    ]
)
