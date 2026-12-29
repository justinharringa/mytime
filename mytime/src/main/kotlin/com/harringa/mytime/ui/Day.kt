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
import com.harringa.mytime.view.isOnTheClockOf
import com.harringa.mytime.view.toSpeak
import com.harringa.mytime.view.withZone
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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
 * @param times the day's check-in times, earliest first, each with the one that it pairs up with. With
 * their zones, if the user was in more than one.
 * @param total the time between the check-ins, or that the day is missing a check-in
 * @param isMissingACheckIn whether the day is over and a check-in has no pair: there is one to add
 * @param reachedTarget whether [total] is a total of at least the target. Without a target there is none to reach.
 * @param isBelowTarget whether the day has ended with less than the target, or is missing a check-in
 * @param isOver whether the day is before today, and the user is not checked in on it any more. The total of today is still on its way.
 * @param spokenTotal [total] in words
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
    val isBelowTarget: Boolean,
    val isOver: Boolean,
    val spokenTotal: String,
    val spoken: String,
) {
    companion object {

        /**
         * @param checkIns the check-ins of one day, earliest first, and at least one
         * @param target the total at which the day has reached its target, or null for none
         * @param resources for the texts, in the language of their configuration
         * @param clock for the times
         * @param isOpen whether the user is still checked in on that day: see [dayTotal]
         * @param date that day, which each of them need not have for its date
         */
        @JvmStatic
        @JvmOverloads
        fun of(
            checkIns: List<ZonedDateTime>,
            target: Duration?,
            resources: Resources,
            clock: PhoneClock,
            isOpen: Boolean = false,
            date: LocalDate = checkIns.first().toLocalDate(),
        ): Day {
            val today = LocalDate.now()
            val totalTime = dayTotal(checkIns, today, isOpen, date)
            val goesOn = date == today || isOpen
            val isOver = date.isBefore(today) && !isOpen
            val zone = ZoneOfDay.of(checkIns, goesOn, ZoneId.systemDefault(), clock)
            val namesZones = zone == ZoneOfDay.Several
            return Day(
                date = date,
                dateText = if (date == today) resources.getString(R.string.today) else date.shortDate(resources, today),
                times = checkIns.chunked(2).joinToString(BETWEEN_SPANS) { it.span(goesOn, namesZones, resources, clock) },
                total = totalTime?.inShort() ?: resources.getString(R.string.missingCheckInText),
                isMissingACheckIn = totalTime == null,
                reachedTarget = totalTime != null && target != null && totalTime >= target,
                isBelowTarget = isOver && (totalTime == null || target != null && totalTime < target),
                isOver = isOver,
                spokenTotal = totalTime?.let { resources.getString(R.string.totalDescription, it.inWords(resources)) }
                    ?: resources.getString(R.string.missingCheckInText),
                spoken = describe(date, checkIns, totalTime, goesOn, zone, resources, clock),
            )
        }

        // One or two times
        private fun List<ZonedDateTime>.span(
            goesOn: Boolean,
            namesZones: Boolean,
            resources: Resources,
            clock: PhoneClock,
        ): String {
            val from = first()
            val to = last()
            return when {
                size == 1 -> {
                    val time = if (namesZones) clock.timeAndZone(from) else clock.time(from).inOnePiece()
                    // The name of a zone can be too long to keep all of it on one line
                    val untilNow = resources.getString(R.string.untilNow, time)
                    if (!goesOn || !from.hasBeen()) time else if (namesZones) untilNow else untilNow.inOnePiece()
                }
                !namesZones -> clock.span(from, to)
                to.isOnTheClockOf(from.zone) -> clock.span(from, to).withZone(clock.zoneInShort(to))
                else -> resources.getString(R.string.fromTo, clock.timeAndZone(from), clock.timeAndZone(to))
            }
        }

        // A check-in of today without a pair goes on to now, but not one that is still to come
        private fun ZonedDateTime.hasBeen() = !toInstant().isAfter(Instant.now())

        /** @param totalTime the day's total, or null when the day is missing a check-in */
        private fun describe(
            day: LocalDate,
            checkIns: List<ZonedDateTime>,
            totalTime: Duration?,
            goesOn: Boolean,
            zone: ZoneOfDay,
            resources: Resources,
            clock: PhoneClock,
        ): String {
            val date = day.fullDate(resources)
            val times = checkIns.joinToString(", ") {
                when {
                    checkIns.size > MOST_SPOKEN_TIMES -> it.format(BY_THE_MINUTE)
                    zone == ZoneOfDay.Several -> clock.timeAndZone(it).toSpeak()
                    else -> clock.time(it).toSpeak()
                }
            }
            val last = checkIns.last()
            val isOpen = checkIns.size % 2 == 1 && goesOn && last.hasBeen()
            val timesToNow = if (isOpen) resources.getString(R.string.untilNowDescription, times) else times
            // TalkBack can get to a day without its heading
            val timesInZone = if (zone is ZoneOfDay.Elsewhere) {
                resources.getString(R.string.timesInZoneDescription, zone.name, timesToNow)
            } else {
                resources.getString(R.string.timesDescription, timesToNow)
            }
            val description = if (totalTime == null) {
                TextUtils.expandTemplate(
                    resources.getText(R.string.dayMissingCheckInDescription), date, timesInZone,
                )
            } else {
                TextUtils.expandTemplate(
                    resources.getText(R.string.dayDescription),
                    date,
                    totalTime.inWords(resources),
                    timesInZone,
                )
            }
            return description.toString()
        }
    }
}
