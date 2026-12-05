package io.github.personan1.trainingloop.core

/** Estimated one-rep max (CONTEXT: Estimated 1RM, DESIGN V7). A reference value, never a record. */
object OneRepMax {
    /** Sets with more reps aren't estimated: the formula drifts too far. */
    const val maxReps = 12

    /**
     * Epley: weight × (1 + reps ÷ 30). A single rep is the lifted weight itself.
     * Null without a positive weight or with reps outside 1..12.
     */
    fun estimate(weightKg: Double, reps: Int): Double? {
        if (!(weightKg > 0) || reps !in 1..maxReps) return null
        if (reps == 1) return weightKg
        return weightKg * (1 + reps.toDouble() / 30)
    }
}
