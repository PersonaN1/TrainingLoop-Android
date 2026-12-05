package io.github.personan1.trainingloop.tips

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.tipsDataStore by preferencesDataStore(name = "tips")

/** [TipsState] persisted in its own Preferences DataStore. Tips are local only: no network, no tracking. */
class TipsStore(private val dataStore: DataStore<Preferences>) {
    val state: Flow<TipsState> = dataStore.data.map { it.toState() }.distinctUntilChanged()

    suspend fun dismiss(tip: Tip) = update { it.dismiss(tip) }

    /** Settings > Show Tips Again (iOS `TipsSetup.showAgain`). */
    suspend fun showAgain() = update { TipsState() }

    private suspend fun update(transform: (TipsState) -> TipsState) {
        dataStore.edit { preferences ->
            val next = transform(preferences.toState())
            preferences[Keys.dismissed] = next.dismissed
            preferences[Keys.statsTipDone] = next.statsTipDone
        }
    }

    private fun Preferences.toState() = TipsState(
        dismissed = this[Keys.dismissed].orEmpty(),
        statsTipDone = this[Keys.statsTipDone] ?: false,
    )

    private object Keys {
        val dismissed = stringSetPreferencesKey("tips.dismissed")
        val statsTipDone = booleanPreferencesKey("tips.statsTipDone")
    }

    companion object {
        /** The app's store: one DataStore per process (the delegate keeps it). */
        fun of(context: Context): TipsStore = TipsStore(context.applicationContext.tipsDataStore)
    }
}
