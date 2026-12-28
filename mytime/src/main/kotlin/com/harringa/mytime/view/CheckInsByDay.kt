package com.harringa.mytime.view

import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Who was checked in longer ago than this has forgotten to check out. */
val LONGEST_SHIFT: Duration = Duration.ofHours(16)

/** Whether a clock in [zone] shows what this one does, at this moment. */
fun ZonedDateTime.isOnTheClockOf(zone: ZoneId): Boolean = zone.rules.getOffset(toInstant()) == offset

/**
 * These check-ins day by day, the day with the latest one first, and each day's [earliestFirst].
 *
 * The day of a check-in is its date where it was made. Only a check-out after a flight can have
 * another date than its check-in, and goes with that: from Los Angeles in the morning, it is the
 * next afternoon in Tokyo. It is one if the clocks of the two differ, and the one before it is
 * open and no longer ago than a [LONGEST_SHIFT]. Nothing in the database says so: it follows from
 * the times and their zones, as in and out follow from the order. A shift through midnight in one
 * place is two days, as ever.
 */
fun List<ListedCheckIn>.byDay(): Map<LocalDate, List<ListedCheckIn>> {
    val days = LinkedHashMap<LocalDate, MutableList<ListedCheckIn>>()
    var day: MutableList<ListedCheckIn>? = null
    for (checkIn in earliestFirst()) {
        val isAfterAFlight = day != null && day.size % 2 == 1 && checkIn.isAfterAFlightFrom(day.last())
        if (day == null || !isAfterAFlight) {
            day = days.getOrPut(checkIn.dateTime.toLocalDate()) { mutableListOf() }
        }
        day += checkIn
    }
    return days.entries.sortedByDescending { (_, checkIns) -> checkIns.last().moment.toInstant() }
        .associate { it.toPair() }
}

private fun ListedCheckIn.isAfterAFlightFrom(before: ListedCheckIn): Boolean =
    !moment.isOnTheClockOf(before.moment.zone) && Duration.between(before.moment, moment) <= LONGEST_SHIFT
