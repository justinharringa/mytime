package com.harringa.mytime.view

import android.content.Context
import android.icu.text.DateIntervalFormat
import android.icu.text.SimpleDateFormat
import android.icu.util.DateInterval
import android.icu.util.TimeZone
import android.icu.util.ULocale
import android.text.format.DateFormat
import com.harringa.mytime.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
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

/** This time with [zone] after it. A line may end in the name of a zone, but not before it. */
fun String.withZone(zone: String): String = inOnePiece() + NO_BREAK_SPACE + zone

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

    /** With its zone where the phone's clock, in [phone], shows another time then: 9:00 AM PT. */
    fun timeThere(moment: ZonedDateTime, phone: ZoneId = ZoneId.systemDefault()): String =
        if (moment.isOnTheClockOf(phone)) time(moment) else timeAndZone(moment).toSpeak()

    /** The same, with as much of it as fits on a line of its own: the name of a zone can be long. */
    fun timeInOnePiece(moment: ZonedDateTime): String =
        if (moment.isOnTheClockOf(ZoneId.systemDefault())) time(moment).inOnePiece() else timeAndZone(moment)

    /** Without the day if that is [today]: 5:22 PM, 10:00 PM yesterday, or Tue, Jan 6, 11:00 AM PT after a flight. */
    fun timeAndDay(moment: ZonedDateTime, today: LocalDate): String {
        val resources = context.resources
        val time = timeInOnePiece(moment)
        val date = moment.toLocalDate()
        return when {
            date == today -> time
            // Yesterday here need not be yesterday there
            date == today.minusDays(1) && moment.isOnTheClockOf(ZoneId.systemDefault()) ->
                resources.getString(R.string.timeYesterday, time)
            else -> resources.getString(R.string.dayAndTime, date.asText(resources, today), time)
        }
    }

    /** 9:00 AM PT, and 9:00 AM Japan Time. A line can only end in the name of the zone. */
    fun timeAndZone(moment: ZonedDateTime): String = time(moment).withZone(zoneInShort(moment))

    /**
     * The zone that [moment] is on the clock of, in as few letters as there are for it all year: PT,
     * and not PST, which is PDT in summer. Most zones have none in most languages. Then it is the
     * country or the city: Japan Time.
     */
    fun zoneInShort(moment: ZonedDateTime): String =
        zonesInShort.getOrPut(moment.zoneAndOffset()) { zone(moment, "v") }

    /** The same where there is more room, and nothing beside it that says what it is: Pacific Time. */
    fun zoneInFull(moment: ZonedDateTime): String = zonesInFull.getOrPut(moment.zoneAndOffset()) {
        // Capitals only, or GMT+9. Japanese has no spaces to tell a name by, nor capitals.
        zoneInShort(moment).let { name ->
            val isAnAbbreviation = name.all { it.isUpperCase() || !it.isLetter() }
            if (isAnAbbreviation) zone(moment, "vvvv") else name
        }
    }

    // A zone that has no name is called by its offset, and that is another one in summer
    private fun ZonedDateTime.zoneAndOffset() = zone.id + offset

    private val zonesInShort = HashMap<String, String>()
    private val zonesInFull = HashMap<String, String>()

    private fun zone(moment: ZonedDateTime, pattern: String): String {
        val known = TimeZone.getTimeZone(moment.zone.id)
        // Java may know a zone that Android's formats do not, and has offsets as zones: +09:00
        val zone = if (known.id == TimeZone.UNKNOWN_ZONE_ID) TimeZone.getTimeZone("GMT${moment.offset}") else known
        return SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date.from(moment.toInstant()))
    }

    /**
     * With its time zone where a clock shows the time twice, as one that goes back does: 1:30 AM EDT
     * and 1:30 AM EST. And as [timeThere] has it.
     */
    fun timeOnce(moment: ZonedDateTime): String {
        if (moment.withEarlierOffsetAtOverlap() == moment.withLaterOffsetAtOverlap()) {
            return timeThere(moment)
        }
        val withZone = IcuDateFormat.getInstanceForSkeleton(if (has24Hours) "Hmz" else "hmz", locale)
        withZone.timeZone = TimeZone.getTimeZone(moment.zone.id)
        return withZone.format(Date.from(moment.toInstant()))
    }

    /**
     * From one time to another, with AM or PM once where it is the same:
     * 8:58 AM – 12:04 PM and 1:15 – 4:48 PM. All of it stays on one line. Through midnight, both have it.
     */
    fun span(from: ZonedDateTime, to: ZonedDateTime): String {
        val start = time(from)
        val end = time(to)
        val plain = "$start – $end"
        // The later one can show the earlier time, when the clocks go back. The format has nothing
        // between two that are the same, and writes the dates of two that are not on the same one.
        val span = if (start == end || from.toLocalDate() != to.toLocalDate() ||
            to.toLocalDateTime().isBefore(from.toLocalDateTime())
        ) {
            plain
        } else {
            spans.format(DateInterval(from.toLocalDateTime().inUtc(), to.toLocalDateTime().inUtc()))
        }
        // Welsh has 1:15 4:48 PM, which looks like two times that have nothing to do with each other
        return (if (ONLY_SPACE_BETWEEN in span) plain else span).inOnePiece()
    }
}

