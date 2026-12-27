package com.harringa.mytime.view

import android.content.Context
import android.icu.text.DateIntervalFormat
import android.icu.util.DateInterval
import android.icu.util.TimeZone
import android.icu.util.ULocale
import android.text.format.DateFormat
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Date
import android.icu.text.DateFormat as IcuDateFormat
import java.util.TimeZone as JavaTimeZone

private const val NO_BREAK_SPACE = "\u00A0"

// Not a space at all: only that no line may end there. A line may after a dash.
private const val NO_BREAK = "\u2060"

// The formats of some languages, English among them, have narrower ones around a dash and before PM
private val ANY_SPACE = Regex("[ \u00A0\u2009\u202F]")
private val ONLY_SPACE_BETWEEN = Regex("\\p{Nd}[ \u00A0\u2009\u202F]+\\p{Nd}")
private val ANY_DASH = Regex("[-\u2010-\u2015\u301C\uFF5E]")

/**
 * This text with no place for a line to end, as in a time and its PM, or the hours and the minutes
 * of a total.
 */
fun String.inOnePiece(): String =
    replace(ANY_SPACE, NO_BREAK_SPACE).replace(ANY_DASH) { it.value + NO_BREAK }

/** This text with ordinary spaces only: a speech engine may not know another one for a space. */
fun String.toSpeak(): String = replace(ANY_SPACE, " ").replace(NO_BREAK, "")

/**
 * Writes times as the clock of the phone does: 5:22 PM or 17:22, in its language. Asks the phone
 * once, for a list with many of them.
 */
class PhoneClock(private val context: Context) {

    private val locale = context.resources.configuration.locales[0]
    private val has24Hours = DateFormat.is24HourFormat(context)
    private val times = DateFormat.getTimeFormat(context).apply { timeZone = JavaTimeZone.getTimeZone("UTC") }
    private val spans by lazy(LazyThreadSafetyMode.NONE) {
        DateIntervalFormat.getInstance(if (has24Hours) "Hm" else "hm", ULocale.forLocale(locale))
            .apply { timeZone = TimeZone.GMT_ZONE }
    }

    fun time(moment: ZonedDateTime): String = time(moment.toLocalDateTime())

    fun time(dateTime: LocalDateTime): String = times.format(Date(dateTime.inUtc()))

    // The formats write a moment, and here it is for what the clock shows. In UTC it never changes:
    // elsewhere there are times that it goes over.
    private fun LocalDateTime.inUtc(): Long = toInstant(ZoneOffset.UTC).toEpochMilli()

    /**
     * With its time zone where a clock shows the time twice, as one that goes back does: 1:30 AM EDT
     * and 1:30 AM EST.
     */
    fun timeOnce(moment: ZonedDateTime): String {
        if (moment.withEarlierOffsetAtOverlap() == moment.withLaterOffsetAtOverlap()) {
            return time(moment)
        }
        val withZone = IcuDateFormat.getInstanceForSkeleton(if (has24Hours) "Hmz" else "hmz", locale)
        withZone.timeZone = TimeZone.getTimeZone(moment.zone.id)
        return withZone.format(Date.from(moment.toInstant()))
    }

    /**
     * From one time to another of the same day, with AM or PM once where it is the same:
     * 8:58 AM – 12:04 PM and 1:15 – 4:48 PM. All of it stays on one line.
     */
    fun span(from: ZonedDateTime, to: ZonedDateTime): String {
        val start = time(from)
        val end = time(to)
        val plain = "$start – $end"
        // The later one can show the earlier time, when the clocks go back. And the format has nothing
        // between two that are the same.
        val span = if (start == end || to.toLocalDateTime().isBefore(from.toLocalDateTime())) {
            plain
        } else {
            spans.format(DateInterval(from.toLocalDateTime().inUtc(), to.toLocalDateTime().inUtc()))
        }
        // Welsh has 1:15 4:48 PM, which looks like two times that have nothing to do with each other
        return (if (ONLY_SPACE_BETWEEN in span) plain else span).inOnePiece()
    }
}

