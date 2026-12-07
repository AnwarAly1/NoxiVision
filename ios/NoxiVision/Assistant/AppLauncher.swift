import Foundation
import MediaPlayer
import NoxiCore
import UIKit

/**
 * Apps by name for the assistant (open_app, play_music; Android `AndroidAppLauncher`). iOS lets an
 * app open another only through a link the other one answers, and only while it is on screen, so
 * only the well-known apps below open by name. Music plays from the user's library in the Music app
 * (MediaPlayer): iOS gives no other music app a search to start from outside, as Android's "play
 * from search" does.
 */
@MainActor
final class AppLauncher {
    /** Apps that answer a link, by the names people call them. */
    static let apps: [(name: String, link: String)] = [
        ("Gmail", "googlegmail://"),
        ("WhatsApp", "whatsapp://"),
        ("Spotify", "spotify:"),
        ("YouTube", "youtube://"),
        ("YouTube Music", "youtubemusic://"),
        ("Instagram", "instagram://"),
        ("Facebook", "fb://"),
        ("Messenger", "fb-messenger://"),
        ("Telegram", "tg://"),
        ("X", "twitter://"),
        ("Twitter", "twitter://"),
        ("LinkedIn", "linkedin://"),
        ("Snapchat", "snapchat://"),
        ("Netflix", "nflx://"),
        ("Google Maps", "comgooglemaps://"),
        ("Waze", "waze://"),
        ("Uber", "uber://"),
        ("Outlook", "ms-outlook://"),
        ("Chrome", "googlechrome://"),
        ("Maps", "maps://"),
        ("Music", "music://"),
        ("Calendar", "calshow://"),
        ("Photos", "photos-redirect://"),
        ("Mail", "message://"),
    ]

    /** The names `play_music`'s `app` may give for the Music app, as `AppNames.key` writes them. */
    private static let musicApp: Set<String> = ["music", "applemusic", "itunes", "musique"]

    func open(_ name: String) async -> ActionOutcome {
        guard let label = AppNames.best(name, Self.apps.map(\.name)),
              let link = Self.apps.first(where: { $0.name == label }).flatMap({ URL(string: $0.link) })
        else {
            return ActionOutcome(
                false,
                "On iPhone only some apps open by name, and \"\(name)\" is not one of them. These do: \(Self.apps.map(\.name).joined(separator: ", "))."
            )
        }
        guard UIApplication.shared.applicationState == .active else {
            return ActionOutcome(false, "The iPhone opens other apps only with Noxi Vision open. Ask the user to open it and ask again.")
        }
        guard await UIApplication.shared.open(link) else {
            return ActionOutcome(false, "\(label) is not installed on the iPhone.")
        }
        NSLog("NoxiVision: app opened")
        return ActionOutcome(true, "\(label) is open.")
    }

    /**
     * Finds `query` in the user's music library (a title, then an artist, then an album; "song by
     * artist" both) and plays it in the Music app. Library access is asked the first time.
     */
    func playMusic(_ query: String, app: String?) async -> ActionOutcome {
        if let app, !Self.musicApp.contains(AppNames.key(app)) {
            return ActionOutcome(
                false,
                "On iPhone, music plays only from the user's library in the Music app: iOS lets no app search in \(app). open_app can open \(app) for the user to look there."
            )
        }
        switch await libraryAccess() {
        case .authorized:
            break
        case .notDetermined:
            return ActionOutcome(false, "Noxi Vision may not use the music library yet. Ask the user to open the app and ask again: the iPhone will ask them.")
        default:
            return ActionOutcome(false, "Noxi Vision may not use the iPhone's music library: the user can allow it in the Settings app, Noxi Vision, Media & Apple Music.")
        }
        guard let found = Self.find(query), let first = found.items?.first else {
            return ActionOutcome(false, "Nothing in the user's music library matches \"\(query)\".")
        }
        let player = MPMusicPlayerController.systemMusicPlayer
        player.setQueue(with: found)
        player.play()
        let count = found.items?.count ?? 1
        let title = first.title.map { "\"\($0)\"" } ?? "\"\(query)\""
        let artist = first.artist.map { " by \($0)" } ?? ""
        NSLog("NoxiVision: music from the library playing")
        return ActionOutcome(true, "Playing \(title)\(artist) in the Music app" + (count > 1 ? " (\(count) songs queued)." : "."))
    }

    /** The library's access, asked now while the app is on screen and it was never asked. */
    private func libraryAccess() async -> MPMediaLibraryAuthorizationStatus {
        let status = MPMediaLibrary.authorizationStatus()
        guard status == .notDetermined, UIApplication.shared.applicationState == .active else { return status }
        return await withCheckedContinuation { (continuation: CheckedContinuation<MPMediaLibraryAuthorizationStatus, Never>) in
            MPMediaLibrary.requestAuthorization { continuation.resume(returning: $0) }
        }
    }

    /** The songs `query` names, in the order tried; nil when none does. */
    private static func find(_ query: String) -> MPMediaQuery? {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        var tries: [[(value: String, property: String)]] = []
        if let by = text.range(of: " by ", options: [.caseInsensitive, .backwards]) {
            let title = text[..<by.lowerBound].trimmingCharacters(in: .whitespaces)
            let artist = text[by.upperBound...].trimmingCharacters(in: .whitespaces)
            if !title.isEmpty, !artist.isEmpty {
                tries.append([(title, MPMediaItemPropertyTitle), (artist, MPMediaItemPropertyArtist)])
            }
        }
        tries.append([(text, MPMediaItemPropertyTitle)])
        tries.append([(text, MPMediaItemPropertyArtist)])
        tries.append([(text, MPMediaItemPropertyAlbumTitle)])
        for filters in tries {
            let songs = MPMediaQuery.songs()
            for filter in filters {
                songs.addFilterPredicate(MPMediaPropertyPredicate(value: filter.value, forProperty: filter.property, comparisonType: .contains))
            }
            if let items = songs.items, !items.isEmpty { return songs }
        }
        return nil
    }
}
