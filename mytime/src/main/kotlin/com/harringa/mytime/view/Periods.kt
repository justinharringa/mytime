package com.harringa.mytime.view

import android.content.res.Resources
import android.icu.text.DateIntervalFormat
import android.icu.util.DateInterval
import android.icu.util.TimeZone
import android.icu.util.ULocale
import android.text.format.DateFormat
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * From one day to another, in the phone's language, with the month once where it is the same:
 * Oct 11 – 17. With the year as [shortDate] has it: where the days of another year would be about as
 * near to [today].
 */
fun spanOfDates(first: LocalDate, last: LocalDate, resources: Resources, today: LocalDate): String {
    val parts = if (last.isAfter(today.minusMonths(6))) "MMMd" else "yMMMd"
    // By itself it counts the years, and in Iran the months as well, as the region does. The rest of the
    // app does not.
    val locale = ULocale.forLocale(resources.configuration.locales[0]).setKeywordValue("calendar", "gregorian")
    // The format writes a moment, and a day in UTC begins at midnight all year
    return DateIntervalFormat.getInstance(parts, locale).apply { timeZone = TimeZone.GMT_ZONE }
        .format(DateInterval(first.inUtc(), last.inUtc()))
}

private fun LocalDate.inUtc(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** October 2026, in the phone's language. */
fun LocalDate.monthAndYear(resources: Resources): String {
    val locale = resources.configuration.locales[0]
    return format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "yMMMM"), locale))
}
