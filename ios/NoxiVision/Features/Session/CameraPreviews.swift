import AVFoundation
import SwiftUI
import UIKit

/// The phone camera behind the session (Android `CameraPreview`, PARITY C2): the session's
/// `AVCaptureSession`, filling the screen. The camera itself is started and stopped by
/// `SessionController`; this only shows it.
struct PhoneCameraPreview: UIViewRepresentable {
    let session: AVCaptureSession

    func makeUIView(context: Context) -> PreviewView {
        let view = PreviewView()
        view.backgroundColor = .clear
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspectFill
        return view
    }

    func updateUIView(_ view: PreviewView, context: Context) {
        if view.previewLayer.session !== session {
            view.previewLayer.session = session
        }
    }

    /// A view whose own layer is the preview layer, so it follows the view's size.
    final class PreviewView: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }

        var previewLayer: AVCaptureVideoPreviewLayer {
            // `layerClass` makes the layer this type.
            layer as! AVCaptureVideoPreviewLayer
        }
    }
}

/// The glasses' video behind the session (Android `GlassesPreview`): their newest picture, filling
/// the screen; the ground until the first one arrives.
struct GlassesPreview: View {
    let image: UIImage?

    var body: some View {
        GeometryReader { proxy in
            if let image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
                    .frame(width: proxy.size.width, height: proxy.size.height)
                    .clipped()
            }
        }
        .accessibilityHidden(true)
    }
}
