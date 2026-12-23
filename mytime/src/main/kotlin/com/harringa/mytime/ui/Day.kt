package com.harringa.mytime.ui

import android.content.res.Resources
import android.text.TextUtils
import com.harringa.mytime.R
import com.harringa.mytime.math.TimeCalculator
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The total at which a day has reached its target, in hours. */
private const val TARGET_HOURS = 8

/**
 * The most check-ins a day may have for [Day.spoken] to give each time in the words of the
 * device's language ("5:30 PM"). The sentence goes to TalkBack in one message of limited size,
 * and an imported file can hold thousands of check-ins for one day: a row too large to send
 * could not be read at all. Beyond this, the times are as short as the row shows them.
 */
private const val MOST_SPOKEN_TIMES = 200

private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd/yy")
private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

// Between the time and AM or PM, the formats of some languages have a space that does not
// break. A speech engine may not know it for a space.
private val NO_BREAK_SPACES = Regex("[\u00A0\u202F]")

/**
 * One day of the list: what its row shows, and what TalkBack reads for it.
 *
 * @param date the day
 * @param dateText the day, as the row shows it
 * @param times the day's check-in times, earliest first
 * @param total the time between the check-ins, or that the day is missing a check-in
 * @param reachedTarget whether [total] is a total of at least the target
 * @param spoken the whole row as one sentence. The visible texts do not read aloud well
 * ("01/05/26", "08h 30m", "09:00  17:30"): here the date is spelled out, the total is in words,
 * and each time is one that a speech engine reads as a time of day.
 */
class Day(
    val date: LocalDate,
    val dateText: String,
    val times: String,
    val total: String,
    val reachedTarget: Boolean,
    val spoken: String,
) {
    companion object {

        /**
         * @param checkIns the check-ins of one day, earliest first, and at least one
         * @param resources for the texts, in the language of their configuration
         */
        @JvmStatic
        fun of(checkIns: List<LocalDateTime>, resources: Resources): Day {
            val first = checkIns.first()
            val startOfToday = LocalDate.now().atStartOfDay()
            val endOfToday = startOfToday.plusDays(1)
            val missingCheckIn = (first.isBefore(startOfToday) || first.isAfter(endOfToday)) &&
                TimeCalculator.hasAnInstantWithoutAPair(checkIns)
            val totalTime = if (missingCheckIn) null else TimeCalculator.totalTime(checkIns)
            return Day(
                date = first.toLocalDate(),
                dateText = first.format(DATE_FORMATTER),
                times = checkIns.joinToString("  ") { it.format(TIME_FORMATTER) },
                total = if (totalTime == null) {
                    resources.getString(R.string.missingCheckInText)
                } else {
                    String.format(
                        Locale.ENGLISH, "%02dh %02dm", totalTime.toHours(), totalTime.toMinutes() % 60,
                    )
                },
                reachedTarget = totalTime != null && totalTime.toHours() >= TARGET_HOURS,
                spoken = describe(checkIns, totalTime, resources),
            )
        }

        /** @param totalTime the day's total, or null when the day is missing a check-in */
        private fun describe(
            checkIns: List<LocalDateTime>,
            totalTime: Duration?,
            resources: Resources,
        ): String {
            val locale = resources.configuration.locales[0]
            val date = checkIns.first().toLocalDate()
                .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
            val timeFormatter = if (checkIns.size <= MOST_SPOKEN_TIMES) {
                DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
            } else {
                TIME_FORMATTER
            }
            val times = checkIns.joinToString(", ") {
                it.format(timeFormatter).replace(NO_BREAK_SPACES, " ")
            }
            val description = if (totalTime == null) {
                TextUtils.expandTemplate(
                    resources.getText(R.string.dayMissingCheckInDescription), date, times,
                )
            } else {
                TextUtils.expandTemplate(
                    resources.getText(R.string.dayDescription),
                    date,
                    describe(totalTime, resources),
                    times,
                )
            }
            return description.toString()
        }

        private fun describe(duration: Duration, resources: Resources): String {
            val hours = duration.toHours().toInt()
            val minutes = (duration.toMinutes() % 60).toInt()
            val hoursText = resources.getQuantityString(R.plurals.durationHours, hours, hours)
            val minutesText =
                resources.getQuantityString(R.plurals.durationMinutes, minutes, minutes)
            return when {
                hours == 0 -> minutesText
                minutes == 0 -> hoursText
                else -> TextUtils.expandTemplate(
                    resources.getText(R.string.durationHoursAndMinutes), hoursText, minutesText,
                ).toString()
            }
        }
    }
}
