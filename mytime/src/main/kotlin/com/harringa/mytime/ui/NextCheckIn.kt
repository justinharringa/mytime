package com.harringa.mytime.ui

import com.harringa.mytime.JustChanged
import com.harringa.mytime.JustSaved
import com.harringa.mytime.math.TimeCalculator
import com.harringa.mytime.totalUntil
import com.harringa.mytime.view.ListedCheckIn
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

private val A_DAY: Duration = Duration.ofHours(24)

/**
 * What the bar under the list says, and what its button saves. All of it from one look at the list,
 * the clock and what is picked, so that no part of it says something else than another.
 *
 * The database only has moments, with their time zones and the days they count for. Whether one is checking in
 * or out follows from its place in its day: the first is in, the second out, and so on.
 *
 * @param pick what the user has picked
 * @param moment the minute that this is for, which is the one that the button names and saves
 * @param action what the button does, or null while the list has not been read
 * @param freeFrom when the button can be used again, if it is for now and that is taken
 * @param saved what was just saved, for the user to see and to undo, or null
 * @param changed the day that was just changed in its sheet, to undo that, or null
 * @param line what else there is to say, or null
 * @param day the day that it is to be saved for, or null if that follows from its time
 * @param withThese the rows before it that count for that day
 * @param other what this could be instead, to ask the user, or null
 * @param list the list that it goes into, or null while that has not been read
 */
class NextCheckIn private constructor(
    val pick: CheckInTime,
    val moment: ZonedDateTime,
    val action: Action?,
    val freeFrom: ZonedDateTime?,
    val saved: Saved?,
    val changed: JustChanged?,
    val line: Line?,
    val day: LocalDate?,
    val withThese: List<Long>,
    val other: Other?,
    val list: Long?,
) {

    enum class Action {
        CHECK_IN,
        CHECK_OUT,

        /**
         * Nothing. There is a check-in in that minute, or in the next one while this is for now. One
         * before it would be taken for checking out, and that one then for checking in again.
         */
        NONE_AS_IT_IS_SAVED,
    }

    /** Whether the button saves something. */
    val canBeSaved: Boolean get() = action == Action.CHECK_IN || action == Action.CHECK_OUT

    /**
     * @param what what the check-in at [moment] is, or null if it is not the last one of today:
     * then it says less of how things are now
     */
    data class Saved(val justSaved: JustSaved, val moment: ZonedDateTime, val what: Action?)

    /**
     * After midnight, or a flight into another date, nobody can tell for sure whether the user is still checked in
     * on the day before. The button goes by what is most likely, and this is the other one of the two.
     *
     * @param line since when they are checked in, or may be
     * @param action what it does: in where the button is out, and the other way round
     * @param day the day that it counts for
     * @param withThese the rows before it that count for that day
     */
    data class Other(val line: Line, val action: Action, val day: LocalDate, val withThese: List<Long>)

    /** How things are, or how they would be. Moments are whole minutes. */
    sealed interface Line {

        /**
         * What [day] would be with a time that the user has set, and has not saved yet. Or with all
         * that they have changed in the sheet of a day: see [ofChanges].
         *
         * @param moment that time, or the last one that the day would have
         * @param total the day's total, or null if there is none
         * @param isMissingATime whether the day is over and would have a check-in without a pair
         * @param totalNow the day's total without it, if the day has one and either would lose it or
         * has later check-ins, also where those are of the next day with it. Each of those that was in would be out, and the other way round, so
         * the total can be far from the one it was.
         * @param leaves how things would be, if it turns that around: today has later check-ins that
         * have been, and who is checked in by the last of them would be checked out, or the other
         * way round. The total can go up all the same: 8:30 AM, for someone who only checked in at
         * 9:00 AM, makes that one a check-out.
         * @param isOver whether the day is before today, and the time changes nothing about today: the
         * user is not checked in on that day any more, and has not checked out of it today
         * @param takesFromAnotherDay whether there is another day before today that has less by it, or
         * is gone: a check-in that comes after a flight counts for the day before it then. Not if that
         * is the check-out of this very time, and the day before was missing it.
         * @param isAnotherDay whether [day] is not the one that the time counts for, but one that would
         * be missing a time by it: its first check-in was the check-out of a flight until then
         * @param isLessOnPurpose whether a total that goes down is what the user has asked for, as with a
         * break. Not if a time that they have left alone is in instead of out by it.
         * @param hasNoTimes whether the day would have none left
         * @param countsABreak whether a break that the user has added would be a time that they were in
         */
        data class WouldBe(
            val moment: ZonedDateTime,
            val day: LocalDate,
            val total: Duration?,
            val isMissingATime: Boolean,
            val totalNow: Duration?,
            val leaves: Line?,
            val isOver: Boolean,
            val takesFromAnotherDay: Boolean,
            val isAnotherDay: Boolean = false,
            val isLessOnPurpose: Boolean = false,
            val hasNoTimes: Boolean = false,
            val countsABreak: Boolean = false,
        ) : Line {

            /**
             * Whether it does more than to add a time, and is one to look at before it is saved. The
             * user may have meant to put it in the place of another one. It can be what mends a day
             * as well, and for yesterday it most likely is.
             */
            val needsALook: Boolean
                get() = isAnotherDay || takesFromAnotherDay || hasNoTimes || countsABreak || leaves != null && !isOver ||
                    // Nobody works for longer than a day
                    total != null && total > A_DAY ||
                    totalNow != null && (isMissingATime || !isLessOnPurpose && (total ?: Duration.ZERO) < totalNow)
        }

        data class CheckedInSince(val moment: ZonedDateTime) : Line

        /**
         * @param goesOnWith the day that a check-in counts for now, if that is not today: it was only a break in
         * a shift through midnight
         */
        data class CheckedOutAt @JvmOverloads constructor(
            val moment: ZonedDateTime,
            val goesOnWith: LocalDate? = null,
        ) : Line

        /**
         * The day before ended with the user checked in, at [moment], and that is too long ago for them to still
         * be. Most likely they have forgotten to check out.
         */
        data class OpenSince(val moment: ZonedDateTime) : Line

        /** The time that the user has set has a check-in. */
        data class AlreadySaved(val moment: ZonedDateTime) : Line

        /** Today has a check-in at [moment], which is yet to come. */
        data class LaterToday(val moment: ZonedDateTime) : Line

        data object NotCheckedInToday : Line
    }

    companion object {

        /**
         * @param checkIns the list, or null while it has not been read
         * @param justSaved what was saved last, if the user can still undo it
         * @param justChanged the day that was changed last, if they can still undo that
         */
        @JvmStatic
        @JvmOverloads
        fun of(
            pick: CheckInTime,
            now: ZonedDateTime,
            checkIns: CheckInList?,
            justSaved: JustSaved?,
            justChanged: JustChanged? = null,
        ): NextCheckIn {
            val moment = pick.at(now)
            if (checkIns == null) {
                return NextCheckIn(
                    pick, moment, action = null, freeFrom = null, saved = null, changed = null, line = null, day = null,
                    withThese = emptyList(), other = null, list = null,
                )
            }
            val minute = now.truncatedTo(ChronoUnit.MINUTES)
            val isTaken = if (pick == CheckInTime.NOW) checkIns.nowIsTaken(minute) else checkIns.has(moment)
            val with = checkIns.dayWith(moment)
            val action = if (isTaken) Action.NONE_AS_IT_IS_SAVED else with.action
            val isForNow = pick == CheckInTime.NOW
            val line = when {
                isForNow -> checkIns.lineFor(minute)
                isTaken -> Line.AlreadySaved(moment)
                else -> checkIns.with(moment, minute)
            }
            return NextCheckIn(
                pick,
                moment,
                action,
                freeFrom = if (isForNow && isTaken) {
                    generateSequence(minute) { it.plusMinutes(1) }.first { !checkIns.nowIsTaken(it) }
                } else {
                    null
                },
                // With another time picked, it is about that one
                saved = if (isForNow) justSaved?.let { checkIns.find(it, minute) } else null,
                changed = justChanged.takeIf { isForNow },
                line,
                with.toSave,
                with.withThese,
                other = if (isTaken) null else checkIns.other(moment, with, minute),
                checkIns.list,
            )
        }

        private val DayWithOneMore.action: Action get() = if (isCheckOut) Action.CHECK_OUT else Action.CHECK_IN

        // The last check-in before [moment] is the one that all of this is about
        private fun CheckInList.other(moment: ZonedDateTime, with: DayWithOneMore, minute: ZonedDateTime): Other? {
            val instead = dayWith(moment, with.instead ?: return null)
            if (instead.isCheckOut == with.isCheckOut) {
                // They are checked in on both, after a flight. Nobody could tell the two buttons apart.
                return null
            }
            val open = if (with.isCheckOut) with else instead
            val since = open.checkIns.last { it.isBefore(moment) }
            return Other(
                // With a time that is set for a night long ago, they have checked in and out since
                if (with.isCheckOut && latestAt(minute)?.isAfter(since) != true) Line.CheckedInSince(since) else Line.OpenSince(since),
                instead.action,
                instead.day,
                instead.withThese,
            )
        }

        // The minutes of the day's check-ins, as moments that can be compared: earliest first
        private fun CheckInList.on(day: LocalDate): List<ZonedDateTime> =
            ofDay(day).map { it.moment.truncatedTo(ChronoUnit.MINUTES) }

        // Also one that was made elsewhere, where it was another day
        private fun CheckInList.has(moment: ZonedDateTime) = around(moment).any { it.isEqual(moment) }

        // Those of the day, and of the days on each side of it
        private fun CheckInList.around(moment: ZonedDateTime): List<ZonedDateTime> =
            near(moment.toLocalDate()).map { it.moment.truncatedTo(ChronoUnit.MINUTES) }

        private fun CheckInList.nowIsTaken(minute: ZonedDateTime): Boolean {
            val next = minute.plusMinutes(1)
            // At midnight, the next one can be of another day than this one
            return has(minute) || has(next) &&
                (next.toLocalDate() == minute.toLocalDate() || dayWith(minute).checkIns.any { it.isEqual(next) })
        }

        private fun Int.isEven() = this % 2 == 0

        // Of a day that is over. One that is yet to come has not begun, and leaves nothing open.
        private fun List<ZonedDateTime>.missesATime(minute: ZonedDateTime) = !size.isEven() && !last().isAfter(minute)

        private fun CheckInList.find(justSaved: JustSaved, minute: ZonedDateTime): Saved? {
            val id = justSaved.checkIn.id
            // None if the list is from before it was saved, or it is gone since
            val row = days.indexOfFirst { day -> day.any { it.id == id } }.takeIf { it >= 0 } ?: return null
            val day = days[row]
            val place = day.indexOfFirst { it.id == id }
            // As the list has it: without a zone, it goes with the phone, which may be in another one
            val moment = day[place].moment.truncatedTo(ChronoUnit.MINUTES)
            val isOfToday = moment.withZoneSameInstant(minute.zone).toLocalDate() == minute.toLocalDate() ||
                // Or midnight has come since, and they are still checked in
                dates[row] == openDay(minute)
            return when {
                !isOfToday || place != day.lastIndex ||
                    // The end of last night, say, set by who has come back since
                    latestCheckInAt(minute).let { it != null && it.id != id && it.moment.isAfter(day[place].moment) } ||
                    // Nobody has checked in at a time that is still to come
                    moment.isAfter(minute.plusMinutes(1)) -> Saved(justSaved, moment, what = null)
                else -> Saved(justSaved, moment, if (place.isEven()) Action.CHECK_IN else Action.CHECK_OUT)
            }
        }

        private fun CheckInList.lineFor(minute: ZonedDateTime): Line {
            val today = on(minute.toLocalDate())
            val now = dayWith(minute)
            val later = (on(now.day) + today).firstOrNull { it.isAfter(minute.plusMinutes(1)) }
            val untilNow = now.checkIns.filterNot { it.isAfter(minute) }.dropLast(1)
            return when {
                later != null -> Line.LaterToday(later)
                untilNow.isNotEmpty() && now.isCheckOut -> Line.CheckedInSince(untilNow.last())
                untilNow.isNotEmpty() -> Line.CheckedOutAt(untilNow.last(), goesOnWith = now.day.takeIf { it != minute.toLocalDate() })
                today.isNotEmpty() -> Line.LaterToday(today.first())
                else -> checkedOutElsewhereToday(minute) ?: other(minute, now, minute)?.line ?: Line.NotCheckedInToday
            }
        }

        // With a flight or a shift through midnight, the day that the user has checked out of can be yesterday
        private fun CheckInList.checkedOutElsewhereToday(minute: ZonedDateTime): Line.CheckedOutAt? {
            // Unless there are some for tomorrow, the first one is the latest
            val latest = days.firstOrNull { !it.last().moment.isAfter(minute) } ?: return null
            val moment = latest.last().moment.truncatedTo(ChronoUnit.MINUTES)
            val isOfToday = moment.withZoneSameInstant(minute.zone).toLocalDate() == minute.toLocalDate()
            return if (latest.size.isEven() && isOfToday) Line.CheckedOutAt(moment) else null
        }

        private fun CheckInList.with(moment: ZonedDateTime, minute: ZonedDateTime): Line {
            val with = dayWith(moment)
            val before = on(with.day)
            val day = with.checkIns
            val openNow = openDay(minute)
            val openThen = with.list.openDay(minute)
            // Not one that the user is still checked in on, through midnight or after a flight
            val isOver = with.day < minute.toLocalDate() && with.day != openThen
            val isMissingATime = isOver && day.missesATime(minute)
            val total = total(day, minute, isOpen = with.day == openThen)
            // A day that is missing a time has none
            val totalNow = if (before.isEmpty() ||
                with.day < minute.toLocalDate() && with.day != openNow && before.missesATime(minute)
            ) {
                null
            } else {
                total(before, minute, isOpen = with.day == openNow)
            }
            // By a later check-in, which can be of another day than this one after a flight
            val turnsAround = (openNow == null) != (openThen == null)
            val leaves = with.list.latestAt(minute)?.takeIf { it.isAfter(moment) && turnsAround }
                ?.let { if (openThen == null) Line.CheckedOutAt(it) else Line.CheckedInSince(it) }
            val isBeforeOthers = (before + day).any { it.isAfter(moment) }
            val otherDays = dates.union(with.list.dates).filter { it != with.day && it < minute.toLocalDate() }
            val anotherDay = otherDays.firstOrNull {
                it != openThen && with.list.on(it).missesATime(minute) && on(it).size.isEven()
            }
            // With nothing after it on its own day, it has the check-out that it was missing
            val takesFromAnotherDay = before.any { it.isAfter(moment) } && otherDays.any { it !in with.list.dates } || otherDays.any {
                val then = with.list.on(it)
                then.size.isEven() && on(it).size.isEven() && totalOfAll(then) < totalOfAll(on(it))
            }
            if (leaves == null && anotherDay != null) {
                return Line.WouldBe(
                    moment,
                    anotherDay,
                    total = null,
                    isMissingATime = true,
                    totalNow = on(anotherDay).takeIf { it.isNotEmpty() }?.let { TimeCalculator.totalTime(it) },
                    leaves = null,
                    isOver = true,
                    takesFromAnotherDay = true,
                    isAnotherDay = true,
                )
            }
            return Line.WouldBe(
                moment,
                with.day,
                total = total.takeUnless { isMissingATime || it.isZero },
                isMissingATime,
                totalNow = totalNow?.takeIf { isBeforeOthers || isMissingATime },
                leaves,
                isOver = isOver && !turnsAround,
                takesFromAnotherDay,
            )
        }

        /**
         * What the day [sheet] would be, [then] being the list with [changes], in the words that a single
         * time has. If they change nothing about that day but something about another one, it is
         * about that.
         */
        @JvmStatic
        fun ofChanges(
            sheet: LocalDate,
            changes: DayChanges,
            now: ZonedDateTime,
            checkIns: CheckInList,
            then: CheckInList,
        ): Line.WouldBe {
            val minute = now.truncatedTo(ChronoUnit.MINUTES)
            val today = minute.toLocalDate()
            val allDays = checkIns.dates.union(then.dates)
            fun isAnother(day: LocalDate) = checkIns.on(day) != then.on(day)
            val day = if (isAnother(sheet)) sheet else allDays.firstOrNull(::isAnother) ?: sheet
            val before = checkIns.on(day)
            val after = then.on(day)
            val openNow = checkIns.openDay(minute)
            val openThen = then.openDay(minute)
            val isOver = day < today && day != openThen
            val isMissingATime = isOver && after.missesATime(minute)
            val total = if (after.isEmpty()) Duration.ZERO else total(after, minute, isOpen = day == openThen)
            // A day that is missing a time has none
            val totalNow = if (before.isEmpty() || day < today && day != openNow && before.missesATime(minute)) {
                null
            } else {
                total(before, minute, isOpen = day == openNow)
            }
            val turnsAround = (openNow == null) != (openThen == null)
            // By a time that the user has left alone, or one that is the last, or out instead of in, by something
            // else they have changed. One that they have set says so itself.
            val latest = then.latestCheckInAt(minute)
                ?.takeIf { turnsAround }
                ?.takeIf {
                    val isSet = it.id in changes.moved || changes.added.any { new -> new.id == it.id }
                    !isSet || changes.wasOutWhenSet(it.id) != then.isOutAt(it) || it.id in changes.moved &&
                        (turnsAround(it.id, checkIns, then) || checkIns.latestCheckInAt(minute)?.id in changes.deleted)
                }
            // Not by one of a day that stays as it is: that would be about another day than the rest of it
            val leaves = latest?.takeIf { !isMissingATime && then.isOutAt(it) == (openThen == null) && isAnother(then.dayOf(it)) }
                ?.moment?.truncatedTo(ChronoUnit.MINUTES)
                ?.let { if (openThen == null) Line.CheckedOutAt(it) else Line.CheckedInSince(it) }
            val otherDays = allDays.filter { it != day && it < today }
            val anotherDay = otherDays.firstOrNull {
                it != openThen && then.on(it).missesATime(minute) && checkIns.on(it).size.isEven()
            }
            val daysThen = then.dates.toSet()
            val takesFromAnotherDay = anotherDay != null || otherDays.any {
                it !in daysThen || then.on(it).size.isEven() && checkIns.on(it).size.isEven() &&
                    totalOfAll(then.on(it)) < totalOfAll(checkIns.on(it))
            }
            val moment = after.lastOrNull() ?: before.lastOrNull() ?: minute
            if (leaves == null && !isMissingATime && anotherDay != null) {
                return Line.WouldBe(
                    moment,
                    anotherDay,
                    total = null,
                    isMissingATime = true,
                    totalNow = checkIns.on(anotherDay).takeIf { it.isNotEmpty() }?.let { TimeCalculator.totalTime(it) },
                    leaves = null,
                    isOver = true,
                    takesFromAnotherDay = true,
                    isAnotherDay = true,
                )
            }
            if (openThen != null && openThen != day && openThen < today && checkIns.on(openThen).size.isEven() && isAnother(openThen)) {
                // The night before had ended, and goes on again by a time that is in the middle of it
                return Line.WouldBe(
                    moment,
                    openThen,
                    total(then.on(openThen), minute, isOpen = true),
                    isMissingATime = false,
                    totalNow = null,
                    leaves = then.on(openThen).lastOrNull { !it.isAfter(minute) }?.let { Line.CheckedInSince(it) },
                    isOver = false,
                    takesFromAnotherDay = true,
                    isAnotherDay = true,
                )
            }
            return Line.WouldBe(
                moment,
                day,
                total = total.takeUnless { isMissingATime || it.isZero },
                isMissingATime,
                totalNow = totalNow?.takeIf { isMissingATime || it != total },
                leaves,
                isOver = isOver && !turnsAround,
                takesFromAnotherDay,
                isLessOnPurpose = (latest == null || leaves != null) && !turnsAnyAround(day, changes, checkIns, then),
                hasNoTimes = after.isEmpty(),
                countsABreak = countsABreak(day, changes, then),
            )
        }

        // Two that the user has moved past each other have only swapped which is which
        private fun turnsAnyAround(day: LocalDate, changes: DayChanges, checkIns: CheckInList, then: CheckInList): Boolean {
            val (moved, others) = checkIns.ofDay(day).map { it.id }.filter { it !in changes.deleted }
                .partition { it in changes.moved }
            fun CheckInList.inOrder() = moved.mapNotNull { placeOf(it) }.sorted()
            return others.any { turnsAround(it, checkIns, then) } ||
                checkIns.inOrder().zip(then.inOrder()).any { (was, wouldBe) -> was.isEven() != wouldBe.isEven() }
        }

        // Whether the one in this row was in and would be out, or the other way round: on whatever day, as one
        // that comes after a flight can be of another one then
        private fun turnsAround(id: Long, checkIns: CheckInList, then: CheckInList): Boolean {
            val place = checkIns.placeOf(id)
            val placeThen = then.placeOf(id)
            return place != null && placeThen != null && place.isEven() != placeThen.isEven()
        }

        // With the check-in before it gone, say, or with another time in the middle of it. With two, the user
        // has worked in the break.
        private fun countsABreak(day: LocalDate, changes: DayChanges, then: CheckInList): Boolean {
            val places = then.ofDay(day).withIndex().associate { (place, checkIn) -> checkIn.id to place }
            return changes.breaks.any { (one, other) ->
                val both = listOfNotNull(places[one], places[other]).sorted()
                both.isNotEmpty() && both.first().isEven() || both.size == 2 && !both.last().isEven()
            }
        }

        private fun CheckInList.dayOf(checkIn: ListedCheckIn): LocalDate = dates.first { checkIn in ofDay(it) }

        private fun CheckInList.isOutAt(checkIn: ListedCheckIn): Boolean = !ofDay(dayOf(checkIn)).indexOf(checkIn).isEven()

        private fun CheckInList.latestCheckInAt(minute: ZonedDateTime): ListedCheckIn? =
            near(minute.toLocalDate())
                .filterNot { it.moment.truncatedTo(ChronoUnit.MINUTES).isAfter(minute) }
                .maxByOrNull { it.moment.toInstant() }

        // The last check-in that has been at [minute], if there is one of these days
        private fun CheckInList.latestAt(minute: ZonedDateTime): ZonedDateTime? =
            around(minute).filterNot { it.isAfter(minute) }.maxByOrNull { it.toInstant() }

        private fun totalOfAll(day: List<ZonedDateTime>) = if (day.isEmpty()) Duration.ZERO else TimeCalculator.totalTime(day)

        private fun total(day: List<ZonedDateTime>, now: ZonedDateTime, isOpen: Boolean): Duration =
            if (isOpen && !day.size.isEven()) totalUntil(now.toInstant(), day) else TimeCalculator.totalTime(day, now.toInstant())
    }
}
