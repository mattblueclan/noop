# Plan: Oura ring as Target's sleep source (fork-only)

Status: **built 2026-12-06** (option A; see FORK.md "Oura for sleep" for what shipped). Written 2026-12-05. Matt wants an Oura ring for sleep while the
WHOOP 5.0 MG keeps doing activity, strain and calories (FORK.md, "Activities and workouts").

## What the code already has

- **A full Oura Bluetooth driver** (`android/.../oura/`, `ble/OuraLiveSource.kt`, `docs/OURA_PROTOCOL.md`),
  gated as an experimental brand (`ble/ExperimentalBrand.kt`). It talks to Gen 3/4/5 rings directly and
  needs the ring's install key (`ble/OuraInstallKeyStore.kt`), which comes from the Oura app's own pairing.
- **Only one device over Bluetooth at a time.** `ble/SourceCoordinator.kt` "Runs exactly ONE device's live
  BLE at a time, driven by [DeviceRegistry]'s active device id". Making the ring active disconnects the WHOOP.
- **One device scores a whole day.** `analytics/RegistryDayOwnerSource.kt`: "a day is scored from exactly
  ONE device (invariant I2)". Recovery, Strain and Sleep for a day all come from that day's owner.
- **Health Connect sleep import exists but only fills gaps.** `ingest/HealthConnectImporter.kt` turns each
  `SleepSessionRecord` into a `SleepSession` (with stages via `hcStagesJson`), but writes it "ONLY for days
  the strap does not already cover" and files it under the WHOOP id. With the WHOOP worn overnight, an Oura
  night from Health Connect is dropped. It does not filter by the app that wrote the record, so phone or
  Fitbit sleep would mix in.
- **Health Connect auto-sync** is already a setting (Data Sources → "Auto-sync Health Connect periodically").

## Options

| | How | Verdict |
|---|---|---|
| A | Oura app → Health Connect → Target, with a new "Sleep source" choice | **Recommended.** WHOOP stays connected, no Bluetooth juggling, uses tested import code. |
| B | Target talks to the ring over Bluetooth directly | Not now. One device at a time means switching the WHOOP off every night, and the ring still has to be paired to the Oura app first to get its key. |
| C | Oura's cloud API | Out. Needs an account token and a server call, against the offline design (docs/SCOPE.md). |

## Plan for option A

1. **Check the data on the phone first.** With the Oura app installed and Health Connect sharing turned on for
   Sleep, confirm Oura writes `SleepSessionRecord`s with stages (deep / light / REM / awake) and see what
   package name they carry (expected `com.ouraring.oura`; verify, don't assume). A small read-only
   debug dump or a one-off import trace is enough.
2. **A "Sleep source" setting** (fork file, e.g. `ui/TargetSleepSource.kt`, pref `target.sleepSource`):
   `strap` (default, today's behaviour) or `oura` (Health Connect records from the Oura package only).
   Each install picks its own, so the kids' installs are unaffected.
3. **Import Oura nights even when the WHOOP covered the night.** When the source is `oura`, the importer
   (one `// fork` hook) keeps only Oura-origin sleep records and stores them under their own device id
   (e.g. `oura-hc`), never under the WHOOP id, so turning the setting off restores everything.
4. **Show them.** The Sleep screen, Today's Sleep ring and Trends read the Oura night for that day when the
   source is `oura`. Open question: **the Sleep score.** Oura's own score is not in Health Connect. Either
   Target scores the Oura night with its own sleep-performance formula (stages + duration vs need), or the
   ring shows hours slept instead of a score. Decide with Matt.
5. **Leave Recovery alone at first.** Recovery uses overnight HRV and resting HR from the WHOOP and the
   WHOOP's own sleep window. Keep that as is; feeding Oura's sleep window into Recovery is a later step,
   once the two devices' nights are compared side by side for a week or two.
6. **Tests and checks:** unit tests for the origin filter and the setting (`TargetForkTest.kt` or a new
   test file), plus a check on the phone with real Oura nights before calling it done.

## Questions for Matt (answered 2026-12-06)

Ring set up and syncing to Health Connect; Sleep ring = a Target-computed score from Oura's stages; main night
only (naps stay with the WHOOP).

Original questions:

- Does he have the Oura ring yet, and which generation? Is it set up in the Oura app?
- Sleep ring: a Target-computed score from Oura's stages, or hours slept?
- Should naps also come from Oura, or only the main night?
