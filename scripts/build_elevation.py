#!/usr/bin/env python3
"""Builds the app's offline elevation file (elevation.dem) for Peninsular Malaysia from SRTM tiles.

Usage: build_elevation.py out/elevation.dem [--step 3] [--local DIR]
The tiles come from the public AWS terrain tiles (one 1 arc-second .hgt.gz per degree). --step keeps every Nth sample:
3 gives 3 arc-seconds (about 90 m), 6 gives about 180 m and a smaller file. --local reads the .hgt.gz files from a
folder instead of downloading them.

File layout (big-endian): b"RRDEM1", int32 tile count, int32 samples per side, then per tile int16 lat, int16 lon
(south-west corner), int32 offset, int32 length; then each tile as zlib-compressed int16 heights, north row first,
every row stored as differences from the sample on its left. -32768 means no data. See core/ElevationGrid.kt.
"""
import argparse
import gzip
import os
import struct
import sys
import time
import urllib.error
import urllib.request
import zlib

import numpy as np

URL = "https://s3.amazonaws.com/elevation-tiles-prod/skadi/N{lat:02d}/N{lat:02d}E{lon:03d}.hgt.gz"

# South-west corners of the one-degree tiles that touch the peninsula (leaves out the open sea and Sumatra).
TILES = [
    (1, 103), (1, 104),
    (2, 101), (2, 102), (2, 103),
    (3, 101), (3, 102), (3, 103),
    (4, 100), (4, 101), (4, 102), (4, 103),
    (5, 100), (5, 101), (5, 102), (5, 103),
    (6, 99), (6, 100), (6, 101), (6, 102),
]


def fetch(lat, lon, local):
    if local:
        path = os.path.join(local, f"N{lat:02d}E{lon:03d}.hgt.gz")
        return open(path, "rb").read() if os.path.exists(path) else None
    url = URL.format(lat=lat, lon=lon)
    for _ in range(4):
        try:
            with urllib.request.urlopen(url, timeout=180) as response:
                return response.read()
        except urllib.error.HTTPError as e:
            if e.code in (403, 404):  # a tile that does not exist
                return None
            time.sleep(3)
        except Exception:
            time.sleep(3)
    sys.exit(f"Could not download {url}")


def encode(heights):
    """Row-wise differences as big-endian int16, then zlib. Differences wrap like int16 on purpose."""
    m = heights.astype(np.int16)
    d = m.copy()
    d[:, 1:] = m[:, 1:] - m[:, :-1]
    return zlib.compress(d.astype(">i2").tobytes(), 9)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output")
    parser.add_argument("--step", type=int, default=3, choices=(1, 2, 3, 4, 5, 6, 8, 9, 10, 12))
    parser.add_argument("--local")
    args = parser.parse_args()
    side = 3600 // args.step + 1

    blobs = []
    for lat, lon in TILES:
        data = fetch(lat, lon, args.local)
        if data is None:
            print(f"N{lat:02d}E{lon:03d}: not available, skipped")
            continue
        raw = gzip.decompress(data)
        count = len(raw) // 2
        size = int(round(count ** 0.5))
        if size * size != count or size != 3601:
            print(f"N{lat:02d}E{lon:03d}: unexpected size {size}, skipped")
            continue
        grid = np.frombuffer(raw, dtype=">i2").reshape(size, size)[:: args.step, :: args.step]
        blob = encode(np.ascontiguousarray(grid))
        blobs.append((lat, lon, blob))
        print(f"N{lat:02d}E{lon:03d}: {len(blob) / 1024:.0f} KB")

    if len(blobs) < 10:
        sys.exit(f"Only {len(blobs)} tiles found; the download probably failed")

    header = 6 + 4 + 4 + 12 * len(blobs)
    out = bytearray(b"RRDEM1" + struct.pack(">ii", len(blobs), side))
    offset = header
    for lat, lon, blob in blobs:
        out += struct.pack(">hhii", lat, lon, offset, len(blob))
        offset += len(blob)
    for _, _, blob in blobs:
        out += blob
    with open(args.output, "wb") as f:
        f.write(out)
    print(f"{len(blobs)} tiles, {len(out) / 1024 / 1024:.1f} MB")


if __name__ == "__main__":
    main()
