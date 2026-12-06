"""Build a portable Windows Qixin ZIP using a verified, staged Q5 runtime."""
from __future__ import annotations

import argparse
from hashlib import file_digest
from pathlib import Path
from urllib.parse import urlsplit
from zipfile import ZIP_DEFLATED, ZipFile

MODEL = "local-asr/model/ggml-large-v3-turbo-q5_0.bin"
MODEL_SHA256 = "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2"
APP_FILES = ("run.bat", "run_demo.bat", "requirements.txt", "main.py", "qixin_demo.py", ".env.example", "README.md")
MANDATORY_RUNTIME = (
    MODEL, "app-runtime/python.exe", "local-asr/bin/whisper-cli.exe", "local-asr/bin/ggml-cuda.dll",
    "local-asr/bin/cublas64_13.dll", "local-asr/bin/cublasLt64_13.dll",
    "local-asr/bin/cudart64_13.dll",
    "local-asr/cpu/whisper-cli.exe", "local-asr/decoder/python.exe", "local-asr/THIRD-PARTY.md",
)


def https_origin(value: str) -> str:
    if not value:
        return value
    parsed = urlsplit(value)
    if (parsed.scheme != "https" or not parsed.hostname or parsed.username is not None
            or parsed.path not in {"", "/"} or parsed.query or parsed.fragment):
        raise argparse.ArgumentTypeError("Expected an HTTPS service origin")
    return value.rstrip("/")


def tree(root: Path, folder: str):
    for file in sorted((root / folder).rglob("*")):
        rel = file.relative_to(root)
        if (not file.is_file() or file.is_symlink() or "__pycache__" in rel.parts
                or file.suffix in {".pyc", ".pyo", ".db", ".sqlite", ".sqlite3", ".log"}
                or file.name == "direct_url.json" or file.name.startswith(".env")):
            continue
        yield file, rel.as_posix()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--desktop", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--runtime", type=Path, required=True, help="Stage with app-runtime/ and local-asr/")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--news-origin", type=https_origin, default="")
    parser.add_argument("--sync-origin", type=https_origin, default="")
    args = parser.parse_args()
    for member in MANDATORY_RUNTIME:
        if not (args.runtime / member).is_file():
            parser.error(f"Missing verified runtime member: {member}")
    with (args.runtime / MODEL).open("rb") as source:
        if file_digest(source, "sha256").hexdigest() != MODEL_SHA256:
            parser.error("Whisper Q5 model checksum mismatch")

    target = args.output
    partial = target.with_suffix(target.suffix + ".partial")
    try:
        with ZipFile(partial, "w", compression=ZIP_DEFLATED, compresslevel=3) as output:
            for name in APP_FILES:
                output.write(args.desktop / name, name)
            for file, name in tree(args.desktop, "qixin"):
                output.write(file, name)
            for folder in ("app-runtime", "local-asr"):
                for file, name in tree(args.runtime, folder):
                    output.write(file, name)
            config = {
                "QIXIN_CLOUD_URL": args.news_origin,
                "QIXIN_SYNC_URL": args.sync_origin,
            }
            output.writestr(".env.defaults", "\n".join(f"{key}={value}" for key, value in config.items() if value))
        with ZipFile(partial) as output:
            corrupt = output.testzip()
            if corrupt is not None:
                raise RuntimeError(f"ZIP verification failed at {corrupt}")
            unpacked = sum(file.file_size for file in output.infolist())
        partial.replace(target)
    finally:
        partial.unlink(missing_ok=True)
    print(f"{target.name}: {target.stat().st_size:,} ZIP bytes, {unpacked:,} unpacked bytes.")


if __name__ == "__main__":
    main()
