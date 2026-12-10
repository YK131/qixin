import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

enum JSON: Codable, Equatable {
    case object([String: JSON]), array([JSON]), string(String), integer(Int64), decimal(Double), bool(Bool), null

    init(from decoder: Decoder) throws {
        let value = try decoder.singleValueContainer()
        if value.decodeNil() { self = .null }
        else if let item = try? value.decode(Bool.self) { self = .bool(item) }
        else if let item = try? value.decode(Int64.self) { self = .integer(item) }
        else if let item = try? value.decode(Double.self) { self = .decimal(item) }
        else if let item = try? value.decode(String.self) { self = .string(item) }
        else if let item = try? value.decode([String: JSON].self) { self = .object(item) }
        else { self = .array(try value.decode([JSON].self)) }
    }

    func encode(to encoder: Encoder) throws {
        var value = encoder.singleValueContainer()
        switch self {
        case .object(let item): try value.encode(item)
        case .array(let item): try value.encode(item)
        case .string(let item): try value.encode(item)
        case .integer(let item): try value.encode(item)
        case .decimal(let item): try value.encode(item)
        case .bool(let item): try value.encode(item)
        case .null: try value.encodeNil()
        }
    }

    subscript(_ key: String) -> JSON { fields?[key] ?? .null }
    var fields: [String: JSON]? { if case .object(let value) = self { return value }; return nil }
    var items: [JSON] { if case .array(let value) = self { return value }; return [] }
    var text: String { if case .string(let value) = self { return value }; return "" }
    var number: Int64 { if case .integer(let value) = self { return value }; return 0 }
    var flag: Bool { if case .bool(let value) = self { return value }; return false }
}

struct QixinError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
    init(_ message: String) { self.message = message }
}

struct HTTPFailure: LocalizedError {
    let status: Int
    let message: String
    var errorDescription: String? { message }
}

private final class NoRedirect: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

struct WebClient {
    private static let session = URLSession(configuration: .ephemeral, delegate: NoRedirect(), delegateQueue: nil)

    static func address(_ value: String, rootOnly: Bool) throws -> URL {
        guard let parts = URLComponents(string: value.trimmingCharacters(in: .whitespacesAndNewlines)),
              parts.scheme?.lowercased() == "https", let host = parts.host, !host.isEmpty,
              parts.user == nil, parts.password == nil, parts.query == nil, parts.fragment == nil,
              !rootOnly || parts.path.isEmpty || parts.path == "/", let url = parts.url else {
            throw QixinError(rootOnly ? "请输入同步服务器的 HTTPS 根地址。" : "请输入有效的 HTTPS API 地址。")
        }
        return url
    }

    func request(_ url: URL, body: JSON? = nil, token: String = "", limit: Int = 5 * 1024 * 1024) async throws -> JSON {
        var request = URLRequest(url: url, timeoutInterval: 65)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if !token.isEmpty { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            let data = try JSONEncoder().encode(body)
            guard data.count <= 14 * 1024 * 1024 else { throw QixinError("当前消息和附件超过请求大小上限。") }
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = data
        }
        let (data, response) = try await Self.session.data(for: request)
        guard let response = response as? HTTPURLResponse else { throw QixinError("服务器响应无效。") }
        guard data.count <= limit else { throw QixinError("服务器响应超过大小上限。") }
        let result = try? JSONDecoder().decode(JSON.self, from: data)
        guard (200..<300).contains(response.statusCode) else {
            let message = result?["error"].text ?? ""
            throw HTTPFailure(status: response.statusCode,
                              message: message.isEmpty ? "请求失败（HTTP \(response.statusCode)）。" : message)
        }
        guard let result else { throw QixinError("服务器没有返回有效的 JSON。") }
        return result
    }
}

struct ChatConfig: Codable {
    var address = "https://api.openai.com/v1"
    var model = ""
    var key = ""

    func baseURL() throws -> URL {
        let url = try WebClient.address(address, rootOnly: false)
        var root = url.absoluteString
        while root.hasSuffix("/") { root.removeLast() }
        if root.hasSuffix("/chat/completions") { root.removeLast("/chat/completions".count) }
        return try WebClient.address(root, rootOnly: false)
    }

    func validate() throws {
        _ = try baseURL()
        guard !model.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              model.count <= 200, !model.unicodeScalars.contains(where: CharacterSet.controlCharacters.contains) else {
            throw QixinError("请填写模型名称。")
        }
        guard !key.isEmpty, key.utf8.count <= 4096, key.utf8.allSatisfy({ 33...126 ~= $0 }) else {
            throw QixinError("请填写有效的 API 密钥。")
        }
    }
}

struct AIClient {
    func models(_ config: ChatConfig) async throws -> [String] {
        guard !config.key.isEmpty, config.key.utf8.allSatisfy({ 33...126 ~= $0 }) else { throw QixinError("请填写 API 密钥。") }
        let result = try await WebClient().request(config.baseURL().appendingPathComponent("models"), token: config.key)
        return Array(Set(result["data"].items.map { $0["id"].text }.filter { !$0.isEmpty })).sorted()
    }

    func reply(_ config: ChatConfig, messages: [JSON]) async throws -> String {
        try config.validate()
        let url = try config.baseURL().appendingPathComponent("chat").appendingPathComponent("completions")
        let result = try await WebClient().request(url, body: .object([
            "model": .string(config.model), "messages": .array(messages), "stream": .bool(false)
        ]), token: config.key, limit: 2 * 1024 * 1024)
        let message = result["choices"].items.first?["message"] ?? .null
        let text = message["content"].text.isEmpty ? message["refusal"].text : message["content"].text
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { throw QixinError("模型返回了空回复。") }
        return text
    }
}

struct LocalFiles {
    let directory: URL
    init(directory: URL) { self.directory = directory }

    func load<T: Decodable>(_ type: T.Type, _ name: String) throws -> T? {
        let file = directory.appendingPathComponent(name)
        do { return try JSONDecoder().decode(type, from: Data(contentsOf: file)) }
        catch let failure as NSError where failure.domain == NSCocoaErrorDomain &&
            [CocoaError.fileNoSuchFile.rawValue, CocoaError.fileReadNoSuchFile.rawValue].contains(failure.code) {
            return nil
        }
    }

    func save<T: Encodable>(_ value: T, _ name: String) throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let data = try JSONEncoder().encode(value)
        #if os(iOS)
        try data.write(to: directory.appendingPathComponent(name), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        #else
        try data.write(to: directory.appendingPathComponent(name), options: .atomic)
        #endif
    }
}

struct Attachment: Identifiable, Codable {
    let id: UUID
    let name: String
    let mime: String
    let data: Data

    init(id: UUID = UUID(), name: String, mime: String, data: Data) {
        self.id = id
        self.name = name
        self.mime = mime
        self.data = data
    }

    var isPDF: Bool { mime == "application/pdf" }
    var isImage: Bool { mime.hasPrefix("image/") }
    var text: String? {
        guard !isPDF, !isImage else { return nil }
        if data.starts(with: [0xff, 0xfe]) { return String(data: data.dropFirst(2), encoding: .utf16LittleEndian) }
        if data.starts(with: [0xfe, 0xff]) { return String(data: data.dropFirst(2), encoding: .utf16BigEndian) }
        let bytes = data.starts(with: [0xef, 0xbb, 0xbf]) ? data.dropFirst(3) : data
        guard let value = String(data: bytes, encoding: .utf8), !value.contains("\0") else { return nil }
        return value
    }

    static func message(_ prompt: String, files: [Attachment]) throws -> JSON {
        let question = prompt.isEmpty ? "请阅读并概括所附文件。" : prompt
        let textParts = try files.filter { !$0.isImage && !$0.isPDF }.map { item -> String in
            guard let text = item.text, text.count <= 100_000, !text.isEmpty else { throw QixinError("文本附件无法读取或过长。") }
            return "附件 \(item.name)\n\(text)"
        }
        let contents = ([files.isEmpty ? prompt : question] + textParts).joined(separator: "\n\n")
        if !files.contains(where: { $0.isImage || $0.isPDF }) {
            return .object(["role": .string("user"), "content": .string(contents)])
        }
        var parts: [JSON] = [.object(["type": .string("text"), "text": .string(contents)])]
        for file in files where file.isImage || file.isPDF {
            let encoded = "data:\(file.mime);base64,\(file.data.base64EncodedString())"
            if file.isImage {
                parts.append(.object(["type": .string("image_url"), "image_url": .object(["url": .string(encoded)])]))
            } else {
                parts.append(.object(["type": .string("file"), "file": .object([
                    "filename": .string(file.name), "file_data": .string(encoded)
                ])]))
            }
        }
        return .object(["role": .string("user"), "content": .array(parts)])
    }
}

enum RecordKind: String, Codable, CaseIterable, Hashable {
    case task, schedule, mood, note
    var title: String {
        switch self {
        case .task: return "待办"
        case .schedule: return "日程"
        case .mood: return "心情"
        case .note: return "随笔"
        }
    }
}

struct CloudRecord: Codable, Identifiable {
    let id: String
    let kind: RecordKind
    let revision: Int64
    let data: [String: JSON]?

    subscript(_ key: String) -> JSON { data?[key] ?? .null }
    var day: String { self["local_date"].text }
    var title: String { kind == .mood ? self["mood"].text : self["title"].text }
    var body: String {
        guard let data = self["body_json"].text.data(using: .utf8),
              let runs = try? JSONDecoder().decode([JSON].self, from: data) else { return "" }
        return runs.map { $0["text"].text }.joined()
    }

    static func newID() -> String { UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased() }
}

struct SyncSession: Codable, Equatable {
    let origin: String
    let username: String
    let token: String
}

struct SyncPage: Decodable {
    struct Applied: Decodable {
        let applied: Bool
        let row: CloudRecord
    }
    let rows: [CloudRecord]
    let after: Int64
    let more: Bool
    let results: [Applied]
}

struct SyncClient {
    static let defaultOrigin = "https://preview-8043531bd38804560685d22a.page.iflink.tech"

    func signIn(origin: String, username: String, password: String, invite: String? = nil) async throws -> SyncSession {
        let root = try WebClient.address(origin, rootOnly: true)
        var fields = ["username": JSON.string(username), "password": JSON.string(password)]
        if let invite { fields["invite"] = .string(invite) }
        let endpoint = root.appendingPathComponent("v1").appendingPathComponent(invite == nil ? "login" : "register")
        let response = try await WebClient().request(endpoint,
                                                     body: .object(fields))
        guard !response["token"].text.isEmpty, !response["username"].text.isEmpty else { throw QixinError("登录会话无效。") }
        return SyncSession(origin: root.absoluteString, username: response["username"].text, token: response["token"].text)
    }

    func post(_ path: String, session: SyncSession, fields: [String: JSON]) async throws -> JSON {
        let root = try WebClient.address(session.origin, rootOnly: true)
        return try await WebClient().request(root.appendingPathComponent("v1").appendingPathComponent(path),
                                             body: .object(fields), token: session.token)
    }

    func page(_ session: SyncSession, after: Int64, change: CloudRecord? = nil) async throws -> SyncPage {
        let changes = change.map { value -> [JSON] in
            // The sync server requires an explicit JSON null for a deletion.
            [.object(["id": .string(value.id), "kind": .string(value.kind.rawValue), "revision": .integer(value.revision),
                      "data": value.data.map(JSON.object) ?? .null])]
        } ?? []
        let result = try await post("sync", session: session, fields: ["after": .integer(after), "changes": .array(changes)])
        return try JSONDecoder().decode(SyncPage.self, from: JSONEncoder().encode(result))
    }
}
