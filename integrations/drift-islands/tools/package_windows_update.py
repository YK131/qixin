"""Package the public Windows update for an existing Drift Islands installation."""
from __future__ import annotations

import argparse
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

FILES = (
    "out/DriftIslandsWicked.exe",
    "Assets/QixinReading.txt",
    "LICENSE.txt",
    "third_party_software.txt",
)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("installed_game", type=Path)
    parser.add_argument("archive", type=Path)
    args = parser.parse_args()
    game = args.installed_game.resolve()
    integration = Path(__file__).resolve().parents[1]
    archive = args.archive.resolve()
    if archive.is_relative_to(game):
        parser.error("Write the ZIP outside the existing game directory.")
    package = {name: game / name for name in FILES}
    package["README-UPDATE.md"] = integration / "README-UPDATE.md"
    for member in ("Run-Game.bat", "Assets/Valley.mesh"):
        if not (game / member).is_file():
            parser.error(f"Not a complete installed game directory: {member}")
    for name, path in package.items():
        if not path.is_file() or not path.stat().st_size:
            parser.error(f"Missing update file: {name}")
    with ZipFile(archive, "w", compression=ZIP_DEFLATED, compresslevel=6) as output:
        for name, path in sorted(package.items()):
            output.write(path, name)
    with ZipFile(archive) as output:
        if output.testzip() is not None or set(output.namelist()) != set(package):
            raise RuntimeError("The Windows update ZIP did not pass verification")
    print(f"Verified {archive.name}")


if __name__ == "__main__":
    main()
