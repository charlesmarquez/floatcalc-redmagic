#!/usr/bin/env python3
"""Find Float Calc's collapsed bubble (red circle at a screen edge) in a screenshot. Prints "x y"."""
import sys
from PIL import Image

im = Image.open(sys.argv[1]).convert("RGB")
w, h = im.size
px = im.load()
xs, ys = [], []
for y in range(int(h * 0.03), int(h * 0.72), 3):
    for x in list(range(0, int(w * 0.13), 3)) + list(range(int(w * 0.87), w, 3)):
        r, g, b = px[x, y]
        if r > 190 and g < 80 and b < 80:
            xs.append(x); ys.append(y)
if len(xs) < 20:
    sys.exit(1)
print(sorted(xs)[len(xs) // 2], sorted(ys)[len(ys) // 2])
