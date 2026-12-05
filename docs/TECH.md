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
