package com.harringa.mytime.testing

import android.app.Dialog
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentDialog
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import com.harringa.mytime.testing.Screen.Companion.isASheet
import com.harringa.mytime.ui.TestTags
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField

/** Taps the day [date] of the list, written as 01/05/26, and returns its sheet once it takes taps. */
fun Screen.openDay(date: String): DaySheetOnScreen {
    letADoubleTapPass()
    row(date).click()
    letADoubleTapPass()
    settle()
    return checkNotNull(daySheet()) { "no sheet opened" }
}

/** The sheet of a day, or null while none is open. */
fun Screen.daySheet(): DaySheetOnScreen? {
    settle()
    val dialog = ShadowDialog.getShownDialogs().lastOrNull { it.isASheet() }?.takeIf { it.isShowing } ?: return null
    return DaySheetOnScreen(this, dialog)
}

/** The sheet of a day: its times, what is changed about them, and its buttons. */
class DaySheetOnScreen internal constructor(private val screen: Screen, private val dialog: Dialog) {

    fun isShowing(): Boolean = dialog.isShowing

    /** The day and its total, as TalkBack reads them. */
    fun title(): String = checkNotNull(titleNode().contentDescription())

    fun titleNode(): Node = screen.tagged(TestTags.SHEET_TITLE)

    /** Each time as TalkBack reads it, from the top down: "In, 8:58 AM", "Out, 5:15 PM, was 5:45 PM". */
    fun times(): List<String> = screen.descriptionsOf(TestTags.SHEET_TIME)

    /** The row of the time that [times] has as [spoken]. */
    fun time(spoken: String): Node =
        screen.clickable(hasTestTag(TestTags.SHEET_TIME) and hasContentDescription(spoken))

    /** The button beside a time that TalkBack calls [description]: "Delete 8:58 AM". */
    fun icon(description: String): Node = screen.clickable(hasContentDescription(description) and hasClickAction())

    /** What the buttons beside the times are called, from the top down. */
    fun icons(): List<String> = screen.descriptionsOf(TestTags.SHEET_TIME_ACTION)

    fun button(label: String): Node = screen.clickable(hasText(label) and hasClickAction() and Screen.isInTheSheet)

    fun has(label: String): Boolean = screen.all(hasText(label) and Screen.isInTheSheet).isNotEmpty()

    /** The line over its buttons, or an empty one. */
    fun status(): String = statusNode().text()

    fun statusNode(): Node = screen.tagged(TestTags.SHEET_STATUS)

    /** Taps it, and leaves it time to be no more than one tap. */
    fun tap(label: String) {
        if (label.startsWith("Add")) {
            scrollToButton(label)
        }
        button(label).tap()
    }

    fun tapTime(spoken: String) {
        bringIntoView(hasTestTag(TestTags.SHEET_TIME) and hasContentDescription(spoken))
        time(spoken).tap()
    }

    fun tapIcon(description: String) {
        bringIntoView(hasContentDescription(description) and hasClickAction())
        icon(description).tap()
    }

    /** For one that scrolls with the times. */
    fun scrollToButton(label: String) = bringIntoView(hasText(label) and hasClickAction())

    // As a finger that scrolls to it
    private fun bringIntoView(what: SemanticsMatcher) = screen.scrollTo(TestTags.SHEET_LIST, what)

    private fun Node.tap() {
        click()
        letADoubleTapPass()
        screen.settle()
    }

    /** Presses Back. */
    fun back() {
        check(isShowing()) { "the sheet is not showing any more" }
        (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        // Once it is down, a tap has to wait again
        screen.settle()
        letADoubleTapPass()
        screen.settle()
    }

    /** Presses Escape on a keyboard. */
    fun escape() {
        escape(KeyEvent.ACTION_DOWN, 0)
        endOfEscape()
    }

    /** What is left of a press of Escape, held a while, that has closed what was over it. */
    fun endOfEscape() {
        escape(KeyEvent.ACTION_DOWN, 1)
        escape(KeyEvent.ACTION_UP, 0)
    }

    private fun escape(action: Int, repeat: Int) {
        val now = SystemClock.uptimeMillis()
        val event = KeyEvent(now, now, action, KeyEvent.KEYCODE_ESCAPE, repeat)
        val window = checkNotNull(dialog)
        // As Android does before a window gets a key, or who listens for what no view wants hears of none
        val root = callInstanceMethod<Any?>(checkNotNull(window.window).decorView, "getViewRootImpl")
            ?: return // it has closed, and hears of no more
        val unhandled = getField<Any>(root, "mUnhandledKeyManager")
        callInstanceMethod<Unit>(unhandled, "preDispatch", from(KeyEvent::class.java, event))
        if (!callInstanceMethod<Boolean>(unhandled, "preViewDispatch", from(KeyEvent::class.java, event))) {
            window.dispatchKeyEvent(event)
        }
        screen.settle()
    }

    /** What the time picker over it would set is [hour]:[minute]. */
    fun pick(hour: Int, minute: Int) = checkNotNull(screen.timePicker()) { "no time picker opened" }.run {
        set(hour, minute)
        ok()
    }

    fun addATime(hour: Int, minute: Int) {
        tap("Add a time")
        pick(hour, minute)
    }

    fun addABreak(fromHour: Int, fromMinute: Int, toHour: Int, toMinute: Int) {
        tap("Add a break")
        pick(fromHour, fromMinute)
        pick(toHour, toMinute)
    }
}
