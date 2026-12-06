package io.github.personan1.trainingloop.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.CoreLanguage
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.ExampleTemplates
import io.github.personan1.trainingloop.core.Measure
import io.github.personan1.trainingloop.core.MuscleGroup
import io.github.personan1.trainingloop.core.TemplateDefinition
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class SeederTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: TrainingLoopDatabase
    private lateinit var seeder: Seeder
    private val exercises get() = db.exerciseDao()
    private val templates get() = db.templateDao()

    @BeforeTest
    fun setUp() {
        db = inMemoryDatabase()
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") }
        seeder = Seeder(db, dataStore, clock = { day(1) })
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        db.closeAndDrain()
    }

    private fun builtin(key: String) = checkNotNull(BuiltinExercises.exercise(key))

    // ---- Built-in exercises (iOS BuiltinSeeder) ----

    @Test
    fun firstLaunchCreatesEveryBuiltinWithItsStableId() = runTest {
        seeder.addMissingBuiltins()

        val stored = exercises.getAll()
        assertEquals(126, BuiltinExercises.all.size)
        assertEquals(BuiltinExercises.all.size, stored.size)
        assertEquals(BuiltinExercises.all.map { it.exerciseID }.toSet(), stored.map { it.id }.toSet())
        val bench = stored.single { it.builtinKey == "barbell_bench_press" }
        assertEquals(ExerciseEntity.builtin(builtin("barbell_bench_press"), day(1)), bench)
        assertTrue(stored.any { it.bySide }, "sides come from the catalog")
        assertTrue(stored.all { it.muscles.toSet() == checkNotNull(it.builtin).muscles.toSet() }, "muscles come from the catalog")
    }

    @Test
    fun seedingTwiceAddsNothingAndKeepsUserChanges() = runTest {
        seeder.addMissingBuiltins()
        val plank = exercises.getAll().single { it.builtinKey == "plank" }
        exercises.update(plank.copy(isHidden = true, note = "Elbows under shoulders"))

        seeder.addMissingBuiltins()

        val stored = exercises.getAll()
        assertEquals(BuiltinExercises.all.size, stored.size)
        val again = stored.single { it.builtinKey == "plank" }
        assertTrue(again.isHidden)
        assertEquals("Elbows under shoulders", again.note)
    }

    @Test
    fun aBuiltinMissingFromTheStoreIsAddedBack() = runTest {
        seeder.addMissingBuiltins()
        val squat = builtin("barbell_back_squat")
        exercises.deleteByIds(listOf(squat.exerciseID))

        seeder.addMissingBuiltins()

        assertNotNull(exercises.get(squat.exerciseID))
        assertEquals(BuiltinExercises.all.size, exercises.getAll().size)
    }

    @Test
    fun aCorrectedBuiltinTakesTheCatalogValues() = runTest {
        seeder.addMissingBuiltins()
        val bench = builtin("barbell_bench_press")
        val stored = checkNotNull(exercises.get(bench.exerciseID))
        exercises.update(
            stored.copy(
                primaryGroupRaw = MuscleGroup.Back.rawValue,
                equipmentRaw = Equipment.Dumbbell.rawValue,
                weighted = false,
                measureRaw = Measure.Time.rawValue,
                note = "mine",
            ),
        )

        seeder.addMissingBuiltins()

        val fixed = checkNotNull(exercises.get(bench.exerciseID))
        assertEquals(bench.primaryGroup, fixed.primaryGroup)
        assertEquals(bench.equipment, fixed.equipment)
        assertEquals(bench.weighted, fixed.weighted)
        assertEquals(bench.measure, fixed.measure)
        assertEquals("mine", fixed.note)
    }

    @Test
    fun theTypeOfABuiltinWithHistoryStays() = runTest {
        seeder.addMissingBuiltins()
        val bench = builtin("barbell_bench_press")
        val stored = checkNotNull(exercises.get(bench.exerciseID))
        exercises.update(stored.copy(measureRaw = Measure.Time.rawValue, weighted = false))
        db.insertFinishedWorkout(day(2), contents(bench.exerciseID, weightKg = 60.0))

        seeder.addMissingBuiltins()

        val kept = checkNotNull(exercises.get(bench.exerciseID))
        assertEquals(Measure.Time, kept.measure, "a type with history is not changed")
        assertEquals(bench.weighted, kept.weighted, "weighting is corrected anyway")
    }

    @Test
    fun aCustomNamedLikeANewBuiltinIsRenamed() = runTest {
        seeder.addMissingBuiltins()
        val bench = builtin("barbell_bench_press")
        exercises.deleteByIds(listOf(bench.exerciseID))
        val english = customExercise("barbell bench  press")
        val russian = customExercise("Жим штанги лежа")
        val taken = customExercise("Barbell Bench Press (2)")
        val other = customExercise("My Squat")
        listOf(english, russian, taken, other).forEach { exercises.insert(it) }

        seeder.addMissingBuiltins()

        assertEquals("barbell bench press (3)", exercises.get(english.id)?.customName)
        assertEquals("Жим штанги лежа (2)", exercises.get(russian.id)?.customName)
        assertEquals("Barbell Bench Press (2)", exercises.get(taken.id)?.customName)
        assertEquals("My Squat", exercises.get(other.id)?.customName)
        assertNotNull(exercises.get(bench.exerciseID))
    }

    // ---- Example templates (iOS ExampleSeeder, SPEC D18) ----

    @Test
    fun firstLaunchCreatesTheThreeExamples() = runTest {
        val hadExamplesBefore = seeder.runAtLaunch(CoreLanguage.En)

        assertFalse(hadExamplesBefore)
        assertTrue(seeder.didSeedExamples())
        val stored = templates.getAll()
        val expected = ExampleTemplates.all(DefaultNames.examples(CoreLanguage.En))
        assertEquals(listOf("Full Body", "Legs + Pull-ups", "Home, No Equipment"), stored.map { it.name })
        assertEquals(expected.map { it.key }, stored.map { it.exampleKey })
        assertEquals(listOf(0, 1, 2), stored.map { it.sortIndex })
        expected.zip(stored).forEach { (example, template) ->
            assertTrue(example.definition.hasSameContent(template.definition), example.key)
        }
        // Every exercise of the examples exists.
        val ids = exercises.getAll().map { it.id }.toSet()
        val used = stored.flatMap { it.definition.exerciseIDs }
        assertTrue(used.isNotEmpty() && used.all { it in ids })
    }

    @Test
    fun deletedExamplesDoNotComeBack() = runTest {
        assertTrue(seeder.seedExamplesIfNeeded(CoreLanguage.En))
        templates.deleteByIds(templates.getAll().map { it.id })

        assertFalse(seeder.seedExamplesIfNeeded(CoreLanguage.En))
        assertTrue(seeder.runAtLaunch(CoreLanguage.En))

        assertEquals(0, templates.count())
    }

    @Test
    fun examplesAreNamedInTheInterfaceLanguage() = runTest {
        seeder.runAtLaunch(CoreLanguage.Ru)

        assertEquals(listOf("Фулбади", "Ноги + подтягивания", "Дома без железа"), templates.getAll().map { it.name })
    }

    // ---- Default names (iOS DefaultNames) ----

    @Test
    fun exampleNamesFollowALanguageChange() = runTest {
        seeder.runAtLaunch(CoreLanguage.En)
        val own = TemplateEntity.create("Leg Day", TemplateDefinition(), sortIndex = 3)
        // A copy named with a default name is renamed too, as on iOS.
        val copy = TemplateEntity.create("Full Body", TemplateDefinition(), sortIndex = 4)
        templates.insertAll(listOf(own, copy))

        seeder.runAtLaunch(CoreLanguage.Ru)

        assertEquals(
            listOf("Фулбади", "Ноги + подтягивания", "Дома без железа", "Leg Day", "Фулбади"),
            templates.getAll().map { it.name },
        )
    }

    @Test
    fun namesAreLeftAloneWhileTheLanguageStaysTheSame() = runTest {
        seeder.runAtLaunch(CoreLanguage.Ru)
        // Typed in English while the interface is Russian: stays until the language changes.
        templates.insert(TemplateEntity.create("Full Body", TemplateDefinition(), sortIndex = 3))

        seeder.runAtLaunch(CoreLanguage.Ru)

        assertEquals("Full Body", templates.getAll().last().name)
    }

    @Test
    fun isDefaultKnowsEveryLanguage() {
        assertTrue(DefaultNames.isDefault("Full Body", "fullBody"))
        assertTrue(DefaultNames.isDefault("Фулбади", "fullBody"))
        assertFalse(DefaultNames.isDefault("Фулбади", "legsAndPullUps"))
        assertFalse(DefaultNames.isDefault("Full body", "fullBody"))
        assertFalse(DefaultNames.isDefault("Full Body", "unknown"))
    }
}
