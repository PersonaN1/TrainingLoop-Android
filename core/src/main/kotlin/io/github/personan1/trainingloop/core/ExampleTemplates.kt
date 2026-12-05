package io.github.personan1.trainingloop.core

/**
 * The three example templates created on first launch instead of onboarding (SPEC D18).
 * No weights: the first workout fills them in, and "previous time" offers them afterwards.
 */
object ExampleTemplates {
    /** Template names in the interface language, supplied by the app. */
    data class Names(
        val fullBody: String,
        val legsAndPullUps: String,
        val homeNoEquipment: String,
    )

    /** One example: Swift's `(key:, name:, definition:)` tuple. */
    data class Example(val key: String, val name: String, val definition: TemplateDefinition)

    /**
     * Each example with its key: the stored template keeps the key, so the copies two devices create
     * on their first launch are found after iCloud sync (TECH T13).
     */
    fun all(names: Names): List<Example> = listOf(
        Example(
            "fullBody", names.fullBody,
            TemplateDefinition(
                items = listOf(
                    TemplateItem.Exercise(exercise("barbell_back_squat", sets = 3, reps = 8, rest = 120)),
                    TemplateItem.Exercise(exercise("barbell_bench_press", sets = 3, reps = 8, rest = 120)),
                    TemplateItem.Exercise(exercise("barbell_row", sets = 3, reps = 8, rest = 90)),
                    TemplateItem.Exercise(exercise("overhead_press", sets = 3, reps = 8, rest = 90)),
                    TemplateItem.Exercise(exercise("plank", sets = 3, seconds = 45, rest = 60)),
                ),
            ),
        ),
        Example(
            "legsAndPullUps", names.legsAndPullUps,
            TemplateDefinition(
                items = listOf(
                    TemplateItem.Superset(
                        TemplateSuperset(
                            exercises = listOf(
                                exercise("barbell_back_squat", sets = 4, reps = 8, rest = 90),
                                exercise("pull_up", sets = 4, reps = 6, rest = 90),
                            ),
                            restWithinSeconds = 30,
                            restAfterSeconds = 90,
                        ),
                    ),
                    TemplateItem.Exercise(exercise("romanian_deadlift", sets = 3, reps = 10, rest = 90)),
                ),
            ),
        ),
        Example(
            "homeNoEquipment", names.homeNoEquipment,
            TemplateDefinition(
                items = listOf(
                    TemplateItem.Superset(
                        TemplateSuperset(
                            exercises = listOf(
                                exercise("push_up", sets = 3, reps = 15, rest = 60),
                                exercise("air_squat", sets = 3, reps = 20, rest = 60),
                                exercise("crunch", sets = 3, reps = 20, rest = 60),
                                exercise("burpee", sets = 3, reps = 10, rest = 60),
                            ),
                            restWithinSeconds = 15,
                            restAfterSeconds = 90,
                        ),
                    ),
                    TemplateItem.Exercise(exercise("plank", sets = 3, seconds = 45, rest = 60)),
                ),
            ),
        ),
    )

    private fun exercise(key: String, sets: Int, reps: Int? = null, seconds: Int? = null, rest: Int): TemplateExercise {
        val builtin = checkNotNull(BuiltinExercises.exercise(key)) { "Unknown built-in exercise $key" }
        return TemplateExercise(
            exerciseID = builtin.exerciseID,
            sets = List(sets) { PlannedSet(reps = reps, seconds = seconds) },
            restSeconds = rest,
        )
    }
}
