# Matt's fork of NOOP

This repo is Matt's own customized NOOP, built on the open-source work at
[ryanbr/noop](https://github.com/ryanbr/noop). Claude acts as the whole IT team: it sets things up, builds,
installs, merges upstream updates and pushes. The repo's shared guidance (from upstream) is in
[AGENTS.md](AGENTS.md); this file holds what is specific to this fork.

## Setup (decided 2026-12-05)

- **Repo:** `mattblueclan/noop`, a **public** GitHub fork. Matt chose public over a private copy.
  Nothing personal or secret goes in git. Health data stays on the phone and is never committed.
- **Remotes:**
  - `origin` = `https://github.com/mattblueclan/noop.git`. All work is pushed here.
  - `upstream` = `https://github.com/ryanbr/noop.git`, for fetching open-source updates only. Its push URL is
    set to a dummy value so nothing is ever pushed to ryanbr by accident.
  - The original `NoopApp/noop` is gone (404). `parthjadhav/noop` is a frozen July 2026 mirror (v8.2.0).
    Do not use either.
- **Target:** Android only, from Windows. Matt's phone is Android, so we build the Kotlin app in `android/`.
  The Swift/macOS/iOS code stays in the repo untouched so upstream merges stay clean.
- **Strap:** WHOOP 5.0 **MG**. Upstream status: live heart rate works, but recovery, strain and sleep are not
  decoded for 5.0/MG yet. Pick "WHOOP 5.0 / MG" before connecting. Pairing may knock the official WHOOP app off
  the strap.
- **License:** PolyForm Noncommercial 1.0.0. Personal use and changes are fine. No selling or commercial use.

## Priorities (2026-12-05)

1. **Now:** make the app work well for Matt on his own phone and MG strap, and make it customizable.
2. **Later, keep in mind while building:** Matt's children all have WHOOP bands and should eventually use the
   app. NOOP is one person per phone, with no profiles and no sync, so each child needs their own install.
   Their phones and strap models are not known yet. Avoid decisions that block this: distributing through the
   fork's Releases page plus the update check, a neutral name/branding, and no Matt-specific hardcoding.
   A possible later feature is a family view of the kids' summaries over the home network or by exported file.

## Branding (decided 2026-12-05)

- **Name:** "Target". **App ID:** `com.mattblueclan.target` (the debug build adds `.debug`). The ID is the one
  edited line in `android/app/build.gradle.kts`. The name lives in fork-only source sets so upstream merges
  never touch it: `android/app/src/full/res/values*/strings.xml` (every language) and
  `android/app/src/fullDebug/res/values/strings.xml`. The `fullDebug` set is needed because it beats
  `src/debug`, which names debug builds "NOOP Staging".
- **Brand family:** Matt's parent company is **Blue Clan**. Its mark is an archer drawing a bow over an archery
  target: a black outer ring with four white crosshair ticks, a white ring, a blue ring (about `#3D94D1`), a
  white ring, and a solid black centre. The Target icon should be a variation on that target that follows the
  same theme. Matt is supplying two more brand icons for reference.
- **Still NOOP-branded:** in-app text (about 340 Kotlin strings say "NOOP"), the colours, and the in-app logo.
  Rebrand these step by step and keep the diffs small.

## Every session (on any device)

1. `git fetch origin` and `git pull --ff-only` (global rule), plus `git fetch upstream`. Report how many
   new upstream commits there are (`git log --oneline main..upstream/main`).
2. Do the work on `main` (or a branch for anything risky), then commit and push to `origin`.

## Pulling in upstream updates

- `git fetch upstream`, then `git merge upstream/main`. Resolve conflicts in favour of Matt's customizations
  unless the upstream change is a fix he'd want. Build and test before pushing.
- To keep merges easy: prefer adding new files over editing upstream files, keep edits to upstream files small
  and grouped, and don't reformat upstream code.
- Our files that upstream doesn't have: `FORK.md`, `.claude/settings.json`, and the one `@FORK.md` line at the
  end of `CLAUDE.md`.

## Building

- **Local:** Android Studio, installed at `C:\Program Files\Android\Android Studio`. Open the `android/` folder.
  It needs JDK 17 (bundled with Android Studio) and SDK platforms 34 **and** 35. The README says 34, but
  `compileSdk` is 35. Run variant `fullDebug`; it installs as `com.noop.whoop.debug`, alongside any release
  build. Use a real phone, because the emulator has no Bluetooth.
- **Command-line build (what Claude uses):** Android Studio's bundled Java is 25, which Gradle 8.7 can't run
  on, so use Temurin 17 (`winget install EclipseAdoptium.Temurin.17.JDK`), installed at
  `C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot`. Set `JAVA_HOME` to it, then in `android/` run
  `.\gradlew.bat assembleFullDebug`. The APK is `android\app\build\outputs\apk\full\debug\app-full-debug.apk`.
  Install it with `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe install -r <apk>`. `android/local.properties`
  (git-ignored) holds `sdk.dir=C:/Users/mattg/AppData/Local/Android/Sdk`; each device needs its own copy.
  The first build takes about 5.5 minutes.
- **Inspecting the phone's data:** the debug build allows
  `adb exec-out run-as com.noop.whoop.debug cat databases/noop_whoop.db` (also `-wal` and `-shm`). Copy it to
  the scratchpad, query it read-only with Node's built-in `node:sqlite`, and delete the copy afterwards. It's
  Matt's health data: never commit it or leave it lying around.
- **Cloud:** the `Testing build (fork)` workflow (`fork-testing-build.yml`, manual run) builds every platform
  and publishes a rolling `testing-latest` prerelease on the fork's Releases page. The APK can be downloaded on
  the phone from there. Start it with `gh workflow run "Testing build (fork)" -R mattblueclan/noop --ref main`.
- **Workflows disabled on the fork** (a GitHub setting, not in git): `Prune stale branches` (it deletes branches
  on a schedule) and `Parity Governance CI` (it requires every change to land in both Swift and Kotlin, which
  our Android-only changes won't). Turn them back on with `gh workflow enable`.
- **GitHub CLI:** installed at `C:\Program Files\GitHub CLI\gh.exe`, signed in as `mattblueclan` with the
  `workflow` scope. On another device, install it with `winget install GitHub.cli` and have Matt run
  `gh auth login` himself.

## Pending

- [x] Android Studio set up; phone (Android) authorized for USB debugging; first `fullDebug` build installed
      2026-12-05.
- [x] WHOOP history imported 2026-12-05: 1,342 days, 1,569 sleeps, 2,395 workouts and 725 journal entries,
      Feb 2022 to Dec 2026. The source zip was pushed to the phone's Downloads; never commit it.
- [x] MG strap paired 2026-12-05 with a real bond: heart rate, R-R intervals, skin temperature, motion, steps,
      sleep-state samples and battery were all flowing within the first hour. Matt uninstalled the official
      WHOOP app the same day.
- [ ] Set up Wireless debugging so installs work without the cable.
- [ ] The in-app update check points at ryanbr: `android/.../update/UpdateCheck.kt` line 27 (`ENDPOINT`) and
      `Strand/System/UpdateChecker.swift` line 31. Point it at `mattblueclan/noop` once the fork publishes its
      own releases.
- [x] Renamed to "Target" with app ID `com.mattblueclan.target` (2026-12-05). It's a separate app from the old
      `com.noop.whoop.debug` install, so Matt re-imports the WHOOP zip and re-pairs the strap in Target.
- [ ] Target launcher icon (adaptive and monochrome), a variation on the Blue Clan target. Waiting on Matt's
      other two brand icons.
