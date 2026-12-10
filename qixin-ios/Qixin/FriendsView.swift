import SwiftUI

struct FriendContact: Identifiable, Hashable {
    let username: String
    let state: String

    var id: String { username }
}

@MainActor
struct FriendsView: View {
    @ObservedObject var cloud: CloudModel
    let openAccount: () -> Void
    @State private var contacts: [FriendContact] = []
    @State private var active: FriendContact?
    @State private var invite = false
    @State private var username = ""
    @State private var status = ""
    @State private var busy = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 13) {
                Text("好友").font(.system(size: 30, weight: .semibold))
                if cloud.session == nil {
                    Button("登录栖心", action: openAccount).buttonStyle(.borderedProminent)
                } else {
                    HStack {
                        Button("添加好友") { username = ""; invite = true }.buttonStyle(.borderedProminent)
                        Button("刷新") { Task { await load() } }.buttonStyle(.bordered)
                    }.disabled(busy)
                    if contacts.isEmpty && !busy { Text("还没有好友。").foregroundStyle(Palette.secondary) }
                    ForEach(contacts) { person in
                        VStack(alignment: .leading, spacing: 8) {
                            Text(person.username).font(.headline)
                            if person.state == "friend" {
                                Button("私聊与时间表") { active = person }.buttonStyle(.bordered)
                            } else if person.state == "received" {
                                HStack {
                                    Button("接受邀请") { Task { await change("accept", person.username) } }.buttonStyle(.borderedProminent)
                                    Button("拒绝") { Task { await change("remove", person.username) } }.buttonStyle(.bordered)
                                }
                            } else {
                                Text("等待对方接受邀请").font(.footnote).foregroundStyle(Palette.secondary)
                            }
                        }.padding(14).frame(maxWidth: .infinity, alignment: .leading).glass()
                    }
                }
                if !status.isEmpty { Text(status).font(.footnote).foregroundStyle(Palette.secondary) }
            }.padding(17)
        }
        .task(id: cloud.session) { await load() }
        .refreshable { await load() }
        .sheet(item: $active, onDismiss: { Task { await load() } }) { person in
            FriendDetail(cloud: cloud, person: person.username)
        }
        .alert("添加好友", isPresented: $invite) {
            TextField("栖心用户名", text: $username).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("发送邀请") { Task { await change("invite", username.trimmingCharacters(in: .whitespacesAndNewlines)) } }
            Button("取消", role: .cancel) {}
        }
    }

    private func load() async {
        guard cloud.session != nil else { contacts = []; return }
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do { try await fetch() }
        catch { status = error.localizedDescription }
    }

    private func fetch() async throws {
        let result = try await cloud.social("contacts")
        contacts = result["contacts"].items.map { FriendContact(username: $0["user"].text, state: $0["state"].text) }
        status = ""
    }

    private func change(_ action: String, _ username: String) async {
        guard !busy, !username.isEmpty else { return }
        busy = true
        defer { busy = false }
        do { _ = try await cloud.social(action, peer: username); try await fetch() }
        catch { status = error.localizedDescription }
    }
}

@MainActor
struct FriendDetail: View {
    @ObservedObject var cloud: CloudModel
    let person: String
    @Environment(\.dismiss) private var dismiss
    @State private var section = 0
    @State private var rows: [JSON] = []
    @State private var more = false
    @State private var draft = ""
    @State private var nonce = CloudRecord.newID()
    @State private var retryBody = ""
    @State private var sending = false
    @State private var timetable = JSON.null
    @State private var expanded = false
    @State private var start = Date()
    @State private var end = Date()
    @State private var notice = ""
    @State private var removeConfirmation = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 10) {
                Picker("好友功能", selection: $section) {
                    Text("私聊").tag(0)
                    Text("时间表").tag(1)
                }.pickerStyle(.segmented).padding(.horizontal)
                if section == 0 {
                    chat
                } else {
                    schedule
                }
                if !notice.isEmpty { Text(notice).font(.footnote).foregroundStyle(Palette.secondary).padding(.horizontal) }
            }.navigationTitle(person).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() } }
                ToolbarItem(placement: .primaryAction) {
                    Menu {
                        Button("移除好友", role: .destructive) { removeConfirmation = true }
                    } label: { Image(systemName: "ellipsis.circle").accessibilityLabel("好友选项") }
                }
            }
            .confirmationDialog("移除好友？", isPresented: $removeConfirmation) {
                Button("移除好友", role: .destructive) {
                    Task {
                        do { _ = try await cloud.social("remove", peer: person); dismiss() }
                        catch { notice = error.localizedDescription }
                    }
                }
            } message: {
                Text("双方的现有聊天和共享关系将从服务器移除。")
            }
            .task(id: section) {
                if section == 0 {
                    while !Task.isCancelled {
                        await fetchChat()
                        try? await Task.sleep(for: .seconds(8))
                    }
                } else { await fetchSchedule() }
            }
        }
    }

    private var chat: some View {
        VStack {
            ScrollViewReader { scroll in
                ScrollView {
                    LazyVStack(spacing: 7) {
                        if more {
                            Button("更早消息") { Task { await fetchChat(older: true) } }.buttonStyle(.bordered)
                        }
                        ForEach(rows, id: \.selfID) { item in
                            Text(item["body"].text).textSelection(.enabled)
                                .padding(10)
                                .background(item["mine"].flag ? Palette.tint : Palette.field, in: RoundedRectangle(cornerRadius: 14))
                                .frame(maxWidth: .infinity, alignment: item["mine"].flag ? .trailing : .leading)
                        }
                        Color.clear.frame(height: 1).id("latest")
                    }.padding(.horizontal)
                }
                .onChange(of: rows.last?["seq"].number) { _, _ in scroll.scrollTo("latest", anchor: .bottom) }
                .scrollDismissesKeyboard(.interactively)
            }
            HStack {
                TextField("输入消息", text: $draft, axis: .vertical).lineLimit(1...4).textFieldStyle(.roundedBorder).disabled(sending)
                Button("发送") { Task { await send() } }.buttonStyle(.borderedProminent)
                    .disabled(sending || draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }.padding(.horizontal).padding(.bottom, 8)
        }
    }

    private var schedule: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 15) {
                VStack(alignment: .leading, spacing: 9) {
                    Text("对方的共享时间表").font(.headline)
                    if timetable["incoming"] == .null {
                        Text("对方尚未分享时间表。").foregroundStyle(Palette.secondary)
                    } else {
                        let incoming = timetable["incoming"]
                        Text("\(incoming["starts"].text) 至 \(incoming["ends"].text)").font(.footnote)
                        Button(expanded ? "收起详情" : "展开详情") { withAnimation { expanded.toggle() } }.buttonStyle(.bordered)
                        if expanded {
                            ForEach(Array(incoming["events"].items.enumerated()), id: \.offset) { entry in
                                let event = entry.element
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(event["title"].text).font(.subheadline.weight(.medium))
                                    Text(event["local_date"].text + "  " + (event["start_time"].text.isEmpty ? "全天" : event["start_time"].text))
                                        .font(.caption).foregroundStyle(Palette.secondary)
                                }
                            }
                        }
                    }
                }.padding(14).frame(maxWidth: .infinity, alignment: .leading).glass()
                VStack(alignment: .leading, spacing: 9) {
                    Text("分享我的时间表").font(.headline)
                    if timetable["outgoing"] != .null {
                        Text("\(timetable["outgoing"]["starts"].text) 至 \(timetable["outgoing"]["ends"].text)").font(.footnote)
                    }
                    DatePicker("开始日期", selection: $start, displayedComponents: .date)
                    DatePicker("结束日期", selection: $end, in: start..., displayedComponents: .date)
                    HStack {
                        Button("共享") { Task { await share(true) } }.buttonStyle(.borderedProminent)
                        if timetable["outgoing"] != .null {
                            Button("停止共享") { Task { await share(false) } }.buttonStyle(.bordered)
                        }
                    }
                }.padding(14).frame(maxWidth: .infinity, alignment: .leading).glass()
            }.padding(.horizontal)
        }
    }

    private func fetchChat(older: Bool = false) async {
        var fields: [String: JSON] = [:]
        if older, let first = rows.first { fields["before"] = first["seq"] }
        do {
            let result = try await cloud.social("chat", peer: person, fields)
            try Task.checkCancellation()
            let fresh = result["messages"].items
            var keyed: [Int64: JSON] = [:]
            for item in rows + fresh { keyed[item["seq"].number] = item }
            rows = keyed.keys.sorted().compactMap { keyed[$0] }
            if older || rows.count <= fresh.count { more = result["more"].flag }
        } catch is CancellationError {} catch { notice = error.localizedDescription }
    }

    private func send() async {
        let message = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !sending, !message.isEmpty else { return }
        sending = true
        defer { sending = false }
        if retryBody != message { nonce = CloudRecord.newID(); retryBody = message }
        do {
            _ = try await cloud.social("send", peer: person, ["body": .string(message), "nonce": .string(nonce)])
            draft = ""
            retryBody = ""
            notice = ""
            await fetchChat()
        } catch { notice = error.localizedDescription }
    }

    private func fetchSchedule() async {
        do { timetable = try await cloud.social("schedule", peer: person); notice = "" }
        catch is CancellationError {} catch { notice = error.localizedDescription }
    }

    private func share(_ enabled: Bool) async {
        do {
            _ = try await cloud.social(enabled ? "share" : "unshare", peer: person,
                                       enabled ? ["starts": .string(QixinDate.day(start)), "ends": .string(QixinDate.day(end))] : [:])
            await fetchSchedule()
        } catch { notice = error.localizedDescription }
    }
}

private extension JSON {
    var selfID: Int64 { self["seq"].number }
}
