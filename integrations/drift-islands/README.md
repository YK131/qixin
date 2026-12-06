# 漂流岛探险与栖心

此目录附带漂流岛 Wicked Engine 版工程源码及其许可说明。运行需要你已安装或解压的 Windows 游戏目录。如果该目录包含受限制的第三方纹理，请继续使用安装目录里的原始资产。

[下载 Windows 更新包](https://github.com/YK131/qixin/releases/tag/v0.2.0)。将 ZIP 解压到已有游戏目录即可更新，详见 [解压说明](README-UPDATE.md)。

1. 从 Windows 正式版栖心首页选「进入漂流岛」。首次使用时选择含 Assets 和 out/DriftIslandsWicked.exe 的游戏目录，也可在栖心 .env 文件里设置 QIXIN_DRIFT_DIR。
2. 游戏内按 J 打开阅读面板，按 N 换签。要从游戏面板按 Enter 打开这份栖心，请在栖心桌面项目目录运行下方命令一次。

```powershell
python -m qixin.drift --link "C:\path\to\Drift-Islands-Wicked"
```

链接命令同步栖心阅读目录，并在游戏目录配置返回栖心的启动入口。首次连接后，游戏可继续使用原目录里的存档。后续更新栖心引文时，可以重新执行此命令。

要自行编译游戏，请参阅 GAME-README.md 和 Build.ps1。Wicked Engine、NVIDIA SDK、原始纹理与预编译游戏均由游戏安装目录或各自的来源提供。
