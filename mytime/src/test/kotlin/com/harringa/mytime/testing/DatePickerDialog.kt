package com.harringa.mytime.testing

import android.app.Dialog
import android.view.Window
import androidx.activity.ComponentDialog
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import com.harringa.mytime.ui.TestTags
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.robolectric.shadows.ShadowDialog

// What Material's date picker calls its parts for TalkBack
private const val TO_TYPING = "Switch to text input mode"
private const val TO_THE_CALENDAR = "Switch to calendar input mode"
private const val EARLIER = "Change to previous month"
private const val LATER = "Change to next month"

private val isTheNameOfAList = hasTestTag(TestTags.LIST_NAME) or hasTestTag(TestTags.FIRST_LIST_NAME)

/** The button with the day that Check In would save the check-in for, which opens the date picker. */
fun Screen.dayButton(): Node = tagged(TestTags.DAY_BUTTON)

/** Taps the day of the check-in, and returns the date picker, once it takes taps. As [openTimePicker]. */
fun Screen.openDatePicker(): DatePickerDialog {
    letADoubleTapPass()
    dayButton().click()
    letADoubleTapPass()
    return checkNotNull(datePicker()) { "no date picker opened" }
}

/** Picks this day for the time that has been set, by typing. */
fun Screen.pickDay(day: LocalDate) = openDatePicker().run {
    set(day)
    ok()
}

/** The date picker, or null while none is open. */
fun Screen.datePicker(): DatePickerDialog? {
    settle()
    val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing } ?: return null
    // The other fields to type in are those of the time picker, and the names of lists, which a
    // dialog can be in front of
    val isOne = all(hasContentDescription(LATER)).isNotEmpty() ||
        (timePicker() == null && all(hasSetTextAction() and !isTheNameOfAList).isNotEmpty())
    return if (isOne) DatePickerDialog(this, dialog).also { pickers += dialog } else null
}

/** Material's date picker, as a calendar or as a field to type in. */
class DatePickerDialog internal constructor(private val screen: Screen, private val dialog: Dialog) {

    fun isShowing(): Boolean = dialog.isShowing

    /** The window it is in, which is not the one of the screen under it. */
    fun window(): Window = checkNotNull(dialog.window)

    /** Whether it is the calendar; if not, it is the field. */
    fun showsTheCalendar(): Boolean = screen.all(hasSetTextAction()).isEmpty()

    fun canSwitch(): Boolean =
        screen.all(hasContentDescription(TO_TYPING) or hasContentDescription(TO_THE_CALENDAR)).isNotEmpty()

    fun switchToTyping() = screen.icon(TO_TYPING).click()

    fun switchToTheCalendar() = screen.icon(TO_THE_CALENDAR).click()

    fun toTheMonthBefore() = screen.icon(EARLIER).click()

    fun laterMonth(): Node = screen.icon(LATER)

    /** [day] in the calendar, which has to be in the month that is shown. */
    fun day(day: LocalDate): Node =
        screen.clickable(hasText(day.format(IN_FULL), substring = true) and hasClickAction())

    /** The field that the date is typed in. */
    fun field(): Node = screen.one(hasSetTextAction())

    /** Sets it to [day], by typing. */
    fun set(day: LocalDate) {
        if (showsTheCalendar()) {
            switchToTyping()
        }
        field().type(day.format(AS_TYPED))
    }

    fun okButton(): Node = screen.button("OK")

    fun cancelButton(): Node = screen.button("Cancel")

    /** Taps OK, and leaves it time to be no more than one tap. */
    fun ok() {
        okButton().click()
        letADoubleTapPass()
        screen.settle()
    }

    /** Taps Cancel, and leaves it time to be no more than one tap. */
    fun cancel() {
        cancelButton().click()
        letADoubleTapPass()
        screen.settle()
    }

    /** Presses Back. */
    fun back() {
        check(isShowing()) { "the date picker is not showing any more" }
        (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        screen.settle()
    }

    /** Every text in it. */
    fun texts(): List<Node> = screen.texts().filter { it.isInADialog() }

    private companion object {
        val IN_FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US)
        val AS_TYPED: DateTimeFormatter = DateTimeFormatter.ofPattern("MMddyyyy", Locale.US)
    }
}
