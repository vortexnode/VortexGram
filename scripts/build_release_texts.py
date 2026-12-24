#!/usr/bin/env python3
"""Generate EN-only patches-bundle.json and release text templates from changelog_data.json."""
import datetime
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def main():
    data = json.loads((ROOT / "scripts/changelog_data.json").read_text(encoding="utf-8"))
    ver = data["version"]
    now_str = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")
    en_notes = "\n".join(f"- {item}" for item in data["en"]["features"])
    bundle = {
        "created_at": now_str,
        "description": f"VortexGram v{ver}\n\n{en_notes}",
        "download_url": f"https://github.com/vortexnode/VortexGram/releases/download/v{ver}/patches-{ver}.mpp",
        "signature_download_url": None,
        "version": f"v{ver}",
    }
    (ROOT / "patches-bundle.json").write_text(json.dumps(bundle, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"[OK] Updated patches-bundle.json for v{ver}")


if __name__ == "__main__":
    main()
