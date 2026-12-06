# iOS parity audit

Audit of the Android app against the iOS TrainingLoop 1.3 decisions (`SPEC.md` D1..D27, `DESIGN.md` V1..V17,
`TECH.md` T1..T13) and the iOS screens. Every item is one user-visible behavior, marked:

- **Done** - same behavior as on iOS.
- **Different** - deliberate or platform-driven difference, with the reason.
- **Missing** - not implemented, with the reason.

Status of the checks: items were verified by reading the Android code (`app/`, `core/`) against the iOS code
(`TrainingLoop/`, `Packages/TrainingLoopCore`), and the iOS `Localizable.xcstrings` was compared with the Android
`strings_*.xml` (every iOS UI text has an Android counterpart except the swipe and Live Activity intent labels, see
below). A device run on the emulator (debug and release builds, RU and EN) followed for the store screenshots;
its findings are folded in below. Unit tests cover the core (the ported iOS test cases plus Kotlin-only
helpers), the repositories, the workout controller, service, notification, audio and the view-model logic.

## Templates and the editor (D1, D3, D4, D18, V5, V6)

- Done: templates are plans of one workout; no multi-day programs (D1).
- Done: neighbouring exercises merge into a superset with "Merge into Superset" in Select mode; no nesting; "Split Superset" in the superset menu (D3, V6).
- Done: sets as a list, each with its own row; "+ Set" copies the last one; a new exercise starts with one set unless it was done before (D4).
- Done: empty weight in a template is shown as "last time's weight" and filled from last time during the workout (D4, V6).
- Done: rest per exercise with minute and second wheels; a superset has "Rest Within Round" and "Rest After Round" (D5, V6).
- Done: three example templates on first launch ("Full Body", "Legs + Pull-ups", "Home, No Equipment"), editable, deletable, counted in the limit; deleted ones never come back (D18).
- Done: example names follow the interface language and are renamed only when that language changes and the name is untouched (TECH T13).
- Done: template card: name with the round ▶ on the right, up to 6 exercise rows with "sets×reps" in tabular digits, "…N more", the sea superset stripe, footer "~60 min · 3 days ago" / "Not done yet"; no muscle-group stripe (V5).
- Done: duration estimate is sets × ~40 s plus the template's rests (V5).
- Done: tap opens the preview (read-only, Start pinned at the bottom, edit and menu as separate buttons); ▶ starts at once (V6).
- Done: editor with Cancel / "Workout" / Done, name field with the "New Workout" prompt, exercise menu Replace / Duplicate / Delete, superset menu, pinned "+ Add Exercises", "Select" mode with circles and drag handles, the "N ex. · N sets · ~N min" line (V6).
- Done: Cancel or Back with changes asks to discard (V6). The iOS "swipe down is blocked" is the Back handler on Android.
- Done: limit of 100 templates with the iOS hint dialog; template names capped at 60 characters (D8, D15).
- Done: "Select" mode on the list with "Select All", "Delete (N)" with confirmation and drag to reorder (D13, D21).
- Done: deleting a template that sessions use says "The template is in N sessions …" (D26).
- Different: edit, duplicate and delete of a template are in a long-press menu and TalkBack custom actions, not on a swipe. Reason: swipe-to-reveal actions are an iOS list convention; the "More actions" tip says "touch and hold".
- Different: the template editor, exercise picker and exercise editors are full-screen routes, not sheets. Reason: Android has no page sheet; small sheets (set, rest, duration) stay bottom sheets.

## Workout (D5, D6, D7, D19, D23, V3, V4)

- Done: a template workout starts from a copy of the template, a free workout starts empty as "Free Workout"; otherwise the same (D6).
- Done: during the workout exercises and sets can be added, deleted, reordered ("Change Order"), replaced from the catalog; the template is not changed (D6).
- Done: set row with "Last Time" (or "Before"), weight and reps/time fields and the tick; fields are filled template → last time → empty, filled values are grey and the tick accepts them (D7).
- Done: "Last time" is the latest workout with the exercise under any template, sets matched by number (D7).
- Done: a set with no template and no last-time value stays empty ("–") after the previous set is ticked; the weight is not carried over from the set above. Same as iOS (`ActiveWorkout.SetRow.suggested`: template → last time → empty, D7), checked on the device run in debug and release.
- Done: unticked sets are not saved (D7).
- Done: per-exercise Comment field under "+ Set", up to 1000 characters, growing to 6 lines; not copied into the template (D7, V3).
- Done: one list for all exercises; the next set is highlighted and the list scrolls to it; a finished exercise can be collapsed from its menu ("Squat ✓ 4 sets"), a tap expands it (V3).
- Done: top bar with the workout name, elapsed time and Finish (V3).
- Done: supersets as a block with the sea stripe and "Superset · round N of M"; the highlight moves round by round; in the last rounds only exercises with sets left take part (D3, V4).
- Done: 🏆 on a set that sets a new record; the first workout with an exercise sets no records (D10).
- Done: weight in kg or lb, decimal keyboard, 0.25 steps, 0..999.75 kg, reps 1..999, time 1 s..59:59 (D15).
- Done: "Left and Right" exercises: "L+R" chip, weight column "kg × 2", "Split into L and R" / "Join L and R", one tick per set given when both sides are filled; the "Sides differed?" tip under the first unfinished such exercise, gone after × or the first split (D23).
- Different: a set row's actions (split, delete) open on a long press and as TalkBack actions; there is no swipe. Reason: Android list convention; the tip text names the hold only.
- Done: no pause of the workout; duration from Start to Finish (D19).
- Done: the workout in progress is stored after every action and restored after the process is killed (sticky foreground service plus `WorkoutSnapshotStore`) (D19, T1).
- Done: after more than 2 hours without a tick the app asks "Is the workout still going?" Continue / Finish; Finish ends at the last tick (D19).
- Done: one workout at a time; it collapses into a bar above the tabs; a second start opens the running one (D13).
- Done: "Keep Screen On" keeps the screen on while the workout screen is shown (D20).
- Different: the workout screen uses Material 3 components and the bundled Nunito font for digits instead of SF Pro Rounded. Reason: SF Pro is Apple-only; Nunito (OFL) is the rounded stand-in, its licence is in Settings.
- Different: the keyboard is closed with the system Back or by tapping outside, no "Hide Keyboard" toolbar button. Reason: Android IME convention.

## Rest timer (D5, D20, V3, T6, T7)

- Done: rest starts on its own when a set is ticked (setting "Start Rest After a Set", on by default) (D5, D20).
- Done: default rest 1:30 in Settings; per exercise in the template; superset within / after round (D5).
- Done: bottom panel with the time, −10 / +10 / Skip, green progress, "Next: exercise, set N"; tap opens the full-screen green rest with ring and large digits, also in landscape (V3).
- Done: rest pause and resume (the only pause, D19).
- Done: rest is end-date based, so it stays right after the app was frozen; ±10 moves the end (T6).
- Done: signals 3 s before the end and at the end, sound sets Glass, Marimba, Note and Off from the ported `SoundSynth`, vibration, voice ("3-2-1", "Rest is over", off by default) in the interface language (D5, D20, T7).
- Done: music is ducked only around the signals (T7).
- Done: "Ignore Silent Mode" on by default: on uses the alarm audio usage, off the notification usage, which silent mode and Do Not Disturb mute (D20).
- Done: no signals and no vibration during a call; the rest keeps running (D20, T7).
- Different: call detection by the audio mode works on Android 12+; on Android 8 to 11 only the refused audio focus stops a signal. Reason: no `READ_PHONE_STATE` permission.
- Done: the actual rest is not stored in History (D5).
- Done: "Rest is over" with "Next: exercise, set N · plan" when the app can't signal itself (sounds and voice off, or Silent Mode followed) and is not in front; "Time is up" (no text) at a set timer's zero under the same rule (D5, D27; iOS `RestNotification`). It is a one-shot notification on its own channel "Rest is over" (high importance, default sound), so the system's ringer mode and Do Not Disturb decide its sound and vibration; with sounds, voice and vibration all off it is posted silent. It goes away when the next countdown starts (rest, set timer, ±10, resume), when the workout is saved or discarded, and when the app comes back to the front (`RestOverNotice`, `WorkoutService`, `MainActivity.onResume`).
- Different: the "Rest is over" notification is posted by the foreground service at the moment the rest ends, not scheduled ahead with the system, and its text also has the planned values ("· 60 kg × 8"). Reason: the service is alive for the whole workout; the plan is the same line as the ongoing notification's.
- Different: the notification permission is asked at the first workout start, not at the first silent rest. Reason: on Android 13+ the ongoing workout notification itself needs it; it is asked once and the workout starts even if it is denied.
- Different: a warning with a link to the app settings appears at start when the system restricts the app's background use. Reason: Android-only risk (the rest and its signals could be stopped with the screen off).

## Set timer and "Reps and Time" (D27, V17)

- Done: third measure "Reps and Time": time is the condition, reps the result; same for all sets; weight as for other measures (D27).
- Done: in a template a "Reps and Time" set has only time (and weight) (D27).
- Done: ▶ in a sea circle instead of the empty tick for "Time" and "Reps and Time"; a long press on ▶ ticks the set by hand (D27, V17).
- Done: sea set-timer panel with the exercise and "set N of M", the countdown, Stop; 3-2-1, end signal, vibration and background work as for the rest (D27).
- Done: "Time": after zero the timer counts on ("+0:12") until stopped; the actual time is recorded, then the rest starts (D27).
- Done: "Reps and Time": zero or Stop ends the set; the set time is recorded; "How many reps?" with last time's value as hint, Done ticks the set and starts the rest (D27, V17).
- Done: in a superset the set timer runs before the rest within the round (D27).
- Done: texts "25 in 60 s", "16 kg × 25 in 60 s" in History, export and "last time" (D27).
- Done: measure lock after the first record with the hint "The type can't change: the exercise is already in your history. Duplicate it to record it another way."; no built-in exercise has the new measure (D27).
- Done: statistics per time: time chips (three most frequent and "More ▾"), default the most frequent; reps or Set Volume / Reps metric; record tiles per time and "All Records (N)" (D27, V17).
- Done: "Three types of exercise" tip at the exercise type in the custom exercise form (D27).
- Done (as on iOS): the set-timer panel has no full-screen view. DESIGN V17 asks for one; the iOS 1.3 app does not have it either.
- Different: the iOS "compatibility with an older version on another device" note does not apply: there is no sync (see Data).

## Lock screen and notification (D5, V11, T8)

- Different: the iOS Live Activity is one ongoing, colorized foreground-service notification: green rest card with the countdown, "+10" and "Skip", "Next: exercise, set N · plan"; sea set card with "Exercise · set N of M", the plan, "Superset · next …" and "Done" (or "Start" for a set with a set timer); sea set-timer card with the countdown and "Stop"; "Enter the reps in TrainingLoop" for "Reps and Time" at zero (V11, V17).
- Done: the cycle set → Done → rest → signal → set runs from the notification without unlocking; value edits are in the app (V11).
- Different: with "Show on Lock Screen" off the notification is hidden on the lock screen but still exists. Reason: a foreground service must show one.
- Missing: Dynamic Island. Reason: no Android counterpart.
- Done: in the "Next: …" line the number, unit, "×" and reps of a set are joined by non-breaking spaces, so a long line wraps at " · " and never leaves "kg × 8" alone (found on the RU device run).
- Different: not promoted as an Android 16 Live Update. Reason: promoted notifications cannot be colorized, and the rest/set colour is the point (as SetLoop-Android).

## Summary and saving (D6, D10, D11, D16, V8)

- Done: green check, name, large duration, date and start time; tiles Volume · Sets · Exercises; "🏆 New Records" only when there are any; "Sets by Muscle Group"; Name and Note fields (V8).
- Done: record text in dark coral `#D2452E`, bright coral for icons and 🏆 (V7, V8).
- Done: "Update Template" toggle, off by default, shown only when exercises or sets differ, with the iOS footer; weights and reps don't count (D6).
- Done: "Save as Template" for a free workout, disabled at the template limit (D6).
- Done: Save as the main button; "Don't Save" in red with confirmation; a failed save keeps the workout open (V8).
- Done: from 2900 records the "N places left" banner; at 3000 the summary names the workout that will be deleted; nothing is deleted silently (D16).
- Done: final signal on Save (T7).
- Done: "Keep it in History" tip under the name and note (D25).

## History (D12, D16, V9, V13)

- Done: "Records / Summary" switch; "Select" for bulk delete and share (V9).
- Done: ↑ "Export Workouts" and "+" "Add Workout" in the Records bar; "+" is off at 3000 (D16, V9).
- Done: rows by day: name, 🏆 N, "start · duration · volume" or "no weight", exercises with "+N"; paged loading for large History (V9, T12).
- Done: empty state "Start a workout — it will appear here" (D18).
- Done: record screen with exercises, supersets, sets, comments, records; edit (✎), Share, Delete, "Repeat Workout", which works after the template is deleted (D16, V9).
- Done: record editor: values, sets, exercises, supersets, duration, start time; a both-sides set is split by a switch in its set sheet; records and statistics are recounted after edits, additions and deletions (D16, D23).
- Done: Summary: Week / Month / Year, tiles Workouts, Time, Volume, Week Streak, volume bars, month calendar with filled days, sets by group as sea bars, top 3 and "N more groups" (D11, V9).
- Done: Export sheet: Week / Month / Year / All Time / Dates with From and To, Period and Workouts rows, the iOS footer, Share with a progress indicator, "No workouts in this period" (V13).
- Done: Select → "Share (N)" bottom left, "Delete (N)" bottom right; text built only when sharing (V13).
- Done: template and record "Share" from the menu, units from Settings, language of the interface (D12, T11).
- Different: a long export (all of History) is shared as a cached text file instead of inline text. Reason: Android intent extras have a size limit.
- Done: "Share workouts for a period" tip (D25).

## Exercises (D2, D8, D9, D17, D23, D24, V10, V14)

- Done: 126 built-in exercises with EN and RU names from the iOS catalog; same stable IDs (D17, T2).
- Done: a custom exercise named like a new built-in one is renamed "Name (2)" at launch (D17).
- Done: built-ins: name, measure and weight fixed; hide (restore in Settings), "Duplicate as Custom", note (D8).
- Done: custom: everything editable except the measure after the first record; delete is immediate without history, otherwise moves to the archive (restore in Settings) (D8).
- Done: unique names; 1000 custom exercises limit with the iOS hint (D8).
- Done: nine muscle groups and 20 target muscles; one primary group, any target muscles; filter by group and by muscle (D9).
- Done: catalog with large title, search, list grouped by primary group, "L+R" chip, "custom" badge, grey "equipment · N workouts · best" or "not done yet" (V10).
- Done: "Filter" menu (group, target muscle, equipment, "Only Custom", "Only Done" in the tab only), highlighted button and removable chip under the search (V10).
- Done: exercise form: name, "What to Record in a Set" with type and "With Weight" plus the hint, description section, target muscles as chips, "Left and Right" (V10).
- Done: picker with search, filter icon, multiple choice, first row "+ Create Exercise" returning the new one ticked, "Add (N)" (V6).
- Done: merge: Select → exactly two → Merge, dialog with workout counts and "Keep “A”" / "Keep “B”"; refused for different measures or an exercise in the running workout; can't be undone (D24, V14).
- Done: "Progress of an exercise" tip, then "Two of the same?" at Select (D25).
- Done: the "Left and Right" flag only changes new sets (D23).
- Different: the "Left and Right" hint in the exercise form says "touch and hold the set to split it into L and R" (RU "удержите подход"), not "swipe the set right or hold it". Reason: Android set rows have no swipe; the long press opens "Split into L and R" (D23, V10).

## Exercise statistics (D10, V7)

- Done: header with name, primary group, equipment, workouts count; ✎ for a custom exercise or the note of a built-in one (V7).
- Done: metric switch Weight (default) / Volume; without weight Max Reps / Total Reps; for time Max Time (D10, V7).
- Done: periods Week (last 7 days with today) / Month / 3 Months / Year / All, axis to the end of today; change over the period from the last workout before it; the record as one coral point with 🏆 (D10, V7).
- Different: the chart is drawn on a Compose Canvas, not Swift Charts. Reason: platform; tap and drag select a point and show its date and sets.
- Done: record tiles Best Weight, Est. 1RM (≈, ⓘ sheet with the Epley explanation, sets up to 12 reps), Workout Volume, Max Reps, with date and source set; "Best Weight for Reps" 1/3/5/8/10 from real sets (D10, V7).
- Done: list of workouts with the exercise and its sets in one line; tap opens the workout (V7).

## Calendar (D26, V16)

- Done: tabs Workouts · Calendar · History · Exercises · Settings (D13, V16).
- Done: week strip at the top of Workouts with dots, paged by week, month title and Calendar button; a day tap opens it in the Calendar tab; off by Settings → "Calendar on Workouts" (V16).
- Done: Calendar tab: large title, Today and "+", month grid with ‹ ›, sessions and workouts of the selected day below (V16).
- Done: one dot per day: green, amber, muted red, sea ring for today and later; no coral; legend ⓘ with the "Dots show how a day went" tip (V16).
- Done: session rows with status icon, name, "from Coach · 18:00" / "no template" / status, ▶ for not done (including missed), › otherwise; workouts without a session as their own rows (V16).
- Done: computed statuses planned / done / missed / moved, "moved → Thu, Dec 5" on the planned date; no manual "done" (D26).
- Done: several sessions per day: untimed first in order of adding, then by time (D26).
- Done: session screen: Date, Time and Template edited in place, read-only exercises "· ~N min", "Delete Session", "Delete This and Following", Start pinned (V16).
- Done: New Session: template or "No Template" with a name, date, time toggle, "Repeat" weekdays and 1..12 weeks (default 4) with the "There will be N sessions" footer (D26, V16).
- Done: starting a session on another day asks "Move to today?" (D26).
- Done: a template started outside the calendar counts for today's first open session with the same template ID (D26).
- Done: a session follows its template by ID; a deleted template leaves "Template deleted" and Start begins a free workout under the session's name; the session rebinds when a template with that ID comes back (D26).
- Done: a past-date session with a workout that day asks "Count the workout for this session?" (D26).
- Done: record row "Session · from Coach · moved from …" opening the day; "Count for a Session" (open sessions ±7 days) and "Don't Count" in the record (D26).
- Done: deleting a workout or changing its date recomputes the status; deleting a session leaves History (D26).
- Done: limit 1000 sessions with the hint (D26).
- Different: no coach "Sending" import. Reason: not in iOS 1.3 either; the `coachName` field and "from …" label are ported for it.
- Missing: session reminders and export to the system calendar. Reason: deferred on iOS too.

## Settings (D20, V12)

- Done: Workout (units kg / lb, default rest, start rest after a set), Sound and Haptics (sounds with preview, vibration, voice prompts, ignore silent mode, call footer), Display (show on lock screen, keep screen on, theme, Calendar on Workouts), Exercises (Hidden Exercises N, Archive N), About (privacy, support, Telegram @setnewloop, Show Tips Again, version) (D20, V12, D22).
- Done: kg / lb switch recalculates History for display only; weights are stored in kg (D15, T2).
- Done: no step colours and no "Pause on Calls" (V12).
- Done: "Show Tips Again" resets all tips and opens the Workouts tab (D25).
- Different: "Open-source licenses" row for the bundled Nunito font. Reason: the OFL licence must ship with the font.
- Done: the Privacy row opens `personan1.github.io/TrainingLoop/privacy/`, which covers both apps: its "Android" section (EN and RU) names the workout notification and "Rest is over", the notification permission, the foreground service, wake lock and vibration, no internet permission and no sync, local storage, Android backup (the workout in progress excluded), and no special data. The support page has an Android section too (battery restrictions, notifications, where to report). Both live in the iOS repo `site/` and go live when it is published (D14, D22).

## Tips (D25, V15)

- Done: all 11 iOS tips where iOS shows them: "Start with an example", "More actions", "Calendar here or not", "Start the workout" (popup at Start), "Dots show how a day went", "Progress of an exercise", "Two of the same?" (popup at Select), "Three types of exercise", "Share workouts for a period", "Sides differed?", "Keep it in History".
- Done: each tip shows once and goes by × or by its action; hidden in selection mode; on the workout screen only "Sides differed?" (D25).
- Different: tips are drawn by a small in-app engine (`tips/`), not TipKit. Reason: TipKit is Apple-only; the rules are ported and unit-tested.
- Different: there is no "updated from 1.0" path. Reason: the Android app has no earlier version.

## Appearance and accessibility (V1, V2, T10)

- Done: sea `#0E7C9E` accent, coral `#FF6B52` for records, rest green `#1E8E52`; light and dark themes (V1).
- Done: adaptive icon from `AppIcon.svg` (coral T, white L, sea background) with a monochrome layer for themed icons; 512 × 512 store icon in `docs/store/icon-512.png` (V2).
- Done: font scale support, TalkBack labels and custom actions for every long-press and swipe action (T10).
- Done: English and Russian strings with the iOS texts; built-in names and export texts from the iOS catalogs (D14, T10).
- Different: Material 3 styling instead of iOS system styling. Reason: platform conventions.

## Data and platform (D14, T1, T2, T13)

- Done: no ads, no analytics, no accounts, no data collection (D14).
- Done: normalized history in Room (workouts, entries, sets), templates as the iOS JSON definition; records computed, not stored (T2).
- Different: no iCloud sync and no duplicate merging. Data is on the device and in the Android Auto Backup (database and settings; the workout in progress and the start-flow flags are excluded). Reason: no cross-platform sync service without accounts (T13).
- Different: settings are not mirrored to a key-value cloud store. Reason: as above.
- Different: Android 8+ (API 26), phones, portrait and landscape, instead of iOS 17+ (D14, T1).
- Different: application id `io.github.personan1.trainingloop`, the iOS bundle ID (T9).
- Missing: Apple Health and Apple Watch counterparts (Health Connect, Wear OS). Reason: deliberate; Health is v1.1 on iOS, Watch later.

## Big missing features (not implemented here)

- Health Connect and Wear OS (counterparts of the deferred Apple Health and Watch).
- Sync between devices (iOS iCloud).
- Dynamic Island (no counterpart) and Android 16 Live Updates (rejected: no colour).
