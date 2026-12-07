# Plan: a lifting logger in Target (Android)

Status: **first cut built 2026-12-06** (commit eb128f42; see FORK.md "Lifting logger"). Written 2026-12-06. Matt asked for WHOOP-style strength tracking: saved
routines such as "Chest Day", "Back Day" and "Leg Day", with sets, reps and weight logged during the workout.

## What already exists (the big shortcut)

Upstream has built half of this already, as the **Lift Log**.

- **The database is ready on Android.** `android/.../data/LiftEntities.kt` defines five Room tables, already in
  Target's database (schema v42) and already copied into `.noopbak` backups, because the backup copies the whole
  database file:
  - `liftExercise`: the user's own exercise names, each with a primary muscle and optional secondary muscles.
  - `liftProgram`: a saved routine ("Chest Day"), archived rather than deleted.
  - `liftProgramItem`: one exercise line in a routine, with target sets, a rep range (8–10), weight, max RPE,
    rest time and a technique note.
  - `liftSession`: one gym session, paired 1:1 with a normal `workout` row, so heart rate and strain come from
    the strap as usual.
  - `liftSet`: every set as performed: weight (kg), reps, RPE, warm-up flag, start/end time, rest actually
    taken, note.

  Nothing on Android reads or writes these tables yet. The file says so on purpose: "an Android user should
  take that half."
- **The iPhone/Mac app has the full feature** (about 6,600 lines of Swift), so the behaviour is already designed
  and tested against real gym use:
  - `Strand/Data/LiftSessionEngine.swift`: the session state machine (pure, unit-tested).
  - `Strand/Data/LiftSessionController.swift` / `LiftSessionPersistence.swift`: running a session that survives
    leaving the screen, crashes and phone calls.
  - `Strand/Screens/Lift*.swift`: Lift Log hub, routine editor, exercise picker, live session sheet, minimised
    session bar, session detail and edit sheets, spreadsheet import.
  - `Packages/StrandAnalytics/.../LiftMetrics.swift`: volume, session load (sRPE × minutes), estimated 1-rep max
    (Epley), per-exercise bests, weekly sets per muscle.
  - `Packages/WhoopStore/.../LiftLogStore.swift`: the store queries, including "what did I lift last time".
- **Android pieces to reuse:** strap buzz (`WhoopBleClient.buzz`) and strap double-tap (already used by the live
  session screen), phone haptics (`HapticPrefs`), the live workout recorder that writes a `workout` row with HR
  and strain, the weight-unit preference, and the existing Hevy/Liftosaur importer and `MuscleGroups.kt`.

So this is **porting a proven design to Android**, not inventing one. No database migration is needed.

## Design rules carried over from upstream

- **Strain stays heart-rate only.** Lifting numbers sit beside Strain and never change it. Upstream's reasoning:
  there's no validated public way to turn sets/reps/weight into a cardio strain figure (WHOOP's own muscular load
  uses unpublished motion models).
- **A gym is not a queue.** The session shows every set of every exercise on one page. Any set can be started
  next (the bench is taken, do rows first). Plan order is the default, not a rail.
- **Rest is an end time, not a counter**, so a phone that sleeps mid-rest still tells the truth when it wakes.
- **The session outlives the screen.** Leaving the screen shrinks it to a bar at the bottom of every tab. The
  clock, buzzes and strap tap keep working. It is saved on every tap, so a crash or swipe-away loses nothing.
- **Last time's numbers show in grey** on each set, ready to accept or overwrite. A number nobody typed is never
  recorded as lifted.
- **The routine is the plan, the session is what happened.** Adding a 5th set or stopping at 3 is normal and
  doesn't change the routine unless asked.

## What Matt gets (how it would feel)

1. **Today → Start Workout** lists his routines ("Chest Day", "Back Day", "Leg Day") as one-tap tiles, so the
   Workout grid finally differs from the Activity grid. "Select…" also offers "Empty session" and the plain
   cardio-style workouts.
2. **Tapping a routine** starts a Strength Training workout (strap HR and strain as now) and opens the session
   sheet: each exercise with its sets, last time's weight × reps in grey.
3. **Doing a set:** tap the set (or double-tap the strap) to start it, tap again when done; adjust weight/reps
   if they differ. The rest timer starts automatically. The strap and phone buzz near the end of the rest.
4. **Mid-workout changes:** add or remove a set, swap or add an exercise, mark warm-ups, rate RPE (optional).
5. **Finish:** a summary with duration, avg/max HR, Strain, total volume, and new bests ("Bench press: 205 lb × 6,
   best estimated 1RM"). The workout appears in Workouts and in Today's workout list as usual, with its sets.
6. **More → Lift Log:** routines (create, edit, reorder, archive), recent sessions, per-exercise history and bests,
   and this week's sets per muscle group.
7. **Units:** pounds or kilograms from the existing unit setting. Storage stays in kg.

## Build phases

Each phase lands on its own, is tested, and leaves the app usable.

| Phase | What | Notes |
|---|---|---|
| 1. Data + engine | Room DAO and repository for the five tables; Kotlin ports of `LiftSessionEngine` and `LiftMetrics` (pure) with unit tests ported from the Swift suites. | No UI yet. The risky logic is tested without a phone. |
| 2. Routines | Lift Log screen (More → Lift Log), routine editor, exercise picker (his own names, recent first, muscle tags). | Matt can enter Chest/Back/Leg Day. |
| 3. Live session | Session sheet, rest timer, buzzes (strap + phone), crash-safe save, minimised bar, pairing with the strap workout, finish summary. Start tiles on Today. | The main event. Needs testing in the gym. |
| 4. History & progress | Session detail and edit afterwards, per-exercise history and bests (est. 1RM), weekly sets per muscle, workout detail shows the sets. | |
| 5. Extras (optional) | Strap double-tap to complete a set; routine import from a spreadsheet (upstream's `.xlsx`/CSV template); the Hevy importer filling `liftSet` rows instead of one summary row. | Pick by what Matt misses. |

Rough size: phases 1–3 are a few sessions of work; 4–5 another one or two.

## Fork and upstream considerations

- **All new code goes in new files** (`android/.../lift/` or `ui/Lift*.kt`). Edits to upstream files are one-line
  hooks: a More menu entry, the Today Start Workout tiles, the minimised bar in `AppRoot`, and the workout detail
  showing sets.
- **Not Target-branded or Matt-specific**, so the kids' installs get it unchanged.
- **Upstream may build its own Android Lift Log later.** The data model is upstream's, so a session logged in
  Target stays readable if we later switch to upstream's screens. When that day comes: compare, and keep
  whichever is better.
- **Possible upstream contribution:** this is exactly the gap upstream asked an Android user to fill. Matt's
  call; the fork is public but contributing is optional.

## Questions for Matt

1. Which WHOOP features did he use most: rest timer, supersets, notes per set, RPE, plate math, a "previous"
   column?
2. Recreate his old routines? If so, a list of exercises per day (and typical sets × reps × weight) is enough;
   Claude enters them, or he fills in upstream's spreadsheet template on the PC.
3. Pounds, right?
4. Strap double-tap to finish a set: wanted early (phase 3) or later?
5. Should Today show a "Lifting" card after a session (volume, bests), or is the workout row enough?
