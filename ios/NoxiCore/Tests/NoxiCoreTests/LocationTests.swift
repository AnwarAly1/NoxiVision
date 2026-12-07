import XCTest
@testable import NoxiCore

/// Port of android core/model LocationTest.kt.
final class LocationTests: XCTestCase {
    func testAReplyWithoutATagIsLeftAsItIs() {
        let reply = "Certainly, sir. The café is on your left [behind the bus stop]."
        XCTAssertEqual(Directions.parse(reply), Directions.Parsed(text: reply, trip: nil))
    }

    func testTheTagGivesTheTripAndLeavesTheReply() {
        let parsed = Directions.parse("Very good, sir. Google Maps will take you to the Hassan II Mosque. [navigate: Hassan II Mosque, Casablanca]")
        XCTAssertEqual(parsed.trip, Trip(destination: "Hassan II Mosque, Casablanca", mode: .driving))
        XCTAssertEqual(parsed.text, "Very good, sir. Google Maps will take you to the Hassan II Mosque.")
    }

    func testWalkingCyclingQuotesCodeMarksAndATagMidSentence() {
        XCTAssertEqual(
            Directions.parse("On foot, sir [navigate walking: \"Jardin Majorelle, Marrakesh\"].").trip,
            Trip(destination: "Jardin Majorelle, Marrakesh", mode: .walking)
        )
        XCTAssertEqual(Directions.parse("On foot, sir [navigate walking: \"Jardin Majorelle, Marrakesh\"].").text, "On foot, sir.")
        XCTAssertEqual(Directions.parse("`[Navigate Cycling: Ain Diab]`").trip, Trip(destination: "Ain Diab", mode: .cycling))
        XCTAssertEqual(Directions.parse("`[Navigate Cycling: Ain Diab]`").text, "")
        XCTAssertEqual(Directions.parse("Right away [ navigate :  petrol station ] sir").text, "Right away sir")
    }

    func testTheLastTagWinsAndAnEmptyOneIsNoTrip() {
        let parsed = Directions.parse("Line one [navigate: Rabat]\nLine two [navigate: Tangier Med port]")
        XCTAssertEqual(parsed.trip, Trip(destination: "Tangier Med port"))
        XCTAssertEqual(parsed.text, "Line one\nLine two")
        XCTAssertNil(Directions.parse("Hmm [navigate: \"\"]").trip)
        XCTAssertEqual(Directions.parse("Hmm [navigate: \"\"]").text, "Hmm")
    }

    func testTheLocationLineHasTheAddressTheCoordinatesAndTheMovement() {
        let here = Whereabouts(
            latitude: 33.573109,
            longitude: -7.589843,
            accuracyM: 12.4,
            speedMps: 13.4,
            bearingDeg: 50,
            address: "Boulevard d'Anfa, Casablanca 20250, Morocco"
        )
        XCTAssertEqual(
            here.wireLine(),
            "[User's location: Boulevard d'Anfa, Casablanca 20250, Morocco (33.57311, -7.58984, ±12 m), moving at 48 km/h heading north-east]"
        )
    }

    func testWithoutAnAddressStandingStillApproximateAndOld() {
        let here = Whereabouts(latitude: 34.02, longitude: -6.83, accuracyM: 2_400, speedMps: 0.4, ageMs: 5 * 60_000)
        XCTAssertEqual(here.wireLine(), "[User's location: 34.02000, -6.83000, ±2 km, 5 min ago]")
        XCTAssertEqual(Whereabouts(latitude: 1.0, longitude: 2.0).wireLine(), "[User's location: 1.00000, 2.00000]")
    }

    func testCompassPoints() {
        XCTAssertEqual(Whereabouts.compassPoint(0), "north")
        XCTAssertEqual(Whereabouts.compassPoint(359), "north")
        XCTAssertEqual(Whereabouts.compassPoint(90), "east")
        XCTAssertEqual(Whereabouts.compassPoint(200), "south")
        XCTAssertEqual(Whereabouts.compassPoint(-90), "west")
        XCTAssertEqual(Whereabouts.compassPoint(315), "north-west")
    }

    func testContextLinesGoUnderThePromptBeforeTheUsersWords() {
        var mode = BuiltInModes.general
        mode.systemPrompt = "Prompt."
        XCTAssertEqual(mode.wireText("hi", manner: nil, context: ["[A]", "[B]"]), "[Mode: General] Prompt.\n[A]\n[B]\n\nUser: hi")
    }

    func testLocationDefaults() {
        XCTAssertEqual(LocationSettings(), LocationSettings(shareWithClaude: true, permissionAsked: false))
        XCTAssertEqual(Trip(destination: "x").mode, .driving)
    }
}
