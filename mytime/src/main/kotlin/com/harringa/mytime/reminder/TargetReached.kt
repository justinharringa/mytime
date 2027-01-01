package com.harringa.mytime.reminder

import com.harringa.mytime.math.TimeCalculator
import com.harringa.mytime.ui.CheckInList
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * When a day reaches its target, for someone who is checked in, and stays so.
 *
 * @param day the day that they are checked in on, which in a shift through midnight is not the date of [at]
 * @param since the check-in that is open
 * @param at when the day's total is what the target is, a whole minute
 */
internal data class TargetReached(val day: LocalDate, val since: ZonedDateTime, val at: ZonedDateTime)

/**
 * When the day that the user is checked in on at [now] reaches [target], or has reached it since the check-in that is open.
 *
 * Null if they are not checked in, or if the day had reached it when they checked in last. Also if they would no longer be
 * checked in by then as the app has it: a shift through midnight goes on for so long, and who is checked in for longer
 * has forgotten to check out.
 */
internal fun CheckInList.reaches(target: Duration, now: ZonedDateTime): TargetReached? {
    val day = openDay(now) ?: return null
    val times = ofDay(day).map { it.moment }
    val since = TimeCalculator.roundFloorOfMinute(times.last()).withZoneSameInstant(now.zone)
    // With a check-out that is set for later, there is nothing to remind them of
    if (since.isAfter(now) || !TimeCalculator.hasAnInstantWithoutAPair(times)) {
        return null
    }
    val worked = times.dropLast(1).let { if (it.isEmpty()) Duration.ZERO else TimeCalculator.totalTime(it) }
    val at = since + (target - worked)
    return TargetReached(day, since, at).takeIf { at.isAfter(since) && openDay(at) == day }
}

/** The last time of [day], a whole minute, or null if it has none. */
internal fun CheckInList.lastOf(day: LocalDate): ZonedDateTime? =
    ofDay(day).lastOrNull()?.let { TimeCalculator.roundFloorOfMinute(it.moment) }

/** The first time after [now] that is saved already. Someone who checks in for later is checked in from then on. */
internal fun CheckInList.nextAfter(now: ZonedDateTime): ZonedDateTime? =
    all().map { TimeCalculator.roundFloorOfMinute(it.moment) }.filter { it.isAfter(now) }.minByOrNull { it.toInstant() }

/**
 * The first minute after [now] at which the app no longer has the user as checked in on [day], on which they are now: at a
 * midnight, or in the night after it.
 */
internal fun CheckInList.closes(day: LocalDate, now: ZonedDateTime): ZonedDateTime {
    // One after the other: after a flight over the date line, a day can be open again later
    val minutes = (1..LONGEST_OPEN.toMinutes()).first { it == LONGEST_OPEN.toMinutes() || openDay(now.plusMinutes(it)) != day }
    return TimeCalculator.roundFloorOfMinute(now.plusMinutes(minutes))
}

// No shift and no flight is as long
private val LONGEST_OPEN: Duration = Duration.ofDays(2)
