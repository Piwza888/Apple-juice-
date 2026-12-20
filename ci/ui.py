#!/usr/bin/env python3
"""Tiny UI driver for the CI emulator tests.

  ui.py tap-id <resource-id> [timeout]     tap a view of the app by its id
  ui.py tap-text <text> [timeout]          tap a view by its exact text
  ui.py find-id <resource-id> [timeout]    only check that the view is on screen
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.piwza.applejuice"
DUMP = "/sdcard/aj_window.xml"


def adb(*args):
    return subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace")


def dump():
    for _ in range(6):
        adb("shell", "uiautomator", "dump", DUMP)
        out = adb("exec-out", "cat", DUMP).stdout
        start = out.find("<?xml")
        end = out.rfind("</hierarchy>")
        if start >= 0 and end > start:
            try:
                return ET.fromstring(out[start:end + len("</hierarchy>")])
            except ET.ParseError:
                pass
        time.sleep(0.7)
    return None


def find(root, rid=None, text=None):
    if root is None:
        return None
    for node in root.iter("node"):
        if rid and node.get("resource-id") in (rid, f"{PKG}:id/{rid}"):
            return node
        if text and node.get("text") == text:
            return node
    return None


def center(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
    return (x1 + x2) // 2, (y1 + y2) // 2


def wait_for(rid, text, timeout):
    end = time.time() + timeout
    while True:
        node = find(dump(), rid, text)
        if node is not None or time.time() > end:
            return node
        time.sleep(0.5)


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        sys.exit(2)
    cmd, target = sys.argv[1], sys.argv[2]
    timeout = float(sys.argv[3]) if len(sys.argv) > 3 else 10.0
    by_text = cmd.endswith("-text")
    node = wait_for(None if by_text else target, target if by_text else None, timeout)
    if node is None:
        print(f"ui: not found: {target}", file=sys.stderr)
        sys.exit(1)
    if cmd.startswith("tap"):
        x, y = center(node)
        adb("shell", "input", "tap", str(x), str(y))
        print(f"ui: tapped {target} at {x},{y}")
    else:
        print(f"ui: found {target}")
    sys.exit(0)


if __name__ == "__main__":
    main()
