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
import java.util.Locale

/**
 * One row per day: its date, its check-in times and their total.
 *
 * @param checkInsByDate each day's check-ins, in any order. The rows follow the map's order, and
 * a day without check-ins gets no row.
 * @param onDelete called when the user asks, by the action a row offers accessibility services
 * ([CheckInRow]), to delete a check-in of that row's day. Without it, the rows offer no such
 * action.
 */
class CheckInAdapter @JvmOverloads constructor(
    private val context: Context,
    checkInsByDate: Map<LocalDate, List<ListedCheckIn>>,
    private val onDelete: OnDelete? = null,
) : BaseAdapter() {

    /** Asked to delete one of the check-ins of [day], which are a row's, earliest first. */
    fun interface OnDelete {
        fun from(day: List<ListedCheckIn>)
    }

    private var days: List<List<ListedCheckIn>> = rowsOf(checkInsByDate)

    /**
     * Shows [checkInsByDate] in place of what the rows showed. Unlike a new adapter, this
     * leaves the list scrolled to where it is, and TalkBack on the row it was reading.
     */
    fun show(checkInsByDate: Map<LocalDate, List<ListedCheckIn>>) {
        days = rowsOf(checkInsByDate)
        notifyDataSetChanged()
    }

    // Each row's check-ins, earliest first. Those at the same time in the order they were saved
    // (their rows in the database only ever count up), so they are in the same places every
    // time the list is loaded.
    private fun rowsOf(checkInsByDate: Map<LocalDate, List<ListedCheckIn>>): List<List<ListedCheckIn>> =
        checkInsByDate.values.filter { it.isNotEmpty() }
            .map { day -> day.sortedWith(compareBy(ListedCheckIn::dateTime, ListedCheckIn::id)) }

    // Holds a row's views, so a recycled row does not look them up again
    private class ViewHolder(row: View) {
        val checkInDate: TextView = row.findViewById(R.id.checkInDate)
        val checkInTimes: TextView = row.findViewById(R.id.checkInTimes)
        val dateTotal: TextView = row.findViewById(R.id.dateTotal)
    }

    override fun getCount(): Int = days.size

    override fun getItem(position: Int): List<ListedCheckIn> = days[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = convertView
            ?: LayoutInflater.from(context).inflate(R.layout.check_in_list, parent, false)
                .also { it.tag = ViewHolder(it) }
        val holder = row.tag as ViewHolder

        val day = getItem(position)
        // A recycled row keeps nothing of the day it showed before
        (row as CheckInRow).onDelete = onDelete?.let { { it.from(day) } }

        val dateTimes = day.map { it.dateTime }
        val firstDateTime = dateTimes.first()

        holder.checkInDate.text = firstDateTime.format(DATE_FORMATTER)
        holder.checkInTimes.text = dateTimes.joinToString("  ") { it.listedTime() }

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
        val date = dateTimes.first().fullDate(resources)

        val times = SpannableStringBuilder()
        for (dateTime in dateTimes) {
            if (times.isNotEmpty()) {
                times.append(", ")
            }
            val time = SpannableString(dateTime.listedTime())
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
    }
}
