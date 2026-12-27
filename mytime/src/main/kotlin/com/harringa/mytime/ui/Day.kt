package com.harringa.mytime.ui

import android.content.res.Resources
import android.text.TextUtils
import com.harringa.mytime.R
import com.harringa.mytime.dayTotal
import com.harringa.mytime.view.PhoneClock
import com.harringa.mytime.view.fullDate
import com.harringa.mytime.view.inOnePiece
import com.harringa.mytime.view.inShort
import com.harringa.mytime.view.inWords
import com.harringa.mytime.view.shortDate
import com.harringa.mytime.view.toSpeak
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The most check-ins a day may have for [Day.spoken] to give each time in the words of the
 * device's language ("5:30 PM"). The sentence goes to TalkBack in one message of limited size,
 * and an imported file can hold thousands of check-ins for one day: a row too large to send
 * could not be read at all. Beyond this, the times are as short as they can be.
 */
private const val MOST_SPOKEN_TIMES = 200

private val BY_THE_MINUTE = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

// Wide enough for two of them not to look like one. A line ends here, and nowhere else.
private const val BETWEEN_SPANS = "    "

/**
 * One day of the list: what its row shows, and what TalkBack reads for it.
 *
 * @param date the day
 * @param dateText the day, as the row shows it
 * @param times the day's check-in times, earliest first, each with the one that it pairs up with
 * @param total the time between the check-ins, or that the day is missing a check-in
 * @param isMissingACheckIn whether the day is over and a check-in has no pair: there is one to add
 * @param reachedTarget whether [total] is a total of at least the target
 * @param isOver whether the day is before today. The total of today is still on its way.
 * @param spoken the whole row as one sentence. The visible texts do not read aloud well
 * ("Mon, Jan 5", "8h 30m", "9:00 AM – 5:30 PM"): here the date is spelled out, the total is in words,
 * and each time is one that a speech engine reads as a time of day.
 */
class Day(
    val date: LocalDate,
    val dateText: String,
    val times: String,
    val total: String,
    val isMissingACheckIn: Boolean,
    val reachedTarget: Boolean,
    val isOver: Boolean,
    val spoken: String,
) {
    companion object {

        /**
         * @param checkIns the check-ins of one day, earliest first, and at least one
         * @param target the total at which the day has reached its target
         * @param resources for the texts, in the language of their configuration
         * @param clock for the times
         */
        @JvmStatic
        fun of(checkIns: List<ZonedDateTime>, target: Duration, resources: Resources, clock: PhoneClock): Day {
            val date = checkIns.first().toLocalDate()
            val today = LocalDate.now()
            val totalTime = dayTotal(checkIns, today)
            return Day(
                date = date,
                dateText = if (date == today) resources.getString(R.string.today) else date.shortDate(resources, today),
                times = checkIns.chunked(2).joinToString(BETWEEN_SPANS) { it.span(date == today, resources, clock) },
                total = totalTime?.inShort() ?: resources.getString(R.string.missingCheckInText),
                isMissingACheckIn = totalTime == null,
                reachedTarget = totalTime != null && totalTime >= target,
                isOver = date.isBefore(today),
                spoken = describe(checkIns, totalTime, resources, clock),
            )
        }

        // One or two times
        private fun List<ZonedDateTime>.span(isToday: Boolean, resources: Resources, clock: PhoneClock): String =
            if (size == 2) {
                clock.span(first(), last())
            } else {
                val time = clock.time(first())
                (if (isToday && first().hasBeen()) resources.getString(R.string.untilNow, time) else time).inOnePiece()
            }

        // A check-in of today without a pair goes on to now, but not one that is still to come
        private fun ZonedDateTime.hasBeen() = !toInstant().isAfter(Instant.now())

        /** @param totalTime the day's total, or null when the day is missing a check-in */
        private fun describe(
            checkIns: List<ZonedDateTime>,
            totalTime: Duration?,
            resources: Resources,
            clock: PhoneClock,
        ): String {
            val date = checkIns.first().toLocalDate().fullDate(resources)
            val times = checkIns.joinToString(", ") {
                if (checkIns.size <= MOST_SPOKEN_TIMES) {
                    clock.time(it).toSpeak()
                } else {
                    it.format(BY_THE_MINUTE)
                }
            }
            val last = checkIns.last()
            val isOpen = checkIns.size % 2 == 1 && last.toLocalDate() == LocalDate.now() && last.hasBeen()
            val timesToNow = if (isOpen) resources.getString(R.string.untilNowDescription, times) else times
            val description = if (totalTime == null) {
                TextUtils.expandTemplate(
                    resources.getText(R.string.dayMissingCheckInDescription), date, times,
                )
            } else {
                TextUtils.expandTemplate(
                    resources.getText(R.string.dayDescription),
                    date,
                    totalTime.inWords(resources),
                    timesToNow,
                )
            }
            return description.toString()
        }
    }
}
