package com.harringa.mytime.ui

import android.os.Bundle
import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID

private const val ID = "id"
private const val SELECTED = "selected"
private const val MONTH = "month"
private const val TYPED = "typed"
private const val LAST = "last"

// Nobody has a check-in from before, unless a file that was imported says so
private const val FIRST_YEAR = 2000

/**
 * The date picker for the day of a check-in while it is open, with the day that is
 * selected in it.
 */
class OtherDay private constructor(
    /** Which one it is, also after a rotation: as [CustomTime.id]. */
    internal val id: String,
    // The last one that can be picked
    private val last: LocalDate,
    internal val state: DatePickerState,
) {

    private val openedAt = SystemClock.uptimeMillis()

    /** As [CustomTime.tooSoonToAnswer]. */
    internal fun tooSoonToAnswer(wentDownAt: Long): Boolean =
        wentDownAt - openedAt < ViewConfiguration.getDoubleTapTimeout()

    /** The day that is selected, or null while what is typed is none that can be picked. */
    val selected: LocalDate? get() = state.selectedDateMillis?.toDay()?.takeUnless { it > last }

    /** What [fromSaved] opens the same picker from. */
    fun toSaved() = Bundle().apply {
        putString(ID, id)
        state.selectedDateMillis?.let { putLong(SELECTED, it) }
        putLong(MONTH, state.displayedMonthMillis)
        putBoolean(TYPED, state.displayMode == DisplayMode.Input)
        putString(LAST, last.toString())
    }

    companion object {
        /** Opens on the day [shown], when it is [today], for someone who writes dates as in [locale]. */
        fun of(shown: LocalDate, today: LocalDate, locale: Locale): OtherDay {
            // Tomorrow is for a check-in around midnight. It is of what happens, and not a plan.
            val last = maxOf(shown, today.plusDays(1))
            return of(
                id = UUID.randomUUID().toString(),
                selected = shown.toMillis(),
                month = shown.toMillis(),
                typed = false,
                last,
                locale,
            )
        }

        fun fromSaved(saved: Bundle, locale: Locale): OtherDay = of(
            id = checkNotNull(saved.getString(ID)),
            selected = if (saved.containsKey(SELECTED)) saved.getLong(SELECTED) else null,
            month = saved.getLong(MONTH),
            typed = saved.getBoolean(TYPED),
            last = LocalDate.parse(saved.getString(LAST)),
            locale,
        )

        private fun of(
            id: String,
            selected: Long?,
            month: Long,
            typed: Boolean,
            last: LocalDate,
            locale: Locale,
        ): OtherDay {
            val firstYear = minOf(FIRST_YEAR, month.toDay().year, selected?.toDay()?.year ?: FIRST_YEAR)
            return OtherDay(
                id,
                last,
                DatePickerState(
                    locale = locale,
                    initialSelectedDateMillis = selected,
                    initialDisplayedMonthMillis = month,
                    yearRange = firstYear..last.year,
                    initialDisplayMode = if (typed) DisplayMode.Input else DisplayMode.Picker,
                    selectableDates = object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.toDay() <= last
                    },
                ),
            )
        }

        // Material's date picker has a day as the moment that it begins in UTC
        private fun LocalDate.toMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        private fun Long.toDay(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
    }
}

/**
 * The dialog of [other]: a calendar, or a field to type the date in, where the user would rather
 * or the screen is too small for the calendar.
 *
 * @param onPick called with the day that is selected when the user confirms it
 * @param onClose called when the user closes it without: with Cancel or with Back
 */
@Composable
internal fun OtherDayDialog(other: OtherDay, onPick: (LocalDate) -> Unit, onClose: () -> Unit) {
    val room = roomForADialog()
    val calendarFits = room.width >= Calendar.width && room.height >= Calendar.height
    // What the user would rather is kept for when the calendar fits again: after a rotation
    val state = remember(other, calendarFits) {
        if (calendarFits) other.state else TypedOnly(other.state)
    }
    val buttonsBesideTheField = !calendarFits && room.isLowButWide()
    val cancel = @Composable {
        TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) }
    }
    val ok = @Composable {
        TextButton(onClick = { other.selected?.let(onPick) }, enabled = other.selected != null) {
            Text(stringResource(android.R.string.ok))
        }
    }
    BasicAlertDialog(
        onDismissRequest = onClose,
        // As the time picker: see there
        modifier = Modifier
            .ignoringTouchesThatBeginWhile(other::tooSoonToAnswer)
            .inTheRoomAboveTheKeyboard(scrolls = true),
        properties = FullScreenWindow,
    ) {
        Surface(
            shape = DatePickerDefaults.shape,
            color = DatePickerDefaults.colors().containerColor,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.widthIn(max = Calendar.width), horizontalAlignment = Alignment.End) {
                    // One call for both: each would have what is typed of its own, and a date that is
                    // half typed would be gone after a rotation. Where the calendar does not fit, it is
                    // only the field, for what the keyboard leaves of a small screen.
                    val title = @Composable {
                        DatePickerDefaults.DatePickerTitle(state.displayMode, Modifier.padding(TitlePadding))
                    }
                    val formatter = remember { DatePickerDefaults.dateFormatter() }
                    val headline = @Composable {
                        DatePickerDefaults.DatePickerHeadline(
                            state.selectedDateMillis, state.displayMode, formatter, Modifier.padding(HeadlinePadding),
                        )
                    }
                    DatePicker(
                        state,
                        if (calendarFits) Modifier else Modifier.padding(top = 16.dp),
                        formatter,
                        title = title.takeIf { calendarFits },
                        headline = headline.takeIf { calendarFits },
                        showModeToggle = calendarFits,
                    )
                    if (!buttonsBesideTheField) {
                        Row(Modifier.padding(end = 6.dp, bottom = 8.dp)) {
                            cancel()
                            ok()
                        }
                    }
                }
                if (buttonsBesideTheField) {
                    Column(Modifier.padding(end = 6.dp), horizontalAlignment = Alignment.End) {
                        ok()
                        cancel()
                    }
                }
            }
        }
    }
}

// What Material's calendar takes, with the month that has the most weeks and the buttons under it
private val Calendar = DpSize(360.dp, 568.dp)

// Those that Material's picker has
private val TitlePadding = PaddingValues(start = 24.dp, top = 16.dp, end = 12.dp)
private val HeadlinePadding = PaddingValues(start = 24.dp, end = 12.dp, bottom = 12.dp)

private class TypedOnly(state: DatePickerState) : DatePickerState by state {
    override var displayMode: DisplayMode
        get() = DisplayMode.Input
        set(_) = Unit
}
