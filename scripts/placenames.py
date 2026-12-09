"""Name the EOT20 model points after a nearby place, from GeoNames.

    python3 placenames.py tide_stations.json allCountries.txt out/tide_stations.json

allCountries.txt is the GeoNames gazetteer (CC-BY 4.0, 1.8 GB unzipped):
https://download.geonames.org/export/dump/allCountries.zip

A point takes the biggest settlement within PREFER_KM of its nearest one (or a city of CITY_POP
anywhere within TOWN_KM), else the nearest cape, island, bay or the like within FEATURE_KM, else
it is named by distance and bearing from the nearest of either, "25 km NW of Nouakchott". One with
nothing named within MAX_KM keeps eotpoints.py's coordinates.
"""
import json
import math
import os
import re
import sys

TOWN_KM = 10
PREFER_KM = 5
CITY_POP = 100_000  # a city this big anywhere within TOWN_KM beats its suburbs
FEATURE_KM = 15
MAX_KM = 300
CELL_DEG = 1
# Lived-in places: abandoned, historical, destroyed and "section of" places are left out.
TOWNS = {"PPL", "PPLA", "PPLA2", "PPLA3", "PPLA4", "PPLA5", "PPLC", "PPLF", "PPLG", "PPLL", "PPLR", "PPLS"}
# What a stretch of coast is named after.
COAST = {"CAPE", "PT", "PTS", "PEN", "ISL", "ISLS", "ISLET", "ISLF", "ATOL", "BCH", "BCHS", "SPIT",
         "BAY", "BAYS", "COVE", "INLT", "FJD", "FJDS", "LGN", "HBR", "SD", "GULF", "ESTY", "STRT"}
MAX_NAME = 30      # longer names (mostly settlement schemes and camps) are passed over
JUNK = {"ninguno", "none", "unnamed"}


def clean(name):
    """The name without bracketed asides ("Atastillo (Los Chanes)"), or None if it's no use."""
    name = re.sub(r"\s*[\[(][^\])]*[\])]", "", name).strip()
    if not name or len(name) > MAX_NAME or name.lower() in JUNK or "phantom" in name.lower():
        return None
    return name


def haversine_km(lat1, lon1, lat2, lon2):
    p1, p2 = math.radians(lat1), math.radians(lat2)
    a = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(lon2 - lon1) / 2) ** 2
    return 2 * 6371 * math.asin(min(1, math.sqrt(a)))


def bearing(lat1, lon1, lat2, lon2):
    """Compass point from (lat1, lon1) towards (lat2, lon2)."""
    p1, p2, dl = math.radians(lat1), math.radians(lat2), math.radians(lon2 - lon1)
    deg = math.degrees(math.atan2(math.sin(dl) * math.cos(p2),
                                  math.cos(p1) * math.sin(p2) - math.sin(p1) * math.cos(p2) * math.cos(dl)))
    return ["N", "NE", "E", "SE", "S", "SW", "W", "NW"][round(deg / 45) % 8]


def cell(lat, lon):
    return math.floor(lat / CELL_DEG), math.floor(lon / CELL_DEG)


def cells_around(lat, lon, km):
    dlat = math.ceil(km / 111 / CELL_DEG)
    dlon = min(180, math.ceil(km / (111 * max(0.05, math.cos(math.radians(lat)))) / CELL_DEG))
    ci, cj = cell(lat, lon)
    for i in range(ci - dlat, ci + dlat + 1):
        for j in range(cj - dlon, cj + dlon + 1):
            yield i, (j + 180 // CELL_DEG) % (360 // CELL_DEG) - 180 // CELL_DEG


def load_places(path, points):
    """GeoNames towns and coastal features within MAX_KM of any point, by grid cell."""
    wanted = {c for lat, lon in points for c in cells_around(lat, lon, MAX_KM)}
    grid = {}
    for line in open(path, encoding="utf-8"):
        f = line.split("\t", 15)
        code = f[7]
        if code not in TOWNS and code not in COAST:
            continue
        lat, lon = float(f[4]), float(f[5])
        key = cell(lat, lon)
        name = clean(f[1]) if key in wanted else None
        if name:
            grid.setdefault(key, []).append((name, lat, lon, code in TOWNS, int(f[14] or 0)))
    return grid


def nearby(grid, lat, lon, km):
    """Places within km of (lat, lon), nearest first, as (km, name, lat, lon, is_town, population)."""
    found = []
    for key in cells_around(lat, lon, km):
        for name, plat, plon, town, pop in grid.get(key, ()):
            d = haversine_km(lat, lon, plat, plon)
            if d <= km:
                found.append((d, name, plat, plon, town, pop))
    return sorted(found)


def place_name(grid, lat, lon):
    found = nearby(grid, lat, lon, 50) or nearby(grid, lat, lon, MAX_KM)
    if not found:
        return None
    towns = [p for p in found if p[4] and p[0] <= TOWN_KM]
    if towns:
        near = [p for p in towns if p[0] <= towns[0][0] + PREFER_KM or p[5] >= CITY_POP]
        return max(near, key=lambda p: p[5])[1]
    coast = [p for p in found if not p[4] and p[0] <= FEATURE_KM]
    if coast:
        return coast[0][1]
    d, name, plat, plon = found[0][:4]
    return f"{5 * round(d / 5)} km {bearing(plat, plon, lat, lon)} of {name}"


def main():
    cat_path, places_path, out_path = sys.argv[1:4]
    cat = json.load(open(cat_path, encoding="utf-8"))
    rows = [r for r in cat["stations"] if r[0].startswith("eot20:")]
    grid = load_places(places_path, [(r[3], r[4]) for r in rows])
    named = 0
    for row in rows:
        name = place_name(grid, row[3], row[4])
        if name:
            row[1] = name
            named += 1
    if "GeoNames" not in cat["source"]:
        cat["source"] += ", named after nearby places from GeoNames (CC-BY 4.0)"
    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    json.dump(cat, open(out_path, "w", encoding="utf-8"), separators=(",", ":"), ensure_ascii=False)
    print(f"{named} of {len(rows)} model points named")


if __name__ == "__main__":
    main()
