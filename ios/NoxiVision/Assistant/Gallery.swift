import Foundation
import Photos
import UIKit

/**
 * The iPhone's Photos, for the assistant's photos (Android `AndroidGallery`, which keeps them in
 * Pictures/Noxi Vision). Add-only access: the app never reads the library. iOS asks the first time a
 * photo is to be kept, which it can only while the app is on screen.
 */
@MainActor
enum Gallery {
    enum Access {
        case allowed
        /** Refused, or restricted: only the Settings app can allow it. */
        case notAllowed
        /** Never asked, and the app is not on screen to ask. */
        case askInApp
    }

    /** Photos may be added; asked now if never asked and the app is on screen. Checked before a photo is taken. */
    static func access() async -> Access {
        var status = PHPhotoLibrary.authorizationStatus(for: .addOnly)
        if status == .notDetermined {
            guard UIApplication.shared.applicationState == .active else { return .askInApp }
            status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        }
        return status == .authorized || status == .limited ? .allowed : .notAllowed
    }

    /** True once the photo is in the library. */
    static func savePhoto(_ data: Data) async -> Bool {
        do {
            try await PHPhotoLibrary.shared().performChanges {
                PHAssetCreationRequest.forAsset().addResource(with: .photo, data: data, options: nil)
            }
            return true
        } catch {
            NSLog("NoxiVision: the photo was not saved: \(error)")
            return false
        }
    }
}
