# Tides

A tide-level guide for the [Light Phone III](https://www.thelightphone.com/), built as a LightOS
tool. It shows today's tide curve — a smooth midnight-to-midnight line with labelled highs and
lows, the current water height, whether the tide is rising or falling, and a "Now" marker — for a
single hard-coded location.

The tool is built on top of the Light SDK (a vendored copy of
[`lightphone/light-sdk`](https://github.com/lightphone/light-sdk) lives in this repo so it
compiles standalone). All of the tide-specific code is in the [`tool/`](tool) module.

## What it does (v1)

- One hard-coded tide station (set your coordinates in [`TideStation.kt`](tool/src/main/kotlin/com/harrykeen/tide/TideStation.kt)).
- Today's tide **curve**, drawn with a pure Compose `Canvas` (no charting library) — monochrome to
  match the LightOS theme.
- Current height + **rising / falling**, the next high/low, and a list of the day's tides.
- Metres / feet toggle.
- Aggressive caching: tide predictions don't change intraday, so it fetches at most about once a
  day and serves the rest from `DataStore`.

## Setup

1. **Get a WorldTides API key** (free tier) at <https://www.worldtides.info/apidocs>.
2. Copy the secrets template and paste your key:
   ```
   cp tool/src/main/kotlin/com/harrykeen/tide/TideSecrets.kt.example \
      tool/src/main/kotlin/com/harrykeen/tide/TideSecrets.kt
   ```
   `TideSecrets.kt` is git-ignored — the key never enters version control.
3. Set your location in `TideStation.kt` (`NAME`, `LATITUDE`, `LONGITUDE`).
4. Add a GitHub Packages token so Gradle can resolve the SDK's dependencies — either as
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
