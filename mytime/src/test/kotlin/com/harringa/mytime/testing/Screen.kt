package com.harringa.mytime.testing

import android.app.Dialog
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
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.harringa.mytime.MyTimeMainActivity
import com.harringa.mytime.ui.TestTags
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers

private val HasAPlace = SemanticsMatcher("has a place on the screen") { it.layoutInfo.isPlaced }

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

    /** The one thing to tap that has [label] as its text: a button, or an item of the menu. */
    fun button(label: String): Node =
        Node(this, compose.onNode(hasText(label) and hasClickAction()))

    /** The one thing to tap that has no text, and [description] in its place for TalkBack. */
    fun icon(description: String): Node =
        Node(this, compose.onNode(hasContentDescription(description) and hasClickAction()))

    /** Every text there is, on every screen and in every menu and message that is open. */
    fun texts(): List<Node> = all(isText)

    /** Every part that is marked as a heading. */
    fun headings(): List<Node> = all(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

    internal fun one(matcher: SemanticsMatcher): Node =
        Node(this, compose.onNode(matcher, useUnmergedTree = true))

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

    /** Opens the main screen's menu and returns its items, first to last. */
    fun openMenu(): List<Node> {
        icon(MORE_OPTIONS).click()
        return all(isMenuItem)
    }

    /** Opens the main screen's menu and taps the item called [title]. */
    fun chooseFromMenu(title: String) {
        icon(MORE_OPTIONS).click()
        button(title).click()
        settle()
    }

    /**
     * The message that was shown last, whether it is still there or not; null if none was. The
     * same object for as long as it is the same dialog.
     */
    fun latestMessage(): Message? {
        settle()
        return ShadowDialog.getLatestDialog()?.let { dialog ->
            messages.getOrPut(dialog) { Message(this, dialog) }
        }
    }

    private val messages = mutableMapOf<Dialog, Message>()

    /** Lets Compose draw whatever has changed. */
    fun settle() = compose.waitForIdle()

    internal companion object {
        private const val MORE_OPTIONS = "More options"

        val isText = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)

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

    /** What it shows. For a button or a menu item, the text on it. */
    fun text(): String {
        val texts = node.config.getOrNull(SemanticsProperties.Text)
            ?: inside(node).mapNotNull { it.config.getOrNull(SemanticsProperties.Text) }.flatten()
        return texts.joinToString("\n") { it.text }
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
        interaction.performClick()
        screen.settle()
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

    /** The click of TalkBack, Switch Access or Voice Access, which is not a touch. */
    fun accessibilityClick() {
        interaction.performSemanticsAction(SemanticsActions.OnClick)
        screen.settle()
    }

    /** The colour its text is drawn in, as an ARGB int. */
    fun textColor(): Int = textLayout().layoutInput.style.color.toArgb()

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

    /** The parts inside it with [tag], from its top down. */
    fun tagged(tag: String): List<Node> = screen.all(hasTestTag(tag) and isInside())

    /** The texts inside it, from its top down. */
    fun texts(): List<Node> = screen.all(Screen.isText and isInside())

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

/** A message about an export, an import or a check-in: the dialog and what it says. */
class Message internal constructor(private val screen: Screen, private val dialog: Dialog) {

    fun isShowing(): Boolean = dialog.isShowing

    fun title(): Node = showing().tagged(TestTags.MESSAGE_TITLE)

    fun text(): String = showing().tagged(TestTags.MESSAGE_TEXT).text()

    /** Whether a tap beside the message dismisses it. */
    fun goesOnATapBeside(): Boolean = shadowOf(dialog).isCancelableOnTouchOutside

    /** Taps OK. */
    fun ok() = showing().button("OK").click()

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
}
