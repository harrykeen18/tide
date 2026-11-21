"""Harmonic analysis of UHSLC hourly sea level, one station or the whole catalogue.

Fits tidal constituents by least squares using exactly the formulation the
tool uses on the phone (TideHarmonics.kt mirrors astro/base_nodal/arguments
here), so phase conventions cancel; only frequencies and nodal factors have to
be right. Heights are referred to Lowest Astronomical Tide (LAT), derived from
the constants over a full nodal cycle, so each gauge's own datum never matters.

    python3 -m venv venv && venv/bin/pip install numpy
    # one station (prints its report)
    venv/bin/python tidefit.py station h209.csv
    # every station: meta.geojson + a directory of hNNN.csv files
    venv/bin/python tidefit.py catalog meta.geojson hourly/ out/

Data: https://uhslc.soest.hawaii.edu/data/meta.geojson and
https://uhslc.soest.hawaii.edu/data/csv/fast/hourly/hNNN.csv (hour, mm, -32767 = gap).

UHSLC's fast-delivery data can carry timing faults (Cascais drifts 10-50 min
from Oct 2025), so the fit uses 2020-2024, drops years that fit badly, and a
held-out check on 2019 and 2025 must look like the fit itself: no timing
offset and no jump in error. Skill (share of variance explained) is reported
but not gated on: where the tide is small (Marseille, the Baltic) weather
dominates the readings and skill is low even when the tide is right.
"""
import csv
import datetime as dt
import json
import os
import sys

import numpy as np

# Doodson numbers on (tau, s, h, p, N', p1) and nodal factors as products of
# base constituents: f = prod f_b^|n|, u = sum n*u_b.
CONSTITUENTS = [
    ("SA",   (0, 0, 1, 0, 0, 0),  []),
    ("SSA",  (0, 0, 2, 0, 0, 0),  []),
    ("MM",   (0, 1, 0, -1, 0, 0), [("MM", 1)]),
    ("MSF",  (0, 2, -2, 0, 0, 0), [("M2", -1)]),
    ("MF",   (0, 2, 0, 0, 0, 0),  [("MF", 1)]),
    ("2Q1",  (1, -3, 0, 2, 0, 0), [("O1", 1)]),
    ("Q1",   (1, -2, 0, 1, 0, 0), [("O1", 1)]),
    ("RHO1", (1, -2, 2, -1, 0, 0), [("O1", 1)]),
    ("O1",   (1, -1, 0, 0, 0, 0), [("O1", 1)]),
    ("P1",   (1, 1, -2, 0, 0, 0), []),
    ("S1",   (1, 1, -1, 0, 0, 0), []),
    ("K1",   (1, 1, 0, 0, 0, 0),  [("K1", 1)]),
    ("J1",   (1, 2, 0, -1, 0, 0), [("J1", 1)]),
    ("OO1",  (1, 3, 0, 0, 0, 0),  [("OO1", 1)]),
    ("2N2",  (2, -2, 0, 2, 0, 0), [("M2", 1)]),
    ("MU2",  (2, -2, 2, 0, 0, 0), [("M2", 1)]),
    ("N2",   (2, -1, 0, 1, 0, 0), [("M2", 1)]),
    ("NU2",  (2, -1, 2, -1, 0, 0), [("M2", 1)]),
    ("M2",   (2, 0, 0, 0, 0, 0),  [("M2", 1)]),
    ("LDA2", (2, 1, -2, 1, 0, 0), [("M2", 1)]),
    ("L2",   (2, 1, 0, -1, 0, 0), [("M2", 1)]),
    ("T2",   (2, 2, -3, 0, 0, 1), []),
    ("S2",   (2, 2, -2, 0, 0, 0), []),
    ("K2",   (2, 2, 0, 0, 0, 0),  [("K2", 1)]),
    ("M3",   (3, 0, 0, 0, 0, 0),  [("M2", 1.5)]),
    ("MK3",  (3, 1, 0, 0, 0, 0),  [("M2", 1), ("K1", 1)]),
    ("MN4",  (4, -1, 0, 1, 0, 0), [("M2", 2)]),
    ("M4",   (4, 0, 0, 0, 0, 0),  [("M2", 2)]),
    ("MS4",  (4, 2, -2, 0, 0, 0), [("M2", 1)]),
    ("S4",   (4, 4, -4, 0, 0, 0), []),
    ("M6",   (6, 0, 0, 0, 0, 0),  [("M2", 3)]),
    ("2MS6", (6, 2, -2, 0, 0, 0), [("M2", 2)]),
]

UTC = dt.timezone.utc
J2000 = dt.datetime(2000, 1, 1, 12, tzinfo=UTC)
FIT_START, FIT_END = dt.datetime(2020, 1, 1, tzinfo=UTC), dt.datetime(2025, 1, 1, tzinfo=UTC)
VAL_START, VAL_END = dt.datetime(2025, 1, 1, tzinfo=UTC), dt.datetime(2025, 9, 1, tzinfo=UTC)

# A station makes the catalogue only if it clears all of these.
MIN_FIT_YEARS = 2
MIN_FIT_POINTS = 15_000
MAX_LAG_MINUTES = 10              # held-out timing offset
MAX_HELD_OUT_ERROR_RATIO = 1.5    # held-out RMS vs fit RMS (+1 cm), i.e. it generalises


def astro(days):
    """Mean astronomical arguments (degrees) at `days` since J2000 (UT)."""
    T = days / 36525.0
    s = 218.3165 + 481267.8813 * T
    h = 280.4665 + 36000.7698 * T
    p = 83.3532 + 4069.0137 * T
    N = 125.0445 - 1934.1363 * T
    p1 = 282.9384 + 1.7195 * T
    tau = 360.0 * days + h - s  # mean lunar time; 360*days is the solar hour angle from noon
    return tau, s, h, p, -N, p1, N


def base_nodal(N):
    """Nodal f and u (degrees) for base constituents (Pugh 1987, table 4.3)."""
    n = np.radians(N)
    c1, c2, c3 = np.cos(n), np.cos(2 * n), np.cos(3 * n)
    s1, s2, s3 = np.sin(n), np.sin(2 * n), np.sin(3 * n)
    return {
        "MM": (1.0 - 0.1300 * c1 + 0.0013 * c2, 0.0 * s1),
        "MF": (1.0429 + 0.4135 * c1 - 0.004 * c2, -23.74 * s1 + 2.68 * s2 - 0.38 * s3),
        "O1": (1.0089 + 0.1871 * c1 - 0.0147 * c2 + 0.0014 * c3, 10.80 * s1 - 1.34 * s2 + 0.19 * s3),
        "K1": (1.0060 + 0.1150 * c1 - 0.0088 * c2 + 0.0006 * c3, -8.86 * s1 + 0.68 * s2 - 0.07 * s3),
        "J1": (1.0129 + 0.1676 * c1 - 0.0170 * c2 + 0.0016 * c3, -12.94 * s1 + 1.34 * s2 - 0.19 * s3),
        "OO1": (1.1027 + 0.6504 * c1 + 0.0317 * c2 - 0.0014 * c3, -36.68 * s1 + 4.02 * s2 - 0.57 * s3),
        "M2": (1.0004 - 0.0373 * c1 + 0.0002 * c2, -2.14 * s1),
        "K2": (1.0241 + 0.2863 * c1 + 0.0083 * c2 - 0.0015 * c3, -17.74 * s1 + 0.68 * s2 - 0.04 * s3),
    }


def arguments(days):
    """(V+u in radians, f) for every constituent, shape (n_const, n_times)."""
    tau, s, h, p, Np, p1, N = astro(days)
    nod = base_nodal(N)
    args, fs = [], []
    for _, d, parts in CONSTITUENTS:
        V = d[0] * tau + d[1] * s + d[2] * h + d[3] * p + d[4] * Np + d[5] * p1
        f = np.ones_like(days)
        u = np.zeros_like(days)
        for base, k in parts:
            bf, bu = nod[base]
            f = f * bf ** abs(k)
            u = u + k * bu
        args.append(np.radians(V + u))
        fs.append(f)
    return np.array(args), np.array(fs)


def tide(days, amp, pha):
    """Tidal part only (no mean level)."""
    arg, f = arguments(days)
    return np.sum(f * amp[:, None] * np.cos(arg - np.radians(pha)[:, None]), axis=0)


def to_days(t):
    return (t - J2000).total_seconds() / 86400.0


def year_of(days):
    return np.array([(J2000 + dt.timedelta(days=float(d))).year for d in days])


def load(path):
    days, h = [], []
    lo, hi = to_days(dt.datetime(2019, 1, 1, tzinfo=UTC)), to_days(VAL_END)
    with open(path) as fh:
        for row in csv.reader(fh):
            if len(row) < 5 or int(row[4]) == -32767:
                continue
            d = to_days(dt.datetime(int(row[0]), int(row[1]), int(row[2]), int(row[3]), tzinfo=UTC))
            if lo <= d < hi:
                days.append(d)
                h.append(int(row[4]) / 1000.0)
    return np.array(days), np.array(h)


def solve(d, h):
    """Least squares with one mean level per calendar year (absorbs datum shifts)."""
    arg, f = arguments(d)
    years = year_of(d)
    uniq = sorted(set(years))
    means = [(years == y).astype(float) for y in uniq]
    A = np.vstack(means + [fk * np.cos(ak) for ak, fk in zip(arg, f)] + [fk * np.sin(ak) for ak, fk in zip(arg, f)]).T
    x, *_ = np.linalg.lstsq(A, h, rcond=None)
    n, m = len(CONSTITUENTS), len(uniq)
    a, b = x[m:m + n], x[m + n:]
    level = dict(zip(uniq, x[:m]))
    return level, np.hypot(a, b), np.degrees(np.arctan2(b, a)) % 360


def residual(d, h, level, amp, pha):
    lv = np.array([level.get(y, np.nan) for y in year_of(d)])
    return h - lv - tide(d, amp, pha)


def fit_station(path):
    days, h = load(path)
    in_fit = (days >= to_days(FIT_START)) & (days < to_days(FIT_END))
    d, x = days[in_fit], h[in_fit]
    if len(d) < MIN_FIT_POINTS:
        return {"ok": False, "why": f"only {len(d)} hourly points in 2020-2024"}

    level, amp, pha = solve(d, x)
    r = residual(d, x, level, amp, pha)
    keep = np.abs(r) < 4 * r.std()                       # gauge spikes
    years = year_of(d)
    rms = {y: r[keep & (years == y)].std() for y in set(years) if (keep & (years == y)).sum() > 2000}
    good_years = {y for y, v in rms.items() if v < 2.0 * np.median(list(rms.values()))}  # faulty years
    keep &= np.isin(years, list(good_years))
    if len(good_years) < MIN_FIT_YEARS or keep.sum() < MIN_FIT_POINTS:
        return {"ok": False, "why": f"{len(good_years)} usable years"}
    level, amp, pha = solve(d[keep], x[keep])
    fit_rms = residual(d[keep], x[keep], level, amp, pha).std()

    # Held-out check on 2025 (and 2019 when present): skill and timing.
    held = (days >= to_days(VAL_START)) | (days < to_days(FIT_START))
    vd, vh = days[held], h[held]
    report = {"fit_years": sorted(int(y) for y in good_years), "fit_rms_m": round(float(fit_rms), 4)}
    if len(vd) > 2000:
        vh = vh - np.mean(vh)
        def err(lag_min):
            p = tide(vd - lag_min / 1440, amp, pha)
            res = vh - p
            return (res - res.mean()).std()
        lag = min(range(-60, 61, 5), key=err)
        res_std = err(0)
        report.update({
            "val_points": int(len(vd)), "val_rms_m": round(float(res_std), 4),
            "val_skill": round(float(1 - res_std ** 2 / vh.var()), 4), "val_lag_min": lag,
        })
    else:
        report.update({"val_points": int(len(vd))})

    # LAT/HAT over a full 18.61-year nodal cycle.
    grid = np.arange(to_days(dt.datetime(2020, 1, 1, tzinfo=UTC)), to_days(dt.datetime(2039, 1, 1, tzinfo=UTC)), 15 / 1440)
    lo, hi = np.inf, -np.inf
    for chunk in np.array_split(grid, 20):
        p = tide(chunk, amp, pha)
        lo, hi = min(lo, p.min()), max(hi, p.max())
    report.update({"z0_above_lat_m": round(float(-lo), 4), "hat_above_lat_m": round(float(hi - lo), 4)})

    ok, why = True, ""
    if "val_skill" not in report:
        ok, why = False, "no held-out data to check against"
    elif report["val_rms_m"] > MAX_HELD_OUT_ERROR_RATIO * report["fit_rms_m"] + 0.01:
        ok, why = False, f"held-out error {report['val_rms_m']} m vs fit {report['fit_rms_m']} m"
    elif abs(report["val_lag_min"]) > MAX_LAG_MINUTES:
        ok, why = False, f"held-out timing off by {report['val_lag_min']} min"
    return {"ok": ok, "why": why, "amp": amp, "pha": pha, "z0_above_lat": -lo, "report": report}


def heights_above_lat(days, station):
    return station["z0_above_lat"] + tide(days, station["amp"], station["pha"])


def catalog(meta_path, hourly_dir, out_dir):
    meta = {f["properties"]["uhslc_id"]: f for f in json.load(open(meta_path))["features"]}
    rows, report, fits = [], [], {}
    for name in sorted(os.listdir(hourly_dir)):
        if not (name.startswith("h") and name.endswith(".csv")):
            continue
        sid = int(name[1:4])
        props = meta[sid]["properties"]
        lon, lat = meta[sid]["geometry"]["coordinates"]
        try:
            res = fit_station(os.path.join(hourly_dir, name))
        except Exception as e:  # one bad file shouldn't sink the catalogue
            res = {"ok": False, "why": f"error: {e}"}
        report.append({"id": sid, "name": props["name"], "country": props.get("country_code_alpha", ""),
                       "lat": lat, "lon": lon, "ok": res["ok"], "why": res["why"], **res.get("report", {})})
        print(f'{sid:4d} {props["name"][:24]:24s} {"OK " if res["ok"] else "-- "} {res["why"] or res["report"].get("val_rms_m", "")}', flush=True)
        if "amp" in res:  # every fit, kept or not, so the gate can be revisited without refitting
            fits[sid] = {"z0_above_lat": res["z0_above_lat"], "amp": res["amp"].tolist(),
                         "pha": res["pha"].tolist(), "ok": res["ok"], "why": res["why"], "report": res["report"]}
        if res["ok"]:
            rows.append([
                sid, props["name"], props.get("country_code_alpha", ""), round(lat, 4), round(lon, 4),
                int(round(res["z0_above_lat"] * 1000)), int(round(res["report"]["hat_above_lat_m"] * 1000)),
                [int(round(a * 1000)) for a in res["amp"]], [int(round(p * 10)) for p in res["pha"]],
                int(round(res["report"]["val_rms_m"] * 1000)),
            ])
    os.makedirs(out_dir, exist_ok=True)
    asset = {
        "source": "UHSLC fast-delivery hourly sea level, fitted 2020-2024 by scripts/tidefit.py",
        "fields": ["id", "name", "country", "lat", "lon", "z0_above_lat_mm", "hat_above_lat_mm",
                   "amp_mm", "phase_decideg", "check_rms_mm"],
        "constituents": [c[0] for c in CONSTITUENTS],
        "stations": rows,
    }
    json.dump(asset, open(os.path.join(out_dir, "tide_stations.json"), "w"), separators=(",", ":"), ensure_ascii=False)
    json.dump(report, open(os.path.join(out_dir, "fit_report.json"), "w"), indent=1)
    json.dump(fits, open(os.path.join(out_dir, "fits_all.json"), "w"))
    print(f"{len(rows)} of {len(report)} stations kept")


def main():
    if sys.argv[1] == "station":
        res = fit_station(sys.argv[2])
        print(json.dumps({k: v for k, v in res.items() if k in ("ok", "why", "report")}, indent=1))
        for name, a, p in sorted(zip([c[0] for c in CONSTITUENTS], res["amp"], res["pha"]), key=lambda c: -c[1])[:8]:
            print(f"{name:5s} {a:.4f} m {p:7.2f}°")
    else:
        catalog(*sys.argv[2:5])


if __name__ == "__main__":
    main()
