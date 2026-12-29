package com.harringa.mytime

import com.harringa.mytime.repository.ChangedCheckIns
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.ui.CheckInTime
import com.harringa.mytime.ui.DayChanges
import com.harringa.mytime.view.ListedCheckIn
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * What the user has just saved with one tap.
 *
 * @param checkIn the row it is saved in, which is what an undo takes away
 * @param pick what the user had picked for it, which an undo brings back
 * @param gotADay the rows that count for its day since then, and had none saved: an undo takes that back too
 * @param list the list that it is in: the offer to undo it is only there while that is open
 */
class JustSaved @JvmOverloads constructor(
    val checkIn: ListedCheckIn,
    val pick: CheckInTime,
    val gotADay: List<Long> = emptyList(),
    val list: Long = TimeList.FIRST,
) {

    /** Whether the screen has gone back to now since, which it does once for each. */
    var isPickDropped = false

    /**
     * What to pick when it is undone at [now], for the user to put it right: what they had picked, or
     * the moment that it was, where that is another one by now. "Now" goes on with the clock, and a time
     * that was set is another moment once the phone is in another time zone.
     */
    fun toCorrect(now: ZonedDateTime): CheckInTime {
        val moment = checkIn.moment.withZoneSameInstant(now.zone)
        return when {
            moment.isEqual(pick.at(now)) -> pick
            // A time of another day stays one of where that was
            pick is CheckInTime.Custom && moment.toLocalDate() != now.toLocalDate() ->
                CheckInTime.custom(CheckInTime.NOW, checkIn.moment)
                    .copy(switched = pick.switched, zone = checkIn.moment.zone)
            else -> CheckInTime.custom(CheckInTime.NOW, moment)
                .copy(switched = pick is CheckInTime.Custom && pick.switched)
        }
    }
}

/**
 * What the user has just saved in the sheet of a day.
 *
 * @param changes what the sheet had that is saved now
 * @param changed what an undo takes back, all of it at once
 */
class JustChanged(val day: LocalDate, internal val changes: DayChanges, internal val changed: ChangedCheckIns) {

    /** The list that the day is of. */
    val list: Long get() = changed.list
}

/**
 * The last check-in that was made, or the last day that was changed, for as long as the user can take
 * it back with one tap: until the next one of either, or until they leave the app.
 *
 * One for the process, as a save is: the phone may be turned before it is done, or while the
 * offer to undo it is there.
 */
internal class LastSaved {

    private val offered = MutableStateFlow<JustSaved?>(null)
    private val offeredChange = MutableStateFlow<JustChanged?>(null)

    val justSaved: StateFlow<JustSaved?> = offered.asStateFlow()

    val justChanged: StateFlow<JustChanged?> = offeredChange.asStateFlow()

    /**
     * How many changes to a day, or undos of them, are on their way to the database, and how many have
     * ended. A count, and not only whether: one can begin and end before anybody looks.
     */
    data class Changing(val begun: Int = 0, val ended: Int = 0) {
        val isUnderWay: Boolean get() = begun != ended
    }

    private val changes = MutableStateFlow(Changing())

    val changing: StateFlow<Changing> = changes.asStateFlow()

    fun changeBegins() = changes.update { it.copy(begun = it.begun + 1) }

    fun changeEnds() = changes.update { it.copy(ended = it.ended + 1) }

    fun offer(saved: JustSaved) {
        offeredChange.value = null
        offered.value = saved
    }

    fun offer(changed: JustChanged) {
        offered.value = null
        offeredChange.value = changed
    }

    /** After an undo that has failed. Not if something else has been saved since. */
    fun offerAgain(changed: JustChanged) {
        if (offered.value == null) {
            offeredChange.compareAndSet(null, changed)
        }
    }

    /** Ends the offer of [saved], and says whether there still was one: an undo is for once. */
    fun end(saved: JustSaved): Boolean = offered.compareAndSet(saved, null)

    fun end(changed: JustChanged): Boolean = offeredChange.compareAndSet(changed, null)

    /** Ends whatever is offered. */
    fun end() {
        offered.value = null
        offeredChange.value = null
    }
}
