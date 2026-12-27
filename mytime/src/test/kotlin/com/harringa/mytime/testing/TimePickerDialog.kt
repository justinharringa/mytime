package com.harringa.mytime.testing

import android.app.Dialog
import android.os.Looper
import android.view.ViewConfiguration
import android.view.Window
import androidx.activity.ComponentDialog
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import com.harringa.mytime.ui.TestTags
import java.time.Duration
import java.time.LocalTime
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

// What Material's time picker calls its parts for TalkBack
private const val HOUR_FIELD = "for hour"
private const val MINUTE_FIELD = "for minutes"
private const val HOUR = "Select hour"
private const val MINUTE = "Select minutes"
private const val TO_TYPING = "Switch to text input mode"
private const val TO_THE_DIAL = "Switch to clock mode"

// Longer than Material shows the hour that was set before the dial goes on to the minutes
private const val TO_THE_MINUTES_MILLIS = 500L

private val isAnything = SemanticsMatcher("is anything") { true }

// The time above the dial is called the same, and is inside the radio button that selects it
private val isANumberOnTheDial = SemanticsMatcher("is a number on the dial") { node ->
    val called = node.config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull().orEmpty()
    called.matches(Regex("""\d+ (o'clock|minutes)""")) &&
        node.parent?.config?.getOrNull(SemanticsProperties.Role) != Role.RadioButton
}

private val isRadioButton = SemanticsMatcher("is a radio button") {
    it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton
}

/** Waits as long as someone does who reads what has opened, or closed, before the next tap. */
internal fun letADoubleTapPass() = shadowOf(Looper.getMainLooper())
    .idleFor(Duration.ofMillis(ViewConfiguration.getDoubleTapTimeout().toLong()))

/** The button with the time that Check In would save, which opens the time picker. */
fun Screen.timeButton(): Node = button(tagged(TestTags.CHECK_IN_TIME).text())

/**
 * Taps the time of the check-in, and returns the time picker that opens, once it takes taps. Not
 * as the second tap of a double tap, right after a check-in say.
 */
fun Screen.openTimePicker(): TimePickerDialog {
    letADoubleTapPass()
    timeButton().click()
    letADoubleTapPass()
    return checkNotNull(timePicker()) { "no time picker opened" }
}

/** The time picker, or null while none is open. */
fun Screen.timePicker(): TimePickerDialog? {
    settle()
    val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing } ?: return null
    return TimePickerDialog(this, dialog).takeIf { it.isATimePicker() }?.also { pickers += dialog }
}

/** Material's time picker, as a dial or as two fields to type in. */
class TimePickerDialog internal constructor(private val screen: Screen, private val dialog: Dialog) {

    internal fun isATimePicker(): Boolean =
        screen.all(hasContentDescription(HOUR) or hasContentDescription(HOUR_FIELD)).isNotEmpty()

    fun isShowing(): Boolean = dialog.isShowing

    /** The window it is in, which is not the one of the screen under it. */
    fun window(): Window = checkNotNull(dialog.window)

    /** Whether it is the dial; if not, it is the two fields. */
    fun showsTheDial(): Boolean = screen.all(hasSetTextAction()).isEmpty()

    /** Whether there is a button that goes from the dial to the fields, or back. */
    fun canSwitch(): Boolean =
        screen.all(hasContentDescription(TO_TYPING) or hasContentDescription(TO_THE_DIAL)).isNotEmpty()

    fun switchToTyping() = screen.icon(TO_TYPING).click()

    fun switchToTheDial() = screen.icon(TO_THE_DIAL).click()

    /** Types [digits] over the hour that is in its field. */
    fun typeHour(digits: String) = type(HOUR, HOUR_FIELD, digits)

    /** Types [digits] over the minute that is in its field. */
    fun typeMinute(digits: String) = type(MINUTE, MINUTE_FIELD, digits)

    private fun type(selector: String, field: String, digits: String) {
        // Only the one of the two that is being set is a field to type in. The other is a
        // button that makes it one.
        val other = screen.all(hasContentDescription(selector) and isRadioButton)
        if (other.isNotEmpty()) {
            screen.clickable(hasContentDescription(selector) and isRadioButton).click()
        }
        screen.one(hasContentDescription(field) and hasSetTextAction()).type(digits)
    }

    /** What is in the field for the hour. */
    fun hourField(): Node = screen.one(hasContentDescription(HOUR_FIELD) and hasSetTextAction())

    /** What is in the field for the minute. */
    fun minuteField(): Node = screen.one(hasContentDescription(MINUTE_FIELD) and hasSetTextAction())

    /**
     * Taps a number on the dial, as TalkBack calls it: "10 o'clock", "30 minutes". A moment after
     * an hour, the dial goes on to the minutes by itself, and this waits for that.
     */
    fun tapOnTheDial(number: String) {
        screen.clickable(hasContentDescription(number) and hasClickAction() and !isRadioButton).click()
        screen.advanceBy(TO_THE_MINUTES_MILLIS)
        screen.settle()
    }

    /** Taps the hour above the dial, for the dial to set that. */
    fun toTheHours() = screen.clickable(hasContentDescription(HOUR) and isRadioButton).click()

    /** Taps "AM" or "PM", which a 24-hour clock does not have. */
    fun tapPeriod(period: String) = screen.button(period).click()

    /** Whether it asks for AM or PM. */
    fun has12Hours(): Boolean = screen.texts().any { it.text() == "PM" }

    /** Sets it to this time, by typing. */
    fun set(hour: Int, minute: Int) {
        if (showsTheDial()) {
            switchToTyping()
        }
        if (has12Hours()) {
            tapPeriod(if (hour < 12) "AM" else "PM")
            typeHour("%02d".format((hour + 11) % 12 + 1))
        } else {
            typeHour("%02d".format(hour))
        }
        typeMinute("%02d".format(minute))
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
        check(isShowing()) { "the time picker is not showing any more" }
        (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        screen.settle()
    }

    /** Whether a tap beside it closes it. */
    fun goesOnATapBeside(): Boolean = shadowOf(dialog).isCancelableOnTouchOutside

    /** Every text in it. */
    fun texts(): List<Node> = screen.texts().filter { it.isInADialog() }

    /** Everything in it that can be tapped. */
    fun buttons(): List<Node> = screen.all(hasClickAction()).filter { it.isInADialog() }

    /** Everything in it, the numbers on the dial and what is only there to hold others too. */
    fun parts(): List<Node> = screen.all(isAnything).filter { it.isInADialog() }

    /** The numbers on the dial, each called what TalkBack calls it. */
    fun numbersOnTheDial(): List<Node> = screen.all(isANumberOnTheDial)
}

/** Picks this time: opens the picker, types the time and taps OK. */
fun Screen.pickTime(hour: Int, minute: Int) {
    openTimePicker().run {
        set(hour, minute)
        ok()
    }
}

/** The time under the list, which is the one Check In would save. */
fun Screen.checkInTime(): LocalTime = parseShownTime(tagged(TestTags.CHECK_IN_TIME).text())

// "9:05 AM" or "21:05". Some versions of Android put a space there that is not the usual one.
private fun parseShownTime(shown: String): LocalTime {
    val match = checkNotNull(Regex("""(\d{1,2}):(\d{2})(?:\s(AM|PM))?""").matchEntire(shown.replace('\u202f', ' '))) {
        "not a time: \"$shown\""
    }
    val (hour, minute, period) = match.destructured
    return when (period) {
        "AM" -> LocalTime.of(hour.toInt() % 12, minute.toInt())
        "PM" -> LocalTime.of(hour.toInt() % 12 + 12, minute.toInt())
        else -> LocalTime.of(hour.toInt(), minute.toInt())
    }
}

/** The three things there are to pick from under the list, in the order they are in there. */
fun Screen.options(): List<Node> = tagged(TestTags.CHECK_IN_OPTIONS).clickables()

/** What the one of the [options] that is picked says, or null while the user has set another time. */
fun Screen.optionPicked(): String? = options().filter { it.isSelected() }.also { check(it.size <= 1) }.firstOrNull()?.text()
