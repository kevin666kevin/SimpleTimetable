import Foundation
import Vision
import ImageIO
import JavaScriptCore

enum ImportFailure: LocalizedError {
    case invalidFile, noText, parser
    var errorDescription: String? {
        switch self {
        case .invalidFile: return "无法读取图片，请换一张清晰的课程卡片截图。"
        case .noText: return "没有读到文字，请检查截图是否完整。"
        case .parser: return "解析失败，请检查课程名称、星期、周次和节次。"
        }
    }
}

enum Recognition {
    static func parse(_ text: String) throws -> [Course] {
        guard let file = Bundle.main.url(forResource: "Parser", withExtension: "js"),
              let context = JSContext() else { throw ImportFailure.parser }
        context.evaluateScript(try String(contentsOf: file, encoding: .utf8))
        guard context.exception == nil,
              let output = context.objectForKeyedSubscript("parseSchedule")?.call(withArguments: [text])?.toString(),
              context.exception == nil else { throw ImportFailure.parser }
        let courses = try JSONDecoder().decode([Course].self, from: Data(output.utf8))
        return courses.filter { $0.valid }
    }

    static func recognize(_ data: Data) throws -> String {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { throw ImportFailure.invalidFile }
        let options: [CFString:Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: 9000
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else {
            throw ImportFailure.invalidFile
        }
        let crops = cardRegions(image)
        let pieces = crops.isEmpty ? [image] : crops.compactMap { image.cropping(to: $0) }
        var cards: [String] = []
        for piece in pieces {
            let request = VNRecognizeTextRequest()
            request.recognitionLevel = .accurate
            request.recognitionLanguages = ["zh-Hans", "en-US"]
            request.usesLanguageCorrection = false
            request.minimumTextHeight = 0.003
            try VNImageRequestHandler(cgImage: piece, options: [:]).perform([request])
            let boxes = (request.results ?? []).sorted { $0.boundingBox.midY > $1.boundingBox.midY }
            var rows: [[VNRecognizedTextObservation]] = []
            for box in boxes {
                if let last = rows.last?.first?.boundingBox,
                   abs(last.midY - box.boundingBox.midY) < max(last.height, box.boundingBox.height) * 0.52 {
                    rows[rows.count-1].append(box)
                } else { rows.append([box]) }
            }
            let lines = rows.map { row in
                row.sorted { $0.boundingBox.minX < $1.boundingBox.minX }
                    .compactMap { $0.topCandidates(1).first?.string }.joined(separator: " ")
            }
            if !lines.isEmpty { cards.append(lines.joined(separator: "\n")) }
        }
        guard !cards.isEmpty else { throw ImportFailure.noText }
        return cards.joined(separator: "\n---\n")
    }

    // Locate wide colored cards on a small raster. Allow neutral rules in both display modes.
    private static func cardRegions(_ image: CGImage) -> [CGRect] {
        let w = 240, h = max(1, 240 * image.height / image.width)
        guard h < 10000 else { return [] }
        var rgb = [UInt8](repeating: 0, count: w*h*4)
        let ok = rgb.withUnsafeMutableBytes { bytes -> Bool in
            guard let ctx = CGContext(data: bytes.baseAddress, width: w, height: h, bitsPerComponent: 8,
                                      bytesPerRow: 4*w, space: CGColorSpaceCreateDeviceRGB(),
                                      bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue)
            else { return false }
            ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
            return true
        }
        guard ok else { return [] }
        var bands: [ClosedRange<Int>] = []
        for y in 0..<h {
            var count = 0
            for x in 0..<w {
                let i = 4 * (y*w+x)
                let hi = max(rgb[i],rgb[i+1],rgb[i+2])
                let lo = min(rgb[i],rgb[i+1],rgb[i+2])
                if hi >= 65 && hi - lo >= 45 && lo <= 195 { count += 1 }
            }
            if count < 108 { continue }
            if let prev = bands.last, y - prev.upperBound <= 2 {
                bands[bands.count-1] = prev.lowerBound...y
            } else { bands.append(y...y) }
        }
        let scale = CGFloat(image.height) / CGFloat(h)
        return bands.filter { $0.count >= 65 }.map {
            CGRect(x: 0, y: CGFloat($0.lowerBound) * scale, width: CGFloat(image.width), height: CGFloat($0.count) * scale).integral
        }
    }
}
