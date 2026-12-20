#!/usr/bin/env python3
"""Print the test screenshots into the job log as small base64 JPEGs, plus the app's own log lines.

Reviewers who can read the job log but not download artifacts can rebuild the images from the
lines between AJSHOT_BEGIN and AJSHOT_END.
"""
import base64
import glob
import io
import os
import sys

out_dir = sys.argv[1] if len(sys.argv) > 1 else "ci-out"

try:
    from PIL import Image
except ImportError:
    Image = None


def encode(path):
    if Image is None:
        with open(path, "rb") as f:
            return "png", f.read()
    image = Image.open(path).convert("RGB")
    width = 360
    image = image.resize((width, max(1, int(image.height * width / image.width))))
    buf = io.BytesIO()
    image.save(buf, "JPEG", quality=60)
    return "jpg", buf.getvalue()


for path in sorted(glob.glob(os.path.join(out_dir, "*.png"))):
    name = os.path.basename(path)[:-4]
    try:
        kind, data = encode(path)
    except Exception as error:  # a broken screenshot should not hide the others
        print(f"AJSHOT_SKIP {name} {error}")
        continue
    text = base64.b64encode(data).decode()
    print(f"AJSHOT_BEGIN {name} {kind}")
    for i in range(0, len(text), 4000):
        print("AJSHOT " + text[i:i + 4000])
    print(f"AJSHOT_END {name}")

logcat = os.path.join(out_dir, "logcat-full.txt")
if os.path.exists(logcat):
    print("AJLOG_BEGIN")
    with open(logcat, errors="replace") as f:
        lines = [line.rstrip() for line in f if "AppleJuice" in line or "AndroidRuntime" in line]
    for line in lines[-600:]:
        print("AJLOG " + line)
    print("AJLOG_END")
