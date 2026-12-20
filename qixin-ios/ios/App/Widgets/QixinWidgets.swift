import Foundation
import SwiftUI
import WidgetKit
import ActivityKit

struct Entry: TimelineEntry {
    var date: Date
    var card: CardSummary? = nil
}

struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> Entry { Entry(date: .now) }
    func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) {
        completion(read())
    }
    private func read() -> Entry {
        guard let file = CardSummary.file, let data = try? Data(contentsOf: file),
              let summary = try? JSONDecoder().decode(CardSummary.self, from: data) else { return Entry(date: .now) }
        return Entry(date: .now, card: summary)
    }
    func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        let tomorrow = Calendar.current.startOfDay(for: .now.addingTimeInterval(86400))
        completion(Timeline(entries: [read()], policy: .after(tomorrow)))
    }
}

struct DayCard: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "cn.qixin.day", provider: Provider()) { entry in
            VStack(alignment: .leading, spacing: 7) {
                Label("栖心 · 今日", systemImage: "leaf.fill").font(.headline)
                if let card = entry.card, card.day == today(entry.date) {
                    Text(card.lessons.first ?? "今日无课").bold().lineLimit(2)
                    Text("课程 \(card.lessons.count)  ·  待办 \(card.pending)").font(.caption)
                    Text(card.weather).font(.caption).lineLimit(1)
                    if !card.glow.isEmpty { Text(card.glow).font(.caption2).lineLimit(1) }
                } else {
                    Text("打开栖心，在工具中开启或刷新桌面摘要。").font(.caption)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(.white)
            .containerBackground(for: .widget) {
                LinearGradient(colors: [Color(red: 0.12, green: 0.31, blue: 0.28), .teal], startPoint: .topLeading, endPoint: .bottomTrailing)
            }
        }
        .configurationDisplayName("栖心今日")
        .description("最近更新的课程、待办数量和天气")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
    private func today(_ date: Date) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: date)
    }
}

struct TimerCard: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: QixinTimer.self) { context in
            HStack {
                Label(context.attributes.title, systemImage: "timer")
                Spacer()
                if context.isStale { Text("计时结束") }
                else { Text(timerInterval: context.state.start...context.state.end, countsDown: true).monospacedDigit().frame(width: 110) }
            }.padding()
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Label(context.attributes.title, systemImage: "timer") }
                DynamicIslandExpandedRegion(.trailing) {
                    Text(timerInterval: context.state.start...context.state.end, countsDown: true).monospacedDigit().frame(width: 98)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    ProgressView(timerInterval: context.state.start...context.state.end, countsDown: false).tint(.mint)
                }
            } compactLeading: {
                Image(systemName: "leaf.fill").foregroundStyle(.mint)
            } compactTrailing: {
                Text(timerInterval: context.state.start...context.state.end, countsDown: true).monospacedDigit().frame(width: 62)
            } minimal: {
                Image(systemName: "timer")
            }
        }
    }
}

@main
struct QixinWidgets: WidgetBundle {
    var body: some Widget { DayCard(); TimerCard() }
}
