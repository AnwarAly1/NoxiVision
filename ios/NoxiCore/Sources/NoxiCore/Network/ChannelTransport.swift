import Foundation

/// The rules of Android's Channel-mode WebSocket transport (PROTOCOL.md §1, PARITY A1–A10), without its
/// sockets and timers, which are platform code:
/// - the token only in the `Authorization` header (`authorizationHeader`), never in the URL;
/// - connected only after `{"type":"status","status":"connected"}` (`onMessage` → `.connected`), within
///   `defaultHandshakeTimeoutMs` of the socket opening, else `ConnectionFailure.handshakeTimeout`;
/// - on failure, exponential backoff (`Backoff`) with the attempt count reset on connected; no retry on
///   401 (`onFailure` → `.authFailed`); the server closing the socket is `closedFailure`;
/// - one socket at a time: connect closes any existing socket first;
/// - pings every `NetworkDefaults.pingIntervalMs`;
/// - a JPEG over `uploadThresholdBytes` goes to `POST /upload` first (`uploadBody`), and over the socket
///   when that does not answer 204.
public enum ChannelTransport {
    public static let defaultHandshakeTimeoutMs: Int64 = 10_000

    public static let statusConnected = "connected"

    /// The close code of a client disconnect (reason `client disconnect`).
    public static let normalClosure = 1000

    public static let httpUnauthorized = 401
    /// A server that takes only paired phones refused this one (PROTOCOL.md §1.9).
    public static let httpForbidden = 403
    public static let httpNoContent = 204

    /// PROTOCOL.md §1.3 (old iOS `SessionViewModel.swift:356`): strictly larger JPEGs use `POST /upload`.
    public static let uploadThresholdBytes = 100_000

    /// The server takes the saved file's extension from this name (PROTOCOL.md §1.4).
    public static let uploadFilename = "frame.jpg"

    /// The value of the `Authorization` header on the WebSocket and on `/upload`.
    public static func authorizationHeader(token: String) -> String { "Bearer " + token }

    /// True when the JPEG is to be uploaded rather than sent inline.
    public static func shouldUpload(_ jpeg: Data) -> Bool { jpeg.count > uploadThresholdBytes }

    /// `/upload` worked only on `204 No Content`; anything else falls back to the WebSocket.
    public static func isUploadAccepted(statusCode: Int) -> Bool { statusCode == httpNoContent }

    /// The WebSocket text frame for `message`, the JPEG (if any) inline as standard base64.
    public static func socketFrame(_ message: OutgoingMessage) -> String {
        ChannelCodec.encode(OutgoingFrame(id: message.id, text: message.text, source: message.source, imageBase64: message.jpeg?.base64EncodedString()))
    }

    /// The `POST /upload` body (PROTOCOL.md §1.4), byte for byte as OkHttp's `MultipartBody` writes it:
    /// parts `id`, `text`, `source`, then `image` (`frame.jpg`, `image/jpeg`). OkHttp's boundary is a
    /// random lower-case UUID.
    public static func uploadBody(_ message: OutgoingMessage, jpeg: Data, boundary: String = UUID().uuidString.lowercased()) -> MultipartBody {
        var body = MultipartBody(boundary: boundary)
        body.addFormDataPart(name: "id", value: message.id)
        body.addFormDataPart(name: "text", value: message.text)
        body.addFormDataPart(name: "source", value: message.source.wire)
        body.addFormDataPart(name: "image", filename: uploadFilename, contentType: "image/jpeg", data: jpeg)
        return body
    }

    /// What a received text frame does to the connection.
    public enum FrameAction: Equatable, Hashable, Sendable {
        /// The server confirmed the connection: the state becomes `.connected` and the failure count 0.
        case connected
        /// Emit this event.
        case event(ServerEvent)
        /// Nothing happens. `log` is Android's log line, or nil when it logs nothing (a status other
        /// than `connected`).
        case ignored(log: String?)
    }

    /// Android's `onMessage`. `base` is the server's HTTP base, which `audio_url` is resolved against;
    /// a reply keeps no audio when there is none.
    public static func onMessage(_ text: String, base: HttpUrl?) -> FrameAction {
        switch ChannelCodec.decode(text) {
        case .status(let status):
            return status == statusConnected ? .connected : .ignored(log: nil)
        case let .reply(id, text, audioPath):
            let audioUrl = audioPath.flatMap { path in base.flatMap { EndpointUrls.resolve($0, path) } }
            return .event(.reply(id: id, text: text, audioUrl: audioUrl))
        case .thinking(let text):
            return .event(.thinking(text: text))
        case .confirm(let prompt):
            return .event(.confirmRequest(prompt))
        case .confirmClosed(let id, _):
            return .event(.confirmClosed(id: id))
        case let .action(id, name, args):
            return .event(.actionRequest(id: id, name: name, args: args))
        case .unknown(let type):
            return .ignored(log: "ignored frame type '\(type)'")
        case .malformed(let reason):
            return .ignored(log: "ignored malformed frame: \(reason)")
        }
    }

    /// What a socket failure does.
    public enum FailureAction: Equatable, Hashable, Sendable {
        /// 401: the token was rejected. Stop, forget the endpoint, state `.authFailed`, no retry.
        case authFailed
        /// Retry with backoff after this failure.
        case retry(ConnectionFailure)
    }

    /// Android's `onFailure`: `httpStatus` is the handshake response's status, if there was one;
    /// `opened` whether the socket had opened.
    public static func onFailure(httpStatus: Int?, error: IOErrorInfo, opened: Bool) -> FailureAction {
        if httpStatus == httpUnauthorized { return .authFailed }
        if httpStatus == httpForbidden { return .retry(.notPaired) }
        return .retry(FailureClassifier.classify(error, httpStatus: httpStatus, opened: opened))
    }

    /// The server closed the socket.
    public static let closedFailure = ConnectionFailure.dropped

    /// No `connected` status within the handshake timeout after the socket opened.
    public static let handshakeFailure = ConnectionFailure.handshakeTimeout

    /// No usable base URL for the endpoint: fails at once, as an unreachable DNS name.
    public static let invalidAddressFailure = ConnectionFailure.unreachable(reason: .dns)
}

/// A `multipart/form-data` body as OkHttp writes it: for each part `--boundary`, its headers
/// (`Content-Disposition`, then `Content-Type` for a typed part), a blank line, the bytes; then
/// `--boundary--`. Lines end with CRLF; no per-part `Content-Length`.
public struct MultipartBody: Equatable, Hashable, Sendable {
    public let boundary: String
    public private(set) var data = Data()
    private var parts: [Data] = []

    public init(boundary: String) {
        self.boundary = boundary
    }

    /// The request's `Content-Type`.
    public var contentType: String { "multipart/form-data; boundary=" + boundary }

    /// A text field, UTF-8, with no `Content-Type` of its own.
    public mutating func addFormDataPart(name: String, value: String) {
        addPart(disposition: "form-data; name=" + MultipartBody.quoted(name), contentType: nil, body: Data(value.utf8))
    }

    /// A file field.
    public mutating func addFormDataPart(name: String, filename: String, contentType: String, data: Data) {
        let disposition = "form-data; name=" + MultipartBody.quoted(name) + "; filename=" + MultipartBody.quoted(filename)
        addPart(disposition: disposition, contentType: contentType, body: data)
    }

    private mutating func addPart(disposition: String, contentType: String?, body: Data) {
        var part = Data()
        part.append(Data(("--" + boundary + "\r\n").utf8))
        part.append(Data(("Content-Disposition: " + disposition + "\r\n").utf8))
        if let contentType { part.append(Data(("Content-Type: " + contentType + "\r\n").utf8)) }
        part.append(Data("\r\n".utf8))
        part.append(body)
        part.append(Data("\r\n".utf8))
        parts.append(part)
        var all = Data()
        parts.forEach { all.append($0) }
        all.append(Data(("--" + boundary + "--\r\n").utf8))
        data = all
    }

    /// OkHttp's `appendQuotedString`: `"` around, with `\n`, `\r` and `"` percent-encoded.
    static func quoted(_ key: String) -> String {
        var out = "\""
        for scalar in key.unicodeScalars {
            switch scalar {
            case "\n": out += "%0A"
            case "\r": out += "%0D"
            case "\"": out += "%22"
            default: out.unicodeScalars.append(scalar)
            }
        }
        return out + "\""
    }
}
