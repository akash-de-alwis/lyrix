"""Writes update.json for one LYRIX release (run by the release workflow, or by hand).

Usage:
  python tools/release/make_update_json.py --version 1.0.1 --apk app/build/dist/lyrix-1.0.1.apk \
      --apk-url https://github.com/<owner>/lyrix/releases/download/v1.0.1/lyrix-1.0.1.apk \
      --out update.json [--notes-out notes.md]

Release notes come from CHANGELOG.md (the "## 1.0.1 - date" section). The build stops if that
section is missing or empty, so every release has notes. Standard library only.
"""
import argparse
import datetime
import hashlib
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
HEADING = re.compile(r"^##\s+\[?v?(\d+\.\d+\.\d+)\]?\s*(?:[-\u2013\u2014]\s*(.+))?$")


def version_code(name: str) -> int:
    parts = name.lstrip("v").split(".")
    if len(parts) != 3 or not all(p.isdigit() and int(p) < 100 for p in parts):
        sys.exit(f"Bad version '{name}': use 1.2.3 (each part 0-99)")
    major, minor, patch = (int(p) for p in parts)
    return major * 10000 + minor * 100 + patch


def notes_for(version: str) -> list[str]:
    notes, current = [], None
    for raw in (ROOT / "CHANGELOG.md").read_text(encoding="utf-8").splitlines():
        line = raw.rstrip()
        m = HEADING.match(line.strip())
        if m:
            current = m.group(1)
            continue
        if line.startswith("#"):
            current = None
            continue
        if current == version:
            stripped = line.lstrip()
            if stripped.startswith(("- ", "* ")):
                notes.append(stripped[2:].strip())
            elif line.startswith("  ") and line.strip() and notes:
                notes[-1] += " " + line.strip()
    return notes


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", required=True)
    ap.add_argument("--apk", required=True)
    ap.add_argument("--apk-url", required=True)
    ap.add_argument("--out", default="update.json")
    ap.add_argument("--notes-out")
    a = ap.parse_args()

    version = a.version.lstrip("v")
    code = version_code(version)
    if not a.apk_url.startswith("https://"):
        sys.exit("apk-url must be https")
    apk = pathlib.Path(a.apk)
    data = apk.read_bytes()
    notes = notes_for(version)
    if not notes:
        sys.exit(f"CHANGELOG.md has no notes under '## {version}'. Add them first.")
    min_supported = version_code((ROOT / "tools/release/min-supported-version.txt").read_text().strip())
    if min_supported > code:
        sys.exit("min-supported-version.txt is newer than this release")
    mirrors = [
        l.strip().rstrip("/")
        for l in (ROOT / "tools/release/mirrors.txt").read_text(encoding="utf-8").splitlines()
        if l.strip() and not l.lstrip().startswith("#")
    ]
    bad = [m for m in mirrors if not m.startswith("https://")]
    if bad:
        sys.exit(f"Mirrors must be https: {bad}")

    manifest = {
        "versionName": version,
        "versionCode": code,
        "apkUrl": a.apk_url,
        "sha256": hashlib.sha256(data).hexdigest(),
        "sizeBytes": len(data),
        "releaseNotes": notes,
        "minSupportedVersionCode": min_supported,
        "publishedAt": datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "mirrors": mirrors,
    }
    pathlib.Path(a.out).write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    if a.notes_out:
        body = "\n".join(f"- {n}" for n in notes)
        body += f"\n\nSHA-256: `{manifest['sha256']}`\n"
        pathlib.Path(a.notes_out).write_text(body, encoding="utf-8")
    print(json.dumps(manifest, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
