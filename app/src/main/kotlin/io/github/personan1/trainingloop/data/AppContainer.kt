package io.github.personan1.trainingloop.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope

/** Manual DI: the database, repositories and settings, created once by the `Application`. */
class AppContainer(context: Context, val scope: CoroutineScope) {
    @Suppress("unused")
    private val appContext = context.applicationContext
}
