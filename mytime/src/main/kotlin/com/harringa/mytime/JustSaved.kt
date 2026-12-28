package com.harringa.mytime

import com.harringa.mytime.ui.CheckInTime
import com.harringa.mytime.view.ListedCheckIn
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the user has just saved with one tap.
 *
 * @param checkIns the rows it is saved in, which are what an undo takes away: one, or the two
 * around midnight of someone who is still checked in then
 * @param pick what the user had picked for it, which an undo brings back
 */
class JustSaved(val checkIns: List<ListedCheckIn>, val pick: CheckInTime) {

    /** Whether the screen has gone back to now since, which it does once for each. */
    var isPickDropped = false

    /**
     * What to pick when it is undone at [now], for the user to put it right: what they had picked, or
     * the moment that it was, where that is another one by now. "Now" goes on with the clock, and a time
     * that was set is another moment once the phone is in another time zone.
     */
    fun toCorrect(now: ZonedDateTime): CheckInTime {
        val moment = checkIns.last().moment.withZoneSameInstant(now.zone)
        return when {
            // Of someone who is still checked in, who has not picked midnight
            checkIns.size > 1 -> pick
            moment.isEqual(pick.at(now)) -> pick
            // A time of another day stays one of where that was
            pick is CheckInTime.Custom && moment.toLocalDate() != now.toLocalDate() ->
                CheckInTime.custom(CheckInTime.NOW, checkIns.last().moment)
                    .copy(switched = pick.switched, zone = checkIns.last().moment.zone)
            else -> CheckInTime.custom(CheckInTime.NOW, moment)
                .copy(switched = pick is CheckInTime.Custom && pick.switched)
        }
    }
}

/**
 * The last check-in that was made, for as long as the user can take it back with one tap: until
 * the next one, or until they leave the app.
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
