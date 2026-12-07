import CryptoKit
import Foundation
import NoxiCore
import UIKit

/**
 * This iPhone's own key (Android `AndroidDeviceKey`, PROTOCOL.md §1.9): ECDSA P-256 made once in the
 * Secure Enclave, so it never leaves the phone, and kept in the Keychain as the enclave's handle. A
 * device without an enclave (the simulator) keeps a software key in the Keychain instead. A server
 * with `NOXIVISION_DEVICE_KEYS=required` takes only the phones it paired; the token still goes too.
 */
final class DeviceKey: @unchecked Sendable {
    static let shared = DeviceKey()

    private static let account = "deviceKey.v1"
    private let lock = NSLock()
    private var key: Key?

    private enum Key {
        case enclave(SecureEnclave.P256.Signing.PrivateKey)
        case software(P256.Signing.PrivateKey)

        var publicKey: P256.Signing.PublicKey {
            switch self {
            case .enclave(let key): return key.publicKey
            case .software(let key): return key.publicKey
            }
        }

        func sign(_ data: Data) throws -> Data {
            switch self {
            case .enclave(let key): return try key.signature(for: data).derRepresentation
            case .software(let key): return try key.signature(for: data).derRepresentation
            }
        }
    }

    /** The phone's id, as `noxivision.sh devices` lists it; nil when it has no key. */
    var deviceId: String? {
        guard let key = load() else { return nil }
        return DeviceSignature.deviceId(spki: key.publicKey.derRepresentation)
    }

    /**
     * Headers for `method` `path` (the URL's path, without its query). `withKey`: the WebSocket
     * upgrade, which also carries the public key and the phone's name. Empty when the phone cannot
     * sign: a server that needs keys then refuses it.
     */
    func headers(method: String, path: String, withKey: Bool) -> [String: String] {
        guard let key = load() else { return [:] }
        let spki = key.publicKey.derRepresentation
        let id = DeviceSignature.deviceId(spki: spki)
        let time = Int64((Date().timeIntervalSince1970 * 1_000).rounded())
        let text = DeviceSignature.text(deviceId: id, timeMs: time, method: method, path: path)
        guard let signature = try? key.sign(Data(text.utf8)) else { return [:] }
        return DeviceSignature.headers(deviceId: id, publicKey: spki, name: Self.name, timeMs: time, signature: signature, withKey: withKey)
    }

    /** Made on first use; tried again later if the Keychain failed the first time. */
    private func load() -> Key? {
        lock.lock()
        defer { lock.unlock() }
        if let key { return key }
        let stored = Keychain.read(Self.account)
        if let made = Self.restore(stored) {
            key = made
            return made
        }
        guard let made = Self.make() else { return nil }
        Keychain.write(Self.store(made), for: Self.account)
        key = made
        return made
    }

    private static func make() -> Key? {
        if SecureEnclave.isAvailable, let key = try? SecureEnclave.P256.Signing.PrivateKey() {
            return .enclave(key)
        }
        return .software(P256.Signing.PrivateKey())
    }

    private static func store(_ key: Key) -> String {
        switch key {
        case .enclave(let key): return "se:" + key.dataRepresentation.base64EncodedString()
        case .software(let key): return "sw:" + key.rawRepresentation.base64EncodedString()
        }
    }

    private static func restore(_ stored: String) -> Key? {
        guard stored.count > 3, let data = Data(base64Encoded: String(stored.dropFirst(3))) else { return nil }
        if stored.hasPrefix("se:"), let key = try? SecureEnclave.P256.Signing.PrivateKey(dataRepresentation: data) { return .enclave(key) }
        if stored.hasPrefix("sw:"), let key = try? P256.Signing.PrivateKey(rawRepresentation: data) { return .software(key) }
        return nil
    }

    /** iOS names every iPhone "iPhone" to apps; the model makes it plainer in `noxivision.sh devices`. */
    private static var name: String {
        MainActorName.value
    }
}

/** `UIDevice` is read on the main actor once, at launch (`DeviceKey.prepare`). */
private enum MainActorName {
    nonisolated(unsafe) static var value = "iPhone"
}

extension DeviceKey {
    /** At launch: the phone's name, and the key made off the main thread so the first connect is quick. */
    @MainActor
    static func prepare() {
        MainActorName.value = UIDevice.current.name
        Task.detached(priority: .utility) { _ = shared.deviceId }
    }
}
