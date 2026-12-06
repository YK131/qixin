"""Convert local audio to the mono PCM stream expected by whisper.cpp."""
from __future__ import annotations

import argparse
import json
import sys
import wave
from pathlib import Path

SAMPLE_RATE = 16000


def decode(source: Path, destination: Path) -> float:
    import av

    resampler = av.AudioResampler(format="s16", layout="mono", rate=SAMPLE_RATE)
    count = 0
    peak = 0

    def write(output, frames) -> None:
        nonlocal count, peak
        for frame in frames:
            data = bytes(frame.planes[0])[:frame.samples * 2]
            peak = max(peak, max((abs(sample) for sample in memoryview(data).cast("h")), default=0))
            output.writeframesraw(data)
            count += frame.samples

    with source.open("rb") as raw, av.open(raw, options={"protocol_whitelist": "file,pipe"}) as input_file:
        if not input_file.streams.audio:
            raise ValueError("选中的文件没有音轨。")
        with wave.open(str(destination), "wb") as output:
            output.setparams((1, 2, SAMPLE_RATE, 0, "NONE", "not compressed"))
            for frame in input_file.decode(audio=0):
                write(output, resampler.resample(frame))
            write(output, resampler.resample(None))
    if not count or peak < 2:
        raise ValueError("没有读取到可转写的声音。")
    return round(count / SAMPLE_RATE, 2)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    try:
        payload = {"seconds": decode(args.source, args.destination)}
    except Exception as exc:
        print(json.dumps({"error": str(exc)}, ensure_ascii=False))
        return 1
    print(json.dumps(payload, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
