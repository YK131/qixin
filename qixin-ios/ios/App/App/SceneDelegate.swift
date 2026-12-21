import UIKit
import Capacitor

class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }

        window = UIWindow(windowScene: windowScene)
        window?.rootViewController = QixinController()
        window?.makeKeyAndVisible()

        SceneDelegateProxy.shared.scene(scene, willConnectTo: session, options: connectionOptions)
    }

    func scene(_ scene: UIScene, openURLContexts URLContexts: Set<UIOpenURLContext>) {
        SceneDelegateProxy.shared.scene(scene, openURLContexts: URLContexts)
    }

    func scene(_ scene: UIScene, continue userActivity: NSUserActivity) {
        SceneDelegateProxy.shared.scene(scene, continue: userActivity)
    }
}

import ActivityKit
import WidgetKit

final class QixinController: CAPBridgeViewController {
    override func capacitorDidLoad() {
        bridge?.registerPluginInstance(QixinCards())
    }
}

@objc(QixinCards)
final class QixinCards: CAPPlugin, CAPBridgedPlugin {
    let identifier = "QixinCards"
    let jsName = "QixinCards"
    let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "campusAlerts", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "snapshot", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "timer", returnType: CAPPluginReturnPromise)
    ]

    @objc func campusAlerts(_ call: CAPPluginCall) {
        Task { @MainActor in
            do {
                if let enabled = call.getBool("enabled") { try await CampusRefresh.configure(enabled) }
                call.resolve(["enabled": CampusRefresh.enabled, "status": CampusRefresh.status])
            } catch { call.reject(error.localizedDescription) }
        }
    }

    @objc func snapshot(_ call: CAPPluginCall) {
        guard let file = CardSummary.file else {
            call.reject("未配置 App Group")
            return
        }
        do {
            if let text = call.getString("value") {
                let data = Data(text.utf8)
                _ = try JSONDecoder().decode(CardSummary.self, from: data)
                if (try? Data(contentsOf: file)) == data { call.resolve(); return }
                try data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            } else if FileManager.default.fileExists(atPath: file.path) {
                try FileManager.default.removeItem(at: file)
            } else { call.resolve(); return }
            WidgetCenter.shared.reloadAllTimelines()
            call.resolve()
        } catch { call.reject("无法保存桌面摘要") }
    }

    @objc func timer(_ call: CAPPluginCall) {
        guard #available(iOS 17.0, *) else { call.resolve(); return }
        let end = Date(timeIntervalSince1970: (call.getDouble("until") ?? 0) / 1000)
        let title = call.getString("title") ?? "专注"
        Task { @MainActor in
            for activity in Activity<QixinTimer>.activities {
                if activity.content.state.end == end && end > Date() { call.resolve(); return }
                await activity.end(nil, dismissalPolicy: .immediate)
            }
            let start = Date()
            if end > start && ActivityAuthorizationInfo().areActivitiesEnabled {
                let state = QixinTimer.ContentState(start: start, end: end)
                do {
                    _ = try Activity.request(attributes: QixinTimer(title: title),
                        content: ActivityContent(state: state, staleDate: end), pushType: nil)
                } catch { call.reject("此设备未能启动实时活动"); return }
            }
            call.resolve()
        }
    }
}
