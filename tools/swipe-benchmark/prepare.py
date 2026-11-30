#!/usr/bin/env python3
"""Turns the FUTO swipe dataset (MIT) into the TSV SwipeRealDataBenchmarkTest reads.

  curl -L -r 0-30000000 https://huggingface.co/datasets/futo-org/swipe.futo.org/resolve/main/test.jsonl -o test.part
  python3 tools/swipe-benchmark/prepare.py test.part en.tsv
  NBOARD_SWIPE_TSV=$PWD/en.tsv ./gradlew :app:testDebugUnitTest --tests '*SwipeRealDataBenchmarkTest*' -i

Coordinates become key units (key width = 1) on FUTO's QWERTY (first row starts at x=0); each row carries its own
row pitch because the canvas aspect ratio differs per device. Row format: word<TAB>row pitch<TAB>x,y;x,y;...
"""
import json, re, sys

src, dst = sys.argv[1], sys.argv[2]
X0, Y0 = 0.05046728971962617, 0.16666666666666669  # centre of "q" in FUTO's qwerty.json
kept = 0
with open(dst, "w") as out:
    for line in open(src):
        try:
            r = json.loads(line)
        except ValueError:
            break  # truncated final line of a ranged download
        word = r["word"].lower()
        if not re.fullmatch(r"[a-z]{3,12}", word) or r.get("distance", 0) > 90 or r.get("potentially_invalid_sentence"):
            continue
        pts = r["data"]
        if not isinstance(pts, list) or len(pts) < 5:
            continue
        k = 10 * r["canvas_height"] / r["canvas_width"]  # key widths per unit of normalised y
        out.write("%s\t%.4f\t%s\n" % (word, k / 3, ";".join("%.3f,%.3f" % ((p["x"] - X0) * 10, (p["y"] - Y0) * k) for p in pts[::2])))
        kept += 1
print(kept, "swipes written")
