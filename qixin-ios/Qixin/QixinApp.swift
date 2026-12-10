import SwiftUI
import UserNotifications
import AVFoundation

enum Palette {
    static let ink = Color(red: 0.12, green: 0.18, blue: 0.16)
    static let secondary = Color(red: 0.30, green: 0.39, blue: 0.36)
    static let leaf = Color(red: 0.15, green: 0.37, blue: 0.30)
    static let tint = Color(red: 0.86, green: 0.93, blue: 0.89)
    static let field = Color(red: 0.94, green: 0.97, blue: 0.95)
}

extension View {
    func glass() -> some View {
        background(.regularMaterial, in: RoundedRectangle(cornerRadius: 22))
            .overlay { RoundedRectangle(cornerRadius: 22).strokeBorder(.white.opacity(0.8), lineWidth: 1).allowsHitTesting(false) }
    }
}

enum Tab: String, CaseIterable, Hashable {
    case today, calendar, notes, tools, ai, friends

    var title: String {
        switch self {
        case .today: return "今日"
        case .calendar: return "日历"
        case .notes: return "随笔"
        case .tools: return "工具"
        case .ai: return "AI"
        case .friends: return "好友"
        }
    }

    var icon: String {
        switch self {
        case .today: return "house"
        case .calendar: return "calendar"
        case .notes: return "note.text"
        case .tools: return "square.grid.2x2"
        case .ai: return "bubble.left"
        case .friends: return "person.2"
        }
    }
}

@main
@MainActor
struct QixinApp: App {
    var body: some Scene { WindowGroup { RootView().preferredColorScheme(.light) } }
}

@MainActor
struct RootView: View {
    @StateObject private var chat = ChatModel()
    @StateObject private var cloud = CloudModel()
    @AppStorage("qixin-tab") private var current: Tab = .today
    @Environment(\.scenePhase) private var phase

    var body: some View {
        VStack(spacing: 6) {
            Group {
                switch current {
                case .today, .calendar, .notes:
                    RecordView(cloud: cloud, tab: current) { current = .tools }
                case .tools: ToolsView(cloud: cloud)
                case .ai: ChatView(chat: chat)
                case .friends: FriendsView(cloud: cloud) { current = .tools }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            HStack(spacing: 2) {
                ForEach(Tab.allCases, id: \.self) { tab in
                    Button { current = tab } label: {
                        VStack(spacing: 4) {
                            Image(systemName: tab.icon).font(.system(size: 17))
                            Text(tab.title).font(.caption2.weight(current == tab ? .semibold : .regular))
                        }
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .foregroundStyle(current == tab ? Palette.leaf : Palette.secondary)
                        .background(current == tab ? Palette.tint : .clear, in: RoundedRectangle(cornerRadius: 15))
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(current == tab ? .isSelected : [])
                }
            }
            .padding(5).glass().padding(.horizontal, 12)
        }
        .padding(.top, 4).padding(.bottom, 4)
        .tint(Palette.leaf).foregroundStyle(Palette.ink)
        .background {
            ZStack {
                LinearGradient(colors: [Color.white, Palette.field, Palette.tint], startPoint: .top, endPoint: .bottomTrailing)
                Image("Lake").resizable().scaledToFill().blur(radius: 22).opacity(0.12)
            }.ignoresSafeArea().accessibilityHidden(true)
        }
        .task(id: phase) {
            guard phase == .active else { try? chat.rememberDraft(); return }
            while !Task.isCancelled {
                await cloud.sync()
                try? await Task.sleep(for: .seconds(30))
            }
        }
    }
}

enum QixinDate {
    static func format(_ value: Date, as pattern: String) -> String {
        formatter(pattern).string(from: value)
    }
    static func parse(_ value: String, as pattern: String) -> Date? { formatter(pattern).date(from: value) }
    static func day(_ value: Date) -> String { format(value, as: "yyyy-MM-dd") }
    static func timestamp() -> String { format(Date(), as: "yyyy-MM-dd'T'HH:mm:ss") }
    private static func formatter(_ pattern: String) -> DateFormatter {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.dateFormat = pattern
        return formatter
    }
}

struct Quote: Decodable {
    let text: String
    let source: String
}

struct Soundscape: Decodable, Identifiable {
    struct Playlist: Decodable {
        let platform: String
        let label: String
        let url: URL
    }

    let id: String
    let title: String
    let subtitle: String
    let moods: [String]
    let activities: [String]
    let weathers: [String]
    let times: [String]
    let playlists: [Playlist]
    let audio: String?
}

struct AppCatalog: Decodable {
    let quotes: [Quote]
    let meals: [String: [String]]
    let tracks: [Soundscape]

    static let current: AppCatalog = {
        guard let url = Bundle.main.url(forResource: "catalog", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let catalog = try? JSONDecoder().decode(AppCatalog.self, from: data) else {
            return AppCatalog(quotes: [], meals: [:], tracks: [])
        }
        return catalog
    }()
}

@MainActor
struct RecordView: View {
    @ObservedObject var cloud: CloudModel
    let tab: Tab
    let openAccount: () -> Void
    @State private var day = Date()
    @State private var month = Date()
    @State private var search = ""
    @State private var target: EditTarget?
    @State private var error = ""
    @State private var weekOnly = false
    @State private var quoteIndex = 0

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 13) {
                Text(tab == .today ? "今日栖居" : tab == .calendar ? "情绪日历" : "随笔记录")
                    .font(.system(size: 30, weight: .semibold))
                if tab == .today {
                    Text(Date().formatted(date: .complete, time: .omitted)).font(.footnote).foregroundStyle(Palette.secondary)
                    quoteCard
                }
                if cloud.session == nil {
                    VStack(alignment: .leading, spacing: 9) {
                        Text("账号与设备同步").font(.headline)
                        Text("用原栖心账号同步待办、日程、心情与随笔。").foregroundStyle(Palette.secondary)
                        Button("登录栖心", action: openAccount).buttonStyle(.borderedProminent)
                    }.padding(16).frame(maxWidth: .infinity, alignment: .leading).glass()
                }
                if tab == .calendar { calendarCard }
                if tab == .notes {
                    TextField("搜索随笔", text: $search).textFieldStyle(.roundedBorder)
                }
                if cloud.session != nil {
                    HStack {
                        ForEach(tab == .notes ? [RecordKind.note] : [.task, .schedule, .mood], id: \.self) { kind in
                            Button("加\(kind.title)") {
                                target = EditTarget(kind: kind, day: tab == .calendar ? day : Date(), record: nil)
                            }
                                .buttonStyle(.bordered)
                        }
                    }
                }
                if !error.isEmpty { Text(error).font(.footnote).foregroundStyle(Palette.secondary) }
                if tab == .calendar { Text(day.formatted(date: .long, time: .omitted)).font(.headline) }
                ForEach(visibleRecords) { record in recordCard(record) }
                if cloud.session != nil && visibleRecords.isEmpty {
                    Text(tab == .notes ? "没有匹配的随笔。" : "这天还没有记录。")
                        .font(.footnote).foregroundStyle(Palette.secondary).padding()
                }
            }.padding(.horizontal, 17).padding(.vertical, 10)
        }
        .refreshable { await cloud.sync() }
        .sheet(item: $target) { RecordEditor(cloud: cloud, target: $0) }
    }

    private var quoteCard: some View {
        let quotes = AppCatalog.current.quotes
        let ordinal = Calendar.current.ordinality(of: .day, in: .year, for: Date()) ?? 0
        let selected = quotes.isEmpty ? nil : quotes[(ordinal + quoteIndex) % quotes.count]
        return VStack(alignment: .leading, spacing: 9) {
            Text("今日一签").font(.headline)
            Text(selected?.text ?? "行到水穷处，坐看云起时。").font(.system(size: 23, design: .serif))
            Text(selected?.source ?? "王维 ·《终南别业》").font(.footnote).foregroundStyle(Palette.secondary)
            Button("换一签") { quoteIndex += 1 }.buttonStyle(.bordered).disabled(quotes.isEmpty)
        }.padding(17).frame(maxWidth: .infinity, alignment: .leading).glass()
    }

    private var visibleRecords: [CloudRecord] {
        let query = search.trimmingCharacters(in: .whitespacesAndNewlines)
        return cloud.records.values.filter { record in
            if tab == .notes {
                return record.kind == .note && (query.isEmpty || record.title.localizedCaseInsensitiveContains(query)
                                                || record.body.localizedCaseInsensitiveContains(query))
            }
            return record.kind != .note && record.day == QixinDate.day(tab == .today ? Date() : day)
        }.sorted { lhs, rhs in
            if lhs.day != rhs.day { return lhs.day > rhs.day }
            if lhs.kind != rhs.kind { return lhs.kind.rawValue < rhs.kind.rawValue }
            if lhs.kind == .schedule && rhs.kind == .schedule && lhs["start_time"].text != rhs["start_time"].text {
                return lhs["start_time"].text < rhs["start_time"].text
            }
            return lhs.revision > rhs.revision
        }
    }

    private var calendarCard: some View {
        VStack(spacing: 8) {
            HStack {
                Button { moveCalendar(-1) } label: { Image(systemName: "chevron.left").padding(8) }.accessibilityLabel("上一段")
                Spacer()
                Text(month.formatted(.dateTime.year().month())).font(.headline)
                Spacer()
                Button { moveCalendar(1) } label: { Image(systemName: "chevron.right").padding(8) }.accessibilityLabel("下一段")
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 3), count: 7), spacing: 4) {
                ForEach(["日", "一", "二", "三", "四", "五", "六"], id: \.self) { Text($0).font(.caption).foregroundStyle(Palette.secondary) }
                ForEach(calendarDays, id: \.self) { value in
                    let key = QixinDate.day(value)
                    let selected = Calendar.current.isDate(value, inSameDayAs: day)
                    let count = cloud.records.values.filter { $0.day == key && $0.kind == .schedule }.count
                    Button { day = value } label: {
                        VStack(spacing: 1) {
                            Text(value.formatted(.dateTime.day())).font(.subheadline)
                            Circle().fill(count > 0 ? Palette.leaf : .clear).frame(width: 4, height: 4)
                        }
                        .frame(maxWidth: .infinity, minHeight: 38)
                        .foregroundStyle(Calendar.current.isDate(value, equalTo: month, toGranularity: .month) ? Palette.ink : Palette.secondary.opacity(0.62))
                        .background(selected ? Palette.tint : .clear, in: RoundedRectangle(cornerRadius: 11))
                    }
                    .buttonStyle(.plain).accessibilityLabel(value.formatted(date: .complete, time: .omitted))
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
            Button(weekOnly ? "展开月历" : "收起为周历") {
                withAnimation(.easeInOut(duration: 0.22)) { weekOnly.toggle(); month = day }
            }.font(.footnote)
        }.padding(10).glass()
    }

    private var calendarDays: [Date] {
        var calendar = Calendar.current
        calendar.firstWeekday = 1
        let start: Date
        let count: Int
        if weekOnly {
            start = calendar.dateInterval(of: .weekOfYear, for: day)?.start ?? day
            count = 7
        } else {
            let first = calendar.dateInterval(of: .month, for: month)?.start ?? month
            start = calendar.dateInterval(of: .weekOfYear, for: first)?.start ?? first
            count = 42
        }
        return (0..<count).compactMap { calendar.date(byAdding: .day, value: $0, to: start) }
    }

    private func moveCalendar(_ amount: Int) {
        let calendar = Calendar.current
        if weekOnly {
            day = calendar.date(byAdding: .day, value: amount * 7, to: day) ?? day
            month = day
        } else if let next = calendar.date(byAdding: .month, value: amount, to: month) {
            month = next
            day = calendar.dateInterval(of: .month, for: next)?.start ?? next
        }
    }

    private func recordCard(_ record: CloudRecord) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Button {
                target = EditTarget(kind: record.kind, day: QixinDate.parse(record.day, as: "yyyy-MM-dd") ?? day, record: record)
            } label: {
                VStack(alignment: .leading, spacing: 5) {
                    Text(record.kind.title + "  ·  " + (record.title.isEmpty ? "无标题" : record.title)).font(.headline)
                    if record.kind == .note { Text(record.body).lineLimit(3).font(.subheadline) }
                    else if record.kind == .schedule { Text(record["start_time"].text.isEmpty ? "全天" : record["start_time"].text) }
                }.frame(maxWidth: .infinity, alignment: .leading)
            }.buttonStyle(.plain)
            if record.kind == .task, let data = record.data {
                let completed = record["done"].number == 1
                Button(completed ? "恢复待办" : "标记完成") {
                    var next = data
                    next["done"] = .integer(completed ? 0 : 1)
                    next["completed_at"] = completed ? .null : .string(QixinDate.timestamp())
                    Task {
                        do { try await cloud.change(CloudRecord(id: record.id, kind: .task, revision: record.revision, data: next)); error = "" }
                        catch { self.error = error.localizedDescription }
                    }
                }.buttonStyle(.bordered)
            }
        }.padding(14).frame(maxWidth: .infinity, alignment: .leading).glass()
    }
}

struct EditTarget: Identifiable {
    let id = UUID()
    let kind: RecordKind
    let day: Date
    let record: CloudRecord?
}

@MainActor
struct RecordEditor: View {
    @ObservedObject var cloud: CloudModel
    let target: EditTarget
    @Environment(\.dismiss) private var dismiss
    @State private var title = ""
    @State private var content = ""
    @State private var activity = ""
    @State private var weather = ""
    @State private var temperature = ""
    @State private var day = Date()
    @State private var start = Date()
    @State private var allDay = false
    @State private var reminder = false
    @State private var confirmation = false
    @State private var status = ""
    @State private var reminderFailed = false

    var body: some View {
        NavigationStack {
            Form {
                TextField(target.kind == .mood ? "心情" : "标题", text: $title)
                DatePicker("日期", selection: $day, displayedComponents: [.date])
                if target.kind == .note {
                    TextEditor(text: $content).frame(minHeight: 160).accessibilityLabel("随笔内容")
                }
                if target.kind == .schedule {
                    Toggle("全天", isOn: $allDay)
                    if !allDay {
                        DatePicker("开始时间", selection: $start, displayedComponents: [.hourAndMinute])
                        Toggle("本机提醒", isOn: $reminder)
                    }
                    TextField("备注", text: $content, axis: .vertical)
                }
                if target.kind == .mood {
                    TextField("活动", text: $activity)
                    TextField("天气", text: $weather)
                    TextField("气温", text: $temperature).keyboardType(.numbersAndPunctuation)
                    TextField("备注", text: $content, axis: .vertical)
                }
                if !status.isEmpty { Text(status).font(.footnote) }
                if target.record != nil { Button("删除", role: .destructive) { confirmation = true } }
            }
            .navigationTitle(target.kind.title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("保存") { Task { await save() } }.disabled(cloud.working) }
            }
            .confirmationDialog("删除这条记录？", isPresented: $confirmation) {
                Button("删除", role: .destructive) { Task { await save(delete: true) } }
            }
            .alert("日程已保存", isPresented: $reminderFailed) {
                Button("完成") { dismiss() }
            } message: {
                Text(status)
            }
            .onAppear {
                day = target.day
                if let record = target.record {
                    title = record.title
                    content = target.kind == .note ? record.body : record["note"].text
                    activity = record["activity"].text
                    weather = record["weather"].text
                    switch record["temperature"] {
                    case .decimal(let value): temperature = String(value)
                    case .integer(let value): temperature = String(value)
                    default: break
                    }
                    allDay = record["start_time"].text.isEmpty
                    start = QixinDate.parse(record["start_time"].text, as: "HH:mm") ?? Date()
                    UNUserNotificationCenter.current().getPendingNotificationRequests { requests in
                        let enabled = requests.contains { $0.identifier == record.id }
                        Task { @MainActor in reminder = enabled }
                    }
                }
            }
        }
    }

    private func save(delete: Bool = false) async {
        let previous = target.record
        let id = previous?.id ?? CloudRecord.newID()
        let now = QixinDate.timestamp()
        let clean = title.trimmingCharacters(in: .whitespacesAndNewlines)
        let dayKey = QixinDate.day(day)
        if !delete && clean.isEmpty && target.kind != .note { status = "请填写标题。"; return }
        do {
            var data: [String: JSON] = ["created_at": previous?["created_at"] ?? .string(now), "local_date": .string(dayKey)]
            switch target.kind {
            case .task:
                data["title"] = .string(clean)
                data["done"] = previous?["done"] ?? .integer(0)
                data["completed_at"] = previous?["completed_at"] ?? .null
                data["quote_id"] = previous?["quote_id"] ?? .string("")
            case .schedule:
                data["title"] = .string(clean)
                data["start_time"] = .string(allDay ? "" : QixinDate.format(start, as: "HH:mm"))
                data["note"] = .string(content)
            case .mood:
                data["mood"] = .string(clean)
                data["activity"] = .string(activity)
                data["weather"] = .string(weather)
                if !temperature.isEmpty {
                    guard let value = Double(temperature), value.isFinite else { throw QixinError("请填写有效的气温。") }
                    data["temperature"] = .decimal(value)
                } else { data["temperature"] = .null }
                data["note"] = .string(content)
            case .note:
                data["updated_at"] = .string(now)
                data["title"] = .string(clean)
                if let previous, previous.body == content {
                    data["body_json"] = previous["body_json"]
                } else {
                    let encoded = try JSONEncoder().encode([["text": content]])
                    data["body_json"] = .string(String(decoding: encoded, as: UTF8.self))
                }
            }
            try await cloud.change(CloudRecord(id: id, kind: target.kind, revision: previous?.revision ?? 0,
                                                data: delete ? nil : data))
            if target.kind == .schedule {
                do { try await scheduleAlarm(id, title: clean, enabled: reminder && !delete && !allDay) }
                catch { status = error.localizedDescription; reminderFailed = true; return }
            }
            dismiss()
        } catch { status = error.localizedDescription }
    }

    private func scheduleAlarm(_ id: String, title: String, enabled: Bool) async throws {
        let center = UNUserNotificationCenter.current()
        if !enabled { center.removePendingNotificationRequests(withIdentifiers: [id]); return }
        guard try await center.requestAuthorization(options: [.alert, .sound]) else {
            throw QixinError("请在系统设置允许栖心发送通知。")
        }
        var components = Calendar.current.dateComponents([.year, .month, .day], from: day)
        let time = Calendar.current.dateComponents([.hour, .minute], from: start)
        components.hour = time.hour
        components.minute = time.minute
        guard let date = Calendar.current.date(from: components), date > Date() else {
            center.removePendingNotificationRequests(withIdentifiers: [id])
            throw QixinError("提醒时间已过去。")
        }
        let alert = UNMutableNotificationContent()
        alert.title = title
        alert.sound = .default
        try await center.add(UNNotificationRequest(identifier: id, content: alert,
                                                    trigger: UNCalendarNotificationTrigger(dateMatching: components, repeats: false)))
    }
}

@MainActor
struct ToolsView: View {
    @ObservedObject var cloud: CloudModel
    @State private var address = SyncClient.defaultOrigin
    @State private var username = ""
    @State private var password = ""
    @State private var invite = ""
    @State private var register = false
    @AppStorage("qixin-focus-deadline") private var deadline = 0.0
    @State private var focusInterval = 25
    @State private var meal = "午餐"
    @State private var suggestion = ""
    @State private var soundscapes = false
    @State private var campus = false
    @State private var weather = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 15) {
                Text("数据与工具").font(.system(size: 30, weight: .semibold))
                HStack(spacing: 9) {
                    Button { campus = true } label: {
                        Label("学院公告", systemImage: "megaphone").frame(maxWidth: .infinity, minHeight: 44)
                    }.buttonStyle(.bordered)
                    Button { weather = true } label: {
                        Label("天气", systemImage: "cloud.sun").frame(maxWidth: .infinity, minHeight: 44)
                    }.buttonStyle(.bordered)
                }
                VStack(alignment: .leading, spacing: 9) {
                    Text("账号与设备同步").font(.headline)
                    if let session = cloud.session {
                        Text(session.username)
                        Text(session.origin).font(.footnote).foregroundStyle(Palette.secondary)
                        HStack {
                            Button("立即同步") { Task { await cloud.sync() } }.buttonStyle(.borderedProminent)
                            Button("退出账号") { cloud.signOut() }.buttonStyle(.bordered)
                        }.disabled(cloud.working)
                    } else {
                        TextField("同步服务器", text: $address).keyboardType(.URL).textInputAutocapitalization(.never)
                        TextField("用户名", text: $username).textInputAutocapitalization(.never).textContentType(.username)
                        SecureField("密码", text: $password).textContentType(.password)
                        if register { TextField("邀请码", text: $invite).textInputAutocapitalization(.never) }
                        HStack {
                            Button(register ? "注册" : "登录") {
                                Task { await cloud.signIn(origin: address, username: username, password: password, invite: register ? invite : nil)
                                    if cloud.session != nil { password = ""; invite = "" }
                                }
                            }.buttonStyle(.borderedProminent).disabled(cloud.working || username.isEmpty || password.isEmpty)
                            Button(register ? "返回登录" : "用邀请码注册") { register.toggle() }.buttonStyle(.bordered)
                        }
                    }
                    if cloud.working { ProgressView() }
                    if !cloud.status.isEmpty { Text(cloud.status).font(.footnote).foregroundStyle(Palette.secondary) }
                }.textFieldStyle(.roundedBorder).padding(16).frame(maxWidth: .infinity, alignment: .leading).glass()
                VStack(alignment: .leading, spacing: 10) {
                    Text("专注计时").font(.headline)
                    TimelineView(.periodic(from: .now, by: 1)) { context in
                        let remaining = deadline == 0 ? focusInterval * 60 : Int(max(0, ceil(deadline - context.date.timeIntervalSince1970)))
                        Text(String(format: "%02d:%02d", remaining / 60, remaining % 60))
                            .font(.system(size: 42, weight: .light, design: .monospaced))
                    }
                    Stepper("\(focusInterval) 分钟", value: $focusInterval, in: 5...90, step: 5)
                    HStack {
                        Button("开始专注") { deadline = Date().timeIntervalSince1970 + Double(focusInterval * 60) }.buttonStyle(.borderedProminent)
                        Button("重置") { deadline = 0 }.buttonStyle(.bordered)
                    }
                }.padding(16).frame(maxWidth: .infinity, alignment: .leading).glass()
                VStack(alignment: .leading, spacing: 9) {
                    Text("情境歌单").font(.headline)
                    Button("选择情境与播放音景") { soundscapes = true }.buttonStyle(.bordered)
                }.padding(16).frame(maxWidth: .infinity, alignment: .leading).glass()
                VStack(alignment: .leading, spacing: 9) {
                    Text("吃什么").font(.headline)
                    Picker("餐段", selection: $meal) {
                        ForEach(["早餐", "午餐", "晚餐", "夜宵"], id: \.self) { Text($0) }
                    }.pickerStyle(.segmented)
                    if !suggestion.isEmpty { Text(suggestion).font(.title3) }
                    Button("抽一份") {
                        suggestion = AppCatalog.current.meals[meal]?.randomElement() ?? ""
                    }.buttonStyle(.borderedProminent).disabled(AppCatalog.current.meals[meal]?.isEmpty != false)
                }.padding(16).frame(maxWidth: .infinity, alignment: .leading).glass()
                VStack(alignment: .leading, spacing: 9) {
                    Text("近七天心情").font(.headline)
                    let moods = recentMoods
                    if moods.isEmpty {
                        Text("近七天暂无心情记录。").font(.footnote).foregroundStyle(Palette.secondary)
                    }
                    ForEach(moods, id: \.key) { entry in
                        HStack { Text(entry.key); Spacer(); Text("\(entry.value) 次").foregroundStyle(Palette.secondary) }
                    }
                }.padding(16).frame(maxWidth: .infinity, alignment: .leading).glass()
            }.padding(.horizontal, 17).padding(.vertical, 10)
        }
        .sheet(isPresented: $soundscapes) { SoundscapeView() }
        .sheet(isPresented: $campus) { AnnouncementsView() }
        .sheet(isPresented: $weather) { WeatherView() }
        .onChange(of: meal) { _, _ in suggestion = "" }
    }

    private var recentMoods: [(key: String, value: Int)] {
        let today = Date()
        let earliest = QixinDate.day(Calendar.current.date(byAdding: .day, value: -6, to: today) ?? today)
        let latest = QixinDate.day(today)
        let records = cloud.records.values.filter { $0.kind == .mood && $0.day >= earliest && $0.day <= latest }
        return Dictionary(grouping: records, by: \.title).mapValues(\.count).sorted { lhs, rhs in
            lhs.value == rhs.value ? lhs.key < rhs.key : lhs.value > rhs.value
        }
    }
}

@MainActor
struct SoundscapeView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var mood = "不限"
    @State private var activity = "不限"
    @State private var weather = "不限"
    @State private var time = "不限"
    @State private var player: AVAudioPlayer?
    @State private var playing: String?
    @State private var error = ""
    private let tracks = AppCatalog.current.tracks

    var body: some View {
        NavigationStack {
            List {
                Section("当前情境") {
                    filter("心情", value: $mood, options: tracks.flatMap(\.moods))
                    filter("活动", value: $activity, options: tracks.flatMap(\.activities))
                    filter("天气", value: $weather, options: tracks.flatMap(\.weathers))
                    filter("时段", value: $time, options: tracks.flatMap(\.times))
                }
                if !error.isEmpty { Text(error).font(.footnote) }
                Section("推荐音景") {
                    ForEach(ranked.prefix(3)) { track in
                        VStack(alignment: .leading, spacing: 7) {
                            Text(track.title).font(.headline)
                            Text(track.subtitle).font(.caption)
                            if track.audio != nil {
                                Button(playing == track.id ? "停止播放" : "试听音景") { play(track) }.buttonStyle(.bordered)
                            }
                            ForEach(track.playlists, id: \.label) { item in
                                Link("\(item.platform) · \(item.label)", destination: item.url).font(.footnote)
                            }
                        }.padding(.vertical, 5)
                    }
                }
            }
            .navigationTitle("情境歌单").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("完成") { dismiss() } } }
        }.onDisappear { player?.stop() }
    }

    private func filter(_ label: String, value: Binding<String>, options: [String]) -> some View {
        Picker(label, selection: value) {
            ForEach(["不限"] + Array(Set(options)).sorted(), id: \.self) { Text($0) }
        }
    }

    private var ranked: [Soundscape] {
        func score(_ track: Soundscape) -> Int {
            [(mood, track.moods), (activity, track.activities), (weather, track.weathers), (time, track.times)]
                .filter { $0.1.contains($0.0) }.count
        }
        return tracks.sorted { score($0) == score($1) ? $0.id < $1.id : score($0) > score($1) }
    }

    private func play(_ track: Soundscape) {
        player?.stop()
        if playing == track.id { playing = nil; return }
        playing = nil
        do {
            guard let audio = track.audio else { return }
            let filename = (audio as NSString).lastPathComponent
            guard let url = Bundle.main.url(forResource: filename, withExtension: nil, subdirectory: "audio") else {
                throw QixinError("找不到这段音景。")
            }
            let next = try AVAudioPlayer(contentsOf: url)
            next.numberOfLoops = -1
            guard next.play() else { throw QixinError("无法播放音景。") }
            player = next
            playing = track.id
            error = ""
        } catch { self.error = error.localizedDescription }
    }
}
