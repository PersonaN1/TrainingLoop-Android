package io.github.personan1.trainingloop.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Weight unit for input and display (SPEC D15). Storage is always kilograms. */
@Serializable
enum class WeightUnit(val rawValue: String) {
    @SerialName("kg") Kg("kg"),
    @SerialName("lb") Lb("lb"),
    ;

    fun fromKilograms(kg: Double): Double = if (this == Kg) kg else kg / kilogramsPerPound

    fun toKilograms(value: Double): Double = if (this == Kg) value else value * kilogramsPerPound

    companion object {
        const val kilogramsPerPound = 0.45359237

        fun fromRawValue(rawValue: String): WeightUnit? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

/** Signal sound sets, as in SetLoop (TECH T7); "Off" is `null` where a set is optional. */
@Serializable
enum class SoundSet(val rawValue: String) {
    @SerialName("glass") Glass("glass"),
    @SerialName("marimba") Marimba("marimba"),
    @SerialName("note") Note("note"),
    ;

    companion object {
        fun fromRawValue(rawValue: String): SoundSet? = entries.firstOrNull { it.rawValue == rawValue }
    }
}
