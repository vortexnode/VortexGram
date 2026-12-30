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

    # Guardrail: catch 2-arg VortexGramLogManager.e(...) calls (requires 3 args: Context, String, Throwable)
    ext_dir = ROOT / "extensions/extension/src/main/java/dev/vortexnode/vortexgram/extension"
    if ext_dir.exists():
        for jfile in sorted(ext_dir.glob("*.java")):
            for lineno, line in enumerate(jfile.read_text(encoding="utf-8").splitlines(), 1):
                m = re.search(r'VortexGramLogManager\.e\(([^;]+)\);', line)
                if m:
                    # Count top-level commas outside quotes
                    arg_str = m.group(1)
                    in_q = False
                    commas = 0
                    for ch in arg_str:
                        if ch == '"':
                            in_q = not in_q
                        elif ch == ',' and not in_q:
                            commas += 1
                    if commas < 2:
                        errors.append(f"{jfile.name}:{lineno}: VortexGramLogManager.e() requires 3 args (Context, String, Throwable)")

    # Guardrail: forbid non-range invoke-static {p0...} in ChatListAndFoldersProPatch.kt (causes ART VerifyError when registers >= 16)
    cl_patch = ROOT / "patches/src/main/kotlin/dev/vortexnode/vortexgram/patches/ChatListAndFoldersProPatch.kt"
    if cl_patch.exists():
        for lineno, line in enumerate(cl_patch.read_text(encoding="utf-8").splitlines(), 1):
            if re.search(r'invoke-static\s+\{[^}]*\bp[0-9]', line):
                errors.append(f"{cl_patch.name}:{lineno}: use invoke-static/range instead of 4-bit invoke-static with p0+")

    if errors:
        for e in errors:
            print(f"[FAIL] {e}")
        return 1
    print(f"[OK] VortexGram verify_release passed (version={version}, dev={args.dev})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
