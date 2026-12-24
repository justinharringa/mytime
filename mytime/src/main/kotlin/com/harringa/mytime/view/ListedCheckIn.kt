package com.harringa.mytime.view

import android.content.res.Resources
import android.text.format.DateFormat
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * A check-in as the list shows it: [dateTime] on the phone's clock, and the [id] of the row it
 * is saved in. The row is what tells two check-ins at the same time apart.
 */
data class ListedCheckIn(val id: Long, val dateTime: LocalDateTime) {

    /** Its time as the list shows it: 09:00. */
    val time: String
        get() = dateTime.listedTime()
}

/**
 * Earliest first, as a day's row shows its check-ins. Those at the same time in the order they
 * were saved (their rows in the database only ever count up), so they are in the same places
 * every time the list is loaded.
 */
fun List<ListedCheckIn>.earliestFirst(): List<ListedCheckIn> =
    sortedWith(compareBy(ListedCheckIn::dateTime, ListedCheckIn::id))

private val LISTED_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** The time of a check-in as the list shows it, 09:00: by the minute, whatever its seconds. */
fun LocalDateTime.listedTime(): String = format(LISTED_TIME)

/** The day of a check-in in full, in the phone's language: Monday, January 5, 2026. */
fun LocalDateTime.fullDate(resources: Resources): String = toLocalDate().format(
    DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(resources.configuration.locales[0]),
)

/** The day of a check-in where there is little room, in the phone's language: Mon, Jan 5. */
fun LocalDateTime.shortDate(resources: Resources): String {
    val locale = resources.configuration.locales[0]
    return format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale))
}
