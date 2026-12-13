#!/usr/bin/env python3
"""Builds the app's offline speed limit file (limits.lim) from `osmium export -f geojsonseq` output.

Usage: build_limits.py roads.geojsonseq out/limits.lim
Input: road ways that carry a maxspeed tag. See core/LimitIndex.kt for the file layout.
"""
import json
import math
import re
import struct
import sys
import zlib

UNITS = 100_000          # positions are whole units of 1e-5 degrees
CELL = 2_000             # a cell is 0.02 degrees square
MAX_STEP = 30_000        # a step this big does not fit in int16 and splits the road
NUMBER = re.compile(r"^(\d{1,3})\s*(km/h|kph|mph)?$")


def parse_maxspeed(tag):
    """Same rules as SpeedLimit.parseMaxspeed in the app."""
    m = NUMBER.match(str(tag).strip().lower())
    if not m:
        return None
    value = int(m.group(1))
    kmh = round(value * 1.609344) if m.group(2) == "mph" else value
    return kmh if 5 <= kmh <= 140 else None


def lines(geometry):
    if geometry["type"] == "LineString":
        yield geometry["coordinates"]
    elif geometry["type"] == "MultiLineString":
        yield from geometry["coordinates"]


def pieces(coords):
    """Whole-unit points, with repeats removed, cut wherever a step would not fit."""
    piece = []
    for lon, lat in coords:
        p = (round(lat * UNITS), round(lon * UNITS))
        if piece and p == piece[-1]:
            continue
        if piece and (abs(p[0] - piece[-1][0]) > MAX_STEP or abs(p[1] - piece[-1][1]) > MAX_STEP):
            if len(piece) >= 2:
                yield piece
            piece = []
        piece.append(p)
    if len(piece) >= 2:
        yield piece


def cells_of(piece):
    found = set()
    for a, b in zip(piece, piece[1:]):
        n = max(1, math.ceil(max(abs(b[0] - a[0]), abs(b[1] - a[1])) / (CELL / 4)))
        for i in range(n + 1):
            lat = a[0] + (b[0] - a[0]) * i // n
            lon = a[1] + (b[1] - a[1]) * i // n
            found.add((lat // CELL, lon // CELL))
    return found


def encode_way(kmh, piece):
    out = struct.pack(">BHii", kmh, len(piece), piece[0][0], piece[0][1])
    for a, b in zip(piece, piece[1:]):
        out += struct.pack(">hh", b[0] - a[0], b[1] - a[1])
    return out


def main():
    source, target = sys.argv[1], sys.argv[2]
    cells = {}
    ways = 0
    with open(source, encoding="utf-8") as f:
        for line in f:
            line = line.strip().lstrip("\x1e")
            if not line:
                continue
            feature = json.loads(line)
            tags = feature.get("properties") or {}
            kmh = parse_maxspeed(tags.get("maxspeed", ""))
            if kmh is None or not tags.get("highway"):
                continue
            for coords in lines(feature["geometry"]):
                for piece in pieces(coords):
                    blob = encode_way(kmh, piece)
                    ways += 1
                    for cell in cells_of(piece):
                        cells.setdefault(cell, []).append(blob)
    if not cells:
        sys.exit("No roads with a speed limit were found")

    keys = sorted(cells)
    packed = [zlib.compress(struct.pack(">i", len(cells[k])) + b"".join(cells[k]), 9) for k in keys]
    header = 6 + 4 + 4 + 16 * len(keys)
    out = bytearray(b"RRLIM1" + struct.pack(">ii", CELL, len(keys)))
    offset = header
    for key, blob in zip(keys, packed):
        out += struct.pack(">iiii", key[0], key[1], offset, len(blob))
        offset += len(blob)
    for blob in packed:
        out += blob
    with open(target, "wb") as f:
        f.write(out)
    print(f"{ways} roads with a limit, {len(keys)} cells, {len(out) / 1024 / 1024:.1f} MB")


if __name__ == "__main__":
    main()
