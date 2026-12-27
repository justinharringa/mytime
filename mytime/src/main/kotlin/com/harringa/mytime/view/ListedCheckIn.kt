package com.harringa.mytime.view

import android.content.res.Resources
import android.text.format.DateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle

/**
 * A check-in as the list shows it: the [moment] it is for, on the phone's clock, and the [id] of
 * the row it is saved in. The row is what tells two check-ins at the same time apart.
 */
data class ListedCheckIn(val id: Long, val moment: ZonedDateTime) {

    /** What the clock shows then. That can be the same for two moments: when it goes back. */
    val dateTime: LocalDateTime
        get() = moment.toLocalDateTime()

    /**
     * Its time as the list shows it, 09:00. When the clocks go back they show an hour twice: a
     * time in it has its time zone with it, 01:30 EDT and 01:30 EST, to tell the two apart.
     */
    fun time(resources: Resources): String {
        val isShownTwice = moment.withEarlierOffsetAtOverlap() != moment.withLaterOffsetAtOverlap()
        return if (isShownTwice) {
            moment.format(TIME_AND_ZONE.withLocale(resources.configuration.locales[0]))
        } else {
            dateTime.listedTime()
        }
    }
}

/**
 * Earliest first, as a day's row shows its check-ins. Those at the same time in the order they
 * were saved (their rows in the database only ever count up), so they are in the same places
 * every time the list is loaded.
 */
fun List<ListedCheckIn>.earliestFirst(): List<ListedCheckIn> =
    sortedWith(compareBy({ it.moment.toInstant() }, ListedCheckIn::id))

private val LISTED_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val TIME_AND_ZONE: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm z")

/** The time of a check-in as the list shows it, 09:00: by the minute, whatever its seconds. */
fun LocalDateTime.listedTime(): String = format(LISTED_TIME)

private val ANY_YEAR = Regex("[yu]+")
private val ANY_MONTH = Regex("[ML]+")
private val ANY_DAY = Regex("d+")

// The marks that an Arabic date has for a line that is written from right to left. The app is laid
// out from left to right, where they would put the parts in the wrong places.
private val INVISIBLE = Regex("\\p{Cf}")

/**
 * A day as the list shows it: in digits, two for each part, in the order that the phone's language
 * has them. 01/05/26 in the US, 05/01/26 in the UK and 05.01.26 in Germany.
 */
fun LocalDate.listedDate(resources: Resources): String {
    val locale = resources.configuration.locales[0]
    val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
        FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale,
    )
    // That is M/d/yy in the US, and has all four digits of the year elsewhere
    val inTwoDigits = pattern
        .replace(INVISIBLE, "")
        .replace(ANY_YEAR, "yy")
        .replace(ANY_MONTH, "MM")
        .replace(ANY_DAY, "dd")
    return format(DateTimeFormatter.ofPattern(inTwoDigits, locale))
}

/** A day in full, in the phone's language: Monday, January 5, 2026. */
fun LocalDate.fullDate(resources: Resources): String = format(
    DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(resources.configuration.locales[0]),
)

/**
 * A day where there is little room, in the phone's language: Mon, Jan 5. Where the other one with
 * that date would be about as near to [today], with its year, and then without the day of the week:
 * Jan 5, 2026.
 */
fun LocalDate.shortDate(resources: Resources, today: LocalDate): String {
    val locale = resources.configuration.locales[0]
    val parts = if (isAfter(today.minusMonths(6))) "EEEMMMd" else "yMMMd"
    return format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, parts), locale))
}
