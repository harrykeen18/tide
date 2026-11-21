"""Download hourly water levels for the tide catalogue, beyond UHSLC.

Each station becomes one CSV of `epoch_seconds,height_m` plus an entry in a
manifest (key, name, country, lat, lon, source, file) that tidefit.py reads.

    python3 fetch_sources.py noaa    <out_dir>   # NOAA CO-OPS harmonic stations: hourly *predictions*
    python3 fetch_sources.py emodnet <out_dir>   # EMODnet Physics hourly sea level (Europe-dense)

NOAA (public domain): https://api.tidesandcurrents.noaa.gov - predictions are
NOAA's own harmonic model, so fitting them just re-expresses NOAA's constants in
this tool's formulation, weather-free.

EMODnet Physics (CC-BY-SA): https://erddap.emodnet-physics.eu dataset
ERD_EP_SLEV_NRT_60m - observed levels from national networks (Copernicus INSTAC)
and IOC's raw feed. Only good-QC values (flag 1) are kept where flags exist.

Downloads are cached: re-running skips stations already on disk.
"""
import concurrent.futures as cf
import csv
import datetime as dt
import io
import json
import os
import sys
import time
import urllib.parse
import urllib.request

UA = {"User-Agent": "lightphone-tide-catalogue/1.0 (personal, non-commercial)"}
# NOAA predictions are weather-free, so two fit years plus 2025 to check are plenty,
# and fewer requests keeps us well inside NOAA's rate limits.
NOAA_YEARS = range(2023, 2026)
NOAA_PAUSE_S = 1.0
NOAA_MAX_REFUSALS = 5  # consecutive 403s: we're being rate-limited, so stop and resume later


def get(url, timeout=300, tries=4):
    for attempt in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=timeout) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code in (400, 404):
                return None  # no data for this request
            if e.code == 403:
                raise  # refused (rate limit): don't retry, let the caller back off
            if attempt == tries - 1:
                raise
        except Exception:
            if attempt == tries - 1:
                raise
        time.sleep(2 ** attempt)


def save(path, rows):
    with open(path, "w") as fh:
        fh.writelines(f"{t},{h:.4f}\n" for t, h in rows)


# --- NOAA --------------------------------------------------------------------

def noaa(out):
    os.makedirs(f"{out}/series", exist_ok=True)
    meta = json.loads(get("https://api.tidesandcurrents.noaa.gov/mdapi/prod/webapi/stations.json?type=harcon"))
    stations = meta["stations"]
    refusals = 0

    def one(s):
        nonlocal refusals
        if refusals >= NOAA_MAX_REFUSALS:
            raise RuntimeError("skipped: NOAA is refusing requests; re-run later to resume")
        sid = s["id"]
        path = f"{out}/series/noaa_{sid}.csv"
        if not os.path.exists(path):
            rows = []
            for y in NOAA_YEARS:
                q = urllib.parse.urlencode({
                    "product": "predictions", "station": sid, "begin_date": f"{y}0101", "end_date": f"{y}1231",
                    "datum": "MSL", "time_zone": "gmt", "units": "metric", "interval": "h", "format": "json",
                    "application": "lightphone_tide_catalogue",
                })
                try:
                    body = get(f"https://api.tidesandcurrents.noaa.gov/api/prod/datagetter?{q}")
                    refusals = 0
                except urllib.error.HTTPError as e:
                    if e.code == 403:
                        refusals += 1
                    raise
                finally:
                    time.sleep(NOAA_PAUSE_S)
                preds = json.loads(body).get("predictions", []) if body else []
                for p in preds:
                    t = dt.datetime.strptime(p["t"], "%Y-%m-%d %H:%M").replace(tzinfo=dt.timezone.utc)
                    rows.append((int(t.timestamp()), float(p["v"])))
            save(path, rows)
        n = sum(1 for _ in open(path))
        return {"key": f"noaa:{sid}", "name": s["name"].title(), "country": "US",
                "lat": float(s["lat"]), "lon": float(s["lng"]), "source": "noaa",
                "file": os.path.basename(path), "rows": n}

    # Merge with any earlier manifest so an interrupted run resumes cleanly.
    path = f"{out}/manifest.json"
    previous = {m["key"]: m for m in json.load(open(path))} if os.path.exists(path) else {}
    previous.update({m["key"]: m for m in run(stations, one, workers=1)})
    json.dump(list(previous.values()), open(path, "w"), indent=0)


# --- EMODnet -----------------------------------------------------------------

ERDDAP = "https://erddap.emodnet-physics.eu/erddap/tabledap/ERD_EP_SLEV_NRT_60m"


def emodnet(out):
    os.makedirs(f"{out}/series", exist_ok=True)
    # Platforms reporting in mid-2024, with their position.
    body = get(f"{ERDDAP}.csv?PLATFORMCODE,SOURCE,latitude,longitude"
               "&time%3E=2024-06-01T00:00:00Z&time%3C=2024-06-01T02:00:00Z&distinct()")
    rows = list(csv.reader(io.StringIO(body.decode())))[2:]
    # IOC's raw-feed platforms arrive as codes ("vig2", "IOC-ista"); its station list has the names.
    ioc = {s["Code"]: s for s in json.loads(get("https://www.ioc-sealevelmonitoring.org/service.php?query=stationlist"))}
    platforms = {}
    for code, source, lat, lon in rows:
        if lat in ("", "NaN") or code in platforms:
            continue
        platforms[code] = {"code": code, "source": source, "lat": float(lat), "lon": float(lon)}

    def one(p):
        code = p["code"]
        safe = "".join(c if c.isalnum() else "_" for c in code)
        path = f"{out}/series/emodnet_{safe}.csv"
        if not os.path.exists(path):
            q = (f"time,SLEV,SLEV_QC&PLATFORMCODE=%22{urllib.parse.quote(code)}%22"
                 "&time%3E=2022-01-01T00:00:00Z&time%3C2025-09-01T00:00:00Z")
            body = get(f"{ERDDAP}.csv?{q}", timeout=600)
            keep = []
            if body:
                for t, v, qc in list(csv.reader(io.StringIO(body.decode())))[2:]:
                    if v in ("", "NaN") or qc not in ("1", "2", "", "NaN", "0"):
                        continue  # flagged bad / probably bad / missing
                    h = float(v)
                    if abs(h) > 50:
                        continue  # sentinel or wrong units
                    ts = int(dt.datetime.fromisoformat(t.replace("Z", "+00:00")).timestamp())
                    keep.append((ts, h))  # exact times; readings aren't always on the hour
            save(path, keep)
        n = sum(1 for _ in open(path))
        info = ioc.get(code.removeprefix("IOC-")) if p["source"] == "ioc" else None
        if info and info.get("Location"):
            name = ioc_name(info["Location"])
        elif sum(c.isalpha() for c in code) >= 3:
            name = pretty(code)
        else:
            # National-network platforms with only a number: borrow the nearest IOC station's name.
            near = min(ioc.values(), key=lambda s: (s["Lat"] - p["lat"]) ** 2 + ((s["Lon"] - p["lon"]) * 0.8) ** 2)
            close = abs(near["Lat"] - p["lat"]) < 0.14 and abs(near["Lon"] - p["lon"]) < 0.18  # ~15 km
            name = ioc_name(near["Location"]) if close else f"Gauge {code}"
            info = near if close else None
        country = (info or {}).get("country") or ""
        return {"key": f"emodnet:{code}", "name": name, "country": country,
                "lat": p["lat"], "lon": p["lon"], "source": f"emodnet/{p['source']}",
                "file": os.path.basename(path), "rows": n}

    manifest = run(list(platforms.values()), one, workers=4)
    json.dump(manifest, open(f"{out}/manifest.json", "w"), indent=0)


def ioc_name(location):
    """'Atlantic_City_Nj' -> 'Atlantic City NJ' (a trailing two-letter state/country code stays upper)."""
    parts = location.strip().replace("_", " ").split()
    parts = [w.capitalize() for w in parts]
    if len(parts) > 1 and len(parts[-1]) == 2:
        parts[-1] = parts[-1].upper()
    return " ".join(parts)


def pretty(code):
    """'VigoTG' -> 'Vigo', 'LesSablesDOlonneTG' -> 'Les Sables D Olonne'; IOC codes stay as-is."""
    base = code[:-2] if code.endswith("TG") else code
    out = ""
    for i, c in enumerate(base):
        if i and c.isupper() and (base[i - 1].islower() or base[i - 1].isdigit()):
            out += " "
        out += c
    return out


def run(items, fn, workers):
    out = []
    with cf.ThreadPoolExecutor(workers) as pool:
        futures = {pool.submit(fn, it): it for it in items}
        for i, f in enumerate(cf.as_completed(futures), 1):
            try:
                out.append(f.result())
            except Exception as e:
                print("FAILED", futures[f].get("id") or futures[f].get("code"), e, flush=True)
            if i % 50 == 0:
                print(f"{i}/{len(items)}", flush=True)
    return out


if __name__ == "__main__":
    {"noaa": noaa, "emodnet": emodnet}[sys.argv[1]](sys.argv[2])
