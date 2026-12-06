# TrainingLoop for Android - technical notes

Product decisions are in the iOS repo ([SPEC](https://github.com/PersonaN1/TrainingLoop/blob/main/docs/SPEC.md),
[DESIGN](https://github.com/PersonaN1/TrainingLoop/blob/main/docs/DESIGN.md),
[TECH](https://github.com/PersonaN1/TrainingLoop/blob/main/docs/TECH.md)). This file records how the Android app
(port of iOS 1.3) implements them. The main difference from iOS: no iCloud sync; data stays on the device and in
Android backup ([RELEASE.md](RELEASE.md#backup)). The ongoing notification replaces the Live Activity.

## Stack and versions

- Kotlin 2.4.21, Android Gradle Plugin 9.5.2, JDK 17 target (CI builds on JDK 21).
- `minSdk` 26 (Android 8), `targetSdk` 37, compile against android-37.1.
- Jetpack Compose (BOM 2026.11.01), Material 3, Navigation Compose 2.10.2 (type-safe routes), Lifecycle 2.10.0.
- Room 2.8.5 (KSP), DataStore Preferences 1.3.0, kotlinx.serialization 1.13.0, kotlinx.coroutines 1.11.0.
- No analytics, no crash SDK, no network permission. Only AndroidX, Kotlin and Material libraries. Font: Nunito
  (OFL, license shown in Settings).
- Resources are limited to `en` and `ru` (`localeFilters`), see Settings below.

## Modules

- `:core` - pure Kotlin/JVM port of `TrainingLoopCore` (no Android), warnings as errors, JUnit 5 tests.
- `:app` - the Android app, package `io.github.personan1.trainingloop`:
  - `data` - Room entities, DAOs and repositories, `AppSettings` and `Seeder` on DataStore, `AppContainer`
    (manual DI, created in `TrainingLoopApplication`).
  - `workout` - the workout runtime: controller, foreground service, notification, audio, haptics, start flow.
  - `tips` - the tip engine (`Tip`, `TipsState`, `TipsStore`).
  - `ui` - `templates`, `workout`, `calendar`, `history`, `exercises`, `exercisedetail`, `settings`, `tips`,
    shared `common`, `components`, `navigation`, `theme`.
  - `src/debug` / `src/release` - `DebugSeeds` (sample data) and its no-op release twin.

The skeleton (Gradle, CI, theme, components, start flow, tips) is copied from SetLoop-Android, not shared.

## `:core` port

Each Swift file in `TrainingLoopCore` has a Kotlin file with the same name, and each Swift test file has an
`XTest.kt` with the same test names (157 ported cases plus Kotlin-only tests for the helpers below).

- **Values.** Swift structs become immutable data classes. A `mutating func` becomes a function that returns the
  new value. JSON (`@Serializable`) keeps the Swift `Codable` keys and shapes, so templates and saved workouts
  look the same as on iOS. Builtin exercise IDs are the same UUIDv5 values (`StableID.kt`).
- **Strings.** The iOS string catalogs (`Exercises.xcstrings`, `Export.xcstrings`) are turned into Kotlin tables in
  `core/.../generated/` by `tools/gen_core_strings.py`. Run it again after the iOS catalogs change. The plan was to
  move these strings into the app's `strings.xml`. They stay in core so that the export and exercise-name tests
  check exactly the iOS texts in EN and RU. `CoreStrings.kt` picks the language (`ru` → Russian, otherwise English,
  like the iOS `.lproj` lookup).
- **Dates and durations in the text export** (`ExportFormats.kt`). Russian uses fixed forms copied from iOS
  output. This includes the `г.` suffix, the em dash in ranges and the thin and narrow spaces. Other locales call
  ICU through reflection: `android.icu` on the device, ICU4J in unit tests (a `testRuntimeOnly` dependency). The
  result follows the device region. Small CLDR differences between Apple's ICU and Android's remain.
- **Text quirks matched to Foundation.**
  - Name search keys fold case, diacritics and width the way Foundation does.
  - Name trimming and length limits count grapheme clusters.
  - Weight input parsing follows Swift's `Double(String)`.
  - Weight formatting rounds half-even on the shortest decimal form.
- **Calendar.** `CoreCalendar.kt` stands in for Foundation's `Calendar` and `DateInterval`, using java.time with an
  explicit `ZoneId`, first day of week and locale.

## Data

- **Room** (`TrainingLoopDatabase`, file `trainingloop.db`, schema version 1 exported to `app/schemas`): the iOS
  `SchemaV1` models as tables - `ExerciseEntity`, `TemplateEntity` (list fields plus the `TemplateDefinition` JSON in
  the iOS format, ADR 0001), `WorkoutEntity` / `WorkoutEntryEntity` / `WorkoutSetEntity` (rows, so statistics query
  sets directly; sets repeat `exerciseID` and `workoutStartedAt` for one indexed query), `SessionEntity` (calendar,
  status computed, never stored). UUIDs are stored as uppercase strings, instants as epoch milliseconds
  (`Converters`). A schema change needs a new version and a migration; there is no destructive fallback.
- **Repositories** (`AppContainer`): `TemplateRepository`, `ExerciseRepository` (catalog, custom exercises, hide,
  archive, merge D24), `WorkoutRepository` (save the running workout, edit / add / delete records D7, D16),
  `HistoryRepository` (reads over the whole History on `io`), `SessionRepository` (D26). `RecordRecount` recounts
  record badges in the background, one count after another. Limits come from core `Limits` (100 templates, 1000
  custom exercises, 3000 workouts).
- **Seeding** (`Seeder`, iOS `Seeding.swift`): built-in exercises with the iOS UUIDv5 IDs, the example templates
  once (D18) and their names in the interface language; flags in the `settings` DataStore under the iOS keys. The
  iOS store-repair migrations are not ported.
- **Preferences DataStore** `settings` (`AppSettings`, iOS `AppSettings` key for key, D20) and `tips`.
- **SharedPreferences** `workout_snapshot` (the workout in progress) and `start_flow` (notification permission
  asked). Both are excluded from backup and device transfer.

## Workout runtime

- `WorkoutController` (one per process, main thread; iOS `WorkoutController`) owns the `ActiveWorkout`. It writes
  the iOS-format JSON to `WorkoutSnapshotStore` after every action (D19), so a killed process gets the workout back:
  `TrainingLoopApplication` calls `restore()` at start. An unreadable snapshot is moved aside, not overwritten.
- Timers are end times on the wall clock (`WorkoutClock`, TECH T6), not counters. Nothing ticks: the controller
  sleeps until the next 3-2-1 cue or the end, publishes `WorkoutUiState`, and emits `WorkoutSignal`s; the UI counts
  down with its frame clock, the notification with a system chronometer. Saving turns the ticked sets into a
  History record (`WorkoutRepository`).
- `WorkoutService` - foreground service, type `specialUse`, sticky, started by `WorkoutServiceLauncher` when a
  workout starts or is restored, stopped after save / discard once the last sound played. It hosts the
  `WorkoutEffects`: `WorkoutNotification` (rest card with +10 / Skip, set card with Done or Start, set timer with
  Stop; iOS Live Activity, DESIGN V11), `WorkoutSignalEffects` (`WorkoutAudio` + `WorkoutHaptics`) and a partial
  wake lock held only while a countdown with signals runs (`signalsUntil` + 5 s).
- `RestOverNotice` - "Rest is over" / "Time is up" (SPEC D5, D27; iOS `RestNotification`): when the app can't
  signal itself (sounds and voice off, or "Ignore Silent Mode" off) and no activity is visible, the service posts a
  one-shot notification on the high-importance channel `rest_over` at the on-time end signal, text "Next: …"; the
  ringer mode decides its sound. Cancelled by the next countdown, by save / discard and in `MainActivity.onResume`.
- `WorkoutAudio` - core `SoundSynth` buffers on `AudioTrack`, `TextToSpeech` voice (3-2-1, "Rest is over" /
  "Time is up"); audio focus with ducking only around a signal. "Ignore Silent Mode" picks `USAGE_ALARM` over
  `USAGE_NOTIFICATION_EVENT`. `CallModeMonitor` drops signals during calls (audio mode, no phone permission);
  nothing pauses on a call (D20).
- `WorkoutStartFlow` (from SetLoop-Android): notification permission once, then a warning if the app is
  background-restricted, then the start. `MainActivity` re-starts the service on resume, runs the D19 "still
  going?" check and opens the overlay from the notification (`EXTRA_OPEN_WORKOUT`).

## UI conventions

- **Screens.** `XxxScreen(args, navigator: AppNavigator)` plus an `XxxViewModel` built with
  `appViewModel(key) { container -> XxxViewModel(..., container.templates) }` (`ui/common/AppViewModel.kt`).
  View models take repositories, not the container, so tests build them on `TestDatabase`.
- **Navigation.** Type-safe routes in `ui/navigation/Route.kt`; screens call `AppNavigator`, never a
  `NavController`. IDs travel as strings and reach screens as `UUID`. iOS sheets that are whole screens (template
  editor, exercise picker, exercise editors) are full-screen routes; small sheets stay in their screen as
  `ModalBottomSheet`.
- **Workout overlay.** Not a route: `TrainingLoopApp` wraps the NavHost in `ui/workout/WorkoutHost`, which slides
  `WorkoutScreen` over the tabs while `state.isPresented` (iOS `fullScreenCover`) and shows the D19 dialog. Back or
  the chevron collapses it to `RunningWorkoutBar`, which the root scaffold puts above the tab bar; a tap, or the
  notification (`EXTRA_OPEN_WORKOUT` → `setPresented(true)`), opens it again. The picker, Change Order, the
  full-screen rest and the summary are layers inside the overlay.
- **Results.** The exercise picker returns through the opener's `SavedStateHandle`:
  `navigator.pickExercises(mode, requestKey)`, then `ExercisePickerResultEffect { result -> }` in the opener reads
  `ExercisePickerResult(requestKey, ids)` once. The picker and the exercise editor composables are navigation-free
  (callbacks), so the workout overlay, which is not a route, can host them too; the picker shows the editor for
  "Create Exercise" itself.
- **Strings.** One file pair per area: `values/strings_<area>.xml` and `values-ru/strings_<area>.xml`
  (`common`, `templates`, `exercises`, `detail`, `workout`, `history`, `calendar`, `settings`, `tips`), texts copied from the iOS `Localizable.xcstrings`. Enum titles and
  value formatting (weight in the chosen unit, seconds, reps in a set time, set texts) are helpers in `ui/common`.
- **iOS swipe actions** become a long-press menu plus TalkBack custom actions; selection mode uses `ListSelection`,
  `SelectionBottomBar` and `HideBottomBarWhile`.
- **Tips.** iOS TipKit tips are ported as in SetLoop-Android: `tips/Tips.kt` (`Tip`, `TipsState` with the iOS
  `@Parameter` rules `statsTipDone`, `introDone`, `openedTemplate`), `tips/TipsStore.kt` (its own Preferences
  DataStore, `tips`; one store per process), `ui/tips` (`rememberTips()`, `TipCard` / `TipCards` for tip rows in a
  list, `TipPopup` for a `popoverTip`). All 11 iOS tips are ported, each where iOS shows it: `TemplatesIntro`,
  `TemplateActions` and `WeekToggle` stacked under Start Free Workout (`Tips.visibleAll`), `Start` as a popup on the
  template preview, `CalendarLegend` under the month (done by ⓘ), the Exercises and History tips. Flipping Settings
  → "Calendar on Workouts" closes `WeekToggle`; Show Tips Again resets every tip and opens the Workouts tab. The
  launch extras `hideTips` / `showAllTips` (iOS launch arguments, every build) are applied in `MainActivity` by
  `TipsStore.applyLaunchExtras`; the override lives in memory only.
- **Calendar (SPEC D26).** `ui/calendar`: `ScheduleStore` combines sessions, finished workouts and templates into a
  `ScheduleSnapshot` (statuses, dot marks, day contents) for `CalendarScreen` (month), `WeekPlanSection` (the week
  strip at the top of the Workouts tab while `showWeekOnWorkouts` is on), `SessionScreen` (`Route.Session`) and
  `SessionEditorScreen` ("New Session", the full-screen `Route.SessionEditor`, keyed by `CalendarDay.key`). Other
  tabs show a day with `AppNavigator.showCalendarDay(day, request)`: it switches to the Calendar tab, pops it to
  its root and leaves the day in the NavHost's `CalendarDayRequest`, which the Calendar screen consumes. The week
  strip and a record's session row use it.
- **Settings.** `ui/settings/SettingsScreen` saves every change through `AppSettings` at once. Theme is applied by
  `TrainingLoopApp` (`TrainingLoopTheme(theme)`, system-bar icons follow it), which waits for the stored settings
  before drawing. Hidden / Archived exercises are `Route.HiddenExercises` / `Route.ArchivedExercises`
  (`RestoreExercisesScreen`). A device or per-app language change calls `AppContainer.onLanguageChanged`, which
  renames the untouched example templates (`Seeder.relocalizeIfLanguageChanged`). The language is the one Android
  resolved for the app's strings (`Context.contentLanguage()`, the `content_language` resource; iOS
  `Bundle.main.preferredLocalizations.first`), never the first device locale: with [uk, ru] both are Russian.
  `localeFilters` keeps only en/ru resources, so library translations can't pull the resolution to another language.
- **History paging (TECH T12).** `HistoryViewModel` keeps a keyset window (`WorkoutDao.finishedPageAfter`,
  `finishedThrough`, `entrySummariesThrough`): "load more" appends a page, a database change re-reads the loaded
  window once (changed tables gathered behind a conflated channel; `workout_set`-only changes are skipped).

## Icon

Adaptive icon `mipmap-anydpi-v26/ic_launcher.xml` (plain `mipmap-anydpi` breaks AAPT linking in the release build, so lint's ObsoleteSdkInt warning on the folder stays) (minSdk 26, so no legacy PNG mipmaps and no separate round icon),
converted by hand from `docs/icon/AppIcon.svg` of the iOS repo:

- `drawable/ic_launcher_background.xml` - full-bleed 108 dp layer, flat `@color/ic_launcher_background` (`#0E7C9E`,
  `values/colors.xml`).
- `drawable/ic_launcher_foreground.xml` - the TL glyph, the SVG rects copied 1:1 on its 1024 grid inside a 1620
  viewport (`translate 298`): the artwork spans 68.3 dp and the farthest glyph corner is 31.9 dp from the centre,
  inside the 66 dp safe circle.
- `drawable/ic_launcher_monochrome.xml` - the same glyph in one colour for themed icons (Android 13+).
- `docs/store/icon-512.png` - store export, opaque and full-bleed, `sips -z 512 512` of the iOS
  `AppIcon.appiconset/AppIcon.png`.

When the iOS icon is redrawn, replace these four files and nothing else: copy the new SVG shapes into the foreground
(coloured) and monochrome (white) vectors keeping the `1620` viewport and `298` offset (any 1024-grid artwork then lands
in the same place; check the farthest corner stays within 33 dp: distance from (512, 512) × 108 / 1620), change the
background colour in `colors.xml` (or give the background vector a gradient), and re-export `icon-512.png` from the new
1024 PNG. Then build and check the launcher on an emulator with round and squircle masks.

## Debug intent extras

Debug builds read boolean extras in `MainActivity` (`src/debug/.../DebugSeeds.kt`; the release `DebugSeeds` is a
no-op). They port the iOS launch arguments and are used for store screenshots and speed checks:

```
adb shell am start -n io.github.personan1.trainingloop/.MainActivity --ez sampleHistory true --ez sampleSchedule true --ez hideTips true
```

- `sampleHistory` - ten weeks of workouts from the templates (iOS `-SampleHistory YES`).
- `fullHistory` - History filled to 3000 workouts (about 60k sets) for the T12 speed check.
- `timedHistory` - half a year of reps in a set time (D27).
- `sampleSchedule` - calendar sessions around today in every state (after a history seed).
- `hideTips` / `showAllTips` - every build, in memory only (`TipsStore.applyLaunchExtras`).

Seeds run on a fresh install only (History or the calendar empty) and at most one history seed per launch.

## Testing

- `:core:test` - JUnit 5 and kotlin-test: the 157 ported iOS cases (same test names) plus Kotlin-only tests;
  ICU4J stands in for `android.icu` (`testRuntimeOnly`).
- `:app:testDebugUnitTest` - JUnit 4, kotlin-test, Robolectric, coroutines-test: Room repositories on
  `TestDatabase`, settings, seeding and relocalization, the workout controller / service / notification / audio /
  haptics / wake lock / start flow with fakes and a test `WorkoutClock`, view models of every area, tips, navigation.
  `testDebug` adds `DebugSeedsTest`.
- `WorkoutSummaryViewModelTest` is skipped when the `CI` environment variable is set (GitHub Actions sets it; the
  tests stall now and then on runners only). **Run it locally before every PR**: the command below runs it.
- Lint: `:app:lintDebug`.

## Build commands

```
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # macOS with Android Studio
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release builds and signing: [RELEASE.md](RELEASE.md). CI: [CI.md](CI.md).
