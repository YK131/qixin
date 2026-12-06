# 栖心账号与设备同步

## 登录和同步

- 电脑运行正式版 `run.bat`，进入「数据与设置 → 连接与智能 → 账号与设备同步」。演示档案不会上传。
- 安卓支持 Android 8.0 及以上。打开栖心，使用同一个用户名和密码。首次注册需要邀请码和至少 12 个字符的密码。
- 待办、日程、心情和随笔按记录双向同步，删除也会同步。桌面端首次登录会提示是否把当前档案加入账号。不同账号请使用独立桌面档案。
- 登录后，两个客户端在运行期间约每 30 秒同步，也可以点「立即同步」或「同步」。重启后重新登录；桌面关闭或离线时仍可编辑本地档案。手机需要网络才能保存到云端。
- 同一条记录被同时修改时，桌面端会在同步窗口提供保留本机或采用云端的选项，安卓保留当前编辑，供用户处理。
- 富文本随笔保留现有文字样式。安卓支持编辑文字，新增文字默认采用普通样式。桌面闹钟声音、个性化设置、AI 配置和新闻提醒保存在本机。

## 部署账号服务

`qixin-sync/` 是独立的账号和同步服务。部署时配置持久数据库和 `QIXIN_SYNC_INVITE`。云端入口须提供 HTTPS。

- 用 PostgreSQL 时，设置 `DATABASE_URL`。Dockerfile 安装 PostgreSQL 驱动。
- 用 SQLite 时，将 `QIXIN_SYNC_DB` 指向持久存储中的文件。Poteto 绑定持久卷时可使用 `/data/qixin-sync.sqlite3`，并在部署配置中指定 `volume_id`。
- 通过平台环境变量配置邀请码。未配置时停止接受新注册，已有账号仍可登录。
- 桌面端在 `.env` 中设置 `QIXIN_SYNC_URL`，或从同步窗口输入服务的 HTTPS 根地址。
- 安卓源码位于 `qixin-android/`。使用该目录的 `build.ps1` 和 Android SDK 36、JDK、Python 3 编译签名，`SyncUrl` 可在构建时预填同步服务器。后续 APK 更新需使用相同签名密钥。

## 本地服务

从 `qixin-sync/` 执行以下命令，使用本机回环地址测试桌面端。使用专门的测试数据和邀请码。

```powershell
$env:QIXIN_SYNC_DB = (Join-Path (Get-Location) 'sync-local.sqlite3')
$env:QIXIN_SYNC_INVITE = 'local-test-invite'
python server.py
```

桌面同步地址使用 `http://127.0.0.1:8081`。安卓端只接受 HTTPS。
