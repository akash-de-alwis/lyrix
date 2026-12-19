"""Writes docs/qr-latest.png: a QR code to the newest LYRIX release (shown in README.md).

Usage: python tools/release/make_qr.py [github-username]
Needs the small 'segno' package (pip install segno). Only needs re-running if the
repository address ever changes.
"""
import pathlib
import sys

import segno

owner = sys.argv[1] if len(sys.argv) > 1 else "akash-de-alwis"
url = f"https://github.com/{owner}/lyrix/releases/latest"
out = pathlib.Path(__file__).resolve().parents[2] / "docs" / "qr-latest.png"
out.parent.mkdir(parents=True, exist_ok=True)
segno.make(url, error="m").save(str(out), scale=10, border=4, dark="#000000", light="#ffffff")
print("wrote", out, "->", url)
