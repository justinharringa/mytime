package com.harringa.mytime.ui

import java.time.LocalDate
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
     * What the time picker starts with at [now]: the time that is shown, if it is one of today.
     * Around midnight it can be yesterday's or tomorrow's. The picker sets a time of today, and
     * would move it by a day, so there it starts with now.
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

    /**
     * The time the user has set in the time picker, with its day: see [confirmed]. With the app open past
     * midnight it stays on that day: on the new one it would be a time that is yet to come.
     */
    data class Custom(val picked: LocalDateTime) : CheckInTime {
        // The clock skips an hour in spring. A time in it is saved as the moment that the clock
        // calls an hour later, so that is what it is from here on: on the screen, in the
        // database and in a message.
        override fun at(now: ZonedDateTime): LocalDateTime =
            picked.atZone(now.zone).toLocalDateTime()

        override fun toSaved(): String = picked.toString()
    }

    companion object {
        /** How long after [now] the clock shows another minute, in milliseconds. */
        @JvmStatic
        fun millisToTheNextMinute(now: ZonedDateTime): Long =
            MILLIS_IN_A_MINUTE - now.toInstant().toEpochMilli() % MILLIS_IN_A_MINUTE

        /** What is picked until the user picks something else, so that a check-in is one tap. */
        val NOW: CheckInTime = FromNow(0)

        /**
         * The [time] that the user confirms at [now] in a picker that opened on [openedOn]. If
         * midnight has passed since, it is one of the day that is over when it would still have
         * to come on the new one.
         */
        @JvmStatic
        fun confirmed(time: LocalTime, openedOn: LocalDate, now: ZonedDateTime): Custom {
            val today = now.toLocalDate().atTime(time)
            return Custom(if (today.isAfter(now.toLocalDateTime())) openedOn.atTime(time) else today)
        }

        @JvmStatic
        fun fromSaved(saved: String): CheckInTime =
            if (saved.startsWith(SAVED_FROM_NOW)) {
                FromNow(saved.removePrefix(SAVED_FROM_NOW).toLong())
            } else {
                Custom(LocalDateTime.parse(saved))
            }
    }
}
