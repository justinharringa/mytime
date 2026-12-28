package com.harringa.mytime.math

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Adds up check-in times, which alternate between checking in and checking out.
 *
 * The functions are `@JvmStatic` so that Java callers keep writing `TimeCalculator.totalTime(...)`.
 */
object TimeCalculator {

    private var clock: Clock = Clock.systemDefaultZone()

    @JvmStatic
    fun setClock(clock: Clock) {
        this.clock = clock
    }

    /** What now is for [totalTime]. */
    @JvmStatic
    fun now(): Instant = clock.instant()

    /**
     * The time between each in/out pair of [dateTimes], each rounded down to the minute. If the
     * last one has no pair, is from today and is in the past, the time from it until now counts
     * too.
     *
     * It is the time that passes, not the difference between what the clock shows: on the day the
     * clocks change, that is an hour off.
     *
     * @param at what now is, which is the clock's time unless it is given
     * @throws NoSuchElementException if [dateTimes] is empty
     */
    @JvmStatic
    @JvmOverloads
    fun totalTime(dateTimes: List<ZonedDateTime>, at: Instant = now()): Duration {
        var totalDuration = Duration.ZERO
        var index = 0
        while (index + 1 < dateTimes.size) {
            totalDuration += Duration.between(
                roundFloorOfMinute(dateTimes[index]),
                roundFloorOfMinute(dateTimes[index + 1]),
            )
            index += 2
        }
        val lastDateTime = dateTimes.last()
        val now = at.atZone(lastDateTime.zone)
        if (hasAnInstantWithoutAPair(dateTimes) &&
            lastDateTime.toLocalDate() == now.toLocalDate() &&
            lastDateTime.isBefore(now)
        ) {
            totalDuration += Duration.between(roundFloorOfMinute(lastDateTime), now)
        }
        return totalDuration
    }

    @JvmStatic
    fun hasAnInstantWithoutAPair(dateTimes: List<ZonedDateTime>): Boolean = dateTimes.size % 2 == 1

    @JvmStatic
    fun roundFloorOfMinute(dateTime: ZonedDateTime): ZonedDateTime =
        dateTime.truncatedTo(ChronoUnit.MINUTES)
}
