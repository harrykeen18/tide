# Tides

A tide-level guide for the [Light Phone III](https://www.thelightphone.com/), built as a LightOS
tool. It shows today's tide curve — a smooth midnight-to-midnight line with labelled highs and
lows, the current water height, whether the tide is rising or falling, and a "Now" marker — for a
single hard-coded location.

The tool is built on top of the Light SDK (a vendored copy of
[`lightphone/light-sdk`](https://github.com/lightphone/light-sdk) lives in this repo so it
compiles standalone). All of the tide-specific code is in the [`tool/`](tool) module.

## What it does (v1)

- One location, Sao Pedro, predicted from the Cascais tide gauge a few kilometres east.
- Today's tide **curve**, drawn with a pure Compose `Canvas` (no charting library) — monochrome to
  match the LightOS theme.
- Current height + **rising / falling**, the next high/low, and a list of the day's tides.
- Metres / feet toggle.
- **Works offline, no API:** tides are computed on the phone from harmonic constants (below), so
  there's no key, no network and no credits to run out.

## How the tides are computed

Tide is the sum of a few dozen regular astronomical cycles ("constituents"). Each has a fixed
speed set by the moon and sun; only its size and timing are local.
[`scripts/tidefit.py`](scripts/tidefit.py) fits 32 of them by least squares to the public hourly
sea level from the Cascais gauge (UHSLC station 209, 2020-2024) and writes them to
[`TideConstants.kt`](tool/src/main/kotlin/com/harrykeen/tide/TideConstants.kt).
[`TideHarmonics.kt`](tool/src/main/kotlin/com/harrykeen/tide/TideHarmonics.kt) evaluates the same
formula on the device, including the 18.6-year nodal corrections. Heights are above Lowest
Astronomical Tide (LAT), like a chart.

Accuracy: on years the fit never saw, 6-9 cm RMS against the gauge, most of which is weather
(wind and pressure surges no tide table can know). The predicted times for 20 Nov 2026 match a
published Cascais table to within 2-3 minutes. A golden test pins the Kotlin to the script.

To refit (or move to another coast with a UHSLC gauge), see the header of `scripts/tidefit.py`.
UHSLC's fast-delivery data from October 2025 onward has inconsistent timestamps, so don't fit on it
until the research-quality release replaces it.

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

- **v1.1** — sunrise / sunset row (computable offline from lat/lon + date, no extra API).
- Later — pick from nearby stations instead of a single hard-coded one; multi-day tables.

## Attribution

Built with the Light SDK © The Light Phone (MIT — see [`LICENSE`](LICENSE)). SDK primitives are
documented under [`docs/`](docs) and [`sdk/client`](sdk/client).
