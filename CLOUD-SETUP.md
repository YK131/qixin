# 栖心云端接入

Windows 客户端仍使用压缩包根目录的 `run_demo.bat`。正式使用时，运行 `run.bat`。

`qixin-cloud/` 是独立的新闻 API，也是 Poteto 的部署目录。服务运行时启动抓取，成功后约每 15 分钟刷新一次，提取学院官网和官网链接的微信公众号文章中的导师、时间、地点和报名信息。桌面端在「今日新闻」中使用云端结果，并在云端不可用时尝试直接同步学院官网。抢选提醒由客户端设置和弹出。桌面数据默认保存在本机。要在电脑和安卓间同步待办、日程、心情和随笔，请参阅《账号与设备同步》。

## 在 Poteto 发布预览

在解压后的根目录打开 PowerShell 7。使用 Poteto 0.25.0 或更高版本。已有项目时，可在登录命令中加 `--project <项目 ID>`。在浏览器完成 IF.Link 授权，核对 `doctor` 返回的项目、预览发布和公开网站出站访问权限。

```powershell
poteto login --allow-web
poteto doctor
poteto plan .\qixin-cloud --preview --json
poteto plan .\qixin-cloud --remote --preview --json
poteto deploy .\qixin-cloud --remote-build --preview --url-only
```

两次预检均应返回 `ok: true`。发布完成后，在返回的 HTTPS 根地址下访问 `/healthz` 和 `/api/news`。`/healthz` 返回 200 表示进程已启动。`/api/news` 返回 200 且 `live: true` 表示源站内容已同步。若刚启动时收到 503，稍后重新访问同一地址。持续出现 503 时，用 `poteto logs <预览地址> --runtime` 检查同步状态。

## 在桌面客户端启用

在 Windows 客户端的项目目录 仓库根目录 打开本机已有的 `.env`，在其中添加下行。首次配置时，可以复制 `.env.example` 为 `.env` 再编辑。

```dotenv
QIXIN_CLOUD_URL=https://你的实际预览域名
```

重启，打开「今日新闻」并点「立即同步」。状态显示「已从栖心云端同步」即表示接入成功。停用时清空该变量并重启。

## 本地联调

运行 `python qixin-cloud/server.py`，把桌面端的 `QIXIN_CLOUD_URL` 指向 `http://127.0.0.1:8080`。云端目录内的 `qixin/news.py`、`qixin/files.py` 和 `qixin/__init__.py` 来自桌面端同名文件。后续修改这些模块时，将相同文件复制到云端目录再重新部署。
