<p align="center"><img src="docs/store/icon-512.png" width="128" alt="TrainingLoop icon"></p>

<h1 align="center">TrainingLoop for Android</h1>

<p align="center">Strength workout log for Android — templates, rest timer, records, charts and a calendar.<br>
<a href="https://personan1.github.io/TrainingLoop/">Website</a> · <a href="https://t.me/setnewloop">Telegram</a> · <a href="https://personan1.github.io/TrainingLoop/support/">Support</a> · <a href="https://personan1.github.io/TrainingLoop/privacy/">Privacy</a></p>

**Download:** [TrainingLoop.apk](https://github.com/PersonaN1/TrainingLoop-Android/releases/latest/download/TrainingLoop.apk) (Android 8.0+). Checksums are on the [release page](https://github.com/PersonaN1/TrainingLoop-Android/releases/latest). App stores coming soon. The iPhone version is on the [App Store](https://apps.apple.com/ru/app/trainingloop/id6837618686). From the maker of [SetLoop](https://github.com/PersonaN1/SetLoop-Android).

<p align="center">
<img src="docs/store/screens/en-1-workouts.png" width="15%" alt="Workout templates">
<img src="docs/store/screens/en-2-workout.png" width="15%" alt="Workout in progress">
<img src="docs/store/screens/en-3-rest-notification.png" width="15%" alt="Rest countdown in the notification">
<img src="docs/store/screens/en-4-history.png" width="15%" alt="Workout history">
<img src="docs/store/screens/en-5-exercise-chart.png" width="15%" alt="Exercise chart and records">
<img src="docs/store/screens/en-6-calendar.png" width="15%" alt="Calendar">
</p>

Russian screenshots: `docs/store/screens/ru-1-workouts.png` … `ru-6-calendar.png`.

## Features

- **Templates** — exercises in your order, supersets done in rounds, pyramids and warm-up sets as separate rows. Or train without a plan in a free workout. Ready-made examples to start with.
- **During the workout** — last time's result next to every set, fields filled in for you. Tick a set and the rest starts, with sounds, voice cues and vibration. A new record is marked right at the set.
- **Rest in the notification** — the countdown with +10 and Skip, then the next set with Done; keeps running with the screen off.
- **Set timer** for timed exercises and **Reps and Time** exercises (for example push-ups in a minute). Exercises for both sides (L+R) can be split into left and right. A comment on every exercise.
- **Calendar** — sessions on chosen days, from a template or free, repeating on weekdays for up to 12 weeks; done, missed and moved sessions are marked. The week sits at the top of the Workouts tab.
- **History and progress** — personal records, a chart for every exercise, weekly, monthly and yearly summaries with sets by muscle group and week streak. Add a forgotten workout or correct a past one; records are recalculated. Share workouts as text.
- **Exercises** — 126 built-in exercises in English and Russian plus your own, search and filters, merging duplicates.
- Kilograms or pounds, light and dark theme, Russian and English, tips on first use.
- Free, no ads, no accounts, no internet access, no data collected. Data stays on the device (Android backup and device transfer apply).

## Contact

News and questions — Telegram [@setnewloop](https://t.me/setnewloop). Bug reports are also welcome in [GitHub Issues](https://github.com/PersonaN1/TrainingLoop-Android/issues).

## Build

Requires JDK 17+ (the one bundled with Android Studio works) and the Android SDK with platform 37.1.

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # macOS with Android Studio
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release builds and signing: [docs/RELEASE.md](docs/RELEASE.md).

## Documentation

- [Technical design](docs/TECH.md)
- [Parity with the iOS app](docs/PARITY.md)
- [Release build](docs/RELEASE.md)
- [CI and releases](docs/CI.md)
- [Store listings](docs/STORES.md) (in Russian)

## Support the project

TrainingLoop is free and has no ads. If you like it, you can [buy the developer a coffee](https://pay.cloudtips.ru/p/7fee0c9b) ☕

## License

Copyright © 2026 Aleksandr Vasilev. All rights reserved. The source code is published for reference only; no license is granted to copy, modify or distribute it. See [LICENSE](LICENSE) and [CONTRIBUTING.md](CONTRIBUTING.md).
