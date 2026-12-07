import XCTest
@testable import NoxiCore

/// Port of android core/model ModelTest.kt (ServerSettingsTest, PermissionCoordinatorTest).
final class ServerSettingsTests: XCTestCase {
    func testCompleteWithHostAndAValidPortAndATokenInChannelMode() {
        XCTAssertTrue(ServerSettings(host: "192.168.1.20", port: 18790, token: "t").isComplete)
        XCTAssertFalse(ServerSettings(host: "", port: 18790, token: "t").isComplete)
        XCTAssertFalse(ServerSettings(host: "192.168.1.20", port: 0, token: "t").isComplete)
        XCTAssertFalse(ServerSettings(host: "192.168.1.20", port: 65536, token: "t").isComplete)
        // Only the Channel mode is sure to need the token; Auto may find a Gateway, which needs none.
        XCTAssertFalse(ServerSettings(host: "192.168.1.20", port: 18790, token: " ", mode: .channel).isComplete)
        XCTAssertTrue(ServerSettings(host: "192.168.1.20", port: 18790, token: " ", mode: .auto).isComplete)
        XCTAssertTrue(ServerSettings(host: "192.168.1.20", port: 18790, token: "", mode: .gateway).isComplete)
    }

    func testEndpointIsTrimmedAndKeepsTheModeAndKey() {
        XCTAssertEqual(
            ServerSettings(host: " mac.local ", port: 18790, token: " tok ").toEndpoint(),
            ServerEndpoint(host: "mac.local", port: 18790, token: "tok")
        )
        XCTAssertEqual(
            ServerSettings(host: "mac.local", port: 18790, token: "", mode: .gateway, gatewayKey: " gk ").toEndpoint(),
            ServerEndpoint(host: "mac.local", port: 18790, token: "", mode: .gateway, gatewayKey: "gk")
        )
    }

    func testEndpointKeepsHttps() {
        XCTAssertTrue(ServerSettings(host: "noxivision.example.com", port: 443, token: "t", secure: true).toEndpoint().secure)
        XCTAssertFalse(ServerSettings(host: "mac.local", port: 18790, token: "t").toEndpoint().secure)
    }

    func testToStringNeverPrintsTheTokenOrTheGatewayKey() {
        let settings = ServerSettings(host: "h", port: 1, token: "s3cret-token", gatewayKey: "gw-s3cret")
        let endpoint = ServerEndpoint(host: "h", port: 1, token: "s3cret-token", gatewayKey: "gw-s3cret")
        for text in [
            String(describing: settings), String(reflecting: settings), "\(settings)",
            String(describing: endpoint), String(reflecting: endpoint), "\(endpoint)",
            String(describing: AppSettings(server: settings)),
        ] {
            XCTAssertFalse(text.contains("s3cret"), text)
        }
        var dumped = ""
        dump(settings, to: &dumped)
        dump(endpoint, to: &dumped)
        XCTAssertFalse(dumped.contains("s3cret"), dumped)
    }

    func testStoppedStatesThatNeedASettingsFix() {
        XCTAssertTrue(ConnectionState.authFailed.needsSettingsFix)
        XCTAssertTrue(ConnectionState.keyRejected.needsSettingsFix)
        XCTAssertTrue(ConnectionState.wrongServer(found: .gateway).needsSettingsFix)
        XCTAssertFalse(ConnectionState.idle.needsSettingsFix)
        XCTAssertFalse(ConnectionState.connected.needsSettingsFix)
    }

    func testIsActiveCoversConnectingConnectedAndReconnectingOnly() {
        XCTAssertFalse(ConnectionState.idle.isActive)
        XCTAssertFalse(ConnectionState.authFailed.isActive)
        XCTAssertFalse(ConnectionState.keyRejected.isActive)
        XCTAssertFalse(ConnectionState.wrongServer(found: nil).isActive)
        XCTAssertTrue(ConnectionState.connecting(attempt: 0).isActive)
        XCTAssertTrue(ConnectionState.connected.isActive)
        XCTAssertTrue(ConnectionState.reconnecting(attempt: 1, delayMs: 1_000, cause: .dropped).isActive)
    }

    func testDefaults() {
        XCTAssertEqual(ServerSettings().port, 18790)
        XCTAssertEqual(ServerSettings().mode, .auto)
        XCTAssertEqual(FrameConfig(frameIntervalMs: 100, jpegQuality: 200).coerced(), FrameConfig(frameIntervalMs: 500, jpegQuality: 100))
        XCTAssertEqual(FrameConfig(frameIntervalMs: 9_000, jpegQuality: 1).coerced(), FrameConfig(frameIntervalMs: 5_000, jpegQuality: 10))
    }
}

/// Kotlin runs these on `UnconfinedTestDispatcher`; here each request runs in a `Task`, and the test
/// waits (bounded) until the request has reached the coordinator.
final class PermissionCoordinatorTests: XCTestCase {
    private final class Flag: @unchecked Sendable {
        private let lock = NSLock()
        private var value = false
        func set() { lock.lock(); value = true; lock.unlock() }
        var isSet: Bool { lock.lock(); defer { lock.unlock() }; return value }
    }

    private func waitUntil(_ condition: () -> Bool, file: StaticString = #filePath, line: UInt = #line) async {
        for _ in 0..<2_000 where !condition() {
            try? await Task.sleep(nanoseconds: 1_000_000)
        }
        XCTAssertTrue(condition(), "timed out", file: file, line: line)
    }

    func testRequestSuspendsUntilTheUiReportsAResult() async throws {
        let coordinator = PermissionCoordinator()
        let done = Flag()
        let result = Task { () -> PermissionResult in
            defer { done.set() }
            return try await coordinator.request(.localNetwork)
        }
        await waitUntil { coordinator.pending == .localNetwork }
        XCTAssertFalse(done.isSet)
        coordinator.onResult(.localNetwork, .granted)
        let value = try await result.value
        XCTAssertEqual(value, .granted)
        XCTAssertNil(coordinator.pending)
    }

    func testACancelledRequestClearsThePendingPermission() async {
        let coordinator = PermissionCoordinator()
        let result = Task { try await coordinator.request(.localNetwork) }
        await waitUntil { coordinator.pending == .localNetwork }
        result.cancel()
        do {
            _ = try await result.value
            XCTFail("expected CancellationError")
        } catch {
            XCTAssertTrue(error is CancellationError)
        }
        XCTAssertNil(coordinator.pending)
    }

    func testARequestCancelledBeforeItStartsNeverBecomesPending() async {
        let coordinator = PermissionCoordinator()
        let result = Task { () -> PermissionResult in
            withUnsafeCurrentTask { $0?.cancel() }
            return try await coordinator.request(.camera)
        }
        do {
            _ = try await result.value
            XCTFail("expected CancellationError")
        } catch {
            XCTAssertTrue(error is CancellationError)
        }
        XCTAssertNil(coordinator.pending)
    }

    func testRequestsAreServedOneAtATime() async throws {
        let coordinator = PermissionCoordinator()
        let first = Task { try await coordinator.request(.localNetwork) }
        await waitUntil { coordinator.pending == .localNetwork }
        let secondDone = Flag()
        let second = Task { () -> PermissionResult in
            defer { secondDone.set() }
            return try await coordinator.request(.localNetwork)
        }
        // Let the second request reach the coordinator before answering the first.
        for _ in 0..<50 { await Task.yield() }
        try? await Task.sleep(nanoseconds: 20_000_000)
        coordinator.onResult(.localNetwork, .denied)
        let firstValue = try await first.value
        XCTAssertEqual(firstValue, .denied)
        await waitUntil { coordinator.pending == .localNetwork }
        XCTAssertFalse(secondDone.isSet)
        coordinator.onResult(.localNetwork, .granted)
        let secondValue = try await second.value
        XCTAssertEqual(secondValue, .granted)
        XCTAssertNil(coordinator.pending)
    }

    func testAResultWithNothingPendingIsIgnored() {
        let coordinator = PermissionCoordinator()
        coordinator.onResult(.localNetwork, .granted)
        XCTAssertNil(coordinator.pending)
    }

    func testAResultForAnotherPermissionIsIgnored() async throws {
        let coordinator = PermissionCoordinator()
        let result = Task { try await coordinator.request(.camera) }
        await waitUntil { coordinator.pending == .camera }
        coordinator.onResult(.microphone, .granted)
        XCTAssertEqual(coordinator.pending, .camera)
        coordinator.onResult(.camera, .deniedPermanently)
        let value = try await result.value
        XCTAssertEqual(value, .deniedPermanently)
    }

    func testTheObserverSeesEachChange() async throws {
        let coordinator = PermissionCoordinator()
        let lock = NSLock()
        var seen: [AppPermission?] = []
        coordinator.onPendingChange = { value in lock.lock(); seen.append(value); lock.unlock() }
        let result = Task { try await coordinator.request(.location) }
        await waitUntil { coordinator.pending == .location }
        coordinator.onResult(.location, .granted)
        _ = try await result.value
        lock.lock()
        XCTAssertEqual(seen, [.location, nil])
        lock.unlock()
    }
}
