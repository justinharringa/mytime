package com.harringa.mytime.testing

import android.app.Dialog
import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentDialog
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.harringa.mytime.MyTimeMainActivity
import com.harringa.mytime.ui.TestTags
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import java.io.File

// Longer than a keyboard waits before it repeats a key that is held down
private const val HOLD_MILLIS = 700L

private val HasAPlace = SemanticsMatcher("has a place on the screen") { it.layoutInfo.isPlaced }

private fun String.withPlainSpaces() = replace(Regex("[\u00a0\u202f]"), " ").replace("\u2060", "")

private val WITH_THE_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
private val WITH_THE_WEEKDAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

/**
 * What the screens show, as Compose describes it to a test and to TalkBack, and the taps a user
 * makes on them. A rule: while it applies, Compose draws its frames when the test looks.
 *
 * The screens are those of the activities that are resumed, which the test starts itself
 * (ActivityScenario, or Robolectric's ActivityController).
 *
 * For the tests in Java, which cannot call Compose's own test functions.
 */
class Screen : TestRule {

    private val compose: ComposeTestRule = createEmptyComposeRule()

    override fun apply(base: Statement, description: Description): Statement =
        compose.apply(base, description)

    /**
     * The user has a keyboard or a D-pad and no finger on the screen: the next screen to open
     * gives something the focus, as a device does once a key has been pressed. For this test.
     */
    fun isUsedWithAKeyboard() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    /** The one part with [tag] (see [TestTags]). */
    fun tagged(tag: String): Node = one(hasTestTag(tag))

    /** Every part with [tag] that is composed, from the top of the screen down. */
    fun allTagged(tag: String): List<Node> = all(hasTestTag(tag))

    /**
     * The one thing to tap that has [label] as its text: a button, or an item of the menu. Not one in
     * the sheet of a day, which is [daySheet]'s.
     */
    fun button(label: String): Node =
        Node(this, compose.onNode(hasText(label) and hasClickAction() and !isInTheSheet))

    /** The one thing to tap that has no text, and [description] in its place for TalkBack. */
    fun icon(description: String): Node =
        Node(this, compose.onNode(hasContentDescription(description) and hasClickAction()))

    /** Every text there is, on every screen and in every menu and message that is open. */
    fun texts(): List<Node> = all(isText)

    /** Whether one of them is [text]. Looks once, for a test that waits for one while others go. */
    fun shows(text: String): Boolean = compose.onAllNodes(hasText(text) and HasAPlace, useUnmergedTree = true)
        .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    /** The button that saves a check-in, whichever of its words is on it. */
    fun checkInButton(): Node = tagged(TestTags.CHECK_IN_BUTTON)

    /** What is on it, first line: "Check In", "Check Out", "Saved" or "Already saved". */
    fun checkInAction(): String = checkInButton().text().lines().first()

    /**
     * Whether the last check-in is saved, and the list read after it: the button offers the next
     * one, or says that this minute has one.
     */
    fun isReadyForTheNext(): Boolean = checkInButton().isEnabled() || "aved" in checkInAction()

    /** What it saves, as it says itself: "Today, 5:22 PM". */
    fun checkInWhen(): String = tagged(TestTags.CHECK_IN_WHEN).text().withPlainSpaces()

    /** The line that says how things are, or how they would be. Null while there is none. */
    fun status(): String? = allTagged(TestTags.STATUS).singleOrNull()?.text()?.withPlainSpaces()

    // Some versions of Android put a space before AM and PM that is not the usual one

    /** What is said after a check-in, beside Undo, or null while nothing is. */
    fun saidOfTheCheckIn(): Node? =
        if (all(hasText("Undo")).isEmpty()) null else tagged(TestTags.STATUS)

    /** Every part that is marked as a heading. */
    fun headings(): List<Node> = all(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

    internal fun one(matcher: SemanticsMatcher): Node =
        Node(this, compose.onNode(matcher, useUnmergedTree = true))

    /** What takes the taps: a button is one with what is on it. */
    internal fun clickable(matcher: SemanticsMatcher): Node = Node(this, compose.onNode(matcher))

    internal fun all(matcher: SemanticsMatcher): List<Node> {
        // A list keeps a row that has scrolled out of view for a while, without a place on the
        // screen: it is not shown, and TalkBack is not told of it
        val found = compose.onAllNodes(matcher and HasAPlace, useUnmergedTree = true)
        return List(found.fetchSemanticsNodes(atLeastOneRootRequired = false).size) {
            Node(this, found[it])
        }
    }

    /** The rows of the main screen's list that are composed, or -1 before the list is there. */
    fun rowCount(): Int =
        if (allTagged(TestTags.CHECK_IN_LIST).isEmpty()) -1 else allTagged(TestTags.DAY).size

    /**
     * The list as the main screen last read it from the database, or null before it has:
     * another object each time. For a test that waits for the list to be read again.
     */
    fun listReadBy(activity: MyTimeMainActivity): Any? = activity.checkIns

    /**
     * The row of the main screen's list for the day [date], which the tests write as 01/05/26,
     * whatever the list has for it: see [dayShownAs].
     */
    fun row(date: String): Node = rowOrNull(date) ?: error("no row for $date is on the screen")

    /** As [row], or null while the list shows no such row. */
    fun rowOrNull(date: String): Node? =
        allTagged(TestTags.DAY).firstOrNull { dayShownAs(it.tagged(TestTags.DAY_DATE).single().text()) == date }

    /**
     * The day that the list means, written as 01/05/26: "Today", "Mon, Jan 5" for one of the last
     * six months or of tomorrow, and "Jan 5, 2026" for one before that. In American English only.
     */
    private fun dayShownAs(shown: String): String {
        val today = LocalDate.now()
        val day = when {
            shown == "Today" -> today
            shown.first().isLetter() && shown[3] == ' ' -> LocalDate.parse(shown, WITH_THE_YEAR)
            else -> (today.year - 1..today.year + 1)
                .map { LocalDate.parse("${shown.substringAfter(", ")}, $it", WITH_THE_YEAR) }
                .single { it.isAfter(today.minusMonths(6)) && !it.isAfter(today.plusMonths(6)) }
                .also { check(it.format(WITH_THE_WEEKDAY) == shown) { "$shown is not a $it" } }
        }
        return day.format(DateTimeFormatter.ofPattern("MM/dd/yy"))
    }

    /**
     * The days of the rows that are on the screen, from the top down. All read in one look, so
     * also while the list is changing.
     */
    fun shownDates(): List<String> =
        compose.onAllNodes(hasTestTag(TestTags.DAY_DATE) and HasAPlace, useUnmergedTree = true)
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
            .map { date -> dayShownAs(date.config[SemanticsProperties.Text].joinToString("\n") { it.text }) }

    /**
     * What TalkBack reads for each part with [tag], from the top down. All read in one look, so also while
     * they are changing.
     */
    internal fun descriptionsOf(tag: String): List<String> {
        settle()
        return compose.onAllNodes(hasTestTag(tag) and HasAPlace)
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
            .map { it.config[SemanticsProperties.ContentDescription].joinToString("\n") }
    }

    /** Scrolls the list with [tag] until [what] is on the screen. */
    internal fun scrollTo(tag: String, what: SemanticsMatcher) {
        compose.onNode(hasTestTag(tag)).performScrollToNode(what)
        compose.onNode(what).performScrollTo()
        settle()
    }

    /** The days of the rows that show that the keys of a keyboard act on them: one, or none. */
    fun chosenDays(): List<String> = allTagged(TestTags.DAY)
        .filter { it.isSelected() }
        .map { dayShownAs(it.tagged(TestTags.DAY_DATE).single().text()) }

    /** Opens the main screen's menu and returns its items, first to last. */
    fun openMenu(): List<Node> {
        icon(MORE_OPTIONS).click()
        return menuItems()
    }

    /** The items of the menu that is open, first to last. */
    fun menuItems(): List<Node> = all(isMenuItem)

    /** Opens the main screen's menu and taps the item called [title]. */
    fun chooseFromMenu(title: String) {
        icon(MORE_OPTIONS).click()
        button(title).click()
        settle()
    }

    /**
     * The message or question that was shown last, whether it is still there or not; null if
     * none was. The same object for as long as it is the same dialog.
     */
    fun latestMessage(): Message? {
        timePicker()
        datePicker()
        return ShadowDialog.getShownDialogs().lastOrNull { it !in pickers && !it.isASheet() }?.let { dialog ->
            messages.getOrPut(dialog) { Message(this, dialog) }
        }
    }

    private val messages = mutableMapOf<Dialog, Message>()

    /** The dialogs that were a time or date picker when they were looked at, which are no message. */
    internal val pickers = mutableSetOf<Dialog>()

    /**
     * Does [steps] one right after the other, with no frame drawn in between: the second finds
     * the screen as it was before the first. See [Node.whenClicked].
     */
    fun atOnce(vararg steps: Runnable) {
        compose.runOnUiThread { steps.forEach { it.run() } }
        settle()
    }

    /** Lets Compose draw whatever has changed. */
    fun settle() = compose.waitForIdle()

    /**
     * Saves a picture of every window that is open, the screen first and what is over it after
     * that, and returns the files: `mytime/build/pictures/[name]-1.png`, and so on. For whoever
     * wants to see what a test only checks: `.claude/skills/verify/SKILL.md` says how. Needs
     * Robolectric's native graphics, and Android 9 or later for a dialog.
     */
    fun savePictures(name: String): List<File> {
        settle()
        val windows = compose.onAllNodes(isAWholeWindow, useUnmergedTree = true)
        return List(windows.fetchSemanticsNodes().size) { index ->
            File("build/pictures/$name-${index + 1}.png").also { file ->
                file.parentFile!!.mkdirs()
                val picture = windows[index].captureToImage().asAndroidBitmap()
                file.outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
        }
    }

    /** Lets [millis] pass on the clock that Compose tells the time by: of a gesture, or a delay. */
    fun advanceBy(millis: Long) {
        compose.mainClock.advanceTimeBy(millis)
        settle()
    }

    /** Does this while no animation goes on by itself, but only with [advanceBy]. */
    fun withoutAnimations(action: Runnable) {
        compose.mainClock.autoAdvance = false
        try {
            action.run()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        settle()
    }

    internal fun onTheMainThread(action: () -> Unit) = compose.runOnUiThread(action)

    internal companion object {
        private const val MORE_OPTIONS = "More options"

        val isText = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)

        val isInTheSheet = SemanticsMatcher("is in the sheet of a day") { node ->
            generateSequence(node) { it.parent }.any { it.config.getOrNull(SemanticsProperties.TestTag) == TestTags.SHEET }
        }

        // Material's own class for it, which nothing outside can name
        fun Dialog.isASheet() = javaClass.simpleName == "ModalBottomSheetDialogWrapper"

        // Compose takes the picture of a dialog or a menu only of what is marked as one: the root
        // above it stands for the screen under it
        private val isAWholeWindow = SemanticsMatcher("is all of a window") { node ->
            isOverTheScreen(node) || (node.isRoot && !holdsWhatIsOverTheScreen(node))
        }

        private fun isOverTheScreen(node: SemanticsNode): Boolean =
            node.config.contains(SemanticsProperties.IsDialog) || node.config.contains(SemanticsProperties.IsPopup)

        private fun holdsWhatIsOverTheScreen(node: SemanticsNode): Boolean =
            node.children.any { isOverTheScreen(it) || holdsWhatIsOverTheScreen(it) }

        // What can be clicked in a menu, which Compose shows in a popup
        private val isMenuItem = hasClickAction() and SemanticsMatcher("is in a popup") { node ->
            generateSequence(node) { it.parent }.any { it.config.contains(SemanticsProperties.IsPopup) }
        }
    }
}

/** One part of a screen: a text, a button, a row. */
class Node internal constructor(
    private val screen: Screen,
    private val interaction: SemanticsNodeInteraction,
) {

    private val node: SemanticsNode get() = interaction.fetchSemanticsNode()

    /**
     * What it shows, with ordinary spaces: whether a line may end there is not of interest. For a
     * button or a menu item, the text on it.
     */
    fun text(): String {
        val texts = node.config.getOrNull(SemanticsProperties.Text)
            ?: inside(node).mapNotNull { it.config.getOrNull(SemanticsProperties.Text) }.flatten()
        return texts.joinToString("\n") { it.text }.withPlainSpaces()
    }

    /** What TalkBack reads in place of what it shows, or null: then TalkBack reads the text. */
    fun contentDescription(): String? =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("\n")

    fun isEnabled(): Boolean = !node.config.contains(SemanticsProperties.Disabled)

    fun isHeading(): Boolean = node.config.contains(SemanticsProperties.Heading)

    /** Whether TalkBack is told to pass it over. */
    fun isHiddenFromTalkBack(): Boolean =
        node.config.contains(SemanticsProperties.HideFromAccessibility)

    /** Whether TalkBack takes it, and all that is in it, as one thing to read. */
    fun isReadAsOne(): Boolean = node.config.isMergingSemanticsOfDescendants

    fun canBeClicked(): Boolean = node.config.contains(SemanticsActions.OnClick)

    fun canBeLongClicked(): Boolean = node.config.contains(SemanticsActions.OnLongClick)

    /** A tap in its middle. */
    fun click() {
        // Not performClick(): Compose's tests tell the time of a touch by a clock of their
        // own, and the app goes by when a finger went down, on the clock of the main thread
        val now = SystemClock.uptimeMillis()
        getsATapMadeAt(now, now)
    }

    /** Two taps in its middle, the second before the screen has had the time to change. */
    fun clickTwice() {
        interaction.performTouchInput {
            click()
            advanceEventTime(40)
            click()
        }
        screen.settle()
    }

    /** A tap at this place in it, in pixels from its top left corner. */
    fun clickAt(x: Float, y: Float) {
        interaction.performTouchInput { click(Offset(x, y)) }
        screen.settle()
    }

    /** A finger that goes down at this place in it, moves down by so many pixels, and lifts. */
    fun dragDownFrom(x: Float, y: Float, pixels: Float) {
        interaction.performTouchInput { swipe(Offset(x, y), Offset(x, y + pixels)) }
        screen.settle()
    }

    /** As [dragDownFrom], on the clock that the app goes by, in a fifth of a second. */
    fun swipeDownFrom(x: Float, y: Float, pixels: Float) = swipeFrom(x, y, pixels)

    /** The same, with one way after the other: down by so many pixels, or up by less than none. */
    fun swipeFrom(x: Float, y: Float, vararg ways: Float) {
        val view = (node.root as ViewRootForTest).view
        val from = node.boundsInRoot.topLeft + Offset(x, y)
        val downAt = SystemClock.uptimeMillis()
        fun touch(action: Int, y: Float) {
            screen.onTheMainThread {
                val touch = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, from.x, y, 0)
                touch.source = InputDevice.SOURCE_TOUCHSCREEN
                view.dispatchTouchEvent(touch)
                touch.recycle()
            }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
        touch(MotionEvent.ACTION_DOWN, from.y)
        var at = from.y
        for (way in ways) {
            repeat(12) {
                at += way / 12
                touch(MotionEvent.ACTION_MOVE, at)
            }
        }
        touch(MotionEvent.ACTION_UP, at)
        screen.settle()
    }

    /** A finger goes down in its middle, and stays. */
    fun fingerDown() {
        interaction.performTouchInput { down(center) }
        screen.settle()
    }

    /** The finger that went down on it lifts. */
    fun fingerUp() {
        interaction.performTouchInput { up() }
        screen.settle()
    }

    /**
     * A tap in its middle whose finger went down at [downAt] and lifted at [upAt], on the clock
     * of the main thread, and which the app gets now. That may be later: a tap waits while the
     * app is busy, and still says when it was made.
     */
    fun getsATapMadeAt(downAt: Long, upAt: Long) =
        gets(downAt, MotionEvent.ACTION_DOWN to downAt, MotionEvent.ACTION_UP to upAt)

    /** The first half of [getsATapMadeAt]: the finger is down, and stays. */
    fun getsAFingerThatWentDownAt(downAt: Long) = gets(downAt, MotionEvent.ACTION_DOWN to downAt)

    /** The second half of [getsATapMadeAt]. */
    fun getsThatFingerLiftedAt(downAt: Long, upAt: Long) = gets(downAt, MotionEvent.ACTION_UP to upAt)

    private fun gets(downAt: Long, vararg touches: Pair<Int, Long>) {
        val view = (node.root as ViewRootForTest).view
        // The middle of what can be seen of it, where performClick() taps too
        val middle = node.boundsInRoot.center
        screen.onTheMainThread {
            for ((action, at) in touches) {
                val touch = MotionEvent.obtain(downAt, at, action, middle.x, middle.y, 0)
                touch.source = InputDevice.SOURCE_TOUCHSCREEN
                view.dispatchTouchEvent(touch)
                touch.recycle()
            }
        }
        screen.settle()
    }

    /** Its number among the parts of the screen, which is what TalkBack keeps its place by. */
    fun id(): Int = node.id

    /** Whether TalkBack says of it that it is selected. */
    fun isSelected(): Boolean = node.config.getOrNull(SemanticsProperties.Selected) == true

    /** What it offers in TalkBack's menu of actions besides the usual, as that menu names them. */
    fun actions(): List<String> =
        node.config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

    /** What its click does, to do later with [Screen.atOnce]: also when it is gone by then. */
    fun whenClicked(): Runnable {
        val click = node.config[SemanticsActions.OnClick].action!!
        return Runnable { click() }
    }

    /** Types [digits] over what is in the field it is. */
    fun type(digits: String) {
        interaction.performTextReplacement(digits)
        screen.settle()
    }

    /** What has been typed into the field it is. */
    fun typed(): String = node.config[SemanticsProperties.EditableText].text

    /** Whether it is in a dialog, not on the screen under it or in the sheet of a day. */
    internal fun isInADialog(): Boolean = !Screen.isInTheSheet.matches(node) &&
        generateSequence(node) { it.parent }.any { it.config.contains(SemanticsProperties.IsDialog) }

    /** The click of TalkBack, Switch Access or Voice Access, which is not a touch. */
    fun accessibilityClick() {
        interaction.performSemanticsAction(SemanticsActions.OnClick)
        screen.settle()
    }

    /** The colour its text is drawn in, as an ARGB int. */
    fun textColor(): Int = textLayout().layoutInput.style.color.toArgb()

    /** How many lines its text takes. */
    fun lines(): Int = textLayout().lineCount

    /** How wide its widest line is, in pixels. */
    fun textWidth(): Float = textLayout().run { (0 until lineCount).maxOf { getLineRight(it) - getLineLeft(it) } }

    /** Where its text begins and ends, in pixels from the left: it can be narrower than its place. */
    fun textFromTo(): FloatArray = textLayout().run {
        val left = node.positionInRoot.x
        floatArrayOf(left + getLineLeft(0), left + getLineRight(0))
    }

    /** Whether it is laid out from right to left: it begins at the right, and "PM" is left of "10:30". */
    fun isRightToLeft(): Boolean = textLayout().getParagraphDirection(0) == ResolvedTextDirection.Rtl

    /**
     * Whether not all of its text shows: a line is wider, or all are higher, than its place, or
     * there was no line for the last words.
     */
    fun isCutOff(): Boolean = textLayout().run {
        val place = node.boundsInRoot
        (0 until lineCount).any { isLineEllipsized(it) || getLineRight(it) - getLineLeft(it) > place.width + 1 } ||
            multiParagraph.height > place.height + 1 ||
            getLineEnd(lineCount - 1) < layoutInput.text.length
    }

    /** Whether a part of it does not show: it goes on outside its window, or what it is in. */
    fun isPartlyHidden(): Boolean = node.run {
        size.width > boundsInRoot.width + 1 || size.height > boundsInRoot.height + 1
    }

    /** The link that is its whole text. */
    fun link(): Link {
        val text: AnnotatedString = textLayout().layoutInput.text
        val link = text.getLinkAnnotations(0, text.length).single()
        check(link.start == 0 && link.end == text.length) { "the link is not the whole text" }
        val clickable = screen.one(
            hasClickAction() and SemanticsMatcher("is inside node ${node.id}") { it.parent?.id == node.id },
        )
        return Link(
            url = (link.item as LinkAnnotation.Url).url,
            color = link.item.styles!!.style!!.color.toArgb(),
            node = clickable,
        )
    }

    private fun textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.single()
    }

    /**
     * What an accessibility service such as TalkBack is given for it: its text with the spans
     * TalkBack knows, its contentDescription, what can be done with it. Only what is on the
     * screen is handed over: see [scrollIntoView].
     */
    fun forTalkBack(): AccessibilityNodeInfoCompat {
        val semantics = node
        val view = (semantics.root as ViewRootForTest).view
        val info = view.accessibilityNodeProvider.createAccessibilityNodeInfo(semantics.id)
        // For what it does not hand over, Compose answers with an empty description
        check(info?.packageName != null) {
            "nothing is handed to accessibility services for node ${semantics.id}: is it on the screen?"
        }
        return AccessibilityNodeInfoCompat.wrap(info!!)
    }

    /**
     * What an accessibility service is given as the things inside it, which is not always what
     * the screen has there: Compose leaves out what is hidden from TalkBack, and hands over the
     * contentDescription of something that is read as one in a part of its own.
     */
    fun insideForTalkBack(): List<AccessibilityNodeInfoCompat> {
        val semantics = node
        val provider = (semantics.root as ViewRootForTest).view.accessibilityNodeProvider
        val info = forTalkBack().unwrap()
        return List(info.childCount) { index ->
            // Not in the public API: a service asks the system for a child, which asks the app
            val childId = ReflectionHelpers.callInstanceMethod<Long>(
                info, "getChildId", ReflectionHelpers.ClassParameter.from(Int::class.java, index),
            )
            val virtualId = ReflectionHelpers.callStaticMethod<Int>(
                AccessibilityNodeInfo::class.java,
                "getVirtualDescendantId",
                ReflectionHelpers.ClassParameter.from(Long::class.java, childId),
            )
            AccessibilityNodeInfoCompat.wrap(provider.createAccessibilityNodeInfo(virtualId)!!)
        }
    }

    /** Gives it the keyboard's focus, as Tab does when its turn has come. */
    fun focus() {
        interaction.performSemanticsAction(SemanticsActions.RequestFocus)
        screen.settle()
    }

    /**
     * Goes to it with Tab from where the keys are when the screen has just come up: nowhere yet, or
     * at the menu.
     */
    fun reachWithTab() {
        var tabs = 0
        while (!hasFocus()) {
            check(tabs++ < 3) { "not reached with Tab" }
            press("Tab")
        }
    }

    /** Whether the next key that is pressed goes to it. */
    fun hasFocus(): Boolean = node.config.getOrNull(SemanticsProperties.Focused) == true

    /**
     * A press of a key on a keyboard or a D-pad, which goes to whatever has the focus on the
     * screen this is on: "Down", "Up", "PageDown", "PageUp", "Tab" or "Enter".
     */
    fun press(key: String) {
        val pressed = when (key) {
            "Down" -> Key.DirectionDown
            "Up" -> Key.DirectionUp
            "PageDown" -> Key.PageDown
            "PageUp" -> Key.PageUp
            "Tab" -> Key.Tab
            "Enter" -> Key.Enter
            else -> error("no key $key")
        }
        interaction.performKeyInput { pressKey(pressed) }
        screen.settle()
    }

    /**
     * As [press], [times] times, each before the screen has had the time to do anything about
     * the one before: a key that repeats while the app is busy.
     */
    fun pressAtOnce(key: String, times: Int) {
        val code = when (key) {
            "Down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "Up" -> KeyEvent.KEYCODE_DPAD_UP
            else -> error("no key $key")
        }
        val view = (node.root as ViewRootForTest).view
        screen.onTheMainThread {
            repeat(times) {
                val now = SystemClock.uptimeMillis()
                view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
                view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
            }
        }
        screen.settle()
    }

    /**
     * A key that is held down for as long as a long press takes, and then let go: "Enter",
     * "NumPadEnter" or "Center", the middle of a D-pad.
     */
    fun hold(key: String) {
        val held = when (key) {
            "Enter" -> Key.Enter
            "NumPadEnter" -> Key.NumPadEnter
            "Center" -> Key.DirectionCenter
            else -> error("no key $key")
        }
        interaction.performKeyInput {
            keyDown(held)
            advanceEventTime(HOLD_MILLIS)
            keyUp(held)
        }
        screen.settle()
    }

    /** Enter goes down on it, and stays down until [enterUp]. */
    fun enterDown() {
        interaction.performKeyInput { keyDown(Key.Enter) }
        screen.settle()
    }

    /** The Enter that went down on it is let go. */
    fun enterUp() {
        interaction.performKeyInput { keyUp(Key.Enter) }
        screen.settle()
    }

    /**
     * What the screen it is on gets of a key that was pressed before the screen was there, and
     * is held down still: the key's repeats, and then its release. "Enter" or "Center".
     */
    fun getsTheRestOfAHeldKey(key: String) {
        val code = when (key) {
            "Enter" -> KeyEvent.KEYCODE_ENTER
            "Center" -> KeyEvent.KEYCODE_DPAD_CENTER
            else -> error("no key $key")
        }
        val view = (node.root as ViewRootForTest).view
        val down = SystemClock.uptimeMillis() - HOLD_MILLIS
        screen.onTheMainThread {
            for (repeat in 1..3) {
                view.dispatchKeyEvent(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, code, repeat))
            }
            view.dispatchKeyEvent(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
        }
        screen.settle()
    }

    /** Scrolls the list it is so that its row [index] is at the top, less [pixels]. */
    fun scrollToRow(index: Int, pixels: Int = 0) {
        interaction.performScrollToIndex(index)
        if (pixels != 0) {
            scrollDownBy(pixels)
        }
        screen.settle()
    }

    /** Scrolls what it is in until it is on the screen. */
    fun scrollIntoView() {
        interaction.performScrollTo()
        screen.settle()
    }

    /** How far it has been scrolled down, in pixels. */
    fun scrolledBy(): Int = node.config[SemanticsProperties.VerticalScrollAxisRange].value().toInt()

    /** Scrolls it down by [pixels], as far as it goes. */
    fun scrollDownBy(pixels: Int) {
        interaction.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels.toFloat()) }
        screen.settle()
    }

    /**
     * The colour most of it is drawn in, as an ARGB int: for a text, what is behind the
     * letters. Needs Robolectric's native graphics, which draw as a device does.
     */
    fun backgroundColor(): Int =
        pixels().asList().groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key

    /** Whether any of it is drawn in exactly [color], an ARGB int. See [backgroundColor]. */
    fun hasPixelOf(color: Int): Boolean = color in pixels()

    private fun pixels(): IntArray {
        val bitmap = interaction.captureToImage().asAndroidBitmap()
        return IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
    }

    /** Its place in its window, in pixels: left, top, right, bottom. */
    fun bounds(): IntArray = node.boundsInRoot.let {
        intArrayOf(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
    }

    /** The part of its window where a tap is one on it, in the order of [bounds]. */
    fun touchBounds(): IntArray = node.touchBoundsInRoot.let {
        intArrayOf(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
    }

    /**
     * Where its top is in its window, in pixels, also when what it is in has scrolled that
     * edge out of view: [bounds] are of the part that shows.
     */
    fun top(): Int = node.positionInRoot.y.toInt()

    /** How high it is, in pixels, with what does not show of it. */
    fun height(): Int = node.size.height

    /** Also where it goes on out of view. */
    fun bottom(): Int = top() + height()

    /** The parts inside it with [tag], from its top down. */
    fun tagged(tag: String): List<Node> = screen.all(hasTestTag(tag) and isInside())

    /** The texts inside it, from its top down. */
    fun texts(): List<Node> = screen.all(Screen.isText and isInside())

    /** What can be tapped inside it, in the order that it is there. */
    fun clickables(): List<Node> = screen.all(hasClickAction() and isInside())

    private fun isInside(): SemanticsMatcher {
        val id = node.id
        return SemanticsMatcher("is inside node $id") { inner ->
            generateSequence(inner.parent) { it.parent }.any { it.id == id }
        }
    }

    private fun inside(of: SemanticsNode): List<SemanticsNode> =
        of.children.flatMap { listOf(it) + inside(it) }
}

/**
 * A link that is the whole of a text.
 *
 * @param color the colour it is drawn in, as an ARGB int
 * @param node the place of the link in the text, which takes the taps on it. Compose does not
 * hand it to accessibility services: they get the link as a span of the text.
 */
class Link internal constructor(val url: String, val color: Int, val node: Node)

/**
 * A message about an export, an import or a check-in, or a question about changes: the dialog
 * and what it says.
 */
class Message internal constructor(private val screen: Screen, private val dialog: Dialog) {

    fun isShowing(): Boolean = dialog.isShowing

    fun title(): Node = showing().tagged(TestTags.MESSAGE_TITLE)

    fun text(): String = showing().tagged(TestTags.MESSAGE_TEXT).text()

    /** Whether a tap beside the message dismisses it. */
    fun goesOnATapBeside(): Boolean = shadowOf(dialog).isCancelableOnTouchOutside

    /** Taps OK. */
    fun ok() = showing().button("OK").click()

    /** Its button called [label]. */
    fun button(label: String): Node = showing().button(label)

    /** What its buttons say, in the order they are in on the screen: top down, then start to end. */
    fun buttons(): List<String> = showing().all(isAButtonOfADialog)
        .sortedWith(compareBy({ it.bounds()[1] }, { it.bounds()[0] }))
        .map { it.text() }

    /** Presses Back. */
    fun back() {
        check(isShowing()) { "the message is not showing any more" }
        (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        screen.settle()
    }

    // One message shows at a time, so what the screen has of a message is this one's
    private fun showing(): Screen {
        check(isShowing()) { "the message is not showing any more" }
        return screen
    }

    private companion object {
        val isAButtonOfADialog = SemanticsMatcher("is a button of a dialog") { node ->
            node.config.getOrNull(SemanticsProperties.Role) == Role.Button &&
                !Screen.isInTheSheet.matches(node) &&
                generateSequence(node) { it.parent }.any { it.config.contains(SemanticsProperties.IsDialog) }
        }
    }
}
