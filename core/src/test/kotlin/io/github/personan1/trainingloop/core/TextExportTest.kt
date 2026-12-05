package io.github.personan1.trainingloop.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextExportTest {
    private val squat = uuid()
    private val pullUp = uuid()
    private val deadlift = uuid()
    private val plank = uuid()

    private val calendar: CoreCalendar get() = calendar("UTC")

    private fun date(month: Int, day: Int, hour: Int = 18, minute: Int = 5, year: Int = 2026): Instant =
        LocalDateTime.of(year, month, day, hour, minute).atZone(calendar.zone).toInstant()

    private data class Names(val en: String, val ru: String, val adds: Boolean)

    private fun export(language: String, unit: WeightUnit = WeightUnit.Kg): TextExport =
        export(if (language == "ru") ruRU else enUS, unit)

    private fun export(locale: Locale, unit: WeightUnit = WeightUnit.Kg): TextExport {
        val language = locale.language
        val names = mapOf(
            squat to Names("Barbell Squat", "Присед со штангой", false),
            pullUp to Names("Pull-up", "Подтягивания", true),
            deadlift to Names("Romanian Deadlift", "Румынская тяга", false),
            plank to Names("Plank", "Планка", true),
        )
        return TextExport(unit = unit, locale = locale, calendar = calendar) { id ->
            val entry = names.getValue(id)
            TextExport.ExerciseInfo(name = if (language == "ru") entry.ru else entry.en, addsWeight = entry.adds)
        }
    }

    /** Superset squat ↔ pull-ups ×4, then a deadlift with rising weights and a plank. */
    private val template: TemplateDefinition
        get() = TemplateDefinition(
            items = listOf(
                TemplateItem.Superset(
                    TemplateSuperset(
                        exercises = listOf(
                            TemplateExercise(
                                exerciseID = squat, sets = List(4) { PlannedSet(reps = 8, weightKg = 60.0) },
                                restSeconds = 0,
                            ),
                            TemplateExercise(exerciseID = pullUp, sets = List(4) { PlannedSet(reps = 8) }, restSeconds = 0),
                        ),
                        restWithinSeconds = 30, restAfterSeconds = 90,
                    ),
                ),
                TemplateItem.Exercise(
                    TemplateExercise(
                        exerciseID = deadlift,
                        sets = listOf(
                            PlannedSet(reps = 10, weightKg = 60.0), PlannedSet(reps = 8, weightKg = 70.0),
                            PlannedSet(reps = 6, weightKg = 80.0),
                        ),
                        restSeconds = 90,
                    ),
                ),
                TemplateItem.Exercise(
                    TemplateExercise(exerciseID = plank, sets = List(3) { PlannedSet(seconds = 45) }, restSeconds = 60),
                ),
            ),
        )

    private val workout: TextExport.Workout
        get() = TextExport.Workout(
            name = "Legs", startedAt = date(10, 14), durationSeconds = 52 * 60 + 30,
            note = "  Knee fine\n",
            definition = TemplateDefinition(
                items = listOf(
                    TemplateItem.Superset(
                        TemplateSuperset(
                            exercises = listOf(
                                TemplateExercise(
                                    exerciseID = squat,
                                    sets = listOf(PlannedSet(reps = 10, weightKg = 60.0), PlannedSet(reps = 8, weightKg = 62.5)),
                                    restSeconds = 0,
                                ),
                                TemplateExercise(
                                    exerciseID = pullUp,
                                    sets = listOf(PlannedSet(reps = 8), PlannedSet(reps = 6, weightKg = 5.0)),
                                    restSeconds = 0,
                                ),
                            ),
                            restWithinSeconds = 30, restAfterSeconds = 90,
                        ),
                    ),
                    TemplateItem.Exercise(
                        TemplateExercise(
                            exerciseID = plank, sets = listOf(PlannedSet(seconds = 45), PlannedSet(seconds = 60)),
                            restSeconds = 60,
                        ),
                    ),
                ),
            ),
        )

    @Test
    fun templateInEnglish() {
        val text = export("en").template(name = "Legs + Pull-ups", definition = template)
        assertEquals(
            """
            Legs + Pull-ups
            4 exercises · 14 sets · ~${template.estimatedMinutes!!} min

            Superset · 4 rounds · rest 0:30 / 1:30
            – Barbell Squat: 4 × 8 · 60 kg
            – Pull-up: 4 × 8

            Romanian Deadlift: 60 kg × 10, 70 kg × 8, 80 kg × 6 · rest 1:30

            Plank: 3 × 0:45 · rest 1:00
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun templateInRussianWithPlurals() {
        val text = export("ru").template(name = "Ноги", definition = template)
        assertTrue(text.startsWith("Ноги\n4 упражнения · 14 подходов · ~"), text)
        assertTrue(text.contains("Суперсет · 4 круга · отдых 0:30 / 1:30\n– Присед со штангой: 4 × 8 · 60 кг"), text)
        assertTrue(text.contains("Планка: 3 × 0:45 · отдых 1:00"), text)
    }

    @Test
    fun templateSetsWithoutValues() {
        val definition = TemplateDefinition(
            items = listOf(
                TemplateItem.Exercise(TemplateExercise(exerciseID = squat, sets = List(3) { PlannedSet() }, restSeconds = 0)),
                TemplateItem.Exercise(
                    TemplateExercise(exerciseID = deadlift, sets = List(2) { PlannedSet(weightKg = 80.0) }, restSeconds = 0),
                ),
                TemplateItem.Exercise(TemplateExercise(exerciseID = plank, sets = emptyList(), restSeconds = 0)),
            ),
        )
        val text = export("ru").template(name = "T", definition = definition)
        assertTrue(text.contains("Присед со штангой: 3 подхода\n"), text)
        assertTrue(text.contains("Румынская тяга: 2 подхода · 80 кг\n"), text)
        assertTrue(text.endsWith("Планка: —"), text)
    }

    @Test
    fun workoutListsEverySet() {
        val text = export("en").workout(workout)
        val lines = text.split("\n")
        assertEquals("Legs", lines[0])
        assertTrue(lines[1].startsWith("Wed, October 14, 2026 · "), lines[1])
        assertTrue(lines[1].endsWith(" · 52 min"), lines[1])
        assertTrue(
            text.contains(
                "\n" + """
                Superset
                – Barbell Squat: 60 kg × 10, 62.5 kg × 8
                – Pull-up: 8, +5 kg × 6

                Plank: 0:45, 1:00

                Total: 3 exercises · 6 sets · 1,130 kg
                Note: Knee fine
                """.trimIndent(),
            ),
            text,
        )
        assertTrue(text.endsWith("Note: Knee fine"), text)
    }

    /** An exercise's comment goes on the line under its sets; blank ones are left out. */
    @Test
    fun workoutWithExerciseNotes() {
        val workout = workout.copy(exerciseNotes = listOf("Deep enough", " ", "  Shaky at the end\n"))
        val text = export("en").workout(workout)
        assertTrue(
            text.contains(
                "Superset\n" +
                    "– Barbell Squat: 60 kg × 10, 62.5 kg × 8\n" +
                    "  Deep enough\n" +
                    "– Pull-up: 8, +5 kg × 6\n" +
                    "\n" +
                    "Plank: 0:45, 1:00\n" +
                    "  Shaky at the end",
            ),
            text,
        )
    }

    @Test
    fun workoutInRussianPoundsWithoutNote() {
        val workout = workout.copy(note = " ")
        val text = export("ru", unit = WeightUnit.Lb).workout(workout)
        assertTrue(text.startsWith("Legs\nСр, 14 октября 2026"), text)
        assertTrue(text.contains("– Присед со штангой: 132,28 фнт × 10, 137,79 фнт × 8"), text)
        assertTrue(text.contains("– Подтягивания: 8, +11,02 фнт × 6"), text)
        // Russian groups digits with a no-break space.
        assertTrue(text.endsWith("Итого: 3 упражнения · 6 подходов · 2\u00A0491 фнт"), text)
        assertFalse(text.contains("Заметка"), text)
    }

    /** A set by sides lists both, and its volume adds both (D23). */
    @Test
    fun workoutSetBySides() {
        val sided = TextExport.Workout(
            name = "Arms", startedAt = date(10, 1), durationSeconds = 600, note = "",
            definition = TemplateDefinition(
                items = listOf(
                    TemplateItem.Exercise(
                        TemplateExercise(
                            exerciseID = deadlift,
                            sets = listOf(
                                PlannedSet(reps = 10, weightKg = 14.0, right = PlannedSet.Side(reps = 9, weightKg = 12.0)),
                            ),
                            restSeconds = 0,
                        ),
                    ),
                ),
            ),
        )
        val en = export("en").workout(sided)
        assertTrue(en.endsWith("Romanian Deadlift: L 14 kg × 10 / R 12 kg × 9\n\nTotal: 1 exercise · 1 set · 248 kg"), en)
        val ru = export("ru").workout(sided)
        assertTrue(ru.contains("Румынская тяга: Л 14 кг × 10 / П 12 кг × 9"), ru)
    }

    /** Reps in a set time (D27): "25 in 1:00", with weight "16 kg × 25 in 1:00". */
    @Test
    fun workoutRepsInTime() {
        val timed = TextExport.Workout(
            name = "Circuit", startedAt = date(10, 1), durationSeconds = 600, note = "",
            definition = TemplateDefinition(
                items = listOf(
                    TemplateItem.Exercise(
                        TemplateExercise(
                            exerciseID = deadlift,
                            sets = listOf(
                                PlannedSet(reps = 25, seconds = 60), PlannedSet(reps = 25, seconds = 60, weightKg = 16.0),
                            ),
                            restSeconds = 0,
                        ),
                    ),
                ),
            ),
        )
        val en = export("en").workout(timed)
        assertTrue(en.contains("Romanian Deadlift: 25 in 1:00, 16 kg × 25 in 1:00"), en)
        val ru = export("ru").workout(timed)
        assertTrue(ru.contains("Румынская тяга: 25 за 1:00, 16 кг × 25 за 1:00"), ru)
    }

    /** A set of both sides not split reads as one, its volume counts both (D23). */
    @Test
    fun workoutSetOfBothSides() {
        val pair = TextExport.Workout(
            name = "Arms", startedAt = date(10, 1), durationSeconds = 600, note = "",
            definition = TemplateDefinition(
                items = listOf(
                    TemplateItem.Exercise(
                        TemplateExercise(
                            exerciseID = deadlift,
                            sets = listOf(PlannedSet(reps = 10, weightKg = 14.0, bothSides = true)),
                            restSeconds = 0,
                        ),
                    ),
                ),
            ),
        )
        val text = export("en").workout(pair)
        assertTrue(text.endsWith("Romanian Deadlift: 14 kg × 10\n\nTotal: 1 exercise · 1 set · 280 kg"), text)
    }

    @Test
    fun workoutWithoutWeightLeavesVolumeOut() {
        val bodyweight = TextExport.Workout(
            name = "Home", startedAt = date(10, 1), durationSeconds = 600, note = "",
            definition = TemplateDefinition(
                items = listOf(
                    TemplateItem.Exercise(
                        TemplateExercise(exerciseID = pullUp, sets = listOf(PlannedSet(reps = 1)), restSeconds = 0),
                    ),
                ),
            ),
        )
        val text = export("en").workout(bodyweight)
        assertTrue(text.endsWith("Pull-up: 1\n\nTotal: 1 exercise · 1 set"), text)
    }

    @Test
    fun periodOldestFirstWithTotals() {
        val older = workout.copy(name = "First", startedAt = date(10, 2), durationSeconds = 3600)
        val text = export("en").period(
            listOf(workout, older),
            interval = DateInterval(start = date(10, 1, hour = 0, minute = 0), end = date(11, 1, hour = 0, minute = 0)),
        )
        val lines = text.split("\n")
        assertTrue(lines[0].startsWith("TrainingLoop · October 1"), lines[0])
        assertTrue(lines[0].endsWith("31, 2026"), lines[0])
        assertEquals("2 workouts · 1 hr, 52 min · 2,260 kg", lines[1])
        val first = text.indexOf("———\nFirst\n")
        val second = text.indexOf("———\nLegs\n")
        assertTrue(first >= 0 && second >= 0 && first < second, text)
        // Within one year the workouts' dates skip it; the header has it.
        assertTrue(text.contains("\nFri, October 2 · "), text)
    }

    @Test
    fun periodOfAllSpanningYears() {
        val older = workout.copy(startedAt = date(12, 30, year = 2025))
        val text = export("ru").period(listOf(workout, older), interval = null)
        assertTrue(text.split("\n")[1].startsWith("2 тренировки · "), text)
        assertTrue(text.contains("Вт, 30 декабря 2025"), text)
        assertTrue(text.contains("Ср, 14 октября 2026"), text)
    }

    @Test
    fun emptyPeriod() {
        assertEquals("TrainingLoop\n0 тренировок · 0 мин", export("ru").period(emptyList(), interval = null))
    }

    // Exact dates, durations and weights, as Foundation (ICU) writes them on macOS.

    private val enGB: Locale = Locale.forLanguageTag("en-GB")
    private val deDE: Locale = Locale.forLanguageTag("de-DE")

    private fun interval(from: LocalDate, through: LocalDate) = DateInterval(
        start = calendar.startOf(from),
        end = calendar.startOf(through.plusDays(1)),
    )

    private fun header(locale: Locale, from: LocalDate, through: LocalDate): String =
        export(locale).period(listOf(workout), interval = interval(from, through)).split("\n")[0]

    @Test
    fun workoutDayInRussianHasTheYearSuffix() {
        val lines = export("ru").workout(workout).split("\n")
        assertEquals("Ср, 14 октября 2026\u202Fг. · 18:05 · 52 мин", lines[1])
    }

    @Test
    fun periodHeadersMatchICU() {
        val oct1 = LocalDate.of(2026, 10, 1)
        val oct31 = LocalDate.of(2026, 10, 31)
        assertEquals("TrainingLoop · 1—31 октября 2026\u202Fг.", header(ruRU, oct1, oct31))
        assertEquals(
            "TrainingLoop · 28 сентября\u2009—\u20093 октября 2026\u202Fг.",
            header(ruRU, LocalDate.of(2026, 9, 28), LocalDate.of(2026, 10, 3)),
        )
        assertEquals(
            "TrainingLoop · 30 декабря 2025\u2009—\u20093 января 2026\u202Fг.",
            header(ruRU, LocalDate.of(2025, 12, 30), LocalDate.of(2026, 1, 3)),
        )
        assertEquals("TrainingLoop · 1 октября 2026\u202Fг.", header(ruRU, oct1, oct1))
        assertEquals("TrainingLoop · October 1\u2009–\u200931, 2026", header(enUS, oct1, oct31))
        assertEquals(
            "TrainingLoop · September 28\u2009–\u2009October 3, 2026",
            header(enUS, LocalDate.of(2026, 9, 28), LocalDate.of(2026, 10, 3)),
        )
        assertEquals(
            "TrainingLoop · December 30, 2025\u2009–\u2009January 3, 2026",
            header(enUS, LocalDate.of(2025, 12, 30), LocalDate.of(2026, 1, 3)),
        )
        assertEquals("TrainingLoop · October 1, 2026", header(enUS, oct1, oct1))
    }

    @Test
    fun periodSpanningYearsInRussianHasTheYearSuffix() {
        val older = workout.copy(startedAt = date(12, 30, year = 2025))
        val text = export("ru").period(listOf(workout, older), interval = null)
        assertTrue(text.startsWith("TrainingLoop · 30 декабря 2025\u2009—\u200914 октября 2026\u202Fг.\n"), text)
        assertTrue(text.contains("\nВт, 30 декабря 2025\u202Fг. · 18:05 · 52 мин\n"), text)
        assertTrue(text.contains("\nСр, 14 октября 2026\u202Fг. · 18:05 · 52 мин\n"), text)
    }

    /** iOS passes the app language with the user's region (`Locale.interface`); ICU formats by both. */
    @Test
    fun datesAndDurationsFollowTheRegion() {
        // iOS writes en_GB "52 min"; ICU4J 79 (CLDR 47) "52 mins": a CLDR difference, so only the minutes are checked.
        assertTrue(export(enGB).workout(workout).split("\n")[1].startsWith("Wed, 14 October 2026 · 18:05 · 52 min"))
        val two = workout.copy(name = "Second", startedAt = date(10, 2), durationSeconds = 7200 - 52 * 60)
        val text = export(enGB).period(
            listOf(workout, two),
            interval = interval(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
        )
        val lines = text.split("\n")
        assertEquals("TrainingLoop · 1\u2009–\u200931 October 2026", lines[0])
        assertTrue(lines[1].startsWith("2 workouts · 2 hrs · "), lines[1])
        assertTrue(text.contains("\nWed 14 October · 18:05 · 52 min"), text)
        assertTrue(text.contains("\nFri 2 October · 18:05 · 1 hr, 8 min"), text)
        assertEquals(
            "TrainingLoop · 28 September\u2009–\u20093 October 2026",
            header(enGB, LocalDate.of(2026, 9, 28), LocalDate.of(2026, 10, 3)),
        )
        assertEquals(
            "TrainingLoop · 30 December 2025\u2009–\u20093 January 2026",
            header(enGB, LocalDate.of(2025, 12, 30), LocalDate.of(2026, 1, 3)),
        )
        assertEquals("Mi., 14. Oktober 2026 · 18:05 · 52 Min.", export(deDE).workout(workout).split("\n")[1])
        assertEquals(
            "TrainingLoop · 1.–31. Oktober 2026",
            header(deDE, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
        )
        assertEquals(
            "TrainingLoop · 30. Dezember 2025\u2009–\u20093. Januar 2026",
            header(deDE, LocalDate.of(2025, 12, 30), LocalDate.of(2026, 1, 3)),
        )
        val french = Locale.forLanguageTag("fr-FR")
        assertEquals(
            "Mer. 14 octobre 2026 · 18:05 · 1\u202Fh et 5\u00A0min",
            export(french).workout(workout.copy(durationSeconds = 3900)).split("\n")[1],
        )
    }

    @Test
    fun durationsMatchICU() {
        fun line(locale: Locale, seconds: Int) =
            export(locale).workout(workout.copy(durationSeconds = seconds)).split("\n")[1].substringAfterLast(" · ")
        val expected = mapOf(
            enUS to listOf("0 min", "52 min", "1 hr", "2 hr", "1 hr, 5 min", "25 hr, 1 min"),
            ruRU to listOf("0 мин", "52 мин", "1 ч", "2 ч", "1 ч 5 мин", "25 ч 1 мин"),
            deDE to listOf("0 Min.", "52 Min.", "1 Std.", "2 Std.", "1 Std., 5 Min.", "25 Std., 1 Min."),
        )
        val seconds = listOf(0, 52 * 60, 3600, 7200, 3900, 3600 * 25 + 60)
        for ((locale, texts) in expected) assertEquals(texts, seconds.map { line(locale, it) }, locale.toString())
        // Where iOS and ICU4J 79 agree for en_GB.
        assertEquals(listOf("1 hr", "2 hrs", "25 hrs, 1 min"), listOf(3600, 7200, 90060).map { line(enGB, it) })
    }

    /** ICU rounds halves to even on the shortest decimal form: 2.675 is "2.68", not the binary 2.67499…. */
    @Test
    fun weightsRoundOnTheDecimalValue() {
        fun weight(locale: Locale, kg: Double): String {
            val single = TextExport.Workout(
                name = "W", startedAt = date(10, 1), durationSeconds = 60, note = "",
                definition = TemplateDefinition(
                    items = listOf(
                        TemplateItem.Exercise(
                            TemplateExercise(
                                exerciseID = deadlift, sets = listOf(PlannedSet(reps = 1, weightKg = kg)), restSeconds = 0,
                            ),
                        ),
                    ),
                ),
            )
            val text = export(locale).workout(single)
            return text.substringAfter(": ").substringBefore(" × ")
        }
        val expected = listOf(
            2.675 to "2.68", 1.115 to "1.12", 10.555 to "10.56", 0.005 to "0", 62.5 to "62.5", 0.125 to "0.12",
            1234.5 to "1,234.5",
        )
        for ((kg, text) in expected) assertEquals("$text kg", weight(enUS, kg))
        assertEquals("2,68 кг", weight(ruRU, 2.675))
        assertEquals("1\u00A0234,5 кг", weight(ruRU, 1234.5))
    }

    /** Without ICU the forms are written out; for en_US they are ICU's, for Russian iOS's (checked above). */
    @Test
    fun writtenFormatsMatchICUForEnglish() {
        val days = listOf(
            LocalDate.of(2026, 10, 1) to LocalDate.of(2026, 10, 31),
            LocalDate.of(2026, 9, 28) to LocalDate.of(2026, 10, 3),
            LocalDate.of(2025, 12, 30) to LocalDate.of(2026, 1, 3),
            LocalDate.of(2026, 10, 1) to LocalDate.of(2026, 10, 1),
        )
        val day = LocalDate.of(2026, 10, 14)
        val icu = ExportFormats.forLocale(enUS)
        val written = ExportFormats.written(enUS)
        assertTrue(icu.javaClass != written.javaClass, "ICU is on the test classpath")
        for ((from, to) in days) assertEquals(icu.dayRange(from, to), written.dayRange(from, to))
        for (withYear in listOf(true, false)) assertEquals(icu.day(day, withYear), written.day(day, withYear))
        for ((h, m) in listOf(0 to 0, 0 to 52, 1 to 0, 2 to 0, 1 to 5)) {
            assertEquals(icu.duration(h, m), written.duration(h, m))
        }
        assertEquals(ExportFormats.written(ruRU).javaClass, ExportFormats.forLocale(ruRU).javaClass)
    }
}
