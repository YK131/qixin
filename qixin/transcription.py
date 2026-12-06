"""Run the bundled Whisper Q5 model locally with whisper.cpp."""
from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import tempfile
from dataclasses import dataclass
from pathlib import Path
from threading import Event
from time import perf_counter
from typing import BinaryIO

PACKAGE_ROOT = Path(__file__).resolve().parents[1] / "local-asr"
WORKER = Path(__file__).with_name("transcription_worker.py")
MODEL = Path("model/ggml-large-v3-turbo-q5_0.bin")
DECODER = Path("decoder/python.exe")
ENGINE = Path("bin/whisper-cli.exe")
CPU_ENGINE = Path("cpu/whisper-cli.exe")

CUDA_BACKEND = re.compile(r"whisper_backend_init_gpu:.*\busing\s+(?:device\s+)?CUDA\d*\b", re.I)
CUDA_DEVICE = re.compile(r"Device\s+0:\s*(.*?)(?:,\s*compute capability|\r?$)", re.M)


@dataclass(frozen=True)
class Transcription:
    text: str
    device: str
    hardware: str
    audio_seconds: float
    elapsed_seconds: float
    cpu_fallback: bool


class TranscriptionCancelled(Exception):
    pass


def is_installed() -> bool:
    return all((PACKAGE_ROOT / path).is_file() for path in (MODEL, DECODER, ENGINE))


def _run_process(
    command: list[str], cancel: Event | None, *, stdin: BinaryIO | int = subprocess.DEVNULL,
) -> tuple[int, bytes, bytes]:
    if cancel is not None and cancel.is_set():
        raise TranscriptionCancelled()
    with subprocess.Popen(
        command, cwd=PACKAGE_ROOT, stdin=stdin, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    ) as process:
        while True:
            if cancel is not None and cancel.is_set():
                process.terminate()
                process.communicate()
                raise TranscriptionCancelled()
            try:
                stdout, stderr = process.communicate(timeout=0.25)
                return process.returncode, stdout, stderr
            except subprocess.TimeoutExpired:
                continue


def _decode_file(audio: Path, wav: Path, cancel: Event | None) -> float:
    code, stdout, stderr = _run_process(
        [str(PACKAGE_ROOT / DECODER), "-B", "-X", "utf8", str(WORKER), str(audio), str(wav)], cancel,
    )
    try:
        reply = json.loads(stdout)
    except (UnicodeError, ValueError) as exc:
        detail = stderr.decode("utf-8", errors="replace").strip().splitlines()
        raise RuntimeError(detail[-1][:250] if detail else "无法读取所选音频。") from exc
    if code:
        raise RuntimeError(str(reply.get("error", "无法读取所选音频。"))[:300])
    return float(reply["seconds"])


def _infer(wav: Path, output: Path, language: str, device: str, cancel: Event | None) -> tuple[str, str, str]:
    relative_engine = CPU_ENGINE if device == "cpu" and (PACKAGE_ROOT / CPU_ENGINE).is_file() else ENGINE
    command = [
        str(PACKAGE_ROOT / relative_engine), "-m", str(MODEL), "-f", "-", "-l", language,
        "-t", str(min(8, os.cpu_count() or 4)), "-oj", "-of", str(output),
    ]
    if device == "cpu":
        command.append("-ng")
    else:
        command.append("-nfa")
    # Feeding PCM on stdin keeps the CLI independent of Unicode audio filenames.
    with wav.open("rb") as stream:
        code, _, stderr = _run_process(command, cancel, stdin=stream)
    diagnostics = stderr.decode("utf-8", errors="replace")
    if code:
        lines = [line.strip() for line in diagnostics.splitlines() if line.strip()]
        raise RuntimeError(lines[-1][:260] if lines else f"本地推理进程退出（{code}）。")
    use_cuda = device != "cpu" and bool(CUDA_BACKEND.search(diagnostics))
    hardware = CUDA_DEVICE.search(diagnostics)
    if device == "cuda" and not use_cuda:
        raise RuntimeError("whisper.cpp 未启用 NVIDIA CUDA，请检查显卡驱动，或改用自动模式。")
    if use_cuda:
        name = hardware.group(1).strip() if hardware else "NVIDIA CUDA"
    else:
        name = "CPU"
    result_file = output.with_suffix(".json")
    try:
        result = json.loads(result_file.read_text(encoding="utf-8-sig"))
        text = "".join(segment["text"] for segment in result["transcription"]).strip()
    except (OSError, KeyError, TypeError, ValueError) as exc:
        raise RuntimeError("本地推理未生成可读的转写结果。") from exc
    return text, "cuda" if use_cuda else "cpu", name


def transcribe(
    audio: Path, *, device: str = "auto", language: str = "auto", cancel: Event | None = None,
) -> Transcription:
    if cancel is not None and cancel.is_set():
        raise TranscriptionCancelled()
    if not is_installed():
        raise RuntimeError("本地 Whisper Q5 转写包未安装。")
    if device not in {"auto", "cpu", "cuda"}:
        raise ValueError("请选择自动、CUDA 或 CPU。")
    audio = audio.expanduser().resolve(strict=True)
    if not audio.is_file():
        raise ValueError("请选择本机音频文件。")
    started = perf_counter()
    with tempfile.TemporaryDirectory(prefix="qixin-asr-") as directory:
        wav = Path(directory) / "audio.wav"
        output = Path(directory) / "transcript"
        duration = _decode_file(audio, wav, cancel)
        fallback = False
        if device == "auto":
            try:
                text, used, hardware = _infer(wav, output, language, "cuda", cancel)
            except (OSError, RuntimeError):
                fallback = True
                text, used, hardware = _infer(wav, output, language, "cpu", cancel)
        else:
            text, used, hardware = _infer(wav, output, language, device, cancel)
    return Transcription(text, used, hardware, duration, round(perf_counter() - started, 2), fallback)


def main() -> None:
    parser = argparse.ArgumentParser(description="用栖心本地 Whisper Q5 模型转写音频")
    parser.add_argument("audio", type=Path)
    parser.add_argument("--device", choices=("auto", "cuda", "cpu"), default="auto")
    parser.add_argument("--language", default="auto")
    args = parser.parse_args()
    result = transcribe(args.audio, device=args.device, language=args.language)
    print(f"{result.device.upper()} · {result.hardware} · {result.elapsed_seconds:.2f}s")
    print(result.text)


if __name__ == "__main__":
    main()
