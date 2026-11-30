package com.android.su.ui.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shows the option description only after the finger has been held for three
 * full seconds. Taps and the normal click/swipe behaviour are left untouched
 * (the gesture is observed without consuming it).
 */
fun Modifier.longPressDescription(onLongPress: () -> Unit): Modifier = pointerInput(onLongPress) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        val released = withTimeoutOrNull(3000L) { waitForUpOrCancellation() }
        if (released == null) {
            onLongPress()
            // Swallow the remainder so a long press does not also fire a click.
            waitForUpOrCancellation()
        }
    }
}
