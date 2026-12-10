# 栖心 iOS 0.8.0

栖心的原生 SwiftUI 工程，目标系统为 iOS 17 及以上。界面沿用白色毛玻璃、浅色湖景和栖心配色。

## 已移植

- AI 多轮对话、固定输入栏、本机历史会话和文字草稿。重新打开可恢复上次会话，支持新建和切换。
- HTTPS API 设置、获取模型、PDF／图片／文本附件和文件工作区。工作区可以处理、编辑、保存和导出文件。
- 栖心原账号登录、邀请码注册和双向同步。支持待办、日程、心情和随笔，预填目前的栖心同步服务。AI 对话和工作区保存在本机。
- 好友邀请、私聊、时间表共享和取消共享。通过原账号服务器与其他客户端互通。
- 今日一签、月历／周历、日程通知、专注计时、情境歌单、吃什么和近七天心情统计。

安卓版的学院公告、独立天气页、自定义壁纸、年历／日历单日布局、随笔富文本编辑器和 Word `.docx` 正文提取尚待移植。iOS 可读取已有随笔正文，保存正文未修改的随笔时会保留原富文本。

## 在 Xcode 中运行

1. 在 Mac 上解压并打开 `Qixin.xcodeproj`，选择 `Qixin` scheme 和 iPhone 模拟器。
2. 点击运行。使用真机时，在目标的「Signing & Capabilities」选择你的 Team。若 `cn.qixin.ios` 已被占用，改用自己的唯一 Bundle ID。
3. 用原栖心账号登录以同步云端记录。在「AI → API 设置」填写你的 API 地址、模型和密钥。密钥保存在系统钥匙串中。

也可在工程目录执行模拟器构建：

```sh
xcodebuild -project Qixin.xcodeproj -scheme Qixin \
  -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

当前交付为 Xcode 源码工程。Windows 上进行了 Swift 语法、Xcode 工程结构、资源引用和现有服务端协议检查。模拟器编译、签名和真机测试需要在 Mac 上完成。
