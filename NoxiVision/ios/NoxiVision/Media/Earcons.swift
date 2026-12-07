import AVFoundation
import Foundation
import NoxiCore

/**
 * The "Hey Claude" chimes (Android `ChimeEarcons`), made here as small bell tones: rising when the
 * mic opens, one soft note when the question is heard, falling when the mic closes without one.
 * Each starts with a moment of silence, so an idle Bluetooth output wakes before the sound.
 */
@MainActor
final class Earcons {
    private struct Note {
        let hz: Double
        let atMs: Int
        let ms: Int
        let level: Double
    }

    private static let rate = 48_000
    private static let leadInMs = 180
    private static let tailMs = 40
    private static let attackMs = 4
    private static let c6 = 1_046.50
    private static let e6 = 1_318.51
    private static let g6 = 1_567.98

    private var cache: [Earcon: Data] = [:]
    private var player: AVAudioPlayer?

    func play(_ earcon: Earcon) {
        let wav = cache[earcon] ?? Self.wav(Self.render(Self.notes(earcon)))
        cache[earcon] = wav
        player?.stop()
        do {
            let next = try AVAudioPlayer(data: wav)
            next.play()
            player = next
        } catch {
            NSLog("NoxiVision: no \(earcon) chime: \(error.localizedDescription)")
        }
    }

    private static func notes(_ earcon: Earcon) -> [Note] {
        switch earcon {
        // C6 then G6: "I'm listening".
        case .listening: return [Note(hz: c6, atMs: 0, ms: 180, level: 0.30), Note(hz: g6, atMs: 100, ms: 320, level: 0.30)]
        // One soft E6: "got it".
        case .heard: return [Note(hz: e6, atMs: 0, ms: 200, level: 0.22)]
        // G6 then C6: "I stopped listening".
        case .closed: return [Note(hz: g6, atMs: 0, ms: 180, level: 0.24), Note(hz: c6, atMs: 100, ms: 320, level: 0.24)]
        }
    }

    private static func render(_ notes: [Note]) -> [Int16] {
        let lead = rate * leadInMs / 1_000
        let body = notes.map { ($0.atMs + $0.ms) * rate / 1_000 }.max() ?? 0
        let length = lead + body + rate * tailMs / 1_000
        var mix = [Double](repeating: 0, count: length)
        let attack = rate * attackMs / 1_000
        for note in notes {
            let start = lead + note.atMs * rate / 1_000
            let count = note.ms * rate / 1_000
            for i in 0..<count {
                let t = Double(i) / Double(rate)
                let rise = i < attack ? Double(i) / Double(attack) : 1.0
                let ring = exp(-4.0 * Double(i) / Double(count)) * (1.0 - Double(i) / Double(count))
                let wave = sin(2 * .pi * note.hz * t) + 0.25 * sin(4 * .pi * note.hz * t) + 0.08 * sin(6 * .pi * note.hz * t)
                mix[start + i] += note.level * rise * ring * wave / 1.33
            }
        }
        return mix.map { Int16(max(-1.0, min(1.0, $0)) * Double(Int16.max)) }
    }

    /** 16-bit mono PCM in a WAV container, which AVAudioPlayer plays from memory. */
    private static func wav(_ samples: [Int16]) -> Data {
        var data = Data()
        func append<T: FixedWidthInteger>(_ value: T) {
            withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) }
        }
        let bytes = samples.count * 2
        data.append(contentsOf: Array("RIFF".utf8))
        append(UInt32(36 + bytes))
        data.append(contentsOf: Array("WAVE".utf8))
        data.append(contentsOf: Array("fmt ".utf8))
        append(UInt32(16))
        append(UInt16(1))
        append(UInt16(1))
        append(UInt32(rate))
        append(UInt32(rate * 2))
        append(UInt16(2))
        append(UInt16(16))
        data.append(contentsOf: Array("data".utf8))
        append(UInt32(bytes))
        for sample in samples { append(sample) }
        return data
    }
}
