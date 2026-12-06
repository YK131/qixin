"""Export Qixin's public reading catalog without starting the desktop app."""
import argparse
import runpy
from pathlib import Path


def main():
    root = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("qixin", type=Path, nargs="?",
                        default=root.parent / "qixin-app-v5" / "qixin-app")
    args = parser.parse_args()
    quote_module = args.qixin.resolve() / "qixin" / "quotes.py"
    quotes = runpy.run_path(str(quote_module))["QUOTES"]
    lines = ["QIXIN-READING-1"]
    for quote in quotes:
        fields = (" ".join(quote[key].split()) for key in ("text", "source", "explanation"))
        lines.append("\t".join(fields))
    (root / "Assets" / "QixinReading.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Exported {len(quotes)} Qixin readings")


if __name__ == "__main__":
    main()
