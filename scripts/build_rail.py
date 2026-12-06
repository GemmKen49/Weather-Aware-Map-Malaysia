#!/usr/bin/env python3
"""Turns a GTFS static ZIP into the compact rail.json the app imports.

Usage: build_rail.py gtfs.zip rail.json [tracks.geojsonseq]

The optional third file holds OpenStreetMap railway ways (osmium export, GeoJSON sequence).
With it, every connection gets a "shape" that follows the real track; without it, or where a
station can't be matched to track, the app draws a straight line.
"""
import heapq
import math
import csv
import io
import json
import sys
import zipfile


def rows(archive, name):
    member = next((n for n in archive.namelist() if n.rsplit("/", 1)[-1] == name), None)
    if member is None:
        raise SystemExit(f"GTFS file is missing {name}")
    with archive.open(member) as raw:
        reader = csv.DictReader(io.TextIOWrapper(raw, encoding="utf-8-sig"))
        return [{k.strip(): (v or "").strip() for k, v in row.items() if k} for row in reader]


def seconds(value):
    if not value:
        return None
    h, m, s = (int(x) for x in value.split(":"))
    return h * 3600 + m * 60 + s


def build(source):
    with zipfile.ZipFile(source) as archive:
        stops = {r["stop_id"]: r for r in rows(archive, "stops.txt")}
        lines = {
            r["route_id"]: r.get("route_long_name") or r.get("route_short_name") or r["route_id"]
            for r in rows(archive, "routes.txt")
        }
        trips = {r["trip_id"]: r["route_id"] for r in rows(archive, "trips.txt")}
        sequences = {}
        for r in rows(archive, "stop_times.txt"):
            sequences.setdefault(r["trip_id"], []).append(r)

    edges = {}
    for trip_id, calls in sequences.items():
        if trip_id not in trips:
            continue
        line = lines.get(trips[trip_id], trips[trip_id])
        calls.sort(key=lambda r: int(r["stop_sequence"]))
        for a, b in zip(calls, calls[1:]):
            start = seconds(a.get("departure_time") or a.get("arrival_time"))
            end = seconds(b.get("arrival_time") or b.get("departure_time"))
            ride = end - start if start is not None and end is not None and end > start else 120
            key = (a["stop_id"], b["stop_id"], line)
            edges[key] = min(ride, edges.get(key, ride))

    used = {s for a, b, _ in edges for s in (a, b)}
    missing = used - stops.keys()
    if missing:
        raise SystemExit(f"stop_times.txt refers to unknown stops: {sorted(missing)[:5]}")
    return {
        "stations": [
            {"id": s, "name": stops[s]["stop_name"], "lat": float(stops[s]["stop_lat"]), "lon": float(stops[s]["stop_lon"])}
            for s in sorted(used)
        ],
        "edges": [{"from": a, "to": b, "line": line, "seconds": t} for (a, b, line), t in sorted(edges.items())],
    }


def metres(a, b):
    """Equirectangular distance between (lat, lon) pairs; plenty accurate at city scale."""
    k = math.cos(math.radians((a[0] + b[0]) / 2))
    return math.hypot((a[0] - b[0]) * 111320.0, (a[1] - b[1]) * 111320.0 * k)


TRACK_KINDS = {"subway": 1.0, "light_rail": 1.0, "monorail": 1.0, "rail": 2.0}  # rail is penalised: prefer metro tracks
CELL = 0.003  # degrees, about 330 m
SNAP_M = 400.0


def track_graph(path):
    """Builds {node: [(neighbour, metres)]} from railway ways in a GeoJSON sequence."""
    graph = {}
    with open(path, encoding="utf-8") as src:
        for text in src:
            text = text.strip().lstrip("\x1e")
            if not text:
                continue
            try:
                feature = json.loads(text)
            except ValueError:
                continue
            geometry = feature.get("geometry") or {}
            weight = TRACK_KINDS.get((feature.get("properties") or {}).get("railway"))
            if weight is None:
                continue
            parts = geometry.get("coordinates") if geometry.get("type") == "MultiLineString" else [geometry.get("coordinates")]
            if geometry.get("type") not in ("LineString", "MultiLineString"):
                continue
            for part in parts:
                nodes = [(round(lat, 6), round(lon, 6)) for lon, lat in part]
                for a, b in zip(nodes, nodes[1:]):
                    if a == b:
                        continue
                    d = metres(a, b) * weight
                    graph.setdefault(a, []).append((b, d))
                    graph.setdefault(b, []).append((a, d))
    return graph


def grid_of(graph):
    grid = {}
    for node in graph:
        grid.setdefault((int(node[0] // CELL), int(node[1] // CELL)), []).append(node)
    return grid


def snap(grid, point):
    cx, cy = int(point[0] // CELL), int(point[1] // CELL)
    best, best_d = None, SNAP_M
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for node in grid.get((cx + dx, cy + dy), ()):
                d = metres(point, node)
                if d < best_d:
                    best, best_d = node, d
    return best


def trace(graph, start, goal, limit):
    """Dijkstra along track from start to goal, giving up beyond limit (weighted metres)."""
    best = {start: 0.0}
    came = {}
    queue = [(0.0, start)]
    while queue:
        d, node = heapq.heappop(queue)
        if node == goal:
            out = [node]
            while node in came:
                node = came[node]
                out.append(node)
            return out[::-1]
        if d > best.get(node, math.inf) or d > limit:
            continue
        for nxt, w in graph.get(node, ()):
            nd = d + w
            if nd < best.get(nxt, math.inf):
                best[nxt] = nd
                came[nxt] = node
                heapq.heappush(queue, (nd, nxt))
    return None


def simplify(points, min_gap=5.0):
    out = [points[0]]
    for p in points[1:-1]:
        if metres(out[-1], p) >= min_gap:
            out.append(p)
    out.append(points[-1])
    return out


def add_shapes(network, tracks_path):
    graph = track_graph(tracks_path)
    if not graph:
        print("No track geometry found; connections stay straight")
        return 0
    grid = grid_of(graph)
    where = {s["id"]: (s["lat"], s["lon"]) for s in network["stations"]}
    snapped = {sid: snap(grid, p) for sid, p in where.items()}
    cache, done = {}, 0
    for edge in network["edges"]:
        a, b = where[edge["from"]], where[edge["to"]]
        key = (edge["from"], edge["to"])
        if key not in cache:
            na, nb = snapped[edge["from"]], snapped[edge["to"]]
            straight = metres(a, b)
            found = trace(graph, na, nb, (straight * 3 + 1000) * 2) if na and nb and na != nb else None
            real = None
            if found:
                length = sum(metres(p, q) for p, q in zip(found, found[1:]))
                if length <= straight * 3 + 1000:
                    real = [a] + simplify(found) + [b]
            cache[key] = real
        if cache[key]:
            edge["shape"] = [[round(lat, 5), round(lon, 5)] for lat, lon in cache[key]]
            done += 1
    return done


if __name__ == "__main__":
    network = build(sys.argv[1])
    if not network["edges"]:
        raise SystemExit("No rail connections found")
    if len(sys.argv) > 3:
        shaped = add_shapes(network, sys.argv[3])
        print(f"{shaped} of {len(network['edges'])} connections follow real track")
    with open(sys.argv[2], "w", encoding="utf-8") as out:
        json.dump(network, out, ensure_ascii=False, separators=(",", ":"))
    print(f"{len(network['stations'])} stations, {len(network['edges'])} connections")
