package io.github.personan1.trainingloop.data

import android.content.Intent
import kotlinx.coroutines.Job

/** Release builds have no sample data: the debug intent extras (app/src/debug DebugSeeds) are ignored. */
object DebugSeeds {
    @Suppress("UNUSED_PARAMETER")
    fun apply(container: AppContainer, intent: Intent?): Job? = null
}
