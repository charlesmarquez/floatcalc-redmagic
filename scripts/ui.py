#!/usr/bin/env python3
"""Tiny helper for the emulator tests: find a UI element in a uiautomator dump.

usage: ui.py find  <dump.xml> <text|desc|id|any> <value> [package]   -> prints "x y" (centre) or exits 1
       ui.py texts <dump.xml> [package]                               -> prints every visible text/desc
"""
import re
import sys
import xml.etree.ElementTree as ET


def nodes(path, pkg=None):
    root = ET.parse(path).getroot()
    for n in root.iter("node"):
        if pkg and n.get("package") != pkg:
            continue
        yield n


def centre(bounds):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", bounds))
    return (x1 + x2) // 2, (y1 + y2) // 2


def main():
    cmd, path = sys.argv[1], sys.argv[2]
    if cmd == "texts":
        pkg = sys.argv[3] if len(sys.argv) > 3 else None
        for n in nodes(path, pkg):
            t, d = n.get("text", ""), n.get("content-desc", "")
            if t or d:
                print(f"[{n.get('package')}] text={t!r} desc={d!r} bounds={n.get('bounds')}")
        return
    attr, value = sys.argv[3], sys.argv[4]
    pkg = sys.argv[5] if len(sys.argv) > 5 else None
    keys = {"text": ["text"], "desc": ["content-desc"], "id": ["resource-id"], "any": ["text", "content-desc"]}[attr]
    for n in nodes(path, pkg):
        if any(n.get(k, "") == value for k in keys):
            x, y = centre(n.get("bounds"))
            print(x, y)
            return
    # fall back to "contains"
    for n in nodes(path, pkg):
        if any(value.lower() in n.get(k, "").lower() for k in keys):
            x, y = centre(n.get("bounds"))
            print(x, y)
            return
    sys.exit(1)


if __name__ == "__main__":
    main()
