import CoreLocation
import Foundation
import NoxiCore

/**
 * Where the phone is, found on demand (Android `AndroidLocationSource`, ARCHITECTURE.md §6.7).
 * `prepare` starts a fix as the user speaks; `current` waits briefly for a fresh one and its street
 * address, and falls back to the last known fix.
 */
@MainActor
final class LocationSource: NSObject, CLLocationManagerDelegate {
    /** A fix this recent needs no new one. */
    private static let freshSeconds: TimeInterval = 30

    private let manager = CLLocationManager()
    private let geocoder = CLGeocoder()
    private var waiters: [CheckedContinuation<CLLocation?, Never>] = []
    private var lastAddress: (location: CLLocation, address: String)?

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
    }

    private var authorized: Bool {
        let status = manager.authorizationStatus
        return status == .authorizedWhenInUse || status == .authorizedAlways
    }

    /** A message may go soon: starts finding where the phone is, unless a recent fix will do. */
    func prepare() {
        guard authorized else { return }
        if let last = manager.location, -last.timestamp.timeIntervalSinceNow < Self.freshSeconds { return }
        manager.requestLocation()
    }

    /** Where the phone is, waiting up to `waitMs` for a fresh fix and its address. Nil without permission or any fix. */
    func current(waitMs: Int) async -> Whereabouts? {
        guard authorized else { return nil }
        let deadline = Date().addingTimeInterval(Double(waitMs) / 1_000)
        var location = manager.location
        if location == nil || -(location?.timestamp.timeIntervalSinceNow ?? .infinity) >= Self.freshSeconds {
            manager.requestLocation()
            location = await nextFix(until: deadline) ?? manager.location
        }
        guard let location else { return nil }
        let address = await address(for: location, until: deadline)
        return Whereabouts(
            latitude: location.coordinate.latitude,
            longitude: location.coordinate.longitude,
            accuracyM: location.horizontalAccuracy >= 0 ? Float(location.horizontalAccuracy) : nil,
            speedMps: location.speed >= 0 ? Float(location.speed) : nil,
            bearingDeg: location.course >= 0 ? Float(location.course) : nil,
            address: address,
            ageMs: Int64(max(0, -location.timestamp.timeIntervalSinceNow) * 1_000)
        )
    }

    private func nextFix(until deadline: Date) async -> CLLocation? {
        let wait = deadline.timeIntervalSinceNow
        guard wait > 0 else { return nil }
        return await withCheckedContinuation { continuation in
            waiters.append(continuation)
            Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(wait * 1_000_000_000))
                self?.resumeWaiters(with: nil)
            }
        }
    }

    private func resumeWaiters(with location: CLLocation?) {
        let current = waiters
        waiters = []
        current.forEach { $0.resume(returning: location) }
    }

    /** The street address, reused while the phone stays within 25 m; nil when none comes in time. */
    private func address(for location: CLLocation, until deadline: Date) async -> String? {
        if let last = lastAddress, last.location.distance(from: location) < 25 { return last.address }
        let wait = max(0.2, deadline.timeIntervalSinceNow)
        let result = await withTaskGroup(of: String?.self) { group -> String? in
            group.addTask { @MainActor [geocoder] in
                let placemarks = try? await geocoder.reverseGeocodeLocation(location)
                return placemarks?.first.flatMap(Self.format)
            }
            group.addTask {
                try? await Task.sleep(nanoseconds: UInt64(wait * 1_000_000_000))
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
        if result == nil { geocoder.cancelGeocode() }
        if let result { lastAddress = (location, result) }
        return result
    }

    private static func format(_ placemark: CLPlacemark) -> String? {
        let street = [placemark.subThoroughfare, placemark.thoroughfare].compactMap { $0 }.joined(separator: " ")
        let parts = [street.isEmpty ? placemark.name : street, placemark.locality, placemark.country]
            .compactMap { $0 }
            .filter { !$0.isEmpty }
        return parts.isEmpty ? nil : parts.joined(separator: ", ")
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        let location = locations.last
        Task { @MainActor [weak self] in self?.resumeWaiters(with: location) }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor [weak self] in self?.resumeWaiters(with: nil) }
    }
}
