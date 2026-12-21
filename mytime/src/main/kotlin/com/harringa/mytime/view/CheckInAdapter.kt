package com.harringa.mytime.view

import android.content.Context
import android.graphics.Color
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.TtsSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import com.harringa.mytime.R
import com.harringa.mytime.math.TimeCalculator
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * One row per day: its date, its check-in times and their total.
 *
 * @param checkInsByDate each day's check-ins, in any order. The rows follow the map's order, and
 * a day without check-ins gets no row.
 */
class CheckInAdapter(
    private val context: Context,
    checkInsByDate: Map<LocalDate, List<LocalDateTime>>,
) : BaseAdapter() {

    // Each row's check-ins, earliest first
    private val days: List<List<LocalDateTime>> =
        checkInsByDate.values.filter { it.isNotEmpty() }.map { it.sorted() }

    // Holds a row's views, so a recycled row does not look them up again
    private class ViewHolder(row: View) {
        val checkInDate: TextView = row.findViewById(R.id.checkInDate)
        val checkInTimes: TextView = row.findViewById(R.id.checkInTimes)
        val dateTotal: TextView = row.findViewById(R.id.dateTotal)
    }

    override fun getCount(): Int = days.size

    override fun getItem(position: Int): List<LocalDateTime> = days[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = convertView
            ?: LayoutInflater.from(context).inflate(R.layout.check_in_list, parent, false)
                .also { it.tag = ViewHolder(it) }
        val holder = row.tag as ViewHolder

        val dateTimes = getItem(position)
        val firstDateTime = dateTimes.first()

        holder.checkInDate.text = firstDateTime.format(DATE_FORMATTER)
        holder.checkInTimes.text = dateTimes.joinToString("  ") { it.format(TIME_FORMATTER) }

        val startOfDay = LocalDate.now().atStartOfDay()
        val endOfDay = startOfDay.plusDays(1)
        val missingCheckIn =
            (firstDateTime.isBefore(startOfDay) || firstDateTime.isAfter(endOfDay)) &&
                TimeCalculator.hasAnInstantWithoutAPair(dateTimes)
        if (missingCheckIn) {
            holder.dateTotal.setTextColor(Color.RED)
            holder.dateTotal.setText(R.string.missingCheckInText)
            row.contentDescription = describeDay(dateTimes, null)
        } else {
            val totalTime = TimeCalculator.totalTime(dateTimes)
            val totalHours = totalTime.toHours()
            holder.dateTotal.setTextColor(
                if (totalHours >= 8) context.getColor(R.color.forest_green) else Color.RED,
            )
            holder.dateTotal.text =
                String.format(Locale.ENGLISH, "%02dh %02dm", totalHours, totalTime.toMinutes() % 60)
            row.contentDescription = describeDay(dateTimes, totalTime)
        }

        return row
    }

    /**
     * What TalkBack reads for a day: the row speaks as one unit (its TextViews are not
     * important for accessibility), because the visible text does not read aloud well:
     * "01/05/26", "08h 30m", "09:00  17:30". The date is spelled out, the total uses words,
     * and each time carries a [TtsSpan] so it is read as a time of day.
     *
     * @param totalTime the day's total, or null when the day is missing a check-in
     */
    private fun describeDay(dateTimes: List<LocalDateTime>, totalTime: Duration?): CharSequence {
        val resources = context.resources
        val locale = resources.configuration.locales[0]
        val date = dateTimes.first().toLocalDate()
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))

        val times = SpannableStringBuilder()
        for (dateTime in dateTimes) {
            if (times.isNotEmpty()) {
                times.append(", ")
            }
            val time = SpannableString(dateTime.format(TIME_FORMATTER))
            if (dateTimes.size <= MOST_SPOKEN_TIMES) {
                time.setSpan(
                    TtsSpan.TimeBuilder(dateTime.hour, dateTime.minute).build(),
                    0,
                    time.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            times.append(time)
        }

        if (totalTime == null) {
            return TextUtils.expandTemplate(
                resources.getText(R.string.dayMissingCheckInDescription), date, times,
            )
        }
        return TextUtils.expandTemplate(
            resources.getText(R.string.dayDescription), date, describeDuration(totalTime), times,
        )
    }

    private fun describeDuration(duration: Duration): String {
        val resources = context.resources
        val hours = duration.toHours().toInt()
        val minutes = (duration.toMinutes() % 60).toInt()
        val hoursText = resources.getQuantityString(R.plurals.durationHours, hours, hours)
        val minutesText = resources.getQuantityString(R.plurals.durationMinutes, minutes, minutes)
        return when {
            hours == 0 -> minutesText
            minutes == 0 -> hoursText
            else -> TextUtils.expandTemplate(
                resources.getText(R.string.durationHoursAndMinutes), hoursText, minutesText,
            ).toString()
        }
    }

    private companion object {
        /**
         * The most check-ins a day may have for each time to carry a [TtsSpan]. The description
         * goes to TalkBack in one message of limited size, and a span is many times the size of
         * its text. An imported file can hold thousands for one day, and a row too large to
         * send could not be read at all. Without spans, the times are read as plain text.
         */
        const val MOST_SPOKEN_TIMES = 200

        val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd/yy")
        val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
