package io.github.personan1.trainingloop.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.withTransaction
import io.github.personan1.trainingloop.core.BuiltinExercises
import io.github.personan1.trainingloop.core.CoreLanguage
import io.github.personan1.trainingloop.core.ExampleTemplates
import io.github.personan1.trainingloop.core.ExerciseName
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Launch-time seeding, a port of iOS `Seeding.swift`: built-in exercises (`BuiltinSeeder`), the example
 * templates (`ExampleSeeder`, SPEC D18) and the example names in the interface language (`DefaultNames`).
 * The flags live in the settings DataStore, as on iOS in `UserDefaults.standard`, under the same keys.
 *
 * Not ported: `MuscleMigration`, `BothSidesMigration` and `ExampleKeyMigration` only repair stores written by
 * older iOS versions; an Android store is created with muscles, sides and example keys from the start.
 */
class Seeder(
    private val database: TrainingLoopDatabase,
    private val dataStore: DataStore<Preferences>,
    private val clock: () -> Instant = Instant::now,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** The interface language ([contentLanguage] of the application context in the app). */
    private val currentLanguage: () -> CoreLanguage = { CoreLanguage.fromLocale() },
) {
    /**
     * The iOS launch order: built-in exercises first (the example templates refer to them), then the examples
     * once, then the names in the current language. Returns whether the examples had been created before this
     * launch (iOS `ExampleDeletions.hadExamplesBefore`; also what tells an update from a new install).
     */
    suspend fun runAtLaunch(language: CoreLanguage = currentLanguage()): Boolean {
        addMissingBuiltins()
        val hadExamplesBefore = didSeedExamples()
        seedExamplesIfNeeded(language)
        relocalizeIfLanguageChanged(language)
        return hadExamplesBefore
    }

    /**
     * iOS `BuiltinSeeder.addMissing`. Creates the built-in exercises missing from the store, by key (TECH T2):
     * runs on every launch, so built-in exercises added in an update appear without a migration. A built-in
     * exercise the update corrected (group, equipment, weighting) takes the catalog's values; its type only while
     * it has no history. A custom exercise named like a new built-in one gets a free "Name (2)" name: names stay
     * unique (SPEC D8). Idempotent: an up-to-date store is not written to.
     */
    suspend fun addMissingBuiltins(): Unit = withContext(ioDispatcher) {
        val exercises = database.exerciseDao()
        val workouts = database.workoutDao()
        database.withTransaction {
            val present = exercises.builtins()
                .filter { it.builtinKey != null }
                .groupBy { it.builtinKey!! }
                .mapValues { it.value.first() }
            val now = clock()
            val added = mutableListOf<ExerciseEntity>()
            val corrected = mutableListOf<ExerciseEntity>()
            var customs: MutableList<ExerciseEntity>? = null
            val renamed = mutableSetOf<Int>()
            for (builtin in BuiltinExercises.all) {
                val exercise = present[builtin.key]
                if (exercise == null) {
                    val new = ExerciseEntity.builtin(builtin, now)
                    val list = customs ?: exercises.customs().toMutableList().also { customs = it }
                    renamed += renameClashing(list, new)
                    added += new
                    continue
                }
                // Changed only when different: an unchanged row is not written.
                var updated = exercise
                if (updated.primaryGroup != builtin.primaryGroup) updated = updated.withPrimaryGroup(builtin.primaryGroup)
                if (updated.equipment != builtin.equipment) updated = updated.copy(equipmentRaw = builtin.equipment.rawValue)
                if (updated.weighted != builtin.weighted) updated = updated.copy(weighted = builtin.weighted)
                if (updated.measure != builtin.measure && !workouts.hasEntries(updated.id)) {
                    updated = updated.copy(measureRaw = builtin.measure.rawValue)
                }
                if (updated != exercise) corrected += updated
            }
            customs?.let { list -> if (renamed.isNotEmpty()) exercises.updateAll(renamed.sorted().map(list::get)) }
            if (added.isNotEmpty()) exercises.insertMissing(added)
            if (corrected.isNotEmpty()) exercises.updateAll(corrected)
        }
    }

    /** Renames the customs whose name clashes with [added]'s names in place; returns their indices. */
    private fun renameClashing(customs: MutableList<ExerciseEntity>, added: ExerciseEntity): Set<Int> {
        val builtinNames = added.allNames
        val renamed = mutableSetOf<Int>()
        for (index in customs.indices) {
            val custom = customs[index]
            if (ExerciseName.problem(custom.name, builtinNames) != ExerciseName.Problem.Duplicate) continue
            val taken = customs.map { it.name } + builtinNames
            customs[index] = custom.copy(customName = ExerciseName.copyName(custom.name, taken))
            renamed += index
        }
        return renamed
    }

    /** Whether the example templates were created (iOS `ExampleSeeder.key`). */
    suspend fun didSeedExamples(): Boolean = dataStore.data.first()[DID_SEED_EXAMPLES] == true

    /**
     * iOS `ExampleSeeder.seedIfNeeded`: creates the example templates once, on first launch (SPEC D18). The flag
     * stays, so deleting the examples later does not bring them back. Returns true when this call created them.
     */
    suspend fun seedExamplesIfNeeded(language: CoreLanguage = currentLanguage()): Boolean =
        withContext(ioDispatcher) {
            if (didSeedExamples()) return@withContext false
            val now = clock()
            val templates = ExampleTemplates.all(DefaultNames.examples(language)).mapIndexed { index, example ->
                TemplateEntity.create(
                    name = example.name,
                    definition = example.definition,
                    sortIndex = index,
                    exampleKey = example.key,
                    now = now,
                )
            }
            database.templateDao().insertAll(templates)
            dataStore.edit { it[DID_SEED_EXAMPLES] = true }
            true
        }

    /**
     * iOS `DefaultNames.relocalizeIfLanguageChanged`: example names follow the interface language, but only
     * when this device's language changes (TECH T13).
     */
    suspend fun relocalizeIfLanguageChanged(language: CoreLanguage = currentLanguage()) {
        if (dataStore.data.first()[DEFAULT_NAMES_LANGUAGE] == language.code) return
        relocalize(language)
        dataStore.edit { it[DEFAULT_NAMES_LANGUAGE] = language.code }
    }

    /**
     * iOS `DefaultNames.relocalize`: a template named with an example's default name in any language takes the
     * name in [language]. A name the user typed is left alone unless it equals a default name.
     */
    suspend fun relocalize(language: CoreLanguage): Unit = withContext(ioDispatcher) {
        val names = DefaultNames.translations(language)
        val templates = database.templateDao()
        val renamed = templates.getAll().mapNotNull { template ->
            names[template.name]?.takeIf { it != template.name }?.let { template.copy(name = it) }
        }
        if (renamed.isNotEmpty()) templates.updateAll(renamed)
    }

    private companion object {
        /** Same key as iOS `ExampleSeeder.key`; the tips engine reads it too (`TipsSetup.classifyInstall`). */
        val DID_SEED_EXAMPLES = booleanPreferencesKey("didSeedExamples")
        val DEFAULT_NAMES_LANGUAGE = stringPreferencesKey("defaultNamesLanguage")
    }
}

/**
 * The example template names in every interface language (iOS `DefaultNames` with the `Localizable.xcstrings`
 * translations). Kept here, not in string resources, so the seeder doesn't need a Context and can name the
 * examples in any language.
 */
object DefaultNames {
    /** `ExampleTemplates` key → name in each language. */
    private val names: Map<String, Map<CoreLanguage, String>> = mapOf(
        "fullBody" to mapOf(CoreLanguage.En to "Full Body", CoreLanguage.Ru to "Фулбади"),
        "legsAndPullUps" to mapOf(CoreLanguage.En to "Legs + Pull-ups", CoreLanguage.Ru to "Ноги + подтягивания"),
        "homeNoEquipment" to mapOf(CoreLanguage.En to "Home, No Equipment", CoreLanguage.Ru to "Дома без железа"),
    )

    private fun name(exampleKey: String, language: CoreLanguage): String {
        val byLanguage = names.getValue(exampleKey)
        return byLanguage[language] ?: byLanguage.getValue(CoreLanguage.En)
    }

    fun examples(language: CoreLanguage): ExampleTemplates.Names = ExampleTemplates.Names(
        fullBody = name("fullBody", language),
        legsAndPullUps = name("legsAndPullUps", language),
        homeNoEquipment = name("homeNoEquipment", language),
    )

    /** Whether [name] is the default name of the example with this key, in any language. */
    fun isDefault(name: String, exampleKey: String): Boolean =
        names[exampleKey]?.values?.contains(name) == true

    /** The default name in every language → the same name in [language]. */
    fun translations(language: CoreLanguage): Map<String, String> = buildMap {
        for ((key, byLanguage) in names) {
            val current = name(key, language)
            for (name in byLanguage.values) put(name, current)
        }
    }
}
