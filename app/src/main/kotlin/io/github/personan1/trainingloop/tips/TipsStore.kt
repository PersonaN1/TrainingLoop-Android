package io.github.personan1.trainingloop.tips

import android.content.Context
import android.content.Intent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

private val Context.tipsDataStore by preferencesDataStore(name = "tips")

/**
 * [TipsState] persisted in its own Preferences DataStore, plus the in-memory launch override ([TipsTesting]).
 * Tips are local only: no network, no tracking.
 */
class TipsStore(private val dataStore: DataStore<Preferences>) {
    private val testing = MutableStateFlow<TipsTesting?>(null)

    val state: Flow<TipsState> = combine(dataStore.data.map { it.toState() }, testing) { stored, testing ->
        stored.copy(testing = testing)
    }.distinctUntilChanged()

    suspend fun dismiss(tip: Tip) {
        testing.update { it.afterClosing(tip) }
        update { it.dismiss(tip) }
    }

    /** A template preview opened: back on the Workouts tab, the template actions tip may show. */
    suspend fun openedTemplate() = update { it.openedTemplate() }

    /** Settings > Show Tips Again (iOS `TipsSetup.showAgain`): every tip and flag starts over. */
    suspend fun showAgain() = update { TipsState() }

    /**
     * iOS `-hideTips` / `-showAllTips` (TipKit `hideAllTipsForTesting` / `showAllTipsForTesting`): for this process,
     * no tip or every tip. With both, every tip, as on iOS where `showAllTipsForTesting` runs second.
     */
    fun setTesting(hideTips: Boolean, showAllTips: Boolean) {
        testing.value = when {
            showAllTips -> TipsTesting.ShowAll()
            hideTips -> TipsTesting.HideAll
            else -> null
        }
    }

    private suspend fun update(transform: (TipsState) -> TipsState) {
        dataStore.edit { preferences ->
            val current = preferences.toState()
            val next = transform(current)
            if (next == current) return@edit
            preferences[Keys.dismissed] = next.dismissed
            preferences[Keys.introDone] = next.introDone
            preferences[Keys.openedTemplate] = next.openedTemplate
            preferences[Keys.statsTipDone] = next.statsTipDone
        }
    }

    private fun Preferences.toState() = TipsState(
        dismissed = this[Keys.dismissed].orEmpty(),
        introDone = this[Keys.introDone] ?: false,
        openedTemplate = this[Keys.openedTemplate] ?: false,
        statsTipDone = this[Keys.statsTipDone] ?: false,
    )

    private object Keys {
        val dismissed = stringSetPreferencesKey("tips.dismissed")
        val introDone = booleanPreferencesKey("tips.introDone")
        val openedTemplate = booleanPreferencesKey("tips.openedTemplate")
        val statsTipDone = booleanPreferencesKey("tips.statsTipDone")
    }

    companion object {
        /** Launch extras, named after the iOS arguments: `adb shell am start ... --ez hideTips true`. */
        const val EXTRA_HIDE_TIPS = "hideTips"
        const val EXTRA_SHOW_ALL_TIPS = "showAllTips"

        @Volatile
        private var instance: TipsStore? = null

        /** The app's store: one per process, so every screen sees the same launch override. */
        fun of(context: Context): TipsStore = instance ?: synchronized(this) {
            instance ?: TipsStore(context.applicationContext.tipsDataStore).also { instance = it }
        }

        /**
         * Whether this process has read a launch intent's extras yet. A task restored after the process died (e.g.
         * `adb install` then `am start`) recreates the activity with saved state; its intent still counts once.
         */
        @Volatile
        var launchExtrasRead = false
            private set

        /**
         * Applies [EXTRA_HIDE_TIPS] / [EXTRA_SHOW_ALL_TIPS] of the launch [intent], at once, before the first frame.
         * Like the iOS arguments, they work in release builds too. An intent without them changes nothing.
         */
        fun applyLaunchExtras(context: Context, intent: Intent?) {
            launchExtrasRead = true
            val hide = intent?.getBooleanExtra(EXTRA_HIDE_TIPS, false) == true
            val showAll = intent?.getBooleanExtra(EXTRA_SHOW_ALL_TIPS, false) == true
            if (hide || showAll) of(context).setTesting(hideTips = hide, showAllTips = showAll)
        }
    }
}
