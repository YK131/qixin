import Foundation
import Security
import SwiftUI
import UniformTypeIdentifiers

enum Secrets {
    private static func query(_ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: Bundle.main.bundleIdentifier ?? "cn.qixin.ios",
         kSecAttrAccount as String: account]
    }

    static func read<T: Decodable>(_ key: String, as type: T.Type) -> T? {
        var request = query(key)
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var value: CFTypeRef?
        guard SecItemCopyMatching(request as CFDictionary, &value) == errSecSuccess, let data = value as? Data else { return nil }
        return try? JSONDecoder().decode(type, from: data)
    }

    static func save<T: Encodable>(_ key: String, _ value: T) throws {
        let data = try JSONEncoder().encode(value)
        let base = query(key)
        let change = [kSecValueData as String: data]
        var status = SecItemUpdate(base as CFDictionary, change as CFDictionary)
        if status == errSecItemNotFound {
            var item = base
            item[kSecValueData as String] = data
            item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            status = SecItemAdd(item as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw QixinError("无法访问系统钥匙串。") }
    }

    static func remove(_ key: String) throws {
        let result = SecItemDelete(query(key) as CFDictionary)
        guard result == errSecSuccess || result == errSecItemNotFound else { throw QixinError("无法从钥匙串移除配置。") }
    }
}

func appFiles(_ child: String) -> LocalFiles {
    let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
    return LocalFiles(directory: base.appendingPathComponent("Qixin").appendingPathComponent(child))
}

struct ChatTurn: Codable, Identifiable {
    let id: UUID
    let input: String
    let names: [String]
    let endpoint: String
    let request: JSON
    let reply: String

    var answer: JSON { .object(["role": .string("assistant"), "content": .string(reply)]) }
}

struct ChatItem: Codable, Identifiable {
    let id: UUID
    var title: String
    var updated: Date
}

struct ChatIndex: Codable {
    var active: UUID?
    var items: [ChatItem] = []
}

@MainActor
final class ChatModel: ObservableObject {
    @Published private(set) var index = ChatIndex()
    @Published private(set) var turns: [ChatTurn] = []
    @Published private(set) var config = Secrets.read("ai", as: ChatConfig.self) ?? ChatConfig()
    @Published var draft = ""
    @Published private(set) var attachments: [Attachment] = []
    @Published private(set) var busy = false
    @Published var status = ""
    private let files = appFiles("Conversations")
    private let ai = AIClient()
    private var readable = true

    init() {
        do {
            index = try files.load(ChatIndex.self, "index.json") ?? ChatIndex()
            if let id = index.active {
                turns = try files.load([ChatTurn].self, messageFile(id)) ?? []
                draft = try files.load(String.self, draftFile(id)) ?? ""
            } else {
                try newConversation()
            }
        } catch {
            readable = false
            status = "无法读取本机聊天记录。"
        }
    }

    private func messageFile(_ id: UUID) -> String { "\(id.uuidString).json" }
    private func draftFile(_ id: UUID) -> String { "\(id.uuidString)-draft.json" }

    func rememberDraft() throws {
        guard readable, let id = index.active else { return }
        try files.save(draft, draftFile(id))
    }

    func newConversation() throws {
        guard readable, !busy else { return }
        try rememberDraft()
        let item = ChatItem(id: UUID(), title: "新对话", updated: Date())
        var next = index
        next.active = item.id
        next.items.insert(item, at: 0)
        try files.save(next, "index.json")
        index = next
        turns = []
        draft = ""
        attachments = []
        status = ""
    }

    func select(_ item: ChatItem) throws {
        guard readable, !busy, index.active != item.id else { return }
        try rememberDraft()
        let history = try files.load([ChatTurn].self, messageFile(item.id)) ?? []
        let saved = try files.load(String.self, draftFile(item.id)) ?? ""
        var next = index
        next.active = item.id
        try files.save(next, "index.json")
        index = next
        turns = history
        draft = saved
        attachments = []
        status = ""
    }

    func saveConfig(_ next: ChatConfig) throws {
        try next.validate()
        try Secrets.save("ai", next)
        config = next
    }

    func importFiles(_ urls: [URL]) throws {
        guard attachments.count + urls.count <= 3 else { throw QixinError("一条消息最多可添加三个附件。") }
        let next = attachments + (try urls.map(readAttachment))
        guard next.reduce(0, { $0 + $1.data.count }) <= 8 * 1024 * 1024 else { throw QixinError("附件合计不能超过 8 MiB。") }
        attachments = next
    }

    func remove(_ file: Attachment) {
        attachments.removeAll { $0.id == file.id }
    }

    func send() async {
        let prompt = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard readable, let id = index.active, !busy, !prompt.isEmpty || !attachments.isEmpty else { return }
        guard prompt.count <= 12_000 else { status = "消息不能超过 12,000 字。"; return }
        busy = true
        status = ""
        defer { busy = false }
        do {
            let selected = config
            let endpoint = try selected.baseURL().absoluteString
            try rememberDraft()
            let user = try Attachment.message(prompt, files: attachments)
            let history = try history(to: endpoint, appending: user)
            let reply = try await ai.reply(selected, messages: history)
            let turn = ChatTurn(id: UUID(), input: prompt, names: attachments.map(\.name),
                                endpoint: endpoint, request: user, reply: reply)
            let updated = turns + [turn]
            // Commit messages first so a crash never publishes history that does not exist.
            try files.save(updated, messageFile(id))
            turns = updated
            draft = ""
            attachments = []
            try files.save("", draftFile(id))
            var next = index
            if let position = next.items.firstIndex(where: { $0.id == id }) {
                if updated.count == 1 {
                    let text = prompt.isEmpty ? (turn.names.first ?? "新对话") : prompt
                    next.items[position].title = String(text.split(whereSeparator: \.isWhitespace).joined(separator: " ").prefix(40))
                }
                next.items[position].updated = Date()
                next.items.sort { $0.updated > $1.updated }
            }
            try files.save(next, "index.json")
            index = next
        } catch { status = error.localizedDescription }
    }

    private func history(to endpoint: String, appending input: JSON) throws -> [JSON] {
        var remaining = 14 * 1024 * 1024 - 2048 - (try JSONEncoder().encode(input)).count
        var reverse: [JSON] = []
        for turn in turns.suffix(24).reversed() {
            guard turn.endpoint == endpoint else { break }
            let size = try JSONEncoder().encode([turn.request, turn.answer]).count
            guard size <= remaining else { break }
            remaining -= size
            reverse.append(turn.answer)
            reverse.append(turn.request)
        }
        return Array(reverse.reversed()) + [input]
    }
}

func readAttachment(_ url: URL) throws -> Attachment {
    let hasAccess = url.startAccessingSecurityScopedResource()
    defer { if hasAccess { url.stopAccessingSecurityScopedResource() } }
    let attributes = try url.resourceValues(forKeys: [.fileSizeKey, .contentTypeKey, .isRegularFileKey])
    let limit = 4 * 1024 * 1024
    guard attributes.isRegularFile != false, (attributes.fileSize ?? 0) <= limit else {
        throw QixinError("只能导入 4 MiB 以内的文件。")
    }
    let stream = try FileHandle(forReadingFrom: url)
    defer { try? stream.close() }
    let data = try stream.read(upToCount: limit + 1) ?? Data()
    guard !data.isEmpty, data.count <= limit else { throw QixinError("只能导入 4 MiB 以内的非空文件。") }
    let name = url.lastPathComponent
    let ext = url.pathExtension.lowercased()
    switch ext {
    case "jpg", "jpeg": return Attachment(name: name, mime: "image/jpeg", data: data)
    case "png": return Attachment(name: name, mime: "image/png", data: data)
    case "webp": return Attachment(name: name, mime: "image/webp", data: data)
    case "pdf": return Attachment(name: name, mime: "application/pdf", data: data)
    default:
        let item = Attachment(name: name, mime: attributes.contentType?.preferredMIMEType ?? "text/plain", data: data)
        guard !item.isPDF, !item.isImage, let text = item.text, text.count <= 100_000 else {
            throw QixinError("请选择 PDF、JPG、PNG、WebP 或常见文本文件。")
        }
        return item
    }
}

@MainActor
final class CloudModel: ObservableObject {
    @Published private(set) var session = Secrets.read("sync", as: SyncSession.self)
    @Published private(set) var records: [String: CloudRecord] = [:]
    @Published private(set) var working = false
    @Published var status = ""
    private let api = SyncClient()
    private var cursor: Int64 = 0
    private var revisions: [String: Int64] = [:]

    func signIn(origin: String, username: String, password: String, invite: String?) async {
        guard !working else { return }
        working = true
        status = ""
        defer { working = false }
        do {
            let active = try await api.signIn(origin: origin, username: username, password: password, invite: invite)
            try Secrets.save("sync", active)
            session = active
            records = [:]
            revisions = [:]
            cursor = 0
            try await fetch(active)
        } catch { status = error.localizedDescription }
    }

    func signOut() {
        guard !working else { return }
        let old = session
        do { try Secrets.remove("sync") }
        catch { status = error.localizedDescription; return }
        session = nil
        records = [:]
        revisions = [:]
        cursor = 0
        status = ""
        if let old { Task { _ = try? await api.post("logout", session: old, fields: [:]) } }
    }

    func sync() async {
        guard !working, let session else { return }
        working = true
        defer { working = false }
        do {
            try await fetch(session)
            status = ""
        } catch { status = error.localizedDescription }
    }

    func change(_ record: CloudRecord) async throws {
        guard let session else { throw QixinError("请先登录栖心账号。") }
        guard !working else { throw QixinError("同步正在运行，请稍后再试。") }
        working = true
        defer { working = false }
        try await fetch(session, change: record)
    }

    func social(_ action: String, peer: String? = nil, _ fields: [String: JSON] = [:]) async throws -> JSON {
        guard let session else { throw QixinError("请先登录栖心账号。") }
        var request = fields
        request["action"] = .string(action)
        if let peer { request["user"] = .string(peer) }
        let result = try await api.post("social", session: session, fields: request)
        guard self.session == session else { throw CancellationError() }
        return result
    }

    private func fetch(_ session: SyncSession, change: CloudRecord? = nil) async throws {
        var page = try await api.page(session, after: cursor, change: change)
        var conflict = false
        for result in page.results {
            apply(result.row)
            conflict = conflict || !result.applied
        }
        while true {
            for row in page.rows { apply(row) }
            if page.more && page.after <= cursor { throw QixinError("同步位置没有推进。") }
            cursor = page.after
            if !page.more { break }
            page = try await api.page(session, after: cursor)
        }
        if conflict { throw QixinError("另一台设备已修改该记录，云端内容已刷新，请检查后重新编辑。") }
    }

    private func apply(_ row: CloudRecord) {
        if let current = revisions[row.id], current > row.revision { return }
        revisions[row.id] = row.revision
        records[row.id] = row.data == nil ? nil : row
    }
}
