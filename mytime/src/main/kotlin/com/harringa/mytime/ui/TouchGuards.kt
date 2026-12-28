package com.harringa.mytime.ui

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Drops a touch that begins while [tooSoon] says so, however late the finger lifts: what this
 * is on makes no click of it. For the second tap of a double tap, which was meant for whatever
 * was in this place a moment ago. It is judged by when the finger went down, which is what
 * follows the first tap that closely, and not by when the app gets to hear of it: a tap waits
 * while the app is busy.
 *
 * Only touches. A click from TalkBack, Switch Access or a keyboard is not one, and is one
 * deliberate step there. Put this before what takes the taps.
 *
 * @param tooSoon asked each time a finger goes down, with the time it did so, as
 * `SystemClock.uptimeMillis()` counts. The one given first is the one asked from then on, so it
 * reads what else it goes by when it is called.
 */
internal fun Modifier.ignoringTouchesThatBeginWhile(tooSoon: (wentDownAt: Long) -> Boolean): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            // Before what is under this sees it
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (tooSoon(down.uptimeMillis)) {
                down.consume()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }

/**
 * How long a click from a keyboard, TalkBack or Switch Access can be the second one of two that were
 * meant as one. They are slower than a finger.
 */
internal const val NOT_A_SECOND_CLICK_MILLIS = 1_000L

/**
 * Tells the second of two clicks that did not come from a finger, where the first has made the button
 * into another one, or has passed the focus on to another one. Those of a finger are left to
 * [ignoringTouchesThatBeginWhile].
 */
internal class SecondClicks {
    private var isTouch = false
    private var becameOther: Any? = null
    private var at = 0L

    /** Put this around all the buttons. */
    val seesTouches: Modifier = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial)
                isTouch = true
                // The click comes in between: with the finger's lifting, before its last pass
                val event = awaitPointerEvent(PointerEventPass.Final)
                isTouch = event.changes.any { it.pressed }
            }
        }
    }

    /** [button] is for something else from now on. */
    fun becomesOther(button: Any) {
        becameOther = button
        at = SystemClock.uptimeMillis()
    }

    fun isSecondOn(button: Any): Boolean =
        !isTouch && becameOther == button && SystemClock.uptimeMillis() - at < NOT_A_SECOND_CLICK_MILLIS
}
