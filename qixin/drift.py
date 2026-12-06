"""Launch a locally installed Drift Islands game and connect its reading panel."""
from __future__ import annotations

import argparse
import os
import subprocess
import sys
from pathlib import Path

from .quotes import QUOTES

GAME_EXECUTABLE = Path("out/DriftIslandsWicked.exe")
DESKTOP_ROOT = Path(__file__).resolve().parents[1]
BRIDGE_MARKER = "rem Qixin Drift Islands bridge"


def game_folder(value: str | Path) -> Path:
    folder = Path(value).expanduser().resolve()
    if folder.is_file() and folder.name.casefold() == GAME_EXECUTABLE.name.casefold():
        folder = folder.parent.parent
    for candidate in (folder, folder / "Drift-Islands-Wicked"):
        if (candidate / GAME_EXECUTABLE).is_file() and (candidate / "Assets").is_dir():
            return candidate
    raise ValueError("请选择包含 Assets 和 out/DriftIslandsWicked.exe 的漂流岛目录。")


def launch(folder: Path) -> subprocess.Popen:
    if sys.platform != "win32":
        raise OSError("漂流岛 Wicked Engine 版需要 Windows 和 Direct3D 12。")
    folder = game_folder(folder)
    return subprocess.Popen([str(folder / GAME_EXECUTABLE), "alwaysactive"], cwd=folder,
                            stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def configured_game(setting: str = "") -> Path | None:
    candidates = (setting, os.getenv("QIXIN_DRIFT_DIR", ""), DESKTOP_ROOT / "Drift-Islands-Wicked")
    for candidate in filter(None, candidates):
        try:
            return game_folder(candidate)
        except (OSError, ValueError):
            continue
    return None


def write_reading_bridge(folder: Path) -> int:
    folder = game_folder(folder)
    bridge = folder / "Qixin" / "run.bat"
    program = DESKTOP_ROOT / "run.bat"
    if not program.is_file():
        raise FileNotFoundError(program)
    if bridge.exists() and BRIDGE_MARKER not in bridge.read_text(encoding="utf-8", errors="replace"):
        raise FileExistsError("游戏里已经有自定义 Qixin/run.bat，请先移开该入口。")
    bridge.parent.mkdir(exist_ok=True)
    try:
        target = os.path.relpath(program, bridge.parent)
        location = "%~dp0" + target.replace("%", "%%")
    except ValueError:
        location = str(program).replace("%", "%%")
    script = f'@echo off\r\n{BRIDGE_MARKER}\r\ncall "{location}"\r\n'
    bridge.write_bytes(script.encode("mbcs" if sys.platform == "win32" else "utf-8"))

    def field(value: str) -> str:
        return " ".join(value.split())

    lines = ["QIXIN-READING-1"]
    lines.extend("\t".join(field(str(quote[key])) for key in ("text", "source", "explanation"))
                 for quote in QUOTES)
    (folder / "Assets" / "QixinReading.txt").write_bytes(("\n".join(lines) + "\n").encode("utf-8"))
    return len(QUOTES)


def main() -> None:
    parser = argparse.ArgumentParser(description="Connect Drift Islands to this Qixin desktop installation.")
    parser.add_argument("--link", required=True, type=Path, metavar="GAME_DIRECTORY")
    args = parser.parse_args()
    count = write_reading_bridge(args.link)
    print(f"Linked Drift Islands to Qixin and exported {count} readings.")


if __name__ == "__main__":
    main()
