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
  build. Command line: `android\gradlew.bat assembleFullDebug`. Use a real phone, because the emulator has no
  Bluetooth.
- **Cloud:** the `Testing build (fork)` workflow (`fork-testing-build.yml`, manual run) builds every platform
  and publishes a rolling `testing-latest` prerelease on the fork's Releases page. The APK can be downloaded on
  the phone from there.
- **GitHub CLI:** installed at `C:\Program Files\GitHub CLI\gh.exe`, signed in as `mattblueclan` with the
  `workflow` scope. On another device, install it with `winget install GitHub.cli` and have Matt run
  `gh auth login` himself.

## Pending

- [ ] Matt: finish Android Studio's first-launch setup and install SDK platforms 34 + 35.
- [ ] Matt: turn on Developer options and USB debugging (later Wireless debugging) on the phone.
- [ ] Matt: enable workflows on the fork if GitHub asks (Actions tab → "I understand my workflows").
- [ ] First local build and install, then pair the MG strap and confirm live heart rate.
- [ ] The in-app update check points at ryanbr: `android/.../update/UpdateCheck.kt` line 27 (`ENDPOINT`) and
      `Strand/System/UpdateChecker.swift` line 31. Point it at `mattblueclan/noop` once the fork publishes its
      own releases.
- [ ] Decide on a name, icon and app ID for "making it my own". Changing `applicationId` makes the app install
      separately from upstream builds.
