package io.github.personan1.trainingloop.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction

/** Single-line field keyboard (DESIGN V7): the Return key reads "Done" and closes the keyboard. */
val SingleLineKeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)

@Composable
fun singleLineKeyboardActions(): KeyboardActions {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    return KeyboardActions(
        onDone = {
            keyboard?.hide()
            focusManager.clearFocus()
        },
    )
}

/**
 * Dragging the scrolling content closes the keyboard (DESIGN V7). Only a finger's drag counts: the scroll that
 * brings a focused field above the keyboard also arrives as `UserInput`, and closing the keyboard then would
 * lose the focus of every field the keyboard covers.
 */
@Composable
fun Modifier.hideKeyboardOnScroll(): Modifier {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val fingerDown = remember { BooleanArray(1) }
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            fingerDown[0] = true
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                fingerDown[0] = false
            }
        }
    }.nestedScroll(
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (fingerDown[0] && source == NestedScrollSource.UserInput && available != Offset.Zero) {
                    hideKeyboard(focusManager, keyboard)
                }
                return Offset.Zero
            }
        },
    )
}

private fun hideKeyboard(focusManager: FocusManager, keyboard: SoftwareKeyboardController?) {
    keyboard?.hide()
    focusManager.clearFocus()
}

/** True while the on-screen keyboard is open, to hide pinned bars that would cover half the screen. */
val isKeyboardOpen: Boolean
    @Composable get() = WindowInsets.ime.getBottom(LocalDensity.current) > 0
