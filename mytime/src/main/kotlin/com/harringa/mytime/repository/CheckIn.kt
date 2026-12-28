package com.harringa.mytime.repository

import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId

/**
 * A check-in: the [moment] it is for, and the [zone] it was made in.
 *
 * @param zone the zone's ID, such as America/New_York, or null if it is not known: older versions
 * of the app did not save it, and nobody can tell afterwards. As text, since a phone need not know
 * every zone that another one does, and what is saved must stay as it was.
 */
data class CheckIn(val moment: Instant, val zone: String?) {

    /** The [zone], or null if there is none or this phone does not know it. */
    fun knownZone(): ZoneId? = zone?.let(::zoneOrNull)

    companion object {

        /** The zone with this [id], or null if this phone does not know it. */
        fun zoneOrNull(id: String): ZoneId? = try {
            ZoneId.of(id)
        } catch (e: DateTimeException) {
            null
        }
    }
}
