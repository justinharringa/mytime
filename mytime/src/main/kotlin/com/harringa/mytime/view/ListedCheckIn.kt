package com.harringa.mytime.view

import android.content.res.Resources
import android.text.format.DateFormat
import com.harringa.mytime.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * A check-in as the list shows it: the [moment] it is for, on the clock where it was made, or on the
 * phone's if that is not known, and the [id] of the row it is saved in. The row is what tells two
 * check-ins at the same time apart.
 *
 * @param day the day that it counts for, or null for the one that follows from its time: see [byDay]
 */
data class ListedCheckIn @JvmOverloads constructor(
    val id: Long,
    val moment: ZonedDateTime,
    val day: LocalDate? = null,
) {

    /** What the clock shows then. That can be the same for two moments: when it goes back. */
    val dateTime: LocalDateTime
        get() = moment.toLocalDateTime()
}

/**
 * Earliest first, as a day's row shows its check-ins. Those at the same time in the order they
 * were saved (their rows in the database only ever count up), so they are in the same places
 * every time the list is loaded.
 */
fun List<ListedCheckIn>.earliestFirst(): List<ListedCheckIn> =
    sortedWith(compareBy({ it.moment.toInstant() }, ListedCheckIn::id))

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

/** This day as [shortDate] has it, or Today. */
fun LocalDate.asText(resources: Resources, today: LocalDate): String =
    if (this == today) resources.getString(R.string.today) else shortDate(resources, today)
