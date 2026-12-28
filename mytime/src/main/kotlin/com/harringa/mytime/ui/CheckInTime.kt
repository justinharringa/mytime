package com.harringa.mytime.ui

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

private const val SAVED_NOW = "now"
private const val SAVED_SECOND = "second"
private const val SAVED_SWITCHED = "switched"
private const val SAVED_ZONE = "zone="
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

    /**
     * What this is once the user moves it by so many [minutes] at [now], which is back if that is
     * less than 0. It stays at the time that the user sees then, and does not go on with the clock.
     * If that is the minute that it is, it is now again.
     */
    fun movedBy(minutes: Long, now: ZonedDateTime): CheckInTime {
        // On the time line, not on the clock's face: the minute after 23:59 is tomorrow's, and the
        // one before 03:00 is 01:59 in the night that has no 02:59
        val moment = at(now).plusMinutes(minutes)
        return if (moment.isEqual(NOW.at(now))) {
            NOW
        } else {
            setTo(moment).copy(switched = this is Custom && switched, zone = (this as? Custom)?.zone)
        }
    }

    /** The minute that it is. */
    data object Now : CheckInTime {
        override fun at(now: ZonedDateTime): ZonedDateTime = now.truncatedTo(ChronoUnit.MINUTES)

        override fun toSaved(): String = SAVED_NOW
    }

    /**
     * The time the user has set, in the time picker with its day (see [confirmed]) or minute by
     * minute (see [movedBy]). With the app open past midnight it stays on that day: on the new one
     * it would be yet to come.
     *
     * @param second whether it is the later one of the two moments that the clock shows this time
     * at, when it goes back. Any other time has only one, and there this says nothing.
     * @param switched whether its day is one that the user has chosen, in the date picker or in
     * the list, and not the guess of [confirmed]. Then it is the day of another time as well: see [changedTo].
     * @param zone the zone that it is in, or null for the one that the phone is in. It is another one
     * for a day whose check-ins were made elsewhere: see [CheckInList.zoneOf].
     */
    data class Custom @JvmOverloads constructor(
        val picked: LocalDateTime,
        val second: Boolean = false,
        val switched: Boolean = false,
        val zone: ZoneId? = null,
    ) : CheckInTime {

        // The clock skips an hour in spring. A time in it is saved as the moment that the clock
        // calls an hour later, so that is what it is from here on: on the screen, in the
        // database and in a message.
        override fun at(now: ZonedDateTime): ZonedDateTime =
            picked.atZone(zone ?: now.zone).let { if (second) it.withLaterOffsetAtOverlap() else it }

        /** The same time on [day], which the user has chosen at [now], in the [zone] of that day. */
        @JvmOverloads
        fun onDay(day: LocalDate, now: ZonedDateTime, zone: ZoneId? = null): Custom =
            nearest(day.atTime(picked.toLocalTime()), now, zone).copy(switched = true)

        /**
         * The same day and time on the clock of [there], where the user was on that day, as far as the
         * list has it. Not if this has a zone already, or is a guess that comes within the hour here,
         * or would be yet to come there: 23:50 at 00:40, for someone who landed at that time yesterday,
         * and who was three hours behind when they checked in.
         *
         * @param there null for the zone of the phone
         */
        fun whereTheUserWas(there: ZoneId?, now: ZonedDateTime): Custom {
            if (zone != null || there == null) {
                return this
            }
            val then = nearest(picked, now, there).copy(switched = switched)
            // Later than that is a day that the phone has gone back from, over the date line
            val isSoon = at(now).isAfter(now) && Duration.between(now, at(now)) <= SOON
            return if (!switched && (isSoon || then.at(now).isAfter(now))) this else then
        }

        /**
         * What this is once the user confirms [time] at [now], in a picker that opened with this
         * on [openedOn]. The same time is the same moment.
         */
        fun changedTo(time: LocalTime, openedOn: LocalDate, now: ZonedDateTime): Custom {
            val before = at(now)
            return when {
                time == before.toLocalTime() -> this
                // Also where the picker has just named the day, for its zone
                switched || zone != null ->
                    nearest(before.toLocalDate().atTime(time), now, zone).copy(switched = switched)
                else -> confirmed(time, openedOn, now)
            }
        }

        override fun toSaved(): String =
            listOfNotNull(
                picked, SAVED_SECOND.takeIf { second }, SAVED_SWITCHED.takeIf { switched }, zone?.let { SAVED_ZONE + it.id },
            ).joinToString(" ")
    }

    companion object {
        /** How long after [now] the clock shows another minute, in milliseconds. */
        @JvmStatic
        fun millisToTheNextMinute(now: ZonedDateTime): Long =
            MILLIS_IN_A_MINUTE - now.toInstant().toEpochMilli() % MILLIS_IN_A_MINUTE

        /** What is picked until the user picks something else, so that a check-in is one tap. */
        // Not kept in a field, which can be read before it is set: Now needs this class, and this
        // class would need Now
        val NOW: CheckInTime get() = Now

        /**
         * The [time] that the user confirms at [now] in a picker that opened on [openedOn], with
         * the day that they most likely mean. The screen shows that day, and the user can change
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
            return setTo(time.at(now))
        }

        private fun setTo(moment: ZonedDateTime) =
            Custom(moment.toLocalDateTime(), second = moment != moment.withEarlierOffsetAtOverlap())

        /** The time that it is at [now], on [day], which the user has chosen, in the [zone] of that day. */
        @JvmStatic
        @JvmOverloads
        fun onDay(day: LocalDate, now: ZonedDateTime, zone: ZoneId? = null): Custom =
            nearest(day.atTime(now.toLocalTime().truncatedTo(ChronoUnit.MINUTES)), now, zone).copy(switched = true)

        // When the clocks go back, they show an hour twice. The one of the two that is nearest to
        // now, as with the day: at 01:30 the second time, 01:20 is ten minutes ago.
        private fun nearest(picked: LocalDateTime, now: ZonedDateTime, zone: ZoneId? = null): Custom {
            val minute = now.truncatedTo(ChronoUnit.MINUTES)
            val first = picked.atZone(zone ?: now.zone)
            val second = first.withLaterOffsetAtOverlap()
            return Custom(
                picked,
                second = first != second && Duration.between(first, minute) > Duration.between(minute, second),
                zone = zone,
            )
        }

        // Older versions of the app have "now-1" and others that begin with it. They are of a moment
        // that is long over.
        @JvmStatic
        fun fromSaved(saved: String): CheckInTime =
            if (saved.startsWith(SAVED_NOW)) {
                NOW
            } else {
                val parts = saved.split(" ")
                Custom(
                    LocalDateTime.parse(parts.first()),
                    second = SAVED_SECOND in parts,
                    switched = SAVED_SWITCHED in parts,
                    zone = parts.firstOrNull { it.startsWith(SAVED_ZONE) }?.let { ZoneId.of(it.removePrefix(SAVED_ZONE)) },
                )
            }
    }
}
