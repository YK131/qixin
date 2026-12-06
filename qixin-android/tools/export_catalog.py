"""Generate the Android app's reading, music, mood and food catalogs from Qixin."""
import argparse
import json
import sys
from pathlib import Path

android = Path(__file__).resolve().parents[1]
root = android.parent
parser = argparse.ArgumentParser()
parser.add_argument("--desktop", type=Path, default=(
    root if (root / "qixin").is_dir() else root / "qixin-app-v5/qixin-app-v5/qixin-app"
))
parser.add_argument("--audio", action="store_true", help="Regenerate bundled original ambient previews")
args = parser.parse_args()
sys.path.insert(0, str(args.desktop.resolve()))
from qixin.content import ACTIVITIES, MOODS
from qixin.food_wheel import MEAL_OPTIONS
from qixin.quotes import QUOTES
from qixin.tracks import TRACKS

assets = android / "app/src/main/assets"
assets.mkdir(exist_ok=True)
audio = assets / "audio"
audio.mkdir(exist_ok=True)
if args.audio:
    from qixin.audio import AmbientPlayer
    player = AmbientPlayer(audio)
    for track in TRACKS:
        if not track.get("platform_only"):
            player.ensure_track(track)
            print(f"Synthesized {track['id']}", flush=True)

fields = ("id", "title", "subtitle", "kind", "moods", "activities", "weathers", "times", "platform_only", "playlists")
tracks = []
for original in TRACKS:
    track = {key: original[key] for key in fields if key in original}
    name = f"{track['id']}-v2.wav"
    if (audio / name).is_file():
        track["audio"] = f"audio/{name}"
    tracks.append(track)
(assets / "catalog.json").write_text(
    json.dumps(dict(quotes=QUOTES, tracks=tracks, meals=MEAL_OPTIONS, moods=MOODS, activities=ACTIVITIES),
               ensure_ascii=False, separators=(",", ":")),
    encoding="utf-8",
)
