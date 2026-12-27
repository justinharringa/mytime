package com.harringa.mytime

import com.harringa.mytime.ui.CheckInTime
import com.harringa.mytime.view.ListedCheckIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A check-in that the user has just made.
 *
 * @param checkIn the row it is saved in, which is what an undo takes away
 * @param pick what the user had picked for it, which an undo brings back
 */
class JustSaved(val checkIn: ListedCheckIn, val pick: CheckInTime) {

    /** Whether the screen has gone back to now since, which it does once for each. */
    var isPickDropped = false
}

/**
 * The last check-in that was made, for as long as the user can take it back with one tap.
 *
 * One for the process, as a save is: the phone may be turned before it is done, or while the
 * offer to undo it is there.
 */
internal class LastSaved {

    private val offered = MutableStateFlow<JustSaved?>(null)

    val justSaved: StateFlow<JustSaved?> = offered.asStateFlow()

    fun offer(saved: JustSaved) {
        offered.value = saved
    }

    /** Ends the offer of [saved], and says whether there still was one: an undo is for once. */
    fun end(saved: JustSaved): Boolean = offered.compareAndSet(saved, null)

    /** Ends whatever is offered. */
    fun end() {
        offered.value = null
    }
}
