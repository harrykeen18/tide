"""Harmonic analysis of UHSLC hourly sea level for Cascais (station 209).

Fits tidal constituents by least squares using exactly the formulation the
tool uses on the phone (TideHarmonics.kt mirrors astro/base_nodal/arguments
here), checks them against held-out years, derives LAT, and writes
TideConstants.kt. Because fit and prediction share one formulation, phase
conventions cancel; only frequencies and nodal factors have to be right.

    curl -o h209.csv https://uhslc.soest.hawaii.edu/data/csv/fast/hourly/h209.csv
    python3 -m venv venv && venv/bin/pip install numpy
    venv/bin/python tidefit.py h209.csv <out_dir>

Note: UHSLC's fast-delivery data from Oct 2025 onward has inconsistent
timestamps (drifting 10-50 min offsets), so fit and validate on 2025-09 and
earlier.
"""
import csv
import datetime as dt
import json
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

J2000 = dt.datetime(2000, 1, 1, 12, tzinfo=dt.timezone.utc)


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


def predict(days, z0, amp, pha):
    arg, f = arguments(days)
    return z0 + np.sum(f * amp[:, None] * np.cos(arg - np.radians(pha)[:, None]), axis=0)


def to_days(t):
    return (t - J2000).total_seconds() / 86400.0


def load(path, start, end):
    days, h = [], []
    with open(path) as fh:
        for y, m, d, hr, v in csv.reader(fh):
            if int(v) == -32767:
                continue
            t = dt.datetime(int(y), int(m), int(d), int(hr), tzinfo=dt.timezone.utc)
            if start <= t < end:
                days.append(to_days(t))
                h.append(int(v) / 1000.0)
    return np.array(days), np.array(h)


def write_kotlin(path, z0_lat, cons, report):
    rows = "\n".join(f'        Constant("{c["name"]}", {c["amp"]:.5f}, {c["phase"]:.3f}),' for c in cons)
    open(path, "w").write(f"""package com.harrykeen.tide

// GENERATED by scripts/tidefit.py from UHSLC hourly sea level, Cascais
// (station 209), fitted on 2020-2024. Do not edit by hand; re-run the script.
// Held-out check: {report["val_rms_m"]} m RMS on 2025 (weather included).

/** Harmonic constants for the Cascais tide gauge, heights in metres above LAT. */
internal object TideConstants {{
    /** Mean water level above Lowest Astronomical Tide (2020-2038 nodal cycle). */
    const val Z0_ABOVE_LAT_M: Double = {z0_lat:.4f}

    /** Highest Astronomical Tide above LAT over the same cycle. */
    const val HAT_ABOVE_LAT_M: Double = {report["hat_above_lat_m"]:.4f}

    data class Constant(val name: String, val amplitudeM: Double, val phaseDeg: Double)

    /** Same order and names as [TideHarmonics.CONSTITUENTS]. */
    val CONSTANTS: List<Constant> = listOf(
{rows}
    )
}}
""")


def main():
    path, out = sys.argv[1], sys.argv[2]
    utc = dt.timezone.utc
    fit_d, fit_h = load(path, dt.datetime(2020, 1, 1, tzinfo=utc), dt.datetime(2025, 1, 1, tzinfo=utc))
    val_d, val_h = load(path, dt.datetime(2025, 1, 1, tzinfo=utc), dt.datetime(2025, 9, 1, tzinfo=utc))

    # Despike: drop points far from a first-pass fit (gauge glitches).
    def solve(d, h):
        arg, f = arguments(d)
        A = np.vstack([np.ones_like(d)] + [fk * np.cos(ak) for ak, fk in zip(arg, f)] + [fk * np.sin(ak) for ak, fk in zip(arg, f)]).T
        x, *_ = np.linalg.lstsq(A, h, rcond=None)
        n = len(CONSTITUENTS)
        a, b = x[1:1 + n], x[1 + n:]
        return x[0], np.hypot(a, b), np.degrees(np.arctan2(b, a)) % 360

    z0, amp, pha = solve(fit_d, fit_h)
    resid = fit_h - predict(fit_d, z0, amp, pha)
    keep = np.abs(resid) < 4 * resid.std()
    z0, amp, pha = solve(fit_d[keep], fit_h[keep])
    fit_rms = (fit_h[keep] - predict(fit_d[keep], z0, amp, pha)).std()

    # Held-out validation. The mean level moves with weather and sea-level
    # rise, so report the error both raw and with the period mean removed.
    vres = val_h - predict(val_d, z0, amp, pha)
    report = {
        "fit_points": int(keep.sum()), "fit_rms_m": round(float(fit_rms), 4),
        "val_points": len(val_d), "val_rms_m": round(float(vres.std()), 4),
        "val_mean_offset_m": round(float(vres.mean()), 4),
        "val_p95_abs_m": round(float(np.percentile(np.abs(vres - vres.mean()), 95)), 4),
    }

    # LAT: lowest astronomical tide over a full 18.61-year nodal cycle.
    grid = np.arange(to_days(dt.datetime(2020, 1, 1, tzinfo=utc)), to_days(dt.datetime(2039, 1, 1, tzinfo=utc)), 10 / 1440)
    lo = hi = None
    for chunk in np.array_split(grid, 40):
        p = predict(chunk, 0.0, amp, pha)
        lo = p.min() if lo is None else min(lo, p.min())
        hi = p.max() if hi is None else max(hi, p.max())
    z0_lat = -lo  # mean level above LAT
    report.update({"z0_above_lat_m": round(float(z0_lat), 4), "hat_above_lat_m": round(float(hi - lo), 4)})

    cons = [{"name": c[0], "amp": float(a), "phase": float(p)} for c, a, p in zip(CONSTITUENTS, amp, pha)]
    json.dump({"z0_above_lat": z0_lat, "constituents": cons, "report": report}, open(f"{out}/cascais_fit.json", "w"), indent=1)

    # Golden values for the Kotlin port: heights above LAT at fixed instants.
    probes = [dt.datetime(2026, 11, 20, h, 17, tzinfo=utc) for h in (0, 6, 12, 18)] + \
             [dt.datetime(2031, 3, 5, 9, 0, tzinfo=utc), dt.datetime(2038, 7, 1, 0, 0, tzinfo=utc)]
    golden = [(t.isoformat(), float(predict(np.array([to_days(t)]), z0_lat, amp, pha)[0])) for t in probes]
    json.dump(golden, open(f"{out}/golden.json", "w"), indent=1)

    write_kotlin(f"{out}/TideConstants.kt", z0_lat, cons, report)

    print(json.dumps(report, indent=1))
    for c in sorted(cons, key=lambda c: -c["amp"])[:12]:
        print(f'{c["name"]:5s} {c["amp"]:.4f} m  {c["phase"]:7.2f}°')


if __name__ == "__main__":
    main()
