#!/usr/bin/env python3
"""Fails if a Korean string, a won sign or KRW leaks into the app.

ShadowCore is English + USD only (spec section 1.3). The check covers resources
and Kotlin sources, because a string can reach the screen either way.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TARGETS = [
    ROOT / "app" / "src" / "main",
    ROOT / "core",
    ROOT / "miner-jni",
    ROOT / "fastlane",
]
SUFFIXES = {".kt", ".xml", ".kts", ".txt"}

HANGUL = re.compile(r"[\u1100-\u11FF\u3130-\u318F\uAC00-\uD7A3]")
WON = re.compile(r"\u20A9")
KRW = re.compile(r"\bKRW\b", re.IGNORECASE)
# Generated or build output is not source.
SKIP_PARTS = {"build", ".gradle", ".git"}


def main() -> int:
    problems: list[str] = []
    for target in TARGETS:
        if not target.exists():
            continue
        for path in target.rglob("*"):
            if not path.is_file() or path.suffix not in SUFFIXES:
                continue
            if SKIP_PARTS & set(path.parts):
                continue
            try:
                text = path.read_text(encoding="utf-8")
            except UnicodeDecodeError:
                continue
            for number, line in enumerate(text.splitlines(), start=1):
                if HANGUL.search(line) or WON.search(line) or KRW.search(line):
                    problems.append(f"{path.relative_to(ROOT)}:{number}: {line.strip()[:160]}")

    if problems:
        print("English/USD check failed:")
        print("\n".join(problems))
        return 1
    print("English/USD check passed: no Hangul, won sign or KRW in app sources.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
