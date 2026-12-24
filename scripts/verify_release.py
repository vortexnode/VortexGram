#!/usr/bin/env python3
"""Verify VortexGram release invariants (20 locales, punctuation, stop-words, bundle format)."""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REQUIRED_LOCALES = [
    "en", "ru", "uk", "es", "pt", "de", "fr", "it", "pl", "tr",
    "ar", "fa", "hi", "zh", "ja", "ko", "id", "vi", "nl", "sw",
]
BANNED_CHARS = ["\u2014", "\u2013"]
BANNED_WORDS_RE = re.compile(r"(?i)(пилюл|(?<![a-z])pill(?![a-z]))")


def read_version() -> str:
    gp = (ROOT / "gradle.properties").read_text(encoding="utf-8")
    for line in gp.splitlines():
        if line.strip().startswith("version"):
            return line.split("=", 1)[1].strip()
    return ""


def check_text_hygiene(path: Path, errors: list[str]):
    if not path.exists():
        return
    txt = path.read_text(encoding="utf-8", errors="ignore")
    for ch in BANNED_CHARS:
        if ch in txt:
            errors.append(f"{path.relative_to(ROOT)}: contains banned dash U+{ord(ch):04X}")
    if BANNED_WORDS_RE.search(txt):
        errors.append(f"{path.relative_to(ROOT)}: contains banned stop-word")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--dev", action="store_true", help="Soft dev-branch check")
    args = parser.parse_args()

    errors: list[str] = []
    version = read_version()
    if not version:
        errors.append("gradle.properties: missing version")

    if not args.dev and "-test" in version:
        errors.append(f"Release build cannot have -test version: {version}")

    # Check 20 locales in VortexGramLocales.java
    loc_file = ROOT / "extensions/extension/src/main/java/dev/vortexnode/vortexgram/extension/VortexGramLocales.java"
    if not loc_file.exists():
        errors.append("Missing VortexGramLocales.java")
    else:
        loc_txt = loc_file.read_text(encoding="utf-8")
        for code in REQUIRED_LOCALES:
            if f'case "{code}":' not in loc_txt:
                errors.append(f"VortexGramLocales.java: missing locale '{code}'")
        check_text_hygiene(loc_file, errors)

    # Check patches-bundle.json
    bundle_file = ROOT / "patches-bundle.json"
    if bundle_file.exists():
        try:
            data = json.loads(bundle_file.read_text(encoding="utf-8"))
            created_at = data.get("created_at", "")
            if created_at.endswith("Z"):
                errors.append("patches-bundle.json: created_at must NOT end with 'Z'")
            if not re.match(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$", created_at):
                errors.append(f"patches-bundle.json: invalid created_at format '{created_at}'")
        except Exception as exc:
            errors.append(f"patches-bundle.json: invalid JSON ({exc})")
        check_text_hygiene(bundle_file, errors)

    for doc in [ROOT / "README.md", ROOT / "README.ru.md"]:
        check_text_hygiene(doc, errors)

    if errors:
        for e in errors:
            print(f"[FAIL] {e}")
        return 1
    print(f"[OK] VortexGram verify_release passed (version={version}, dev={args.dev})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
