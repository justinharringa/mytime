package com.harringa.mytime

import android.database.sqlite.SQLiteException
import android.util.Log
import com.harringa.mytime.math.TimeCalculator
import com.harringa.mytime.repository.CheckIn
import com.harringa.mytime.repository.CheckInContentProvider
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
 * The check-ins as the list shows them, day by day, and the delete of one of them: what the
 * screen does with the check-ins, without the screen. Nothing here takes a View or an Activity,
 * so that another kind of screen can be put on the same code.
 *
 * @param scope what a delete runs in. It belongs to the process, not to a screen: a delete that
 * the user has confirmed still happens if the screen is gone first.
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
     * Deletes the rows of [these], all of them or none, whatever else is saved at the same time:
     * see [CheckInContentProvider.deleteCheckIns]. On the database thread like every other read
     * and write, so in turn: not in the middle of an import, and an export has read the check-ins
     * either with these or without them.
     *
     * Returns at once. A [load] that is called after this reads the check-ins after the delete,
     * with no need to wait for the returned job first.
     */
    // Not with async: what it throws is only for who waits for its result, and nobody does
    fun delete(vararg these: ListedCheckIn): Job = scope.launch(databaseDispatcher) {
        try {
            // If one was gone already, that is what the user asked for
            checkIns.deleteCheckIns(these.map { it.id })
        } catch (e: SQLiteException) {
            // A full disk, say. The check-ins are still there, and the user must hear of it:
            // also when the screen that asked is gone by now, so through the outcomes.
            Log.e(TAG, "Could not delete the check-in", e.withoutMessages())
            these.forEach { outcomes.add(TransferOutcome.CheckInNotDeleted(it.dateTime)) }
        }
    }

    /**
     * Every day that has a check-in, as [byDay] has them. Each check-in is on the clock where it was
     * made, or on that of [zone] if that is not known.
     */
    suspend fun load(zone: ZoneId = ZoneId.systemDefault()): Map<LocalDate, List<ListedCheckIn>> =
        withContext(databaseDispatcher) {
            // Many check-ins, and few zones
            val zones = HashMap<String, ZoneId>()
            checkIns.getAllSaved()
                .map { saved ->
                    val madeIn = saved.zone?.let { id -> zones.getOrPut(id) { CheckIn.zoneOrNull(id) ?: zone } } ?: zone
                    ListedCheckIn(saved.id, saved.moment.atZone(madeIn))
                }
                .byDay()
        }
}

/**
 * The total of [day], the check-ins of one day earliest first, as [TimeCalculator.totalTime]
 * has it. Null when a check-in is missing: one has no pair, on a day before [today]. The last
 * check-in of today can be one that is still open. So can one of tomorrow, which there can be
 * just before midnight.
 *
 * @param isOpen whether the user is still checked in on [day], whatever its date: they have flown
 * since, and it is another one where they are
 * @throws NoSuchElementException if [day] is empty
 */
@JvmOverloads
fun dayTotal(day: List<ZonedDateTime>, today: LocalDate = LocalDate.now(), isOpen: Boolean = false): Duration? {
    val hasOneLeft = TimeCalculator.hasAnInstantWithoutAPair(day)
    return when {
        hasOneLeft && isOpen -> totalUntil(TimeCalculator.now(), day)
        hasOneLeft && day.first().toLocalDate().isBefore(today) -> null
        else -> TimeCalculator.totalTime(day)
    }
}

/** The total of [day], of which the last check-in is open, if they checked out at [now]. */
fun totalUntil(now: Instant, day: List<ZonedDateTime>): Duration = day.last().let { last ->
    // Midnight may have passed where that one was made, and it goes on all the same
    TimeCalculator.totalTime(if (last.toInstant().isBefore(now)) day + now.atZone(last.zone) else day, now)
}
