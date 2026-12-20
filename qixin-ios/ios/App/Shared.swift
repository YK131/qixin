import ActivityKit
import Foundation

@available(iOS 16.2, *)
struct QixinTimer: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        let start: Date
        let end: Date
    }
    let title: String
}

struct CardSummary: Codable {
    let day: String
    let lessons: [String]
    let weather: String
    let glow: String
    let pending: Int

    static var file: URL? {
        guard let group = Bundle.main.object(forInfoDictionaryKey: "QixinGroup") as? String else { return nil }
        return FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)?
            .appendingPathComponent("day.json")
    }
}
