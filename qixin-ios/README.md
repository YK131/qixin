# 栖心 iOS 0.9.0

栖心的原生 SwiftUI 工程，目标系统为 iOS 17 及以上。界面沿用白色毛玻璃、浅色湖景和栖心配色。

## 已移植

- AI 多轮对话、固定输入栏、本机历史会话和文字草稿。重新打开可恢复上次会话，支持新建和切换。
- HTTPS API 设置、获取模型、PDF／图片／文本附件和文件工作区。工作区可以处理、编辑、保存和导出文件。
- 栖心原账号登录、邀请码注册和双向同步。支持待办、日程、心情和随笔，预填目前的栖心同步服务。AI 对话和工作区保存在本机。
- 好友邀请、私聊、时间表共享和取消共享。通过原账号服务器与其他客户端互通。
- 今日一签、月历／周历、日程通知、专注计时、情境歌单、吃什么和近七天心情统计。

- 「工具 → 学院公告」可查看、搜索吴健雄学院公告和打开原文。云接口不可用时会读取官网首页的公开条目；两种来源均不可用时可回看本机缓存。
- 「工具 → 天气」显示当前气温、体感、湿度、风速和七日预报。默认南京，可手工更改城市名和经纬度。

安卓版的自定义壁纸、年历／日历单日布局、随笔富文本编辑器和 Word `.docx` 正文提取尚待移植。iOS 可读取已有随笔正文，保存正文未修改的随笔时会保留原富文本。

## 在 Xcode 中运行

1. 在 Mac 上解压并打开 `Qixin.xcodeproj`，选择 `Qixin` scheme 和 iPhone 模拟器。
2. 点击运行。使用真机时，在目标的「Signing & Capabilities」选择你的 Team。若 `cn.qixin.ios` 已被占用，改用自己的唯一 Bundle ID。
3. 用原栖心账号登录以同步云端记录。在「AI → API 设置」填写你的 API 地址、模型和密钥。密钥保存在系统钥匙串中。

也可在工程目录执行模拟器构建：

```sh
xcodebuild -project Qixin.xcodeproj -scheme Qixin \
  -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

## Windows 上的个人安装

GitHub Actions 的 macOS 构建可生成面向 arm64 iPhone 的未签名 IPA。个人测试时，可以在自己的 Windows 和 iPhone 上初始化 AltStore Classic，然后在 iPhone 的 AltStore → My Apps →「＋」里选择 IPA，用自己的 Apple 账户完成签名。免费账号签名通常每 7 天刷新一次。Apple 账户的密码和验证码请仅在设备上的签名工具输入。
