# Tide

A tide-level guide for the [Light Phone III](https://www.thelightphone.com/), built as a LightOS
tool. It shows the day's tide curve — a smooth line with labelled highs and lows, the current water
height, whether the tide is rising or falling, and a "Now" marker — for the tide gauge nearest the
phone, or any gauge you choose. Everything is computed on the phone: no account, no network, and no
data leaves the device.

The tool is built on top of the Light SDK (a vendored copy of
[`lightphone/light-sdk`](https://github.com/lightphone/light-sdk) lives in this repo so it
compiles standalone). All of the tide-specific code is in the [`tool/`](tool) module.

## What it does

- Tides for wherever the phone is: it picks the **nearest of 1,872 tide gauges and 6,175 model
  points** worldwide and shows which one and how far away ("Cascais · 3.2 km away"). Before a
  location is known, or without location permission, it keeps the last gauge (Cascais to start).
- **Choose a gauge by hand:** tap the gauge name to see the 25 nearest, with distance and typical
  error. Picking one pins it (the header says "pinned") until you choose "Use nearest" again.
- **Choose on a map:** "Choose on map" in the picker opens a coastline map of the world. Pinch,
  drag or tap + / − to move it under a fixed cross; once zoomed in to a coast the gauges show
  (solid for real gauges, hollow for model points) and the strip below names the one nearest the
  cross: tap it to pin that gauge. The coastlines are Natural Earth (public domain) at three levels
  of detail, packed into `coast.bin` (~2 MB) by [`scripts/coastmap.py`](scripts/coastmap.py).
- The day's tide **curve**, drawn with a pure Compose `Canvas` (no charting library) — monochrome to
  match the LightOS theme, dark by default. Each high and low is labelled with its time and height.
- Current height + **rising / falling**, and spring / neap with the day's range.
- **Other days:** swipe left for the next day's tides, up to 30 days ahead; tap the day to come back.
- Metres / feet toggle.
- **Works offline, no API:** tides are computed on the phone from harmonic constants (below), so
  there's no key, no network and no credits to run out.

## Where the location comes from

LightOS, through the SDK's location methods (coarse permission is enough to choose a gauge): the
phone's current fix if one arrives within ~10 seconds, otherwise the default location set on the
Light dashboard. The tool holds a location-updates lease only while it waits.

## Privacy

The location is used on the phone only, to pick the nearest gauge, and the last one is kept in the
tool's own storage so the picker can list what's near. The tool makes no network requests and has
no analytics. Its only declared permission is `ACCESS_COARSE_LOCATION` (see
[`lighttool.toml`](tool/lighttool.toml)); the others in the built APK (`INTERNET`, `CAMERA`, …) are
merged in from the Light SDK's libraries, are never used, and `CAMERA` is never requested.

## How the tides are computed

Tide is the sum of a few dozen regular astronomical cycles ("constituents"). Each has a fixed
speed set by the moon and sun; only its size and timing are local.
[`scripts/tidefit.py`](scripts/tidefit.py) fits 32 of them by least squares to each gauge's public
hourly water levels and writes the whole catalogue to
[`tide_stations.json`](tool/src/main/assets/tide_stations.json) (~2.2 MB with the model points below). The levels come from
three feeds, downloaded by [`scripts/fetch_sources.py`](scripts/fetch_sources.py):

| Feed | Gauges used | What it is |
|---|---|---|
| UHSLC fast-delivery | 121 | the global ports-and-islands network, observed levels |
| EMODnet Physics | 525 | Europe's national networks (via Copernicus) plus IOC's feed, observed levels |
| NOAA CO-OPS | 1,226 | NOAA's own predictions for US stations and territories |

Where two feeds have a gauge within 1.5 km of each other, the better-checked one is kept.
[`TideHarmonics.kt`](tool/src/main/kotlin/com/harrykeen/tide/TideHarmonics.kt) evaluates the same
formula on the device, including the 18.6-year nodal corrections. Heights are above each gauge's
Lowest Astronomical Tide (LAT), like a chart, and the chart's scale follows the gauge's highest
astronomical tide.

A gauge is only included if its fit holds up on data it never saw (2019 and 2025, or the gauge's own
latest fifth when those are missing): no timing offset beyond 10 minutes, no jump in error, error
under 35 cm, at least ~14 months of readings and a tide of at least 10 cm. A gauge that dries out at
low water (its readings pile up at a floor and fit poorly) is left out, and where two feeds have the
same gauge the one with the smaller error relative to its tide's range is kept. 2,120 of 3,016 candidate
series pass (1,872 after de-duplication). Against real readings the median error is about 12 cm,
most of it weather (wind and pressure surges no tide table can know). Where the tide is small (Marseille, the Baltic) weather can matter more than the tide itself.
For Cascais, the predicted times for 20 Nov 2026 match a published table to within 2-3 minutes. A
golden test pins the Kotlin to the script.

**Coverage** is now dense along most of Europe's coasts (Leixões for Porto, Bilbao, Newhaven for
Brighton, Saint-Malo, the Severn), across Japan, Australia and the Pacific islands. The US coasts,
Alaska, Hawaii and the US territories are covered by NOAA's stations; their fits match NOAA's own
predictions to about 1-2 cm, so their real-world error is NOAA's, not the fit's.

**Model points** fill the rest. Where no gauge is within 50 km of the coast (most of Africa, Asia,
South America, the Algarve), [`scripts/eotpoints.py`](scripts/eotpoints.py) adds a point every
30 km from the EOT20 global tide model (satellite altimetry, 1/8 degree), 6,175 in all.
[`scripts/placenames.py`](scripts/placenames.py) names each after the biggest settlement within
10 km, else a cape, island or bay within 15 km, else "25 km NW of" the nearest of those (316
points, on empty coasts), all from GeoNames. They are listed at ±14 cm. Checked against the gauges, EOT20 adds about
5 cm and 5 minutes on open coasts, but in lagoons, estuaries and up rivers it gives the open sea's
tide, which can be hours and metres out: treat a model point inside a bay or river mouth as rough.
Far from any point the prediction can be tens of minutes out; the distance on screen is the warning.

NOAA rate-limits its API: `fetch_sources.py noaa` makes one request at a time, stops after repeated
refusals and resumes where it left off when re-run.

To rebuild the catalogue, see the headers of `scripts/fetch_sources.py` and `scripts/tidefit.py`,
then `scripts/eotpoints.py` and `scripts/placenames.py` (licences below). UHSLC's fast-delivery data
from October 2025 onward has timing faults at some gauges (Cascais included), which is why the fit
stops at 2024.

## Setup

1. Add a GitHub Packages token so Gradle can resolve the SDK's dependencies — either as
   `GITHUB_ACTOR` / `GITHUB_TOKEN` env vars, or `gpr.user` / `gpr.key` in `local.properties`
   (see the SDK notes below).

## Build & run

Open the project in Android Studio and run the `:tool` module. Any Android emulator or device
works for the UI; the recommended emulator profile is 1080×1240 @ 3.92", API 34, no Google Play
Services. For the full LightOS experience, run the LightOS emulator as a system app
([docs](docs/system_app)).

## Roadmap

- Sunrise / sunset row (computable offline from lat/lon + date, no extra API).

## Licences

**Code:** MIT (see [`LICENSE`](LICENSE)). The Light SDK is © The Light Phone; the Tide tool
(`tool/` and `scripts/`) is © Harry Keen. SDK primitives are documented under [`docs/`](docs) and
[`sdk/client`](sdk/client).

**Data.** The bundled files are derived from these sources, which the tool also credits on its
gauge picker:

| Source | Used for | Licence |
|---|---|---|
| [UHSLC](https://uhslc.soest.hawaii.edu/) fast-delivery (University of Hawaii Sea Level Center) | gauge fits | free to use with attribution |
| [NOAA CO-OPS](https://tidesandcurrents.noaa.gov/) | gauge fits | public domain (US Government work) |
| [EMODnet Physics](https://emodnet.ec.europa.eu/en/physics) | gauge fits | CC-BY-SA 4.0 |
| [EOT20](https://doi.org/10.17882/79489) (Hart-Davis et al., 2021, DGFI-TUM) | model points | CC-BY 4.0 |
| [GeoNames](https://www.geonames.org/) | model point names | CC-BY 4.0 |
| [Natural Earth](https://www.naturalearthdata.com/) via world-atlas | map coastlines | public domain |

Because it includes constants fitted from EMODnet data, the gauge catalogue
[`tide_stations.json`](tool/src/main/assets/tide_stations.json) is shared under **CC-BY-SA 4.0**,
with the attributions above. The coastlines, [`coast.bin`](tool/src/main/assets/coast.bin), are
public domain.
