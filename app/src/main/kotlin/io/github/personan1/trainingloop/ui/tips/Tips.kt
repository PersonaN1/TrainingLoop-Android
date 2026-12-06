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

/** The tips of one screen: ask [visible] / [visibleAll] what to show, report events with the other functions. */
@Stable
class Tips internal constructor(
    private val state: TipsState?,
    private val store: TipsStore,
    private val scope: CoroutineScope,
) {
    /** The first eligible of [candidates], or null. Nothing shows until the stored state is read, so no tip flashes. */
    fun visible(vararg candidates: Tip): Tip? = state?.let { s -> candidates.firstOrNull(s::isEligible) }

    /** Every eligible tip of [candidates], in their order: a list section of tip cards (iOS `TipView`s in a row). */
    fun visibleAll(vararg candidates: Tip): List<Tip> = state?.let { s -> candidates.filter(s::isEligible) }.orEmpty()

    /** The close button, tapping outside a popup, or the action the tip speaks about. */
    fun dismiss(tip: Tip) {
        if (state?.isDone(tip) == true) return
        scope.launch { store.dismiss(tip) }
    }

    /** A template preview opened (iOS `TemplateActionsTip.openedTemplate = true`). */
    fun openedTemplate() {
        if (state?.openedTemplate == true) return
        scope.launch { store.openedTemplate() }
    }

    /** Settings > Show Tips Again (iOS `TipsSetup.showAgain`). The caller then shows the Workouts tab. */
    fun showAgain() {
        scope.launch { store.showAgain() }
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
