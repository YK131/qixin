# 栖心 Android

Android 8.0 及以上。原生应用使用湖面晨雾背景、按遮挡位置采样的模糊图层与半透明卡片。

- 今日页显示与桌面一致的每日一签，支持换签。
- 日历提供月视图和周视图。支持待办、日程、心情与富文本随笔的增删改及设备同步。
- 工具页有情境歌单和原创音景、学院公告、日程和报名通知、吃什么转盘、专注计时、情绪周报和天气。
- 设置中可以登录、注册、同步、调整阅读字号或配置天气坐标。未登录时仍可使用引文和公共工具。
- 手机使用应用内的界面和系统通知。全局热键、Windows 桌宠、悬浮窗和漂流岛保留在电脑端。安卓周报由本机记录生成。

首次注册需要部署方提供的邀请码。使用已有账号登录时无需邀请码。待办、日程、心情与随笔需要登录才能保存到云端。账号和手机提醒设置各自保存在对应位置。

[下载签名 APK 与漂流岛 Windows 更新包](https://github.com/YK131/qixin/releases/tag/v0.2.0)

## 构建

准备 Android API 36 平台包、Build Tools 36、JDK 及 Python 3。在 PowerShell 运行 build.ps1，通过参数提供 Jdk、BuildTools、AndroidJar、Python、WorkDir、Apk、Keystore 和 PasswordFile。SyncUrl 可预填账号服务器的 HTTPS 根地址。保管签名密钥，以便后续 APK 可覆盖安装。

可运行 tools/export_catalog.py 从桌面版更新引文、曲库、心情和菜谱。如需重新合成原有音景，添加 --audio。屏幕背景用内置 imagegen 生成，内容为暖白晨雾下的鼠尾草绿湖泊与远山，供原生毛玻璃层采样。图片位于 app/src/main/assets/lake_dawn.png。
