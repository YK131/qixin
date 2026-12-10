import SwiftUI
import UniformTypeIdentifiers
import UIKit

@MainActor
struct ChatView: View {
    @ObservedObject var chat: ChatModel
    @State private var history = false
    @State private var settings = false
    @State private var workspace = false
    @State private var picking = false
    @State private var count = 18
    @FocusState private var composing: Bool

    var body: some View {
        VStack(spacing: 9) {
            HStack(spacing: 9) {
                Image(systemName: "leaf.fill").foregroundStyle(Palette.leaf)
                    .frame(width: 38, height: 38).background(Palette.tint, in: RoundedRectangle(cornerRadius: 13))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("栖心 AI").font(.headline)
                    Text(chat.config.model.isEmpty ? "连接 API 开始聊天" : chat.config.model)
                        .font(.caption).foregroundStyle(Palette.secondary).lineLimit(1)
                }
                Spacer(minLength: 5)
                Button("历史") { history = true }
                Button("新对话") { perform { try chat.newConversation(); count = 18 } }
            }
            .buttonStyle(.bordered)
            .disabled(chat.busy)
            .padding(12)
            .glass()
            transcript
            composer
        }
        .padding(.horizontal, 12)
        .sheet(isPresented: $history) { historySheet }
        .sheet(isPresented: $settings) { APISettings(chat: chat) }
        .sheet(isPresented: $workspace) { WorkspaceView(chat: chat) }
        .fileImporter(isPresented: $picking, allowedContentTypes: [.data], allowsMultipleSelection: true) { result in
            perform { try chat.importFiles(result.get()) }
        }
        .onChange(of: chat.draft) { _, _ in perform { try chat.rememberDraft() } }
    }

    private var transcript: some View {
        ScrollViewReader { scroll in
            ScrollView {
                LazyVStack(spacing: 12) {
                    if chat.turns.isEmpty && !chat.busy {
                        VStack(spacing: 9) {
                            Text("聊点什么？").font(.system(size: 31, weight: .semibold))
                            Text("发送消息，或添加文件一起讨论。")
                                .font(.subheadline).foregroundStyle(Palette.secondary)
                        }
                        .frame(maxWidth: .infinity).padding(.vertical, 94)
                    }
                    if chat.turns.count > count {
                        Button("更早消息") { count += 18 }.buttonStyle(.bordered)
                    }
                    ForEach(chat.turns.suffix(count)) { turn in
                        question(turn.input, files: turn.names)
                        response(turn.reply)
                    }
                    if chat.busy {
                        question(chat.draft, files: chat.attachments.map(\.name))
                        HStack { ProgressView(); Text("正在回复…"); Spacer() }
                            .padding().glass()
                            .accessibilityLabel("正在回复")
                    }
                    Color.clear.frame(height: 1).id("end")
                }
                .padding(.horizontal, 6).padding(.vertical, 4)
            }
            .scrollDismissesKeyboard(.interactively)
            .onAppear { scroll.scrollTo("end", anchor: .bottom) }
            .onChange(of: chat.turns.last?.id) { _, _ in scroll.scrollTo("end", anchor: .bottom) }
            .onChange(of: chat.busy) { _, busy in if busy { scroll.scrollTo("end", anchor: .bottom) } }
        }
    }

    private func question(_ text: String, files: [String]) -> some View {
        HStack {
            Spacer(minLength: 36)
            VStack(alignment: .trailing, spacing: 3) {
                if !text.isEmpty { Text(text).textSelection(.enabled) }
                ForEach(Array(files.enumerated()), id: \.offset) { entry in
                    Label(entry.element, systemImage: "paperclip").font(.caption)
                }
            }
            .padding(13)
            .background(Palette.tint, in: RoundedRectangle(cornerRadius: 19))
        }
    }

    private func response(_ text: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("栖心 AI").font(.caption.weight(.semibold)).foregroundStyle(Palette.leaf)
            Text(text).textSelection(.enabled).lineSpacing(4)
            Button { UIPasteboard.general.string = text } label: {
                Label("复制回复", systemImage: "document.on.document").font(.caption)
            }
            .buttonStyle(.bordered)
        }
        .padding(13).frame(maxWidth: .infinity, alignment: .leading).glass()
        .padding(.trailing, 23)
    }

    private var composer: some View {
        VStack(alignment: .leading, spacing: 8) {
            if !chat.status.isEmpty { Text(chat.status).font(.footnote).foregroundStyle(Palette.secondary) }
            ForEach(chat.attachments) { file in
                HStack {
                    Label(file.name, systemImage: "paperclip").font(.footnote).lineLimit(1)
                    Spacer()
                    Button("移除") { chat.remove(file) }.font(.footnote)
                }.disabled(chat.busy)
            }
            HStack(alignment: .bottom, spacing: 8) {
                TextField("输入消息", text: $chat.draft, axis: .vertical)
                    .lineLimit(1...5).padding(11).background(Palette.field, in: RoundedRectangle(cornerRadius: 15))
                    .focused($composing).disabled(chat.busy)
                Button("发送") {
                    composing = false
                    if chat.config.model.isEmpty { settings = true }
                    else { Task { await chat.send() } }
                }
                .buttonStyle(.borderedProminent)
                .disabled(chat.busy || (chat.draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && chat.attachments.isEmpty))
            }
            HStack {
                Button("添加附件") { picking = true }
                Button("文件工作区") { workspace = true }
                Button("API 设置") { settings = true }
            }
            .font(.footnote)
            .buttonStyle(.bordered)
            .disabled(chat.busy)
        }.padding(11).glass()
    }

    private var historySheet: some View {
        NavigationStack {
            List(chat.index.items) { item in
                Button {
                    perform { try chat.select(item); count = 18 }
                    history = false
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(item.title).foregroundStyle(Palette.ink)
                            Text(item.updated.formatted(date: .abbreviated, time: .shortened))
                                .font(.caption).foregroundStyle(Palette.secondary)
                        }
                        Spacer()
                        if item.id == chat.index.active { Image(systemName: "checkmark.circle.fill").foregroundStyle(Palette.leaf) }
                    }
                }.accessibilityAddTraits(item.id == chat.index.active ? .isSelected : [])
            }
            .navigationTitle("历史会话").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("关闭") { history = false } }
                ToolbarItem(placement: .primaryAction) {
                    Button("新对话") {
                        perform { try chat.newConversation(); count = 18 }
                        history = false
                    }
                }
            }
        }
    }

    private func perform(_ operation: () throws -> Void) {
        do { try operation() }
        catch { chat.status = error.localizedDescription }
    }
}

@MainActor
struct APISettings: View {
    @ObservedObject var chat: ChatModel
    @Environment(\.dismiss) private var dismiss
    @State private var entry = ChatConfig()
    @State private var models: [String] = []
    @State private var status = ""
    @State private var loading = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("HTTPS API 地址", text: $entry.address).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("模型", text: $entry.model).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField("API 密钥（原地址可留空）", text: $entry.key).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button(loading ? "正在获取…" : "获取模型") { Task { await fetchModels() } }.disabled(loading)
                    if !models.isEmpty {
                        Menu("选择模型") { ForEach(models, id: \.self) { item in Button(item) { entry.model = item } } }
                    }
                    if !status.isEmpty { Text(status).font(.footnote) }
                } header: {
                    Text("接口")
                } footer: {
                    Text("会话保存在本机。发送时，当前接口会收到相关消息及已选择的附件。更换接口后，先前发送给其他地址的内容仍可回看。")
                }
            }
            .navigationTitle("API 设置").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        do { try chat.saveConfig(resolved()); dismiss() }
                        catch { status = error.localizedDescription }
                    }
                }
            }
            .onAppear {
                entry = chat.config
                entry.key = ""
            }
        }
    }

    private func fetchModels() async {
        loading = true
        status = ""
        defer { loading = false }
        do {
            models = try await AIClient().models(resolved())
            if models.isEmpty { status = "接口没有返回模型，可手动填写模型名称。" }
        } catch { status = error.localizedDescription }
    }

    private func resolved() throws -> ChatConfig {
        var value = entry
        if value.key.isEmpty, try value.baseURL() == chat.config.baseURL() {
            value.key = chat.config.key
        }
        return value
    }
}

struct ExportFile: FileDocument {
    static var readableContentTypes: [UTType] { [.data] }
    var data: Data
    init(_ data: Data) { self.data = data }
    init(configuration: ReadConfiguration) throws { data = configuration.file.regularFileContents ?? Data() }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: data) }
}

@MainActor
struct WorkspaceView: View {
    @ObservedObject var chat: ChatModel
    @Environment(\.dismiss) private var dismiss
    @State private var entries: [Attachment] = []
    @State private var picking = false
    @State private var exporting = false
    @State private var destination: Attachment?
    @State private var selected: Attachment?
    @State private var instruction = "总结要点并保留必要细节。"
    @State private var result = ""
    @State private var outputName = "处理结果.md"
    @State private var status = ""
    @State private var working = false
    private let local = appFiles("Workspace")

    var body: some View {
        NavigationStack {
            List {
                if !status.isEmpty { Text(status).font(.footnote) }
                if let selected {
                    Section(selected.name) {
                        if let text = selected.text { Text(String(text.prefix(1000))).textSelection(.enabled) }
                        TextField("处理要求", text: $instruction, axis: .vertical)
                        Button(working ? "正在处理…" : "交给 AI 处理") { Task { await process(selected) } }.disabled(working)
                    }
                }
                if !result.isEmpty {
                    Section("处理结果") {
                        TextField("文件名", text: $outputName).textInputAutocapitalization(.never)
                        TextEditor(text: $result).frame(minHeight: 135)
                        Button("保存到工作区") { saveResult() }
                    }
                }
                Section("本机文件") {
                    ForEach(entries) { item in
                        HStack {
                            Button { selected = item } label: { Label(item.name, systemImage: "doc") }
                            Spacer()
                            Button("导出") { destination = item; exporting = true }
                                .buttonStyle(.borderless)
                        }
                    }
                    .onDelete { offsets in persist { $0.remove(atOffsets: offsets) } }
                }
            }
            .navigationTitle("文件工作区").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("完成") { dismiss() } }
                ToolbarItem(placement: .primaryAction) { Button("导入文件") { picking = true } }
            }
            .onAppear {
                do { entries = try local.load([Attachment].self, "files.json") ?? [] }
                catch { status = error.localizedDescription }
            }
            .fileImporter(isPresented: $picking, allowedContentTypes: [.data]) { outcome in
                do {
                    let attachment = try readAttachment(outcome.get())
                    persist { $0.append(attachment) }
                } catch { status = error.localizedDescription }
            }
            .fileExporter(isPresented: $exporting, document: destination.map { ExportFile($0.data) },
                          contentType: destination.flatMap { UTType(mimeType: $0.mime) } ?? .data,
                          defaultFilename: destination?.name ?? "文件") { outcome in
                if case .failure(let error) = outcome { status = error.localizedDescription }
            }
        }
    }

    private func process(_ item: Attachment) async {
        guard !instruction.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { status = "请填写处理要求。"; return }
        working = true
        status = ""
        defer { working = false }
        do {
            let message = try Attachment.message(instruction, files: [item])
            result = try await AIClient().reply(chat.config, messages: [message])
            outputName = String((item.name as NSString).deletingPathExtension.prefix(120)) + "-处理结果.md"
        } catch { status = error.localizedDescription }
    }

    private func saveResult() {
        let name = outputName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty, !name.contains("/"), !name.contains("\\"), !result.isEmpty else { status = "请填写有效的文件名和内容。"; return }
        let ext = (name as NSString).pathExtension.lowercased()
        let mime = ["txt": "text/plain", "md": "text/markdown", "csv": "text/csv", "json": "application/json"][ext]
        guard let mime else { status = "使用 .txt、.md、.csv 或 .json 后缀。"; return }
        let data = Data(result.utf8)
        guard data.count <= 4 * 1024 * 1024 else { status = "文件不能超过 4 MiB。"; return }
        persist { $0.append(Attachment(name: name, mime: mime, data: data)) }
    }

    private func persist(_ update: (inout [Attachment]) -> Void) {
        var next = entries
        update(&next)
        guard next.count <= 30, next.reduce(0, { $0 + $1.data.count }) <= 64 * 1024 * 1024 else {
            status = "工作区最多保存 30 个文件，合计 64 MiB。"
            return
        }
        do {
            try local.save(next, "files.json")
            entries = next
            if let selected, !next.contains(where: { $0.id == selected.id }) { self.selected = nil }
            status = ""
        } catch { status = error.localizedDescription }
    }
}
