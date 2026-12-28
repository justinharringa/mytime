package com.harringa.mytime.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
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

/**
 * Lets a keyboard or a D-pad go through the rows of a list that is one stop for the focus, as
 * they go through a ListView: one of the rows is the chosen one, and
 * - the arrow keys choose the row after or before it, and bring it into view. Of a row that is
 *   higher than what is in view, they first bring up the rest, [step] pixels at a time;
 * - Page Up and Page Down scroll by what is in view, less a step, and a row that is in view
 *   then is the chosen one;
 * - Enter or the middle of a D-pad is a click on the chosen row when it is let go, and a long
 *   press if it is held down.
 *
 * At the first or last row an arrow key is left alone, as is a Page key where the list ends:
 * the key then moves the focus on, out of the list. Put this before `focusable()`.
 *
 * Each key has done all it does when the next one is looked at: the list is scrolled at once,
 * not in a coroutine. A key that is held down repeats, and the next press goes on from where
 * this one went to, also if the app was too busy to draw in between.
 *
 * @param chosen the row the keys act on: see [rowForKeys]
 * @param choose called with the row that is chosen from now on
 * @param covered how many pixels at the top of what is in view are not seen, when that row is the
 * first under them: a heading stays there
 * @param press the same one for as long as the list is there
 */
internal fun Modifier.rowsChosenByKeys(
    state: LazyListState,
    step: Float,
    chosen: () -> Int,
    choose: (Int) -> Unit,
    covered: (row: Int) -> Int,
    press: KeyPress,
    onClick: (Int) -> Unit,
    onLongPress: (Int) -> Unit,
): Modifier = onPreviewKeyEvent { event ->
    val rows = state.layoutInfo.totalItemsCount
    if (rows == 0) {
        return@onPreviewKeyEvent false
    }
    val row = chosen()
    if (event.type == KeyEventType.KeyUp) {
        // Not one that went down somewhere else, or was a long press
        if (press.key != event.key) {
            return@onPreviewKeyEvent false
        }
        val click = press.on == state.keyOf(row) && !event.nativeKeyEvent.isCanceled
        press.ends()
        if (click) {
            onClick(row)
        }
        return@onPreviewKeyEvent click
    }
    if (event.type != KeyEventType.KeyDown) {
        return@onPreviewKeyEvent false
    }
    if (event.nativeKeyEvent.repeatCount == 0) {
        press.ends()
    }
    when (event.key) {
        Key.DirectionDown, Key.DirectionUp -> {
            val direction = if (event.key == Key.DirectionDown) 1 else -1
            val hidden = state.hiddenOf(row, direction, covered(row))
            val next = row + direction
            when {
                // The rest of this row first
                hidden > 0 -> state.dispatchRawDelta(direction * minOf(step, hidden.toFloat()))
                next in 0 until rows -> {
                    state.bringIntoView(next, direction, covered(next))
                    choose(next)
                }
                else -> return@onPreviewKeyEvent false
            }
            true
        }
        Key.PageDown, Key.PageUp -> {
            val direction = if (event.key == Key.PageDown) 1 else -1
            val canScroll = if (direction > 0) state.canScrollForward else state.canScrollBackward
            val end = if (direction > 0) rows - 1 else 0
            when {
                canScroll -> {
                    val page = state.layoutInfo.viewportSize.height - covered(row) - step
                    state.dispatchRawDelta(direction * page.coerceAtLeast(step))
                    choose(state.rowAfterAPage(row, covered))
                }
                row != end -> choose(end)
                else -> return@onPreviewKeyEvent false
            }
            true
        }
        else -> {
            if (event.key.isAClickKey && event.nativeKeyEvent.repeatCount == 0) {
                press.begins(event.key, on = state.keyOf(row))
            }
            // The first repeat of a key that is held down comes when a press has become a
            // long one
            val longPress = event.key.isAClickKey && event.nativeKeyEvent.repeatCount == 1
            if (longPress) {
                press.ends()
                onLongPress(row)
            }
            longPress
        }
    }
}

/** The key that is down on a row, and may turn out to be a click there: see [rowsChosenByKeys]. */
internal class KeyPress {
    var key: Key? = null
        private set

    /** The key of the row in the list: another row can be in its place when the key is let go. */
    var on: Any? = null
        private set

    fun begins(key: Key, on: Any?) {
        this.key = key
        this.on = on
    }

    fun ends() {
        key = null
    }
}

/**
 * Keeps a key that was pressed before this was there from clicking what is in it: Enter, held
 * down on a day of the list, is still down when the question it asks for has opened. Compose
 * takes the repeat of a key it has not seen go down for a press, and the key's release for the
 * click. A key that goes down here clicks as ever.
 */
internal fun Modifier.ignoringClickKeysHeldFromBefore(): Modifier = onPreviewKeyEvent { event ->
    event.type == KeyEventType.KeyDown && event.key.isAClickKey && event.nativeKeyEvent.repeatCount > 0
}

// The keys that Compose clicks with
private val Key.isAClickKey: Boolean
    get() = this == Key.Enter || this == Key.NumPadEnter || this == Key.DirectionCenter

/**
 * The row that keys act on, and that shows it: [chosen] while any of it is in view. A list that
 * a finger has scrolled since may show none of it, and the row is then the first that is in
 * view from its top on, under what is [covered]. The top of a row can be a [heading], which is not
 * what the keys act on.
 */
internal fun LazyListState.rowForKeys(
    chosen: Int,
    covered: (row: Int) -> Int,
    heading: (row: Int) -> Int = { 0 },
): Int {
    // Not one of which there is only the heading, or that is all under the one on top
    val inView = layoutInfo.visibleItemsInfo.filter {
        it.offset + it.size > layoutInfo.viewportStartOffset + covered(it.index) + heading(it.index) &&
            it.offset + heading(it.index) < layoutInfo.viewportEndOffset
    }
    if (inView.any { it.index == chosen }) {
        return chosen
    }
    val fromItsTop = inView.firstOrNull { it.offset >= layoutInfo.viewportStartOffset + covered(it.index) }
    // A list without rows has no such row, and nothing asks it for one
    return (fromItsTop ?: inView.firstOrNull())?.index ?: 0
}

// The chosen row if all of it is still in view, or else the first that is. If none fits, as
// rowForKeys has it.
private fun LazyListState.rowAfterAPage(chosen: Int, covered: (row: Int) -> Int): Int {
    val whole = layoutInfo.visibleItemsInfo.filter {
        it.offset >= layoutInfo.viewportStartOffset + covered(it.index) &&
            it.offset + it.size <= layoutInfo.viewportEndOffset
    }
    return if (whole.any { it.index == chosen }) chosen else whole.firstOrNull()?.index ?: rowForKeys(chosen, covered)
}

// The one that the list knows the row by
private fun LazyListState.keyOf(row: Int): Any? = layoutInfo.visibleItemsInfo.firstOrNull { it.index == row }?.key

// How many pixels of the row are out of view at the end that [direction] goes to
private fun LazyListState.hiddenOf(row: Int, direction: Int, covered: Int): Int {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == row } ?: return 0
    return if (direction > 0) {
        item.offset + item.size - layoutInfo.viewportEndOffset
    } else {
        layoutInfo.viewportStartOffset + covered - item.offset
    }
}

// Scrolls no further than it takes to show the row. If not all of it fits, the end of it that
// comes first on the way there: the arrow keys bring up the rest.
private fun LazyListState.bringIntoView(row: Int, direction: Int, covered: Int) {
    if (layoutInfo.visibleItemsInfo.none { it.index == row }) {
        // It begins right where the view ends: a pixel of it tells how high it is
        dispatchRawDelta(direction.toFloat())
    }
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == row } ?: return
    val above = layoutInfo.viewportStartOffset + covered - item.offset
    val below = item.offset + item.size - layoutInfo.viewportEndOffset
    if (direction > 0 && below > 0) {
        dispatchRawDelta(minOf(below, -above).toFloat())
    } else if (direction < 0 && above > 0) {
        dispatchRawDelta(-minOf(above, -below).toFloat())
    }
}
