package com.harringa.mytime.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How far an arrow key scrolls: less than a row of the list, so no day is passed over. */
internal val KeyboardScrollStep = 48.dp

/**
 * Lets a keyboard or a D-pad scroll what [state] scrolls, as it does a ListView or a
 * ScrollView: the arrow keys by [step] pixels, Page Up and Page Down by [page] pixels, and by
 * no less than a step: where next to nothing is in view, a page is small or less than nothing.
 * Compose itself scrolls only for Page Up and Page Down, and then by all that is laid out,
 * read or not.
 *
 * The keys come here while this, or something in it, has the focus: so either something in it
 * can take the focus, or this is followed by `focusable()`. They come here first, before
 * Compose's own scrolling or anything else in it sees them.
 *
 * At either end a key is left alone: it then moves the focus on, out of what scrolls.
 */
internal fun Modifier.scrolledByKeys(
    state: ScrollableState,
    scope: CoroutineScope,
    step: Float,
    page: () -> Float,
): Modifier = onPreviewKeyEvent { event ->
    val distance = when (event.key) {
        Key.DirectionDown -> step
        Key.DirectionUp -> -step
        Key.PageDown -> page().coerceAtLeast(step)
        Key.PageUp -> -page().coerceAtLeast(step)
        else -> return@onPreviewKeyEvent false
    }
    val canScroll = if (distance > 0) state.canScrollForward else state.canScrollBackward
    if (!canScroll || event.type != KeyEventType.KeyDown) {
        return@onPreviewKeyEvent false
    }
    scope.launch { state.scrollBy(distance) }
    true
}
