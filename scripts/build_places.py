#!/usr/bin/env python3
"""Builds the app's offline place search index from `osmium export -f geojsonseq` output.

Usage: build_places.py named.geojsonseq places.tsv
Each output line: name, kind, latitude, longitude, other names, address (tab separated).
"""
import json
import sys

# The first matching tag decides the kind shown in the app.
KEYS = ("place", "shop", "amenity", "tourism", "leisure", "office", "railway", "aeroway",
        "healthcare", "historic", "natural", "building", "landuse", "highway")
SKIP = {("railway", "rail"), ("railway", "abandoned"), ("highway", "bus_stop"), ("highway", "proposed")}


def points(coordinates):
    if coordinates and isinstance(coordinates[0], (int, float)):
        yield coordinates
    else:
        for part in coordinates:
            yield from points(part)


def clean(value):
    return " ".join(str(value).split())


def address_of(tags):
    """A one line street address from the addr:* tags, or an empty string."""
    if tags.get("addr:full"):
        return clean(tags["addr:full"])
    street = " ".join(x for x in (clean(tags.get("addr:housenumber", "")), clean(tags.get("addr:street", ""))) if x)
    parts = [street] + [clean(tags.get(k, "")) for k in ("addr:suburb", "addr:neighbourhood", "addr:city", "addr:postcode", "addr:state")]
    seen = []
    for part in parts:
        if part and part not in seen:
            seen.append(part)
    return ", ".join(seen)


def kind_of(tags):
    for key in KEYS:
        value = tags.get(key)
        if value and (key, value) not in SKIP:
            if key == "highway":
                return "road"
            return key if value == "yes" else value
    return None


def entries(lines):
    seen = set()
    for line in lines:
        line = line.strip().lstrip("\x1e")
        if not line:
            continue
        feature = json.loads(line)
        tags = feature.get("properties") or {}
        name = clean(tags.get("name", ""))
        kind = kind_of(tags)
        address = address_of(tags)
        if not name and tags.get("addr:housenumber") and tags.get("addr:street"):
            # A building with an address but no name can still be found by its address.
            name = clean(tags["addr:housenumber"] + " " + tags["addr:street"])
            kind = "address"
        if not name or not kind:
            continue
        found = list(points(feature["geometry"]["coordinates"]))
        if not found:
            continue
        lons = [p[0] for p in found]
        lats = [p[1] for p in found]
        lat = (min(lats) + max(lats)) / 2
        lon = (min(lons) + max(lons)) / 2
        # Long roads come in many pieces; keep one per name in each area of about 2 km.
        key = (name.lower(), kind, round(lat * 50), round(lon * 50))
        if key in seen:
            continue
        seen.add(key)
        others = [clean(tags[k]) for k in ("name:en", "name:ms", "alt_name", "brand", "short_name") if tags.get(k)]
        others = ", ".join(dict.fromkeys(o for o in others if o.lower() != name.lower()))
        yield f"{name}\t{clean(kind)}\t{lat:.5f}\t{lon:.5f}\t{others}\t{address}"


if __name__ == "__main__":
    count = 0
    with open(sys.argv[1], encoding="utf-8") as source, open(sys.argv[2], "w", encoding="utf-8", newline="\n") as out:
        for entry in entries(source):
            out.write(entry + "\n")
            count += 1
    if count == 0:
        raise SystemExit("No named places found")
    print(f"{count} places")
