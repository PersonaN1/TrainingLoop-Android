package io.github.personan1.trainingloop.core

/** Port of `WorkoutVolume` from iOS HistorySummary.swift; its own file here since templates need it too. */
object WorkoutVolume {
    /** Weight × reps; a set without weight or reps adds nothing. */
    fun of(weightKg: Double?, reps: Int?): Double {
        if (weightKg == null || reps == null) return 0.0
        return weightKg * reps.toDouble()
    }
}
