package com.harringa.mytime.reminder

import com.harringa.mytime.math.TimeCalculator
import com.harringa.mytime.ui.CheckInList
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * When a day reaches its target, for someone who stays checked in.
 *
 * @param day the day that they are checked in on, which in a shift through midnight is not the date of [at]
 * @param since the check-in that is open. It can be one that is yet to come.
 * @param at when the day's total is what the target is, a whole minute
 */
internal data class TargetReached(val day: LocalDate, val since: ZonedDateTime, val at: ZonedDateTime)

/**
 * When the day that the user is checked in on at [now] reaches [target]. Or the day on which they will be, if they have
 * set the check-in for later.
 *
 * Null if they are not checked in, or if the day had reached it when they checked in last. Also if they would no longer be
 * checked in by then as the app has it: a shift through midnight goes on for so long, and who is checked in for longer
 * has forgotten to check out.
 */
internal fun CheckInList.reaches(target: Duration, now: ZonedDateTime): TargetReached? {
    fun lastOf(day: LocalDate) = TimeCalculator.roundFloorOfMinute(ofDay(day).last().moment)
    val day = openDay(now)?.takeIf { !lastOf(it).isAfter(now) }
        ?: dates.maxByOrNull { lastOf(it).toInstant() }?.takeIf { lastOf(it).isAfter(now) }
        ?: return null
    val times = ofDay(day).map { it.moment }
    if (!TimeCalculator.hasAnInstantWithoutAPair(times)) {
        return null
    }
    val worked = times.dropLast(1).let { if (it.isEmpty()) Duration.ZERO else TimeCalculator.totalTime(it) }
    val since = lastOf(day).withZoneSameInstant(now.zone)
    val at = since + (target - worked)
    return TargetReached(day, since, at).takeIf { at.isAfter(since) && openDay(at) == day }
}

/** Whether the app has the user as checked in at [now], since [TargetReached.since]. */
internal fun CheckInList.isCheckedInFor(reached: TargetReached, now: ZonedDateTime): Boolean =
    !reached.since.isAfter(now) && openDay(now) == reached.day

/**
 * The first minute after [now] at which the app no longer has the user as checked in on [day], on which they are now: at a
 * midnight, or in the night after it.
 */
internal fun CheckInList.closes(day: LocalDate, now: ZonedDateTime): ZonedDateTime {
    var open = 0L
    // No shift and no flight is as long
    var closed = Duration.ofDays(2).toMinutes()
    while (closed - open > 1) {
        val between = (open + closed) / 2
        if (openDay(now.plusMinutes(between)) == day) open = between else closed = between
    }
    return TimeCalculator.roundFloorOfMinute(now.plusMinutes(closed))
}
