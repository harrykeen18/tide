"""Add EOT20 model points along coasts that have no gauge.

    venv/bin/pip install numpy netCDF4
    venv/bin/python eotpoints.py tide_stations.json EOT20/ocean_tides land-50m.json out/tide_stations.json

EOT20 (DGFI-TUM, CC-BY 4.0) is a global ocean tide model from satellite altimetry:
https://www.seanoe.org/data/00683/79489/ (ocean_tides/*_ocean_eot20.nc, 1/8 degree, 17 constituents).
The coast is Natural Earth land-50m as TopoJSON: https://cdn.jsdelivr.net/npm/world-atlas@2.0.2/land-50m.json

Checked against the catalogue's gauges (2026-11), EOT20 adds ~5 cm of error and ~5 min of timing on
open coasts, but in lagoons, estuaries and inland waters it gives the open sea's tide, which can be
hours and metres out. So a model point is only made where no gauge is within GAP_KM, from an ocean
cell within MAX_CELL_KM of the coast. Its "Model ..." name is a placeholder: run placenames.py next
to name it after a nearby place.
"""
import glob
import json
import math
import os
import sys

import netCDF4
import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import tidefit as tf  # noqa: E402

SPACING_KM = 30       # along the coast, and the closest two model points may be
GAP_KM = 50           # a coast point with a gauge this close needs no model point
MAX_CELL_KM = 15      # nearest EOT20 ocean cell; beyond ~30 km the check found nothing usable
MIN_LAT = -60         # no Antarctica
CHECK_RMS_MM = 140    # EOT20's median error against held-out gauge readings, weather included
# EOT20 phases are Greenwich lags; tidefit's daily constituents differ from them by a quarter turn
# (measured across the gauges: K1 +90, O1/P1/Q1 +270; J1 follows K1). S1 is left out: in EOT20 it
# is mostly atmospheric and its offset couldn't be measured.
PHASE_OFFSET = {"K1": 90, "J1": 90, "O1": 270, "P1": 270, "Q1": 270, "SA": 270}
SKIP = {"S1"}
NAMES = [c[0] for c in tf.CONSTITUENTS]


def coast_points(topo_path):
    """Points every SPACING_KM along every coastline arc, as (lat, lon)."""
    topo = json.load(open(topo_path))
    sc, tr = topo["transform"]["scale"], topo["transform"]["translate"]
    out = []
    for arc in topo["arcs"]:
        a = np.cumsum(np.array(arc, dtype=float), axis=0)
        lon, lat = a[:, 0] * sc[0] + tr[0], a[:, 1] * sc[1] + tr[1]
        carry = 0.0
        for k in range(len(lon) - 1):
            # The antimeridian cut is not a coast.
            if abs(abs(lon[k]) - 180) < 1e-6 and abs(abs(lon[k + 1]) - 180) < 1e-6:
                continue
            seg = tf.haversine_km(lat[k], lon[k], lat[k + 1], lon[k + 1])
            pos = SPACING_KM - carry
            while pos <= seg:
                f = pos / seg
                out.append((lat[k] + f * (lat[k + 1] - lat[k]), lon[k] + f * (lon[k + 1] - lon[k])))
                pos += SPACING_KM
            carry = (carry + seg) % SPACING_KM
    return [p for p in out if p[0] > MIN_LAT]


class Near:
    """Fast "anything within r km?" over points, bucketed by 1-degree cells."""

    def __init__(self):
        self.cells = {}

    def add(self, lat, lon):
        self.cells.setdefault((math.floor(lat), math.floor(lon) % 360), []).append((lat, lon))

    def within(self, lat, lon, km):
        dlat = km / 111.0 + 1
        dlon = km / (111.0 * max(0.05, math.cos(math.radians(lat)))) + 1
        for i in range(math.floor(lat - dlat), math.floor(lat + dlat) + 1):
            for j in range(math.floor(lon - dlon), math.floor(lon + dlon) + 1):
                for p in self.cells.get((i, j % 360), ()):
                    if tf.haversine_km(lat, lon, p[0], p[1]) < km:
                        return True
        return False


def load_eot(eot_dir):
    grids = {}
    for path in sorted(glob.glob(os.path.join(eot_dir, "*_ocean_eot20.nc"))):
        name = os.path.basename(path).split("_")[0].upper()
        if name in SKIP or name not in NAMES:
            continue
        with netCDF4.Dataset(path) as ds:
            v = ds.variables
            lat, lon = v["lat"][:].filled(np.nan), v["lon"][:].filled(np.nan)
            assert v["amplitude"].units == "cm"
            grids[name] = (v["amplitude"][:].filled(np.nan) / 100.0, v["phase"][:].filled(np.nan))
    return lat, lon, grids


def nearest_cell(lat, lon, valid, glat, glon):
    i0 = int(np.argmin(np.abs(lat - glat)))
    j0 = int(np.argmin(np.abs(((lon - glon) + 180) % 360 - 180)))
    reach = int(MAX_CELL_KM / (13.9 * max(0.1, math.cos(math.radians(glat))))) + 2
    best = None
    for i in range(max(0, i0 - reach), min(len(lat), i0 + reach + 1)):
        for j in range(j0 - reach, j0 + reach + 1):
            jj = j % (len(lon) - 1)  # the last column repeats the first (0 and 360)
            if valid[i, jj]:
                km = tf.haversine_km(glat, glon, lat[i], lon[jj])
                if km <= MAX_CELL_KM and (best is None or km < best[0]):
                    best = (km, i, jj)
    return best


def lat_hat(amp, pha):
    """(z0 above LAT, HAT above LAT) for each row, over 2020-2039 at 30 minutes, as tidefit does."""
    days = np.arange(tf.to_days(tf.dt.datetime(2020, 1, 1, tzinfo=tf.UTC)),
                     tf.to_days(tf.dt.datetime(2039, 1, 1, tzinfo=tf.UTC)), 30 / 1440)
    arg, f = tf.arguments(days)
    fc, fs = f * np.cos(arg), f * np.sin(arg)
    x, y = amp * np.cos(np.radians(pha)), amp * np.sin(np.radians(pha))
    lo, hi = np.empty(len(amp)), np.empty(len(amp))
    for s in range(0, len(amp), 64):
        h = x[s:s + 64] @ fc + y[s:s + 64] @ fs
        lo[s:s + 64], hi[s:s + 64] = h.min(axis=1), h.max(axis=1)
    return -lo, hi - lo


def label(lat, lon):
    return f"Model {abs(lat):.1f}°{'N' if lat >= 0 else 'S'} {abs(lon):.1f}°{'E' if lon >= 0 else 'W'}"


def main():
    cat_path, eot_dir, topo_path, out_path = sys.argv[1:5]
    cat = json.load(open(cat_path))
    gauges = Near()
    for r in cat["stations"]:
        gauges.add(r[3], r[4])

    lat, lon, grids = load_eot(eot_dir)
    valid = np.all([~np.isnan(g[0]) for g in grids.values()], axis=0)
    coast = coast_points(topo_path)
    print(f"{len(coast)} coast points every {SPACING_KM} km", flush=True)

    placed, cells, rows = Near(), set(), []
    for n, (plat, plon) in enumerate(coast, 1):
        if n % 5000 == 0:
            print(f"{n}/{len(coast)} checked, {len(rows)} model points", flush=True)
        if gauges.within(plat, plon, GAP_KM) or placed.within(plat, plon, SPACING_KM):
            continue
        cell = nearest_cell(lat, lon, valid, plat, plon)
        if cell is None or cell[1:] in cells:
            continue
        _, i, j = cell
        amp, pha = np.zeros(len(NAMES)), np.zeros(len(NAMES))
        for k, (a, p) in grids.items():
            c = NAMES.index(k)
            amp[c], pha[c] = a[i, j], (p[i, j] + PHASE_OFFSET.get(k, 0)) % 360
        placed.add(plat, plon)
        cells.add(cell[1:])
        plon = (plon + 180) % 360 - 180
        rows.append((plat, plon, amp, pha))

    amp = np.array([r[2] for r in rows])
    pha = np.array([r[3] for r in rows])
    z0, hat = lat_hat(amp, pha)
    for (plat, plon, a, p), z, h in zip(rows, z0, hat):
        if h < tf.MIN_RANGE_M:
            continue
        cat["stations"].append([
            f"eot20:{plat:.3f},{plon:.3f}", label(plat, plon), "", round(plat, 4), round(plon, 4),
            int(round(z * 1000)), int(round(h * 1000)),
            [int(round(x * 1000)) for x in a], [int(round(x * 10)) for x in p], CHECK_RMS_MM,
        ])
    cat["source"] += "; model points from EOT20 (DGFI-TUM, CC-BY 4.0) where no gauge is within " \
                     f"{GAP_KM} km"
    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    json.dump(cat, open(out_path, "w"), separators=(",", ":"), ensure_ascii=False)
    n_model = sum(1 for r in cat["stations"] if r[0].startswith("eot20:"))
    print(f"{n_model} model points added; {len(cat['stations'])} in all; {os.path.getsize(out_path) / 1e6:.2f} MB")


if __name__ == "__main__":
    main()
