package com.harringa.mytime.repository

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * A check-in: the [moment] it is for, and the [zone] it was made in.
 *
 * @param zone the zone's ID, such as America/New_York, or null if it is not known: older versions
 * of the app did not save it, and nobody can tell afterwards. As text, since a phone need not know
 * every zone that another one does, and what is saved must stay as it was.
 * @param day the day that it counts for, or null if that follows from its time and its zone: see
 * `byDay`. A shift through midnight has it on each of its times.
 */
data class CheckIn @JvmOverloads constructor(val moment: Instant, val zone: String?, val day: LocalDate? = null) {

    /** The [zone], or null if there is none or this phone does not know it. */
    fun knownZone(): ZoneId? = zone?.let(::zoneOrNull)

    companion object {

        /** The zone with this [id], or null if this phone does not know it. */
        fun zoneOrNull(id: String): ZoneId? = try {
            ZoneId.of(id)
        } catch (e: DateTimeException) {
            null
        }

        /** The day that is written as [text], 2026-01-05, or null if that is none. */
        fun dayOrNull(text: String): LocalDate? = try {
            LocalDate.parse(text)
        } catch (e: DateTimeException) {
            null
        }
    }
}
