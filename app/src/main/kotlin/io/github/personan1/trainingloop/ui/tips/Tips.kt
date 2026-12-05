package io.github.personan1.trainingloop.ui.tips

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.personan1.trainingloop.tips.Tip
import io.github.personan1.trainingloop.tips.TipsState
import io.github.personan1.trainingloop.tips.TipsStore
import io.github.personan1.trainingloop.ui.LocalAppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The tips of one screen: ask [visible] what to show, report events with [dismiss]. */
@Stable
class Tips internal constructor(
    private val state: TipsState?,
    private val store: TipsStore,
    private val scope: CoroutineScope,
) {
    /** The first eligible of [candidates], or null. Nothing shows until the stored state is read, so no tip flashes. */
    fun visible(vararg candidates: Tip): Tip? = state?.let { s -> candidates.firstOrNull(s::isEligible) }

    /** The close button, tapping outside a popup, or the action the tip speaks about. */
    fun dismiss(tip: Tip) {
        if (state?.let { tip.id in it.dismissed } == true) return
        scope.launch { store.dismiss(tip) }
    }
}

@Composable
fun rememberTips(): Tips {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val store = remember(context) { TipsStore.of(context) }
    val state by remember(store) { store.state }.collectAsStateWithLifecycle(initialValue = null)
    // The app scope, not the composition's: a tip is dismissed as a screen opens or closes.
    return Tips(state, store, container.scope)
}
