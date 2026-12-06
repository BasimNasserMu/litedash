#!/usr/bin/env python3
"""Build the data for the map demo on litedash.dev (site/data/map-demo.json).

Real streets of Mexico City (Reforma / Angel de la Independencia / Juarez / Roma Norte) from
OpenStreetMap, pre-projected to SVG coordinates so the page never fetches tiles or calls an API.

    python3 tools/web-map-demo.py [--cache DIR]

Network use happens only here, at build time:
  * one Overpass API query (roads, parks, fuel/cafe/parking POIs in the bounding box);
  * one OSRM route per demo place (9 calls, 1 s apart) from a fixed start next to the Angel.
Raw responses are cached in --cache (default: a temp dir) and reused on the next run, never
written into the repo. Map data (c) OpenStreetMap contributors, ODbL.
"""
import argparse
import json
import math
import pathlib
import sys
import tempfile
import time
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "site" / "data" / "map-demo.json"
UA = "LiteDash-site-builder"

# Bounding box (south, west, north, east): ~2.8 x 2.3 km (east edge of Chapultepec park to Roma Norte)
S, W, N, E = 19.4130, -99.1805, 19.4335, -99.1540
START = (19.42665, -99.16905)  # Paseo de la Reforma, just west of the Angel (lat, lon)
VIEW_W = 1000  # SVG width; height follows the bbox aspect
CATEGORIES = ("fuel", "cafe", "parking")
PER_CATEGORY = 3
SKIP_NAMES = {"Estacionamineto Leibnitz"}  # misspelled in OSM: better fix it upstream than show it
DEFAULT_SPEED = 50  # typical urban limit in CDMX when OSM has no maxspeed (marked "typical" in JSON)

ROAD_CLASS = {  # highway -> drawing class (0 = big avenue ... 2 = local street)
    "motorway": 0, "trunk": 0, "primary": 0, "motorway_link": 0, "trunk_link": 0, "primary_link": 0,
    "secondary": 1, "tertiary": 1, "secondary_link": 1, "tertiary_link": 1,
    "residential": 2, "unclassified": 2, "living_street": 2,
}


def fetch(url, cache, data=None):
    cache.parent.mkdir(parents=True, exist_ok=True)
    if cache.exists():
        return json.loads(cache.read_text())
    req = urllib.request.Request(url, data=data, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=120) as r:
        raw = r.read()
    cache.write_bytes(raw)
    time.sleep(1)  # be gentle with the public servers
    return json.loads(raw)


# ── projection ───────────────────────────────────────────
KX = math.cos(math.radians((S + N) / 2))
SCALE = VIEW_W / ((E - W) * KX)
VIEW_H = round((N - S) * SCALE)
M_PER_UNIT = (E - W) * KX * 111320 / VIEW_W


def proj(lat, lon):
    return ((lon - W) * KX * SCALE, (N - lat) * SCALE)


def dp(pts, tol):
    """Douglas-Peucker simplification (closed rings are split in two halves)."""
    if len(pts) < 3:
        return pts
    if len(pts) > 4 and pts[0] == pts[-1]:
        h = len(pts) // 2
        return dp(pts[: h + 1], tol)[:-1] + dp(pts[h:], tol)
    (x1, y1), (x2, y2) = pts[0], pts[-1]
    dx, dy = x2 - x1, y2 - y1
    norm = math.hypot(dx, dy) or 1e-9
    best, idx = 0, 0
    for i in range(1, len(pts) - 1):
        x, y = pts[i]
        d = abs(dy * x - dx * y + x2 * y1 - y2 * x1) / norm
        if d > best:
            best, idx = d, i
    if best <= tol:
        return [pts[0], pts[-1]]
    return dp(pts[: idx + 1], tol)[:-1] + dp(pts[idx:], tol)


def join_nums(vals):
    """Numbers joined with the fewest separators (a minus sign separates by itself)."""
    out = ""
    for i, v in enumerate(vals):
        s = str(v)
        out += s if (i == 0 or s.startswith("-")) else " " + s
    return out


def path_d(lines):
    """Relative SVG path for several polylines (integer coords)."""
    out, cx, cy = [], 0, 0
    for pts in lines:
        q = [(round(x), round(y)) for x, y in pts]
        q = [p for i, p in enumerate(q) if i == 0 or p != q[i - 1]]
        if len(q) < 2:
            continue
        x0, y0 = q[0]
        rel = []
        px, py = x0, y0
        for x, y in q[1:]:
            rel += [x - px, y - py]
            px, py = x, y
        out.append("m" + join_nums([x0 - cx, y0 - cy]) + "l" + join_nums(rel))
        cx, cy = px, py
    return "".join(out)


def clip_box(pts, pad=40):
    return all(-pad <= x <= VIEW_W + pad and -pad <= y <= VIEW_H + pad for x, y in pts)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cache", default=str(pathlib.Path(tempfile.gettempdir()) / "litedash-map-demo"))
    cache = pathlib.Path(ap.parse_args().cache)

    bbox = f"{S},{W},{N},{E}"
    hw = "|".join(ROAD_CLASS)
    q = (f'[out:json][timeout:90];'
         f'(way["highway"~"^({hw})$"]({bbox});way["leisure"="park"]({bbox}););out geom tags;'
         f'nwr["amenity"~"^({"|".join(CATEGORIES)})$"]({bbox});out center tags;')
    osm = fetch("https://overpass-api.de/api/interpreter", cache / "overpass.json",
                urllib.parse.urlencode({"data": q}).encode())

    roads = {0: [], 1: [], 2: []}
    parks = []
    speed_by_name = {}
    names = {}  # labeled avenue name -> all its points
    pois = {c: [] for c in CATEGORIES}
    for el in osm["elements"]:
        t = el.get("tags", {})
        if el["type"] == "way" and "highway" in t and "geometry" in el:
            pts = dp([proj(g["lat"], g["lon"]) for g in el["geometry"]], 1.2)
            roads[ROAD_CLASS[t["highway"]]].append(pts)
            nm = t.get("name")
            if nm and t.get("maxspeed", "").isdigit():
                speed_by_name.setdefault(nm, []).append(int(t["maxspeed"]))
        elif t.get("leisure") == "park" and "geometry" in el:
            pts = dp([proj(g["lat"], g["lon"]) for g in el["geometry"]], 1.5)
            if len(pts) > 3:
                parks.append(pts)
        elif t.get("amenity") in CATEGORIES:
            c = el.get("center") or ({"lat": el["lat"], "lon": el["lon"]} if "lat" in el else None)
            if not c or not t.get("name") or t["name"] in SKIP_NAMES:
                continue
            x, y = proj(c["lat"], c["lon"])
            if not (30 < x < VIEW_W - 30 and 30 < y < VIEW_H - 30):
                continue
            pois[t["amenity"]].append({"name": t["name"], "lat": c["lat"], "lon": c["lon"]})

    sx, sy = proj(*START)
    places = []
    for cat in CATEGORIES:
        seen, chosen = set(), []
        for p in sorted(pois[cat], key=lambda p: math.dist(proj(p["lat"], p["lon"]), (sx, sy))):
            pp = proj(p["lat"], p["lon"])
            if p["name"] in seen or any(math.dist(pp, proj(c["lat"], c["lon"])) * M_PER_UNIT < 80 for c in chosen):
                continue  # same place mapped twice
            d = math.dist(proj(p["lat"], p["lon"]), (sx, sy)) * M_PER_UNIT
            if d < 350:  # too close for an interesting route
                continue
            seen.add(p["name"])
            chosen.append(p)
            if len(chosen) == PER_CATEGORY:
                break
        if len(chosen) < PER_CATEGORY:
            sys.exit(f"not enough named {cat} places in the bbox ({len(chosen)})")
        for i, p in enumerate(chosen):
            coords = f"{START[1]},{START[0]};{p['lon']},{p['lat']}"
            url = (f"https://router.project-osrm.org/route/v1/driving/{coords}"
                   f"?overview=full&geometries=geojson&steps=true")
            r = fetch(url, cache / f"route-{p['lat']:.6f}_{p['lon']:.6f}.json")
            if r.get("code") != "Ok":
                sys.exit(f"OSRM failed for {p['name']}: {r.get('code')}")
            route = r["routes"][0]
            line = dp([proj(lat, lon) for lon, lat in route["geometry"]["coordinates"]], 0.8)
            if not clip_box(line, 80):
                print(f"warning: route to {p['name']} leaves the map", file=sys.stderr)
            steps, cum = [], 0.0
            for st in route["legs"][0]["steps"]:
                m = st["maneuver"]
                name = st.get("name") or ""
                spd = speed_by_name.get(name)
                lim = max(set(spd), key=spd.count) if spd else None
                steps.append({
                    "t": m["type"], "m": m.get("modifier", ""), "n": name,
                    "x": m.get("exit", 0), "at": round(cum), "d": round(st["distance"]),
                    "p": [round(v) for v in proj(m["location"][1], m["location"][0])],
                    "s": lim or DEFAULT_SPEED, **({} if lim else {"typ": 1}),
                })
                cum += st["distance"]
            px, py = proj(p["lat"], p["lon"])
            places.append({
                "cat": cat, "name": p["name"], "p": [round(px), round(py)],
                "km": round(route["distance"] / 1000, 2), "min": max(1, round(route["duration"] / 60)),
                "route": [[round(x), round(y)] for x, y in line], "steps": steps,
            })

    # labels for the big avenues: along the farthest pair of points of all their segments
    LABELED = ("Avenida Paseo de la Reforma", "Avenida Insurgentes Sur", "Avenida Insurgentes Centro",
               "Avenida Chapultepec")
    for el in osm["elements"]:
        t = el.get("tags", {})
        if el["type"] == "way" and t.get("name") in LABELED and "geometry" in el:
            names.setdefault(t["name"], []).extend(proj(g["lat"], g["lon"]) for g in el["geometry"])
    labels = []
    for nm, pts in names.items():
        pts = [p for p in pts if 0 <= p[0] <= VIEW_W and 0 <= p[1] <= VIEW_H]
        if len(pts) < 2:
            continue
        a = min(pts, key=lambda p: p[0] + p[1] * 0.01)
        b = max(pts, key=lambda p: math.dist(p, a))
        if math.dist(a, b) < 200:
            continue
        ang = math.degrees(math.atan2(b[1] - a[1], b[0] - a[0]))
        ang = ang - 180 if ang > 90 else ang + 180 if ang < -90 else ang
        mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
        if math.dist(mid, (sx, sy)) < 150:  # keep the label away from the car at the start
            mid = (mid[0] + (b[0] - mid[0]) * 0.5, mid[1] + (b[1] - mid[1]) * 0.5)
        m = min(pts, key=lambda p: math.dist(p, mid))  # sit on the real road
        labels.append({"t": nm.replace("Avenida ", "Av. "), "p": [round(m[0]), round(m[1])], "a": round(ang)})

    data = {
        "v": 1, "w": VIEW_W, "h": VIEW_H, "mpu": round(M_PER_UNIT, 4),
        "start": [round(sx), round(sy)],
        "roads": [(path_d(roads[k])) for k in (0, 1, 2)],
        "parks": (path_d(parks)),
        "labels": labels,
        "places": places,
        "credit": "© OpenStreetMap contributors (ODbL)",
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")))
    print(f"{OUT.relative_to(ROOT)}: {OUT.stat().st_size} bytes; "
          f"roads {[len(roads[k]) for k in (0, 1, 2)]}, parks {len(parks)}, places {len(places)}")


if __name__ == "__main__":
    main()
