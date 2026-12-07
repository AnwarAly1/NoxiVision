import AVFoundation
import CoreImage
import Foundation
import ImageIO
import NoxiCore
import UIKit

/**
 * The phone's back camera (Android `PhoneCameraSource`, PARITY C1–C8): a 1920×1080 preview, one JPEG
 * every frame interval at the chosen quality, and the codes it reads (PARITY D1, D2).
 *
 * It runs only while the app is on screen: off screen it would film a pocket or a table (PARITY C7).
 */
@MainActor
final class PhoneCamera: NSObject {
    private(set) var status: FrameSourceStatus = .disconnected {
        didSet { if oldValue != status { onStatusChanged?(status) } }
    }

    var onStatusChanged: ((FrameSourceStatus) -> Void)?
    var onCode: ((DetectedCode) -> Void)?

    let session = AVCaptureSession()

    private let sessionQueue = DispatchQueue(label: "com.noxideus.noxivision.camera")
    private let frames = FrameGrabber()
    private let codes = CodeGrabber()
    private var configured = false
    private var running = false
    private var observers: [NSObjectProtocol] = []

    override init() {
        super.init()
        codes.onCode = { [weak self] code in
            Task { @MainActor [weak self] in self?.onCode?(code) }
        }
        frames.onFirstFrame = { [weak self] in
            Task { @MainActor [weak self] in
                guard let self, self.running else { return }
                self.status = .connected
            }
        }
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: AVCaptureSession.wasInterruptedNotification, object: session, queue: .main) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self, self.running else { return }
                self.status = .error(.inUse)
            }
        })
        observers.append(center.addObserver(forName: AVCaptureSession.interruptionEndedNotification, object: session, queue: .main) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self, self.running else { return }
                self.status = .connecting
            }
        })
        observers.append(center.addObserver(forName: AVCaptureSession.runtimeErrorNotification, object: session, queue: .main) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self, self.running else { return }
                self.status = .error(.other)
            }
        })
    }

    /** Starts capturing. If already running, applies `config` without restarting. */
    func start(_ config: FrameConfig) {
        frames.configure(intervalSeconds: Double(config.frameIntervalMs) / 1_000, quality: CGFloat(config.jpegQuality) / 100)
        if running { return }
        if !configured {
            guard configure() else {
                status = .error(.noCamera)
                return
            }
        }
        running = true
        frames.reset()
        codes.reset()
        status = .connecting
        sessionQueue.async { [session] in session.startRunning() }
    }

    /** Stops capturing and drops the last frame, so a stale frame is never sent later. */
    func stop() {
        guard running else { return }
        running = false
        frames.reset()
        status = .disconnected
        sessionQueue.async { [session] in session.stopRunning() }
    }

    /** The latest JPEG, kept until a newer one replaces it; nil if none. */
    func latestJpeg() -> Data? {
        running ? frames.latest() : nil
    }

    private func configure() -> Bool {
        guard let camera = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back),
              let input = try? AVCaptureDeviceInput(device: camera) else { return false }
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        if session.canSetSessionPreset(.hd1920x1080) { session.sessionPreset = .hd1920x1080 }
        guard session.canAddInput(input) else { return false }
        session.addInput(input)
        if (try? camera.lockForConfiguration()) != nil {
            if camera.isFocusModeSupported(.continuousAutoFocus) { camera.focusMode = .continuousAutoFocus }
            if camera.isExposureModeSupported(.continuousAutoExposure) { camera.exposureMode = .continuousAutoExposure }
            camera.unlockForConfiguration()
        }

        let video = AVCaptureVideoDataOutput()
        video.alwaysDiscardsLateVideoFrames = true
        video.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA]
        video.setSampleBufferDelegate(frames, queue: frames.queue)
        if session.canAddOutput(video) {
            session.addOutput(video)
            // Portrait JPEGs, as the phone is held.
            if let connection = video.connection(with: .video), connection.isVideoRotationAngleSupported(90) {
                connection.videoRotationAngle = 90
            }
        }

        let metadata = AVCaptureMetadataOutput()
        if session.canAddOutput(metadata) {
            session.addOutput(metadata)
            metadata.setMetadataObjectsDelegate(codes, queue: codes.queue)
            let available = metadata.availableMetadataObjectTypes
            metadata.metadataObjectTypes = CodeGrabber.types.keys.filter { available.contains($0) }
        }
        configured = true
        return true
    }
}

/** Turns camera frames into JPEGs, one per interval. Its own queue. */
private final class FrameGrabber: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate, @unchecked Sendable {
    let queue = DispatchQueue(label: "com.noxideus.noxivision.camera.frames")
    var onFirstFrame: (() -> Void)?

    private let lock = NSLock()
    private let context = CIContext()
    private var interval: TimeInterval = 1
    private var quality: CGFloat = 0.85
    private var lastCapture: TimeInterval = 0
    private var jpeg: Data?

    func configure(intervalSeconds: TimeInterval, quality: CGFloat) {
        lock.lock()
        interval = intervalSeconds
        self.quality = quality
        lock.unlock()
    }

    func reset() {
        lock.lock()
        jpeg = nil
        lastCapture = 0
        lock.unlock()
    }

    func latest() -> Data? {
        lock.lock()
        defer { lock.unlock() }
        return jpeg
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        let now = ProcessInfo.processInfo.systemUptime
        lock.lock()
        let due = now - lastCapture >= interval
        let first = jpeg == nil
        let quality = self.quality
        if due { lastCapture = now }
        lock.unlock()
        guard due, let pixels = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        let image = CIImage(cvPixelBuffer: pixels)
        guard let space = CGColorSpace(name: CGColorSpace.sRGB),
              let data = context.jpegRepresentation(
                of: image,
                colorSpace: space,
                options: [CIImageRepresentationOption(rawValue: kCGImageDestinationLossyCompressionQuality as String): quality]
              ) else { return }
        lock.lock()
        jpeg = data
        lock.unlock()
        if first { onFirstFrame?() }
    }
}

/** Reads codes in the picture, debounced (PARITY D1, D2). Its own queue. */
private final class CodeGrabber: NSObject, AVCaptureMetadataOutputObjectsDelegate, @unchecked Sendable {
    /** The 9 iOS types (PARITY D1). iOS reports UPC-A as EAN-13. */
    static let types: [AVMetadataObject.ObjectType: CodeType] = [
        .qr: .qr,
        .ean13: .ean13,
        .ean8: .ean8,
        .upce: .upcE,
        .code128: .code128,
        .code39: .code39,
        .pdf417: .pdf417,
        .aztec: .aztec,
        .dataMatrix: .dataMatrix,
    ]

    let queue = DispatchQueue(label: "com.noxideus.noxivision.camera.codes")
    var onCode: ((DetectedCode) -> Void)?
    private let debouncer = CodeDebouncer()

    func reset() {
        queue.async { [debouncer] in debouncer.reset() }
    }

    func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput objects: [AVMetadataObject], from connection: AVCaptureConnection) {
        guard let code = objects.first as? AVMetadataMachineReadableCodeObject,
              let value = code.stringValue,
              let type = Self.types[code.type] else { return }
        let nowMs = Int64(ProcessInfo.processInfo.systemUptime * 1_000)
        guard debouncer.accept(value, nowMs: nowMs) else { return }
        onCode?(DetectedCode(type: type, value: value))
    }
}
