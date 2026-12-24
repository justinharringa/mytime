package com.harringa.mytime.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Drops a touch that begins while [tooSoon] says so, however late the finger lifts: what this
 * is on makes no click of it. For the second tap of a double tap, which was meant for whatever
 * was in this place a moment ago. It is judged by when the finger goes down, which is what
 * follows the first tap that closely.
 *
 * Only touches. A click from TalkBack, Switch Access or a keyboard is not one, and is one
 * deliberate step there. Put this before what takes the taps.
 *
 * @param tooSoon asked each time a finger goes down. The one given first is the one asked
 * from then on, so it reads what it goes by when it is called.
 */
internal fun Modifier.ignoringTouchesThatBeginWhile(tooSoon: () -> Boolean): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            // Before what is under this sees it
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (tooSoon()) {
                down.consume()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }
