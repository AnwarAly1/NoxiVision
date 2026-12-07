import Foundation
import NoxiCore
import UIKit
import UserNotifications

/**
 * Turn-by-turn directions (Android `GoogleMapsNavigator`, ARCHITECTURE.md §6.7): Google Maps when
 * it is installed, as on Android, otherwise Apple Maps, which every iPhone has.
 *
 * iOS opens another app only while this one is on screen. In the background a notification is shown
 * instead, and a tap on it opens Maps (`NavigationStart.notified`); without notifications nothing
 * can start them (`.blocked`).
 */
@MainActor
final class Navigator {
    nonisolated static let notificationCategory = "noxivision.directions"
    nonisolated static let urlKey = "noxivision.directions.url"

    /** Apple Maps is always there, so Claude is always told how to ask for directions. */
    func isAvailable() -> Bool { true }

    func navigate(_ trip: Trip, appVisible: Bool, notificationsAllowed: Bool) -> NavigationStart {
        guard let url = url(for: trip) else { return .unavailable }
        if appVisible {
            UIApplication.shared.open(url)
            return .started
        }
        guard notificationsAllowed else { return .blocked }
        let content = UNMutableNotificationContent()
        content.title = "Directions to \(trip.destination)"
        content.body = "Tap to start navigation"
        content.sound = .default
        content.categoryIdentifier = Self.notificationCategory
        content.userInfo = [Self.urlKey: url.absoluteString]
        let request = UNNotificationRequest(identifier: "noxivision.directions", content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
        return .notified
    }

    /** Google Maps' URL scheme when it is installed (`LSApplicationQueriesSchemes`), else Apple Maps. */
    func url(for trip: Trip) -> URL? {
        if let google = URL(string: "comgooglemaps://"), UIApplication.shared.canOpenURL(google) {
            var parts = URLComponents()
            parts.scheme = "comgooglemaps"
            parts.host = ""
            parts.queryItems = [
                URLQueryItem(name: "daddr", value: trip.destination),
                URLQueryItem(name: "directionsmode", value: googleMode(trip.mode)),
            ]
            return parts.url
        }
        var parts = URLComponents(string: "https://maps.apple.com/")
        var items = [URLQueryItem(name: "daddr", value: trip.destination)]
        if let flag = appleMode(trip.mode) { items.append(URLQueryItem(name: "dirflg", value: flag)) }
        parts?.queryItems = items
        return parts?.url
    }

    private func googleMode(_ mode: TravelMode) -> String {
        switch mode {
        case .driving: return "driving"
        case .walking: return "walking"
        case .cycling: return "bicycling"
        }
    }

    /** Apple Maps' URL takes driving and walking; cycling opens its own default mode. */
    private func appleMode(_ mode: TravelMode) -> String? {
        switch mode {
        case .driving: return "d"
        case .walking: return "w"
        case .cycling: return nil
        }
    }
}
