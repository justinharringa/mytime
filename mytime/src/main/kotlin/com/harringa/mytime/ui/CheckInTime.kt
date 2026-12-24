package com.harringa.mytime.ui

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

private const val SAVED_FROM_NOW = "now"
private const val MILLIS_IN_A_MINUTE = 60_000L
private val SOON: Duration = Duration.ofHours(1)
private val HALF_A_DAY: Duration = Duration.ofHours(12)

/** The time a check-in is for, as the user picks it under the list. */
sealed interface CheckInTime {

    /**
     * That time as the clock stands at [now]. A check-in is a whole minute.
     *
     * Worked out anew each time: what is shown and what is saved go on with the clock.
     */
    fun at(now: ZonedDateTime): LocalDateTime

    /**
     * What the time picker starts with at [now]: the time that is shown. The picker sets a time
     * without a day, so if OK would move this one to another day, it starts with now.
     */
    fun toStartThePickerWith(now: ZonedDateTime): LocalTime {
        val shown = at(now)
        return if (confirmed(shown.toLocalTime(), openedOn = now.toLocalDate(), now).at(now) == shown) {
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
     * The time the user has set in the time picker, with its day: see [confirmed]. With the app
     * open past midnight it stays on that day: on the new one it would be yet to come.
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
         * The [time] that the user confirms at [now] in a picker that opened on [openedOn], with
         * the day that they most likely mean. The screen shows that day if it is not today.
         *
         * It is the nearest one of today and yesterday: 23:30 at 00:10 has been, and is not 23
         * hours away. There are two exceptions around midnight:
         * - A time that comes within the hour is never one of a day ago, also when it is
         *   tomorrow's: 00:05 at 23:59.
         * - If midnight has passed since the picker opened, any other time that is yet to come
         *   is one of yesterday. 09:00, set at 23:55 for that morning, is not meant for the next
         *   one because OK came at 00:01.
         */
        @JvmStatic
        fun confirmed(time: LocalTime, openedOn: LocalDate, now: ZonedDateTime): Custom {
            val today = now.toLocalDate()
            // On the time line, not on the clock's face, for the days that the clocks change
            fun comesWithin(limit: Duration, day: LocalDate) =
                Duration.between(now, day.atTime(time).atZone(now.zone)) <= limit
            val day = when {
                comesWithin(SOON, today.plusDays(1)) -> today.plusDays(1)
                comesWithin(if (openedOn == today) HALF_A_DAY else SOON, today) -> today
                else -> today.minusDays(1)
            }
            return Custom(day.atTime(time))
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
