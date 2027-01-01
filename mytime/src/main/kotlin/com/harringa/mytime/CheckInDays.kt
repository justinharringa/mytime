package com.harringa.mytime

import android.database.sqlite.SQLiteException
import android.util.Log
import com.harringa.mytime.math.TimeCalculator
import com.harringa.mytime.repository.CheckIn
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.transfer.TransferOutcome
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.byDay
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "CheckInDays"

/**
 * The check-ins as the list shows them, day by day, and the undo of one of them: what the
 * screen does with the check-ins, without the screen. Nothing here takes a View or an Activity,
 * so that another kind of screen can be put on the same code.
 *
 * @param scope what an undo runs in. It belongs to the process, not to a screen: one that
 * the user has asked for still happens if the screen is gone first.
 * @param databaseDispatcher the one thread all database work runs on. Both [delete] and [load]
 * run there, so in the order they were called, and in turn with a check-in, an import and an
 * export's reading.
 */
class CheckInDays(
    private val checkIns: CheckInContentProvider,
    private val outcomes: TransferOutcomes,
    private val scope: CoroutineScope,
    private val databaseDispatcher: CoroutineDispatcher,
) {

    /**
     * Deletes the row of [checkIn], whatever else is saved at the same time, and takes back the day that
     * those of [gotADay] have got with it: see [CheckInContentProvider.deleteCheckIn]. On the database
     * thread like every other read and write, so in turn: not in the middle of an import, and an export
     * has read the check-ins either with this one or without it.
     *
     * Returns at once. A [load] that is called after this reads the check-ins after the delete,
     * with no need to wait for the returned job first.
     */
    // Not with async: what it throws is only for who waits for its result, and nobody does
    @JvmOverloads
    fun delete(checkIn: ListedCheckIn, gotADay: List<Long> = emptyList()): Job = scope.launch(databaseDispatcher) {
        try {
            // If it was gone already, that is what the user asked for
            checkIns.deleteCheckIn(checkIn.id, gotADay)
        } catch (e: SQLiteException) {
            // A full disk, say. The check-ins are still there, and the user must hear of it:
            // also when the screen that asked is gone by now, so through the outcomes.
            Log.e(TAG, "Could not delete the check-in", e.withoutMessages())
            outcomes.add(TransferOutcome.CheckInNotDeleted(checkIn.moment))
        }
    }

    /**
     * Every list, in their order, and of each every day that has a check-in, as [byDay] has them. Each check-in is
     * on the clock where it was made, or on that of [zone] if that is not known.
     */
    suspend fun load(zone: ZoneId = ZoneId.systemDefault()): List<DaysOfAList> =
        withContext(databaseDispatcher) { checkIns.daysOfEachList(zone) }
}

/** What [CheckInDays.load] returns, for who is on the database thread already. */
fun CheckInContentProvider.daysOfEachList(zone: ZoneId): List<DaysOfAList> {
    // Many check-ins, and few zones
    val zones = HashMap<String, ZoneId>()
    // By their lists before anything else: no day is worked out from those of two
    val ofEach = getAllSaved().groupBy { it.list }
    return getLists().map { list ->
        val days = ofEach[list.id].orEmpty()
            .map { saved ->
                val madeIn = saved.zone?.let { id -> zones.getOrPut(id) { CheckIn.zoneOrNull(id) ?: zone } } ?: zone
                ListedCheckIn(saved.id, saved.moment.atZone(madeIn), saved.day)
            }
            .byDay()
        DaysOfAList(list, days)
    }
}

/** @param days every day of [list] that has a check-in, with those */
class DaysOfAList(val list: TimeList, val days: Map<LocalDate, List<ListedCheckIn>>)

/**
 * The total of [day], the check-ins of one day earliest first, as [TimeCalculator.totalTime]
 * has it. Null when a check-in is missing: one has no pair, on a day before [today]. The last
 * check-in of today can be one that is still open. So can one of tomorrow, which there can be
 * just before midnight.
 *
 * @param isOpen whether the user is still checked in on [day], whatever its date: midnight has come
 * since, or they have flown, and it is another one where they are
 * @param date the date of that day. Its first check-in can have the next one, in a shift through midnight.
 * @throws NoSuchElementException if [day] is empty
 */
@JvmOverloads
fun dayTotal(
    day: List<ZonedDateTime>,
    today: LocalDate = LocalDate.now(),
    isOpen: Boolean = false,
    date: LocalDate = day.first().toLocalDate(),
): Duration? {
    val hasOneLeft = TimeCalculator.hasAnInstantWithoutAPair(day)
    return when {
        hasOneLeft && isOpen -> totalUntil(TimeCalculator.now(), day)
        // Not if that one is yet to come: they have set it for a few minutes later, after a break in the night
        hasOneLeft && date.isBefore(today) && !day.last().toInstant().isAfter(TimeCalculator.now()) -> null
        else -> TimeCalculator.totalTime(day)
    }
}

/** The total of [day], of which the last check-in is open, if they checked out at [now]. */
fun totalUntil(now: Instant, day: List<ZonedDateTime>): Duration = day.last().let { last ->
    // Midnight may have passed where that one was made, and it goes on all the same
    TimeCalculator.totalTime(if (last.toInstant().isBefore(now)) day + now.atZone(last.zone) else day, now)
}
