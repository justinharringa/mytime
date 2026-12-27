package com.harringa.mytime.ui

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

private const val SAVED_FROM_NOW = "now"
private const val SAVED_SECOND = "second"
private const val SAVED_SWITCHED = "switched"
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
    fun at(now: ZonedDateTime): ZonedDateTime

    /** As a string that [fromSaved] makes the same time of. */
    fun toSaved(): String

    /** So many [minutes] after now, or before it if that is less than 0. */
    data class FromNow(val minutes: Long) : CheckInTime {
        // On the time line, not on the clock's face: the minute after 23:59 is tomorrow's, and
        // the one before 03:00 is 01:59 in the night that has no 02:59
        override fun at(now: ZonedDateTime): ZonedDateTime =
            now.truncatedTo(ChronoUnit.MINUTES).plusMinutes(minutes)

        override fun toSaved(): String = SAVED_FROM_NOW + minutes
    }

    /**
     * The time the user has set in the time picker, with its day: see [confirmed]. With the app
     * open past midnight it stays on that day: on the new one it would be yet to come.
     *
     * @param second whether it is the later one of the two moments that the clock shows this time
     * at, when it goes back. Any other time has only one, and there this says nothing.
     * @param switched whether its day is one that the user has switched to, or chosen in the list,
     * and not the guess of [confirmed]. Then it is the day of another time as well: see [changedTo].
     */
    data class Custom @JvmOverloads constructor(
        val picked: LocalDateTime,
        val second: Boolean = false,
        val switched: Boolean = false,
    ) : CheckInTime {

        // The clock skips an hour in spring. A time in it is saved as the moment that the clock
        // calls an hour later, so that is what it is from here on: on the screen, in the
        // database and in a message.
        override fun at(now: ZonedDateTime): ZonedDateTime =
            picked.atZone(now.zone).let { if (second) it.withLaterOffsetAtOverlap() else it }

        /**
         * The day that a tap on this one's goes on to at [now]: from tomorrow to today, to
         * yesterday, and to tomorrow again. So one tap takes a time of today to yesterday, for
         * the check-out that was forgotten, and one of tomorrow to today. Any other day goes
         * to today: one that the user chose in the list, or with the app open for days.
         */
        fun nextDay(now: ZonedDateTime): LocalDate {
            val today = now.toLocalDate()
            return when (at(now).toLocalDate()) {
                today -> today.minusDays(1)
                today.minusDays(1) -> today.plusDays(1)
                else -> today
            }
        }

        /** The same time on [nextDay]. */
        fun onTheNextDay(now: ZonedDateTime): Custom = onDay(nextDay(now), now)

        /** The same time on [day], which the user has chosen at [now]. */
        fun onDay(day: LocalDate, now: ZonedDateTime): Custom =
            nearest(day.atTime(picked.toLocalTime()), now).copy(switched = true)

        /**
         * What this is once the user confirms [time] at [now], in a picker that opened with this
         * on [openedOn]. The same time is the same moment.
         */
        fun changedTo(time: LocalTime, openedOn: LocalDate, now: ZonedDateTime): Custom {
            val before = at(now)
            return when {
                time == before.toLocalTime() -> this
                switched -> nearest(before.toLocalDate().atTime(time), now).copy(switched = true)
                else -> confirmed(time, openedOn, now)
            }
        }

        override fun toSaved(): String =
            listOfNotNull(picked, SAVED_SECOND.takeIf { second }, SAVED_SWITCHED.takeIf { switched })
                .joinToString(" ")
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
         * the day that they most likely mean. The screen shows that day, and the user can switch
         * it there.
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
            return nearest(day.atTime(time), now)
        }

        /** The moment that [time] is at [now], as a time that the user has set. */
        @JvmStatic
        fun custom(time: CheckInTime, now: ZonedDateTime): Custom {
            if (time is Custom) {
                return time
            }
            val moment = time.at(now)
            return Custom(moment.toLocalDateTime(), second = moment != moment.withEarlierOffsetAtOverlap())
        }

        /** The time that it is at [now], on [day], which the user has chosen. */
        @JvmStatic
        fun onDay(day: LocalDate, now: ZonedDateTime): Custom =
            nearest(day.atTime(now.toLocalTime().truncatedTo(ChronoUnit.MINUTES)), now).copy(switched = true)

        // When the clocks go back, they show an hour twice. The one of the two that is nearest to
        // now, as with the day: at 01:30 the second time, 01:20 is ten minutes ago.
        private fun nearest(picked: LocalDateTime, now: ZonedDateTime): Custom {
            val minute = now.truncatedTo(ChronoUnit.MINUTES)
            val first = picked.atZone(now.zone)
            val second = first.withLaterOffsetAtOverlap()
            return Custom(
                picked,
                second = first != second && Duration.between(first, minute) > Duration.between(minute, second),
            )
        }

        @JvmStatic
        fun fromSaved(saved: String): CheckInTime =
            if (saved.startsWith(SAVED_FROM_NOW)) {
                FromNow(saved.removePrefix(SAVED_FROM_NOW).toLong())
            } else {
                val parts = saved.split(" ")
                Custom(
                    LocalDateTime.parse(parts.first()),
                    second = SAVED_SECOND in parts,
                    switched = SAVED_SWITCHED in parts,
                )
            }
    }
}
