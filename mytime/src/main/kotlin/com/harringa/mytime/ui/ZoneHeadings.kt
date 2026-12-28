package com.harringa.mytime.ui

import com.harringa.mytime.view.PhoneClock
import com.harringa.mytime.view.isOnTheClockOf
import java.time.ZoneId
import java.time.ZonedDateTime

/** Whose clock the times of a day are on. */
sealed interface ZoneOfDay {

    /** The phone's, or one that shows the same. There is no zone to name. */
    data object Here : ZoneOfDay

    /** One other, called [name]: Pacific Time. That stands above the day. */
    data class Elsewhere(val name: String) : ZoneOfDay

    /** More than one, as on the day of a flight. The day itself names the zone of each time. */
    data object Several : ZoneOfDay

    companion object {

        /**
         * @param checkIns the check-ins of one day, at least one
         * @param goesOn whether the day is today, or the user is still checked in on it. It has "now" in
         * it then, or will have, and that is on the clock of the [phone].
         */
        fun of(checkIns: List<ZonedDateTime>, goesOn: Boolean, phone: ZoneId, clock: PhoneClock): ZoneOfDay {
            val first = checkIns.first()
            return when {
                checkIns.all { it.isOnTheClockOf(phone) } -> Here
                goesOn || checkIns.any { !it.isOnTheClockOf(first.zone) } -> Several
                else -> Elsewhere(clock.zoneInFull(first))
            }
        }
    }
}

/**
 * The headings of the list, which name the time zone of the days under them. There is none for those
 * who stay in one zone: the days of the phone's own have one only below those of another.
 *
 * @param rows whose clock each row is on
 * @param here what the zone of the phone is called
 */
class ZoneHeadings(rows: List<ZoneOfDay>, here: String) {

    private val headings = arrayOfNulls<String>(rows.size)
    private val isFirst = BooleanArray(rows.size)

    init {
        var last: String? = null
        rows.forEachIndexed { row, zone ->
            val name = when (zone) {
                is ZoneOfDay.Elsewhere -> zone.name
                ZoneOfDay.Here -> here.takeIf { last != null && last != here || row > 0 && headings[row - 1] == here }
                ZoneOfDay.Several -> null
            }
            headings[row] = name
            isFirst[row] = name != null && (row == 0 || headings[row - 1] != name)
            last = name ?: last
        }
    }

    /** The heading that [row] is under, wherever that stands, or null. */
    fun of(row: Int): String? = headings.getOrNull(row)

    /** The heading right above [row], or null. */
    fun above(row: Int): String? = of(row).takeIf { isFirst.getOrElse(row) { false } }
}
