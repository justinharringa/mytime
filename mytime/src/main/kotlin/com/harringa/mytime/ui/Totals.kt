package com.harringa.mytime.ui

import android.icu.util.Calendar
import android.icu.util.ULocale
import com.harringa.mytime.dayTotal
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** What days are added up by. */
enum class Period {
    WEEK, MONTH, YEAR;

    /** The first day of the one that [day] is in. A week begins on a [weekStart]. */
    fun firstDay(day: LocalDate, weekStart: DayOfWeek): LocalDate = when (this) {
        WEEK -> day.with(TemporalAdjusters.previousOrSame(weekStart))
        MONTH -> day.withDayOfMonth(1)
        YEAR -> day.withDayOfYear(1)
    }

    /** The last day of the one that begins on [first]. */
    fun lastDay(first: LocalDate): LocalDate = when (this) {
        WEEK -> first.plusWeeks(1)
        MONTH -> first.plusMonths(1)
        YEAR -> first.plusYears(1)
    }.minusDays(1)
}

/**
 * What the days of one week, month or year come to.
 *
 * @param time the totals of its days, as their rows show them, added up. Today's counts up to now.
 * @param daysMissingATime how many of its days have no total, and so are not in [time]
 * @param daysOver how many days with a total are over: not today, whose total is still on its way
 * @param average what those come to a day, or null if there is none. Days off do not count.
 * @param isCurrent whether today is in it
 */
data class PeriodTotal(
    val first: LocalDate,
    val last: LocalDate,
    val time: Duration,
    val daysMissingATime: Int,
    val daysOver: Int,
    val average: Duration?,
    val isCurrent: Boolean,
)

/**
 * Adds up the days of the list by week, month and year: the only place that does. Which day a check-in
 * is of, and what a day comes to, are not decided here but by the list and by [dayTotal], so what
 * this adds up is always what the rows show.
 */
class Totals(private val checkIns: CheckInList, private val now: ZonedDateTime, private val weekStart: DayOfWeek) {

    private val today = now.toLocalDate()
    private val openDay = checkIns.openDay(now)

    /** The one that today is in, also when it has no check-ins yet. */
    fun current(period: Period): PeriodTotal {
        val first = period.firstDay(today, weekStart)
        val last = period.lastDay(first)
        return total(period, first, checkIns.dates.indices.filter { checkIns.dates[it] in first..last })
    }

    /** Newest first: the current one, and each other one that has a check-in. */
    fun all(period: Period): List<PeriodTotal> {
        val rows = checkIns.dates.indices.groupBy { period.firstDay(checkIns.dates[it], weekStart) }
        return (rows.keys + period.firstDay(today, weekStart)).sortedDescending()
            .map { first -> total(period, first, rows[first].orEmpty()) }
    }

    private fun total(period: Period, first: LocalDate, rows: List<Int>): PeriodTotal {
        var time = Duration.ZERO
        var timeOfDaysOver = Duration.ZERO
        var daysOver = 0
        var daysMissingATime = 0
        for (row in rows) {
            val date = checkIns.dates[row]
            val total = dayTotal(checkIns.days[row].map { it.moment }, today, isOpen = date == openDay, date)
            if (total == null) {
                daysMissingATime++
                continue
            }
            time += total
            if (date.isBefore(today) && date != openDay) {
                timeOfDaysOver += total
                daysOver++
            }
        }
        val last = period.lastDay(first)
        return PeriodTotal(
            first,
            last,
            time,
            daysMissingATime,
            daysOver,
            average = if (daysOver == 0) null else timeOfDaysOver.dividedBy(daysOver.toLong()),
            isCurrent = today in first..last,
        )
    }

    companion object {

        /**
         * The day that a week begins on where the phone is set to be: Sunday in the US, Monday in most of
         * Europe. Or the one that the user has picked in Android's settings, which has that from
         * version 14.
         */
        @JvmStatic
        fun weekStart(locale: Locale): DayOfWeek {
            val sundayIsOne = Calendar.getInstance(ULocale.forLocale(locale)).firstDayOfWeek
            return DayOfWeek.SUNDAY.plus(sundayIsOne - 1L)
        }
    }
}
