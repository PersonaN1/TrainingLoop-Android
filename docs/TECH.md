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
