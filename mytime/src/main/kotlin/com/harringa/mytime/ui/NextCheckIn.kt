package com.harringa.mytime.ui

import com.harringa.mytime.JustSaved
import com.harringa.mytime.math.TimeCalculator
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

// Someone who was checked in at the end of yesterday, and longer ago than this, has forgotten to
// check out
private val LONGEST_SHIFT: Duration = Duration.ofHours(16)

/**
 * What the bar under the list says, and what its button saves. All of it from one look at the list,
 * the clock and what is picked, so that no part of it says something else than another.
 *
 * The database only has moments. Whether one is checking in or out follows from its place in its
 * day: the first is in, the second out, and so on.
 *
 * @param pick what the user has picked
 * @param moment the minute that this is for, which is the one that the button names and saves
 * @param action what the button does, or null while the list has not been read
 * @param freeFrom when the button can be used again, if it is for now and that is taken
 * @param saved what was just saved, for the user to see and to undo, or null
 * @param line what else there is to say, or null
 * @param stillOpen what the user may still be checked in since, to be asked, or null
 */
class NextCheckIn private constructor(
    val pick: CheckInTime,
    val moment: ZonedDateTime,
    val action: Action?,
    val freeFrom: ZonedDateTime?,
    val saved: Saved?,
    val line: Line?,
    val stillOpen: Line.OpenSinceYesterday?,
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

    /** How things are, or how they would be. Moments are whole minutes. */
    sealed interface Line {

        /**
         * What the day would be with a time that the user has set, and has not saved yet.
         *
         * @param total the day's total, or null if there is none
         * @param isMissingATime whether the day is over and would have a check-in without a pair
         * @param totalNow the day's total without it, if the day has one and either would lose it or
         * has later check-ins. Each of those that was in would be out, and the other way round, so
         * the total can be far from the one it was.
         * @param leaves how things would be, if it turns that around: today has later check-ins that
         * have been, and who is checked in by the last of them would be checked out, or the other
         * way round. The total can go up all the same: 8:30 AM, for someone who only checked in at
         * 9:00 AM, makes that one a check-out. Also yesterday, for who may still be checked in since.
         * @param isOver whether the day is before today
         */
        data class WouldBe(
            val moment: ZonedDateTime,
            val total: Duration?,
            val isMissingATime: Boolean,
            val totalNow: Duration?,
            val leaves: Line?,
            val isOver: Boolean,
        ) : Line {

            /**
             * Whether it does more than to add a time, and is one to look at before it is saved. The
             * user may have meant to put it in the place of another one. It can be what mends a day
             * as well, and for yesterday it most likely is.
             */
            val needsALook: Boolean
                get() = leaves != null && !isOver || totalNow != null && (isMissingATime || (total ?: Duration.ZERO) < totalNow)
        }

        data class CheckedInSince(val moment: ZonedDateTime) : Line

        data class CheckedOutAt(val moment: ZonedDateTime) : Line

        /**
         * Yesterday ended with the user checked in, at [moment], and today has no check-in. If they
         * still are, a check-in in each of [aroundMidnight] says so: each day is added up by itself.
         */
        data class OpenSinceYesterday(
            val moment: ZonedDateTime,
            val aroundMidnight: List<ZonedDateTime>,
        ) : Line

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
         */
        @JvmStatic
        fun of(pick: CheckInTime, now: ZonedDateTime, checkIns: CheckInList?, justSaved: JustSaved?): NextCheckIn {
            val moment = pick.at(now)
            if (checkIns == null) {
                return NextCheckIn(pick, moment, action = null, freeFrom = null, saved = null, line = null, stillOpen = null)
            }
            val minute = now.truncatedTo(ChronoUnit.MINUTES)
            val isTaken = if (pick == CheckInTime.NOW) checkIns.nowIsTaken(minute) else checkIns.has(moment)
            val before = checkIns.on(moment.toLocalDate()).count { it < moment }
            val action = when {
                isTaken -> Action.NONE_AS_IT_IS_SAVED
                before.isEven() -> Action.CHECK_IN
                else -> Action.CHECK_OUT
            }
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
                line,
                // Once today has a check-in, it is too late to ask
                stillOpen = when {
                    line is Line.OpenSinceYesterday -> line
                    isForNow || moment.toLocalDate() != minute.toLocalDate() -> null
                    checkIns.on(minute.toLocalDate()).isEmpty() -> checkIns.openSinceYesterday(minute)
                    else -> null
                },
            )
        }

        // The minutes of the day's check-ins, as moments that can be compared: earliest first
        private fun CheckInList.on(day: LocalDate): List<ZonedDateTime> =
            ofDay(day).map { it.moment.truncatedTo(ChronoUnit.MINUTES) }

        private fun CheckInList.has(moment: ZonedDateTime) = on(moment.toLocalDate()).any { it.isEqual(moment) }

        private fun CheckInList.nowIsTaken(minute: ZonedDateTime): Boolean {
            val next = minute.plusMinutes(1)
            return has(minute) || next.toLocalDate() == minute.toLocalDate() && has(next)
        }

        private fun Int.isEven() = this % 2 == 0

        private fun CheckInList.find(justSaved: JustSaved, minute: ZonedDateTime): Saved? {
            val id = justSaved.checkIns.last().id
            // None if the list is from before it was saved, or it is gone since
            val day = days.firstOrNull { day -> day.any { it.id == id } } ?: return null
            val place = day.indexOfFirst { it.id == id }
            // As the list has it: the phone may be in another time zone since
            val moment = day[place].moment.truncatedTo(ChronoUnit.MINUTES)
            return when {
                moment.toLocalDate() != minute.toLocalDate() || place != day.lastIndex ||
                    // Nobody has checked in at a time that is still to come
                    moment > minute.plusMinutes(1) -> Saved(justSaved, moment, what = null)
                else -> Saved(justSaved, moment, if (place.isEven()) Action.CHECK_IN else Action.CHECK_OUT)
            }
        }

        private fun CheckInList.lineFor(minute: ZonedDateTime): Line {
            val today = on(minute.toLocalDate())
            val later = today.firstOrNull { it > minute.plusMinutes(1) }
            val last = today.lastOrNull { it <= minute }
            return when {
                later != null -> Line.LaterToday(later)
                last != null -> last.asTheLastOf(today.count { it <= minute })
                today.isNotEmpty() -> Line.LaterToday(today.first())
                else -> openSinceYesterday(minute) ?: Line.NotCheckedInToday
            }
        }

        private fun ZonedDateTime.asTheLastOf(checkIns: Int): Line =
            if (checkIns.isEven()) Line.CheckedOutAt(this) else Line.CheckedInSince(this)

        private fun CheckInList.openSinceYesterday(minute: ZonedDateTime): Line.OpenSinceYesterday? {
            // Not always 0:00: there are places where the clocks skip that in spring
            val start = minute.toLocalDate().atStartOfDay(minute.zone)
            val end = start.minusMinutes(1)
            val yesterday = on(end.toLocalDate())
            val last = yesterday.lastOrNull()
            return if (last == null || yesterday.size.isEven() || last >= end ||
                Duration.between(last, minute) > LONGEST_SHIFT
            ) {
                null
            } else {
                Line.OpenSinceYesterday(last, listOf(end, start))
            }
        }

        private fun CheckInList.with(moment: ZonedDateTime, minute: ZonedDateTime): Line {
            val before = on(moment.toLocalDate())
            val day = (before + moment).sorted()
            val isOver = moment.toLocalDate() < minute.toLocalDate()
            val isMissingATime = isOver && !day.size.isEven()
            val total = TimeCalculator.totalTime(day, minute.toInstant())
            // A day that is missing a time has none
            val totalNow = if (before.isEmpty() || isOver && !before.size.isEven()) {
                null
            } else {
                TimeCalculator.totalTime(before, minute.toInstant())
            }
            val isToday = moment.toLocalDate() == minute.toLocalDate()
            val untilNow = day.filter { it <= minute }
            val mayStillBeCheckedIn = moment.toLocalDate() == minute.toLocalDate().minusDays(1) &&
                on(minute.toLocalDate()).isEmpty() && openSinceYesterday(minute) != null
            return Line.WouldBe(
                moment,
                total = total.takeUnless { isMissingATime || it.isZero },
                isMissingATime,
                totalNow = totalNow?.takeIf { day.last() > moment || isMissingATime },
                leaves = untilNow.lastOrNull()?.takeIf { (isToday || mayStillBeCheckedIn) && it > moment }
                    ?.asTheLastOf(untilNow.size),
                isOver,
            )
        }
    }
}
