package io.github.personan1.trainingloop.tips

/**
 * First-run hints, ported from iOS `Tips.swift` (TipKit). [id] is the persisted key. Only the tips of the
 * screens ported so far are here; the others (templates, workout, history) join as their screens are ported.
 */
enum class Tip(val id: String) {
    /** Top of the Exercises tab: every exercise has its chart and records. Done once a detail screen opens. */
    ExerciseStats("exerciseStats"),

    /** On Exercises → Select, after the statistics tip is done. */
    MergeExercises("mergeExercises"),

    /** On the exercise type in the custom exercise editor (SPEC D27). */
    ExerciseTypes("exerciseTypes"),
}

/**
 * What the user has closed or done, and the display rules over it. Immutable: every event returns a new state.
 * The flags are the TipKit `@Parameter`s of the iOS app.
 */
data class TipsState(
    val dismissed: Set<String> = emptySet(),
    /** iOS `MergeExercisesTip.statsTipDone`. */
    val statsTipDone: Boolean = false,
) {
    fun isEligible(tip: Tip): Boolean = tip.id !in dismissed && when (tip) {
        Tip.MergeExercises -> statsTipDone
        Tip.ExerciseStats, Tip.ExerciseTypes -> true
    }

    /** The close button, tapping outside a popup, or the action the tip speaks about. */
    fun dismiss(tip: Tip): TipsState = copy(
        dismissed = dismissed + tip.id,
        statsTipDone = statsTipDone || tip == Tip.ExerciseStats,
    )
}
