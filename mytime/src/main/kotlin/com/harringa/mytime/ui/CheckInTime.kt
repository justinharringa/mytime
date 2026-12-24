package com.harringa.mytime.ui

import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

private const val SAVED_FROM_NOW = "now"
private const val MILLIS_IN_A_MINUTE = 60_000L

/** The time a check-in is for, as the user picks it under the list. */
sealed interface CheckInTime {

    /**
     * That time as the clock stands at [now]. A check-in is a whole minute.
     *
     * Worked out anew each time: what is shown and what is saved go on with the clock.
     */
    fun at(now: ZonedDateTime): LocalDateTime

    /**
     * What the time picker starts with at [now]: the time that is shown, which is one of today.
     * The minute after or before now can be tomorrow's or yesterday's. The picker would make it
     * today's, almost a day off, so there it starts with now.
     */
    fun toStartThePickerWith(now: ZonedDateTime): LocalTime {
        val shown = at(now)
        return if (shown.toLocalDate() == now.toLocalDate()) {
            shown.toLocalTime()
        } else {
            now.toLocalTime().truncatedTo(ChronoUnit.MINUTES)
        }
    }

    /** As a string that [fromSaved] makes the same time of. */
    fun toSaved(): String

    /** So many [minutes] after now, or before it if that is less than 0. */
    data class FromNow(val minutes: Long) : CheckInTime {
        // On the time line, not on the clock's face: the minute after 23:59 is tomorrow's, and
        // the one before 03:00 is 01:59 in the night that has no 02:59
        override fun at(now: ZonedDateTime): LocalDateTime =
            now.truncatedTo(ChronoUnit.MINUTES).plusMinutes(minutes).toLocalDateTime()

        override fun toSaved(): String = SAVED_FROM_NOW + minutes
    }

    /** A [time] of today that the user has set. */
    data class Custom(val time: LocalTime) : CheckInTime {
        override fun at(now: ZonedDateTime): LocalDateTime = now.toLocalDate().atTime(time)

        override fun toSaved(): String = time.toString()
    }

    companion object {
        /** How long after [now] the clock shows another minute, in milliseconds. */
        @JvmStatic
        fun millisToTheNextMinute(now: ZonedDateTime): Long =
            MILLIS_IN_A_MINUTE - now.toInstant().toEpochMilli() % MILLIS_IN_A_MINUTE

        /** What is picked until the user picks something else, so that a check-in is one tap. */
        val NOW: CheckInTime = FromNow(0)

        @JvmStatic
        fun fromSaved(saved: String): CheckInTime =
            if (saved.startsWith(SAVED_FROM_NOW)) {
                FromNow(saved.removePrefix(SAVED_FROM_NOW).toLong())
            } else {
                Custom(LocalTime.parse(saved))
            }
    }
}
