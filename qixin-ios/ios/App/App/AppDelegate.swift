import UIKit
import Capacitor

@UIApplicationMain
class AppDelegate: UIResponder, UIApplicationDelegate {

    var window: UIWindow?

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        CampusRefresh.register()
        return true
    }

    func applicationWillResignActive(_ application: UIApplication) {
        // Sent when the application is about to move from active to inactive state. This can occur for certain types of temporary interruptions (such as an incoming phone call or SMS message) or when the user quits the application and it begins the transition to the background state.
        // Use this method to pause ongoing tasks, disable timers, and invalidate graphics rendering callbacks. Games should use this method to pause the game.
    }

    func applicationDidEnterBackground(_ application: UIApplication) {
        // Use this method to release shared resources, save user data, invalidate timers, and store enough application state information to restore your application to its current state in case it is terminated later.
        // If your application supports background execution, this method is called instead of applicationWillTerminate: when the user quits.
    }

    func applicationWillEnterForeground(_ application: UIApplication) {
        // Called as part of the transition from the background to the active state; here you can undo many of the changes made on entering the background.
    }

    func applicationDidBecomeActive(_ application: UIApplication) {
        // Restart any tasks that were paused (or not yet started) while the application was inactive. If the application was previously in the background, optionally refresh the user interface.
    }

    func applicationWillTerminate(_ application: UIApplication) {
        // Called when the application is about to terminate. Save data if appropriate. See also applicationDidEnterBackground:.
    }

    func application(_ application: UIApplication,
                     configurationForConnecting connectingSceneSession: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let config = UISceneConfiguration(name: "Default Configuration",
                                          sessionRole: connectingSceneSession.role)
        config.delegateClass = SceneDelegate.self
        return config
    }
}

import BackgroundTasks
import UserNotifications

@MainActor
enum CampusRefresh {
    static let id = "cn.qixin.campus.refresh"
    static let prefs = UserDefaults.standard
    static var enabled: Bool { prefs.bool(forKey: id) }
    static var status: String { prefs.string(forKey: id+".status") ?? "" }
    static var initial: Task<Void, Never>?
    static let sources = ["cbxx","kwyxjz","xyfdjz","jsxm","jwxx","tzgg"]
    static let filters = ["讲座|讲堂|报告会|论坛","讲座|讲堂|报告会|论坛","讲座|讲堂|报告会|论坛","赛|比拼","选课|补选|退选|改选|选修|停开|重修|预选|课容量|课程调整|考试|补考|缓考|考核|考场|考务|准考证|查分|成绩复核|考级","."]
    static func register() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: id, using: .main) { task in
            Task { @MainActor in
                guard enabled else { task.setTaskCompleted(success: true); return }
                try? schedule()
                let work = Task { await check() }
                task.expirationHandler = { work.cancel() }
                let ok = await work.value
                task.setTaskCompleted(success: ok)
            }
        }
        if enabled { try? schedule() }
    }
    static func schedule() throws {
        let request = BGAppRefreshTaskRequest(identifier: id)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 1800)
        try BGTaskScheduler.shared.submit(request)
    }
    static func configure(_ on: Bool) async throws {
        initial?.cancel()
        let center = UNUserNotificationCenter.current()
        if on {
            guard try await center.requestAuthorization(options: [.alert,.sound]) else {
                throw NSError(domain:id, code:1,userInfo:[NSLocalizedDescriptionKey:"请在系统设置中允许栖心发送通知"])
            }
            try schedule()
        } else {
            BGTaskScheduler.shared.cancel(taskRequestWithIdentifier:id)
            center.removePendingNotificationRequests(withIdentifiers:[id])
            center.removeDeliveredNotifications(withIdentifiers:[id])
        }
        prefs.set(on,forKey:id)
        for key in sources { prefs.removeObject(forKey:id+"."+key) }
        prefs.set(on ? "正在建立基线" : "", forKey:id+".status")
        if on { initial = Task { _ = await check() } }
    }
    nonisolated static func read(_ key:String, _ pattern:String) async -> [(String,String)] {
        let college = key == "tzgg"
        let host = college ? "wjx" : "jwc"
        guard let url = URL(string:"https://"+host+".seu.edu.cn/"+key+"/list.htm") else { return [] }
        var request = URLRequest(url:url, cachePolicy:.reloadIgnoringLocalCacheData, timeoutInterval:12)
        request.setValue("Mozilla/5.0",forHTTPHeaderField:"User-Agent")
        guard let (data,response) = try? await URLSession.shared.data(for:request),
              (response as? HTTPURLResponse)?.statusCode == 200, response.url?.host == url.host,
              data.count < 2097152, let html = String(data:data,encoding:.utf8) else { return [] }
        func capture(_ block:String,_ regex:String) -> String? {
            guard let re = try? NSRegularExpression(pattern:regex),
                let m = re.firstMatch(in:block,range:NSRange(block.startIndex...,in:block)),
                let r = Range(m.range(at:1),in:block) else { return nil }
            return String(block[r])
        }
        var rows:[(String,String)] = []
        for block in html.components(separatedBy:college ? "<li" : "class=\"news-item-title\"").dropFirst() {
            guard let href = capture(block,#"<a\s+href=['"]([^'"]+)['"]"#),
                  let title = capture(block,college ? #"class="news_title[^"]*">([^<]+)"# : #" title=['"]([^'"]+)['"]"#),
                  let link = URL(string:href,relativeTo:url)?.absoluteURL,link.scheme=="https",
                  [url.host,"mp.weixin.qq.com"].contains(link.host) else { continue }
            rows.append((link.absoluteString,title.range(of:pattern,options:.regularExpression) == nil ? "" : title))
        }
        return rows
    }
    static func check() async -> Bool {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        guard enabled, settings.authorizationStatus == .authorized else { return false }
        var results = [String:[(String,String)]]()
        await withTaskGroup(of:(String,[(String,String)]).self) { group in
            for (key,pattern) in zip(sources,filters) {
                group.addTask { (key,await read(key,pattern)) }
            }
            for await (key,rows) in group where !rows.isEmpty { results[key] = rows }
        }
        guard enabled,!Task.isCancelled else { return false }
        var updates = [String:[String]](), fresh = [String:String]()
        for (key,rows) in results {
            let name = id+"."+key
            let old = prefs.stringArray(forKey:name) ?? []
            let seen = Set(old)
            for (url,title) in rows where !old.isEmpty && !seen.contains(url) && !title.isEmpty { fresh[url] = title }
            updates[name] = Array((rows.map{$0.0}+old.filter{ s in !rows.contains{$0.0 == s} }).prefix(300))
        }
        if let title = fresh.values.first {
            let content = UNMutableNotificationContent()
            content.title = "校园通知 · 新增 \(fresh.count) 条"
            content.body = title+" · 工具 → 校园通知"
            content.sound = .default
            do { try await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier:id,content:content,trigger:nil)) }
            catch { return false }
        }
        guard enabled,!Task.isCancelled else { return false }
        for (key,urls) in updates { prefs.set(urls,forKey:key) }
        prefs.set("上次检查 "+Date().formatted()+" · 成功 \(results.count)/6",forKey:id+".status")
        return !results.isEmpty
    }
}
