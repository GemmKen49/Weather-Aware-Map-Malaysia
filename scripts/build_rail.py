#!/usr/bin/env python3
"""Turns a GTFS static ZIP into the compact rail.json the app imports.

Usage: build_rail.py gtfs.zip rail.json
"""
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


if __name__ == "__main__":
    network = build(sys.argv[1])
    if not network["edges"]:
        raise SystemExit("No rail connections found")
    with open(sys.argv[2], "w", encoding="utf-8") as out:
        json.dump(network, out, ensure_ascii=False, separators=(",", ":"))
    print(f"{len(network['stations'])} stations, {len(network['edges'])} connections")
