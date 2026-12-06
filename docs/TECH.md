# TrainingLoop for Android - technical notes

Product decisions are in the iOS repo ([SPEC](https://github.com/PersonaN1/TrainingLoop/blob/main/docs/SPEC.md),
[DESIGN](https://github.com/PersonaN1/TrainingLoop/blob/main/docs/DESIGN.md),
[TECH](https://github.com/PersonaN1/TrainingLoop/blob/main/docs/TECH.md)). This file records how the Android app
implements them. Filled in as the port lands.

## Modules

- `:core` - pure Kotlin/JVM port of `TrainingLoopCore`, JUnit 5 tests.
- `:app` - the Android app, package `io.github.personan1.trainingloop` (Compose, Room, DataStore),
  `AppContainer` (manual DI, created in `TrainingLoopApplication`).

The skeleton (Gradle, CI, theme, components) is copied from SetLoop-Android, not shared.

## `:core` port

Each Swift file in `TrainingLoopCore` has a Kotlin file with the same name, and each Swift test file has an
`XTest.kt` with the same test names (157 ported cases plus Kotlin-only tests for the helpers below).

- **Values.** Swift structs become immutable data classes. A `mutating func` becomes a function that returns the
  new value. JSON (`@Serializable`) keeps the Swift `Codable` keys and shapes, so templates and saved workouts
  look the same as on iOS. Builtin exercise IDs are the same UUIDv5 values (`StableID.kt`).
- **Workout overlay.** Not a route: `TrainingLoopApp` wraps the NavHost in `ui/workout/WorkoutHost`, which slides
  `WorkoutScreen` over the tabs while `state.isPresented` (iOS `fullScreenCover`) and shows the D19 dialog. Back or
  the chevron collapses it to `RunningWorkoutBar`, which the root scaffold puts above the tab bar; a tap, or the
  notification (`EXTRA_OPEN_WORKOUT` → `setPresented(true)`), opens it again. The picker, Change Order, the
  full-screen rest and the summary are layers inside the overlay.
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

## UI conventions

- **Screens.** `XxxScreen(args, navigator: AppNavigator)` plus an `XxxViewModel` built with
  `appViewModel(key) { container -> XxxViewModel(..., container.templates) }` (`ui/common/AppViewModel.kt`).
  View models take repositories, not the container, so tests build them on `TestDatabase`.
- **Navigation.** Type-safe routes in `ui/navigation/Route.kt`; screens call `AppNavigator`, never a
  `NavController`. IDs travel as strings and reach screens as `UUID`. iOS sheets that are whole screens (template
  editor, exercise picker, exercise editors) are full-screen routes; small sheets stay in their screen as
  `ModalBottomSheet`.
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
