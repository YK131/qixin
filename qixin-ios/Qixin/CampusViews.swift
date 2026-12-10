import SwiftUI

private let collegeHome = URL(string: "https://wjx.seu.edu.cn/")!

struct Announcement: Codable, Identifiable {
    let key: String
    let title: String
    let kind: String
    let published: String
    let url: String
    let summary: String?
    let whenText: String?
    let place: String?
    let signupText: String?
    let signupURL: String?

    var id: String { key }

    enum CodingKeys: String, CodingKey {
        case key, title, kind, published, url, summary, place
        case whenText = "when_text", signupText = "signup_text", signupURL = "signup_url"
    }

    var details: [String] {
        [whenText, place, signupText, summary].compactMap { $0 }.filter { !$0.isEmpty }
    }

    func officialURL(_ address: String?) -> URL? {
        guard let address, let parts = URLComponents(string: address), parts.scheme == "https",
              parts.user == nil, parts.password == nil, parts.port == nil || parts.port == 443,
              let host = parts.host, ["wjx.seu.edu.cn", "mp.weixin.qq.com"].contains(host.lowercased()) else { return nil }
        return parts.url
    }
}

struct AnnouncementFeed: Codable {
    let live: Bool
    let fetchedAt: String?
    let items: [Announcement]
    let source: String?

    enum CodingKeys: String, CodingKey {
        case live, items, source
        case fetchedAt = "fetched_at"
    }
}

@MainActor
struct AnnouncementsView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var feed: AnnouncementFeed?
    @State private var filter = ""
    @State private var loading = false
    @State private var cached = false
    @State private var failure = ""
    private let local = appFiles("PublicFeeds")
    private let origin = URL(string: "https://preview-f2901bc77300b2a4745dfd8e.page.iflink.tech/api/news")!

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Link("打开学院官网", destination: collegeHome)
                    if loading { ProgressView("正在同步公告…") }
                    if feed?.source == "college" { Text("来自学院官网首页").font(.footnote) }
                    if let fetched = feed?.fetchedAt {
                        let date = try? Date.ISO8601FormatStyle().parse(fetched)
                        Text("\(cached ? "缓存" : "更新") · \(date?.formatted() ?? fetched)").font(.footnote)
                    }
                    if !failure.isEmpty { Text(failure).font(.footnote); Button("重试") { Task { await refresh() } } }
                } header: {
                    Text("东南大学吴健雄学院")
                }
                if let feed {
                    ForEach(feed.items.filter(matches)) { item in
                        VStack(alignment: .leading, spacing: 8) {
                            Text(item.title).font(.headline)
                            Text([item.kind, item.published].filter { !$0.isEmpty }.joined(separator: " · "))
                                .font(.caption).foregroundStyle(Palette.secondary)
                            ForEach(Array(item.details.enumerated()), id: \.offset) { entry in
                                Text(entry.element).font(.subheadline).textSelection(.enabled)
                            }
                            if let url = item.officialURL(item.url) { Link("打开原文", destination: url) }
                            if let url = item.officialURL(item.signupURL), url.absoluteString != item.url {
                                Link("打开报名链接", destination: url)
                            }
                        }.padding(.vertical, 5)
                    }
                }
            }
            .searchable(text: $filter, prompt: "搜索公告")
            .refreshable { await refresh() }
            .navigationTitle("学院公告").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("完成") { dismiss() } } }
            .task {
                if let previous = try? local.load(AnnouncementFeed.self, "announcements.json") {
                    feed = previous
                    cached = true
                }
                await refresh()
            }
        }
    }

    private func matches(_ item: Announcement) -> Bool {
        let query = filter.trimmingCharacters(in: .whitespacesAndNewlines)
        return query.isEmpty || ([item.title, item.kind] + item.details).contains { $0.localizedCaseInsensitiveContains(query) }
    }

    private func decode(_ payload: JSON) throws -> AnnouncementFeed {
        let result = try JSONDecoder().decode(AnnouncementFeed.self, from: JSONEncoder().encode(payload))
        guard result.live, !result.items.isEmpty else { throw QixinError("当前没有可显示的公告。") }
        return result
    }

    private func refresh() async {
        guard !loading else { return }
        loading = true
        failure = ""
        defer { loading = false }
        do {
            let current: AnnouncementFeed
            do {
                current = try decode(await WebClient().request(origin))
            } catch {
                try Task.checkCancellation()
                current = try await officialFeed()
            }
            try Task.checkCancellation()
            feed = current
            cached = false
            try? local.save(current, "announcements.json")
        } catch is CancellationError {
        } catch {
            cached = feed != nil
            failure = cached ? "暂时无法刷新，当前显示上次同步的公告。" : "公告服务暂不可用，可以从学院官网查看原文。"
        }
    }

    private func officialFeed() async throws -> AnnouncementFeed {
        var request = URLRequest(url: collegeHome, timeoutInterval: 15)
        request.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let reply = response as? HTTPURLResponse, reply.statusCode == 200,
              reply.url?.host == collegeHome.host, data.count <= 2 * 1024 * 1024,
              let html = String(data: data, encoding: .utf8) else { throw QixinError("学院官网暂不可用。") }
        let anchors = try NSRegularExpression(pattern: #"<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a\s*>"#,
                                              options: [.caseInsensitive, .dotMatchesLineSeparators])
        let dated = try NSRegularExpression(pattern: #"^(\d{4})(?:-|\s+)(\d{2})-(\d{2})\s+(.+)$"#)
        var entries: [Announcement] = []
        var seen = Set<URL>()
        let range = NSRange(html.startIndex..., in: html)
        anchors.enumerateMatches(in: html, range: range) { match, _, stop in
            guard let match, let target = Range(match.range(at: 1), in: html),
                  let content = Range(match.range(at: 2), in: html) else { return }
            let href = plainHTML(String(html[target]))
            guard let url = URL(string: href, relativeTo: collegeHome)?.absoluteURL,
                  url.scheme == "https", url.host == collegeHome.host, url.user == nil, url.password == nil else { return }
            let text = plainHTML(String(html[content]))
            guard let parts = dated.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
                  let titleRange = Range(parts.range(at: 4), in: text) else { return }
            let title = String(text[titleRange])
            let categories = ["通知", "公告", "公示", "讲座", "导师交流", "报名"]
            guard let kind = categories.first(where: { title.contains($0) }), seen.insert(url).inserted else { return }
            let date = (1...3).compactMap { n in Range(parts.range(at: n), in: text).map { String(text[$0]) } }.joined(separator: "-")
            entries.append(Announcement(key: url.absoluteString, title: title, kind: kind, published: date,
                                        url: url.absoluteString, summary: nil, whenText: nil, place: nil,
                                        signupText: nil, signupURL: nil))
            if entries.count == 40 { stop.pointee = true }
        }
        guard !entries.isEmpty else { throw QixinError("学院官网暂无可识别的公告。") }
        return AnnouncementFeed(live: true, fetchedAt: Date().ISO8601Format(),
                                items: entries.sorted { $0.published > $1.published }, source: "college")
    }

    private func plainHTML(_ value: String) -> String {
        value.replacingOccurrences(of: "<[^>]+>", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "&amp;", with: "&").replacingOccurrences(of: "&nbsp;", with: " ")
            .replacingOccurrences(of: "&quot;", with: "\"").replacingOccurrences(of: "&#39;", with: "'")
            .split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }
}

struct Forecast: Decodable {
    struct Current: Decodable {
        let time: String
        let temperature2m: Double?
        let apparentTemperature: Double?
        let relativeHumidity2m: Double?
        let weatherCode: Int?
        let windSpeed10m: Double?
        enum CodingKeys: String, CodingKey {
            case time, temperature2m = "temperature_2m", apparentTemperature = "apparent_temperature"
            case relativeHumidity2m = "relative_humidity_2m", weatherCode = "weather_code", windSpeed10m = "wind_speed_10m"
        }
    }
    struct Daily: Decodable {
        let time: [String]
        let weatherCode: [Int?]
        let temperature2mMax: [Double?]
        let temperature2mMin: [Double?]
        let precipitationProbabilityMax: [Double?]
        enum CodingKeys: String, CodingKey {
            case time, weatherCode = "weather_code", temperature2mMax = "temperature_2m_max"
            case temperature2mMin = "temperature_2m_min", precipitationProbabilityMax = "precipitation_probability_max"
        }
    }

    let current: Current
    let daily: Daily

    static func decode(_ payload: JSON) throws -> Forecast {
        let decoder = JSONDecoder()
        let result = try decoder.decode(Forecast.self, from: JSONEncoder().encode(payload))
        let days = result.daily
        guard !days.time.isEmpty, [days.weatherCode.count, days.temperature2mMax.count,
                                   days.temperature2mMin.count, days.precipitationProbabilityMax.count]
            .allSatisfy({ $0 == days.time.count }) else { throw QixinError("天气预报数据不完整。") }
        return result
    }

    static func address(_ latitude: Double, _ longitude: Double) -> URL {
        var endpoint = URLComponents()
        endpoint.scheme = "https"
        endpoint.host = "api.open-meteo.com"
        endpoint.path = "/v1/forecast"
        endpoint.queryItems = [
            URLQueryItem(name: "latitude", value: String(latitude)),
            URLQueryItem(name: "longitude", value: String(longitude)),
            URLQueryItem(name: "current", value: "temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m"),
            URLQueryItem(name: "daily", value: "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"),
            URLQueryItem(name: "timezone", value: "auto"),
            URLQueryItem(name: "forecast_days", value: "7")
        ]
        return endpoint.url!
    }

    static func condition(_ code: Int?) -> String {
        switch code {
        case 0: return "晴"
        case 1, 2: return "多云"
        case 3: return "阴"
        case 45, 48: return "雾"
        case 51, 53, 55, 56, 57: return "毛毛雨"
        case 61, 63, 65, 66, 67: return "雨"
        case 71, 73, 75, 77, 85, 86: return "雪"
        case 80, 81, 82: return "阵雨"
        case 95, 96, 99: return "雷阵雨"
        default: return "未知"
        }
    }
}

@MainActor
struct WeatherView: View {
    @Environment(\.dismiss) private var dismiss
    @AppStorage("qixin-weather-city") private var city = "南京"
    @AppStorage("qixin-weather-latitude") private var latitude = 32.0603
    @AppStorage("qixin-weather-longitude") private var longitude = 118.7969
    @State private var forecast: Forecast?
    @State private var loading = false
    @State private var failure = ""
    @State private var settings = false
    @State private var place = ""
    @State private var lat = ""
    @State private var lon = ""
    @State private var invalid = ""
    @State private var requestID = UUID()

    var body: some View {
        NavigationStack {
            List {
                Section(city) {
                    if let current = forecast?.current {
                        HStack {
                            VStack(alignment: .leading) {
                                Text(degrees(current.temperature2m)).font(.system(size: 38, weight: .light))
                                Text(Forecast.condition(current.weatherCode)).foregroundStyle(Palette.secondary)
                            }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 5) {
                                Text("体感 \(degrees(current.apparentTemperature))")
                                Text("湿度 \(number(current.relativeHumidity2m, unit: "%"))")
                                Text("风速 \(number(current.windSpeed10m, unit: " km/h"))")
                            }.font(.footnote)
                        }
                        Text("观测时间 \(current.time.replacingOccurrences(of: "T", with: " "))").font(.caption)
                    }
                    if loading { ProgressView("正在更新天气…") }
                    if !failure.isEmpty { Text(failure).font(.footnote); Button("重试") { Task { await refresh() } } }
                }
                if let days = forecast?.daily {
                    Section("未来七天") {
                        ForEach(days.time.indices, id: \.self) { i in
                            HStack {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(String(days.time[i].suffix(5)))
                                    Text(Forecast.condition(days.weatherCode[i])).font(.caption).foregroundStyle(Palette.secondary)
                                }
                                Spacer()
                                Text(number(days.precipitationProbabilityMax[i], unit: "%")).font(.caption)
                                    .accessibilityLabel("降水概率 \(number(days.precipitationProbabilityMax[i], unit: "%"))")
                                Text("\(degrees(days.temperature2mMin[i])) / \(degrees(days.temperature2mMax[i]))")
                                    .font(.subheadline.monospacedDigit())
                            }
                        }
                    }
                }
                Section { Link("天气数据由 Open-Meteo 提供", destination: URL(string: "https://open-meteo.com/")!) }
            }
            .refreshable { await refresh() }
            .navigationTitle("天气").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("完成") { dismiss() } }
                ToolbarItem(placement: .primaryAction) { Button("更改城市") { editLocation() } }
            }
            .sheet(isPresented: $settings) { locationSheet }
            .task(id: requestID) { await refresh() }
        }
    }

    private var locationSheet: some View {
        NavigationStack {
            Form {
                TextField("城市", text: $place)
                TextField("纬度", text: $lat).keyboardType(.numbersAndPunctuation)
                TextField("经度", text: $lon).keyboardType(.numbersAndPunctuation)
                if !invalid.isEmpty { Text(invalid).font(.footnote).foregroundStyle(Palette.secondary) }
            }
            .navigationTitle("天气地点").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { settings = false } }
                ToolbarItem(placement: .confirmationAction) { Button("保存") { saveLocation() } }
            }
        }
    }

    private func editLocation() {
        place = city
        lat = String(latitude)
        lon = String(longitude)
        invalid = ""
        settings = true
    }

    private func saveLocation() {
        let name = place.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty, let x = Double(lat.trimmingCharacters(in: .whitespacesAndNewlines)),
              let y = Double(lon.trimmingCharacters(in: .whitespacesAndNewlines)),
              x.isFinite, y.isFinite, abs(x) <= 90, abs(y) <= 180 else {
            invalid = "请填写城市和有效的十进制经纬度。"
            return
        }
        city = name
        latitude = x
        longitude = y
        forecast = nil
        requestID = UUID()
        settings = false
    }

    private func refresh() async {
        let id = requestID
        loading = true
        failure = ""
        defer { if requestID == id { loading = false } }
        do {
            let payload = try await WebClient().request(Forecast.address(latitude, longitude))
            try Task.checkCancellation()
            guard requestID == id else { return }
            forecast = try Forecast.decode(payload)
        } catch is CancellationError {
        } catch {
            guard requestID == id else { return }
            failure = forecast == nil ? "天气暂不可用，请稍后重试。" : "暂时无法更新，当前显示上次取得的数据。"
        }
    }

    private func number(_ number: Double?, unit: String) -> String {
        guard let number else { return "—" }
        return number.formatted(.number.precision(.fractionLength(0))) + unit
    }

    private func degrees(_ temperature: Double?) -> String { number(temperature, unit: "°") }
}
