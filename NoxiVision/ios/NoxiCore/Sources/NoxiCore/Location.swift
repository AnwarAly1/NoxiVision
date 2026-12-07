import Foundation

/// Where the phone is, for Claude (ARCHITECTURE.md §6.7, **Δ**: the old iOS app sent no location).
/// Every message carries it while `LocationSettings.shareWithClaude` is on ("With every question",
/// 2026-12-06).
public struct Whereabouts: Equatable, Hashable, Codable, Sendable {
    /// Walking pace and over (5.4 km/h); slower is standing, or GPS drift. Kotlin: `MOVING_MPS`.
    public static let movingMps: Float = 1.5

    /// A fix this old says so. Kotlin: `OLD_MS`.
    public static let oldMs: Int64 = 2 * 60_000

    private static let points = ["north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"]

    public var latitude: Double
    public var longitude: Double
    /// Metres; nil when the fix has none.
    public var accuracyM: Float?
    /// Metres per second; nil when unknown.
    public var speedMps: Float?
    /// Degrees clockwise from north; nil when unknown.
    public var bearingDeg: Float?
    /// The street address the phone's geocoder gave, or nil (offline, or no answer in time).
    public var address: String?
    /// How old the fix was when the message went.
    public var ageMs: Int64

    public init(
        latitude: Double,
        longitude: Double,
        accuracyM: Float? = nil,
        speedMps: Float? = nil,
        bearingDeg: Float? = nil,
        address: String? = nil,
        ageMs: Int64 = 0
    ) {
        self.latitude = latitude
        self.longitude = longitude
        self.accuracyM = accuracyM
        self.speedMps = speedMps
        self.bearingDeg = bearingDeg
        self.address = address
        self.ageMs = ageMs
    }

    /// The line that goes to Claude in front of the user's words (`VisionMode.wireText`): the address,
    /// the coordinates and how precise they are; the speed and heading when moving; the age when old.
    public func wireLine() -> String {
        var coordinates = Kt.formatFixed(latitude, decimals: 5) + ", " + Kt.formatFixed(longitude, decimals: 5)
        if let accuracyM { coordinates += ", ±" + Whereabouts.distance(accuracyM) }
        let place = address.map { "\($0) (\(coordinates))" } ?? coordinates
        var moving = ""
        if let speed = speedMps, speed >= Whereabouts.movingMps {
            moving = ", moving at \(Kt.roundToInt(speed * Float(3.6))) km/h"
            if let bearingDeg { moving += " heading \(Whereabouts.compassPoint(bearingDeg))" }
        }
        let old = ageMs >= Whereabouts.oldMs ? ", \(ageMs / 60_000) min ago" : ""
        return "[User's location: \(place)\(moving)\(old)]"
    }

    private static func distance(_ metres: Float) -> String {
        metres < 1_000 ? "\(Kt.roundToInt(metres)) m" : "\(Kt.roundToInt(metres / 1_000)) km"
    }

    public static func compassPoint(_ bearingDeg: Float) -> String {
        let normalized = (bearingDeg.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360)
        return points[Kt.toInt((normalized + 22.5) / 45) % points.count]
    }
}

/// Location, in Settings.
public struct LocationSettings: Equatable, Hashable, Codable, Sendable {
    /// Every message carries where the phone is. On by default, as the owner chose (2026-12-06).
    public var shareWithClaude: Bool
    /// The permission was asked for at a Connect tap. Once is enough: after that only Settings asks
    /// again, so a "Not now" is not met at every Connect.
    public var permissionAsked: Bool

    public init(shareWithClaude: Bool = true, permissionAsked: Bool = false) {
        self.shareWithClaude = shareWithClaude
        self.permissionAsked = permissionAsked
    }
}

public enum TravelMode: String, CaseIterable, Codable, Hashable, Sendable {
    case driving = "DRIVING"
    case walking = "WALKING"
    case cycling = "CYCLING"
}

/// Where Claude was asked to take the user, and how.
public struct Trip: Equatable, Hashable, Codable, Sendable {
    public var destination: String
    public var mode: TravelMode

    public init(destination: String, mode: TravelMode = .driving) {
        self.destination = destination
        self.mode = mode
    }
}

/// What came of `Navigator.navigate` on Android (Google Maps). Kept for parity; iOS decides its own
/// navigation app.
public enum NavigationStart: String, CaseIterable, Codable, Hashable, Sendable {
    /// Google Maps opened and navigates.
    case started = "STARTED"

    /// The app was in the background: Android lets it start Maps only from a tap on a notification, now shown.
    case notified = "NOTIFIED"

    /// In the background with notifications off: nothing could be shown.
    case blocked = "BLOCKED"

    /// Google Maps is not installed, or would not start.
    case unavailable = "UNAVAILABLE"
}

/// Claude asks for directions with a tag in its reply: `[navigate: <place>]`, or `[navigate walking:
/// <place>]` / `[navigate cycling: <place>]`. The tag is in the text only (PROTOCOL.md §1.3): neither
/// server reads it. The app takes it out before the reply is shown or spoken.
public enum Directions {
    /// What Claude is told, in front of every message while the maps app is installed. Verbatim from
    /// Android (it names Google Maps).
    public static let instruction = "[Directions: to take the user somewhere, pick the exact destination (a place name with its town, or an address; a kind of place such as \"petrol station\" finds the nearest one) and end the reply with [navigate: destination], or [navigate walking: destination] or [navigate cycling: destination] when not driving. The phone then starts Google Maps turn-by-turn navigation, which speaks every turn, and removes the tag before the reply is shown or read. Only when the user wants to go there.]"

    /// A reply's text without its tags, and the trip the last tag asked for.
    public struct Parsed: Equatable, Hashable, Sendable {
        public var text: String
        public var trip: Trip?

        public init(text: String, trip: Trip?) {
            self.text = text
            self.trip = trip
        }
    }

    // Kotlin: `` `?\[\s*navigate(?:\s+(driving|walking|cycling))?\s*:\s*([^\]\n]+?)\s*]`? `` with
    // IGNORE_CASE. Java's `\s` and case folding are ASCII-only, so both are spelled out here (ICU's are
    // Unicode-wide).
    private static let space = "[ \\t\\n\\u000B\\f\\r]"
    private static let tag = try! NSRegularExpression(
        pattern: "`?\\[\(space)*\(ci("navigate"))(?:\(space)+(\(ci("driving"))|\(ci("walking"))|\(ci("cycling"))))?\(space)*:\(space)*([^\\]\\n]+?)\(space)*\\]`?"
    )
    private static let spaces = try! NSRegularExpression(pattern: "[ \\t]{2,}")
    private static let spaceBeforeStop = try! NSRegularExpression(pattern: "[ \\t]+([.,!?;:])")
    private static let quotes: Set<Unicode.Scalar> = ["\"", "'", "\u{201C}", "\u{201D}", "\u{2018}", "\u{2019}", "\u{00AB}", "\u{00BB}"]

    /// ASCII-only case-insensitive literal, as Java's IGNORE_CASE matches it.
    private static func ci(_ word: String) -> String {
        word.map { "[\($0)\(String($0).uppercased())]" }.joined()
    }

    public static func parse(_ reply: String) -> Parsed {
        let ns = reply as NSString
        let matches = tag.matches(in: reply, range: NSRange(location: 0, length: ns.length))
        if matches.isEmpty { return Parsed(text: reply, trip: nil) }
        var trip: Trip?
        for match in matches {
            let destinationRange = match.range(at: 2)
            let rawDestination = destinationRange.location == NSNotFound ? "" : ns.substring(with: destinationRange)
            let destination = Kt.trim(Kt.trim(Kt.trim(rawDestination), chars: quotes))
            if destination.isEmpty { continue }
            let modeRange = match.range(at: 1)
            let modeText = modeRange.location == NSNotFound ? "" : ns.substring(with: modeRange).lowercased()
            let mode: TravelMode
            switch modeText {
            case "walking": mode = .walking
            case "cycling": mode = .cycling
            default: mode = .driving
            }
            trip = Trip(destination: destination, mode: mode)
        }
        let replaced = tag.stringByReplacingMatches(in: reply, range: NSRange(location: 0, length: ns.length), withTemplate: " ")
        let text = Kt.trim(
            Kt.lines(replaced).map { line -> String in
                let lineLength = (line as NSString).length
                let collapsed = spaces.stringByReplacingMatches(in: line, range: NSRange(location: 0, length: lineLength), withTemplate: " ")
                let tightened = spaceBeforeStop.stringByReplacingMatches(
                    in: collapsed,
                    range: NSRange(location: 0, length: (collapsed as NSString).length),
                    withTemplate: "$1"
                )
                return Kt.trim(tightened)
            }.joined(separator: "\n")
        )
        return Parsed(text: text, trip: trip)
    }
}
