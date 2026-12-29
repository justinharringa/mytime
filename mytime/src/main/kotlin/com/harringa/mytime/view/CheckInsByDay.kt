package com.harringa.mytime.view

import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Who was checked in longer than this in one day, and into the next, has forgotten to check out. Or to check in: from
 * five in the afternoon, when they went home, it is longer than this to nine the next morning. After a day at work of
 * ten hours it is not, but a night shift can be as long.
 */
val LONGEST_SHIFT: Duration = Duration.ofHours(14)

/**
 * A check-out can be this long after its check-in where more than the time speaks for it: a flight, or that the user
 * has set it for that day.
 */
val LONGEST_TO_A_CHECK_OUT: Duration = Duration.ofHours(16)

/** Who checks in again after midnight, and has been out for no longer than this, goes on with the day before. */
val LONGEST_BREAK_IN_THE_NIGHT: Duration = Duration.ofHours(3)

/** Whether a clock in [zone] shows what this one does, at this moment. */
fun ZonedDateTime.isOnTheClockOf(zone: ZoneId): Boolean = zone.rules.getOffset(toInstant()) == offset

/**
 * These check-ins day by day, the day with the latest one first, and each day's [earliestFirst].
 *
 * The day of a check-in is the one that is saved with it: each time of a shift through midnight says
 * which day it is of, the one that the shift began on. That was decided when it was saved.
 *
 * Without one, it is its date where it was made. Only a check-out after a flight can have
 * another date than its check-in then, and goes with that: from Los Angeles in the morning, it is the
 * next afternoon in Tokyo. It is one if the clocks of the two differ, and the one before it is
 * open and no longer ago than [LONGEST_TO_A_CHECK_OUT]. It follows from
 * the times and their zones, as in and out follow from the order. A shift through midnight that an older
 * version of the app has saved is two days, as ever: totals that the user has seen do not change.
 */
fun List<ListedCheckIn>.byDay(): Map<LocalDate, List<ListedCheckIn>> {
    val days = LinkedHashMap<LocalDate, MutableList<ListedCheckIn>>()
    var last: LocalDate? = null
    for (checkIn in earliestFirst()) {
        val before = days[last].orEmpty()
        val isAfterAFlight = before.size % 2 == 1 && checkIn.isAfterAFlightFrom(before.last())
        val day = checkIn.day ?: last.takeIf { isAfterAFlight } ?: checkIn.dateTime.toLocalDate()
        days.getOrPut(day) { mutableListOf() } += checkIn
        last = day
    }
    return days.entries.sortedByDescending { (_, checkIns) -> checkIns.last().moment.toInstant() }
        .associate { it.toPair() }
}

/**
 * The day that one more check-in counts for.
 *
 * @param instead the other day that it could count for, if there is one to ask the user about. On that,
 * it would be in where it is out on [day], or the other way round.
 */
data class CountsFor(val day: LocalDate, val instead: LocalDate? = null)

/**
 * The day that a check-in at [moment] counts for, on top of these, which are those [byDay] around it.
 *
 * That is its date, but for a shift through midnight and a flight. It is worked out once, when the check-in is
 * saved. After midnight, until the new date has a time before it:
 * - Who is still checked in on the day before checks out of that. They are for as long as that day has no
 *   more than a [LONGEST_SHIFT] by then, and not only the time since they last checked in: who works all
 *   day, and has forgotten to check out, starts anew the next morning.
 * - Who has checked out of it, and is back after a [LONGEST_BREAK_IN_THE_NIGHT] at the most, goes on with it.
 *
 * Someone who is checked in may mean the other one of the two days. For who has been for longer than a day,
 * nobody asks any more.
 */
fun Map<LocalDate, List<ListedCheckIn>>.dayOfOneMore(moment: ZonedDateTime): CountsFor {
    val date = moment.toLocalDate()
    // After any that is saved for the very same moment
    val (day, checkIns) = entries.filter { (_, day) -> day.any { !it.moment.isAfter(moment) } }
        .maxWithOrNull(compareBy { (_, day) -> day.last { !it.moment.isAfter(moment) }.moment.toInstant() })
        ?: return CountsFor(date)
    val before = checkIns.last { !it.moment.isAfter(moment) }
    val isTheLast = before == checkIns.last()
    val afterAFlight = dayByItsTime(moment)
    if (afterAFlight != date) {
        return CountsFor(afterAFlight, instead = date.takeIf { isTheLast })
    }
    if (day == date || !isTheLast) {
        // In the middle of a shift, a time is one of that
        return CountsFor(if (isTheLast) date else day)
    }
    val since = Duration.between(before.moment, moment)
    val worked = checkIns.chunked(2).filter { it.size == 2 }
        .fold(Duration.ZERO) { sum, (from, to) -> sum + Duration.between(from.moment, to.moment) }
    return when {
        checkIns.size % 2 == 1 -> when {
            worked + since <= LONGEST_SHIFT -> CountsFor(day, instead = date)
            since <= A_DAY -> CountsFor(date, instead = day)
            else -> CountsFor(date)
        }
        day == date.minusDays(1) && since <= LONGEST_BREAK_IN_THE_NIGHT && worked <= LONGEST_SHIFT &&
            // Who has landed starts anew
            checkIns.takeLast(2).all { moment.isOnTheClockOf(it.moment.zone) } -> CountsFor(day)
        else -> CountsFor(date)
    }
}

/** The day that a check-in at [moment] would count for if none was saved with it: see [byDay]. */
fun Map<LocalDate, List<ListedCheckIn>>.dayByItsTime(moment: ZonedDateTime): LocalDate {
    val one = ListedCheckIn(Long.MAX_VALUE, moment)
    return (values.flatten() + one).byDay().entries.first { (_, day) -> one in day }.key
}

private val A_DAY = Duration.ofHours(24)

private fun ListedCheckIn.isAfterAFlightFrom(before: ListedCheckIn): Boolean =
    !moment.isOnTheClockOf(before.moment.zone) && Duration.between(before.moment, moment) <= LONGEST_TO_A_CHECK_OUT
