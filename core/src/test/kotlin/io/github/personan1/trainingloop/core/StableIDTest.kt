package io.github.personan1.trainingloop.core

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class StableIDTest {
    /** RFC 9562 test vector: DNS namespace + "www.example.com". */
    @Test
    fun matchesVersion5Reference() {
        val dns = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8")
        assertEquals(UUID.fromString("2ed6657d-e927-568b-95e1-2665a8aea6a2"), stableUuid("www.example.com", dns))
    }

    @Test
    fun builtinIDsAreUnique() {
        val ids = BuiltinExercises.all.map { it.exerciseID }
        assertEquals(ids.size, ids.toSet().size)
    }

    /** Stored rows and templates refer to these IDs: they must never change. */
    @Test
    fun builtinIDIsFixed() {
        val squat = assertNotNull(BuiltinExercises.exercise("barbell_back_squat"))
        assertEquals(stableUuid("barbell_back_squat", BuiltinExercises.namespace), squat.exerciseID)
        assertEquals("F885CC89-B733-5B68-A0C8-AAD391FC6CA1", squat.exerciseID.toString().uppercase())
    }
}
