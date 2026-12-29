package com.harringa.mytime.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.harringa.mytime.JustChanged
import com.harringa.mytime.JustSaved
import com.harringa.mytime.R
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.view.inOnePiece
import com.harringa.mytime.view.inShort
import com.harringa.mytime.view.isOnTheClockOf
import com.harringa.mytime.view.inWords
import com.harringa.mytime.view.shortDate
import com.harringa.mytime.view.toSpeak
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.delay

/**
 * The bar under the list: a line that says how things are, what changes the day and the time that
 * the next check-in is for, and the button that saves it, which says what that is.
 *
 * @param leftHanded whether what is on the right is on the left. The button spans the bar, and is
 * at that side where the screen is too low for that.
 * @param enabled whether the button does what it says
 * @param openList what the list is called that it saves to, as [nameOnTheButton] has it, or null while there is only one
 */
@Composable
internal fun CheckInBar(
    leftHanded: Boolean,
    next: NextCheckIn,
    today: LocalDate,
    openList: String?,
    onNow: () -> Unit,
    onMoveBy: (Long) -> Unit,
    onTime: () -> Unit,
    onDay: () -> Unit,
    enabled: Boolean,
    onCheckIn: (next: NextCheckIn, byTouch: Boolean) -> Unit,
    onInstead: (next: NextCheckIn, other: NextCheckIn.Other) -> Unit,
    onUndo: (JustSaved) -> Unit,
    onUndoChanges: (JustChanged) -> Unit,
    ignoresTouch: (wentDownAt: Long) -> Boolean,
) {
    // Its own colour, for where the list ends to be seen: the list is cut off there
    Surface(
        Modifier.fillMaxWidth().testTag(TestTags.CHECK_IN_BAR),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        val density = LocalDensity.current
        val window = with(density) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }
        val isTight = window.height < LowScreen * density.fontScale
        val isTiny = window.height < TinyScreen * density.fontScale
        val buttonFocus = remember { FocusRequester() }
        Column(
            Modifier
                // What the screen keeps its content clear of: the system bars and a display cutout
                .windowInsetsPadding(
                    ScaffoldDefaults.contentWindowInsets
                        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                )
                // When a picker, the sheet of a day or the last message closes, nothing
                // opens in its place, and the second tap of a double tap on one of its buttons
                // reaches this screen. It must not check in, or pick another time than the one just set.
                // Nor may that of a double tap on the button, or one that was on its way when Undo
                // came up there.
                .ignoringTouchesThatBeginWhile(ignoresTouch)
                .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin))
                .padding(top = if (isTight) 4.dp else 8.dp, bottom = if (isTight) 4.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (isTight) 4.dp else Gap),
        ) {
            if (isTiny) {
                CheckInButton(next, today, openList, enabled, onCheckIn, buttonFocus, isTight = true, isAlone = true)
                return@Column
            }
            val most = if (isTight) {
                minOf(window.height - WithoutTheLine, window.height * if (next.lineMatters) 0.3f else 0.2f)
                    .coerceAtLeast(StatusHeight)
            } else {
                Dp.Infinity
            }
            val scroll = rememberScrollState()
            Column(
                if (isTight) {
                    Modifier
                        .heightIn(max = most)
                        .fadesWhereItGoesOn(scroll, MaterialTheme.colorScheme.surfaceContainer, isVertical = true)
                        .verticalScroll(scroll)
                } else {
                    Modifier
                },
                Arrangement.spacedBy(Gap),
            ) {
                val room = when {
                    window.height < LowestWithTheLine * density.fontScale -> RoomForTheLine.IF_IT_MATTERS
                    isTight -> RoomForTheLine.IF_IT_IS_NEW
                    else -> RoomForTheLine.ALWAYS
                }
                StatusLines(next, today, leftHanded, room, most, enabled, onInstead, onUndo, onUndoChanges, buttonFocus)
            }
            val controls = controls(next, today, onNow, onMoveBy, onTime, onDay)
            val button = @Composable { CheckInButton(next, today, openList, enabled, onCheckIn, buttonFocus, isTight) }
            if (isTight) {
                TightControls(controls, button, leftHanded)
            } else {
                Controls(controls, button, leftHanded, canBeOneRow = window.height < PhoneOnItsSide)
            }
        }
    }
}

// Times the size of the text: a phone on its side, or a small one that is upright with large text.
// Every row of the bar is one that the list loses.
internal val LowScreen = 300.dp

// A strip of a split screen, with large text: it has the room for the button and nothing else
private val TinyScreen = 130.dp

// A phone on its side with large text: the list has the room of a day without the line
private val LowestWithTheLine = 180.dp

// What a low screen needs for the rest: with a longer line than that leaves room for, that scrolls
private val WithoutTheLine = 240.dp

// Android's own measure for one
private val PhoneOnItsSide = 480.dp

private val Gap = 8.dp
private val SegmentGap = 2.dp

// Tells when a finger goes down on it, and when it has lifted
private fun Modifier.whileTouched(isTouched: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        isTouched(true)
        try {
            // The click comes in between: with the finger's lifting, before its last pass
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
        } finally {
            isTouched(false)
        }
    }
}

// ---- The line ----

private val NextCheckIn.isJustSaved: Boolean get() = saved != null || changed != null

// It has a button of its own, or is one to look at before the next tap
private val NextCheckIn.lineMatters: Boolean
    get() = isJustSaved || other != null || when (line) {
        is NextCheckIn.Line.WouldBe -> line.needsALook
        is NextCheckIn.Line.LaterToday -> true
        // The button does not say that it is for the day before
        is NextCheckIn.Line.CheckedOutAt -> line.goesOnWith != null
        is NextCheckIn.Line.CheckedInSince, is NextCheckIn.Line.AlreadySaved,
        is NextCheckIn.Line.OpenSince, NextCheckIn.Line.NotCheckedInToday, null,
        -> false
    }

private enum class RoomForTheLine {
    ALWAYS,

    /** Not for what is on the button as well */
    IF_IT_IS_NEW,

    /** Only to warn, and for what has a button of its own */
    IF_IT_MATTERS,
}

/**
 * What was just saved, with Undo, or else how things are. Both where that is something to look at, or
 * asks something.
 */
@Composable
private fun StatusLines(
    next: NextCheckIn,
    today: LocalDate,
    leftHanded: Boolean,
    room: RoomForTheLine,
    most: Dp,
    enabled: Boolean,
    onInstead: (next: NextCheckIn, other: NextCheckIn.Other) -> Unit,
    onUndo: (JustSaved) -> Unit,
    onUndoChanges: (JustChanged) -> Unit,
    buttonFocus: FocusRequester,
) {
    val saved = next.saved
    val changed = next.changed
    val isSaved = next.isJustSaved
    val line = next.line
    val isTight = room != RoomForTheLine.ALWAYS
    val instead: @Composable () -> Unit = {
        next.other?.let { other ->
            // Another button when it does something else: a finger that is on this one lets go of none then
            key(other.action, other.day) {
                InsteadButton(next, other, buttonFocus, isEnabled = { enabled }, onInstead)
            }
        }
    }
    val asWell = @Composable {
        if (isSaved && line is NextCheckIn.Line.LaterToday) {
            Status(line.text(today), line.text(today).toSpeak(), Look.WARNING, leftHanded, most, news = null)
        }
        // Also with a time that is set: most likely the one at which they left
        next.other?.takeIf { isSaved || line != it.line }?.let {
            Status(it.line.text(today), it.line.text(today).toSpeak(), Look.PLAIN, leftHanded, most, news = null, action = instead)
        }
    }
    // With little room, what has a button is what has to be in view, and first of all Undo
    val isFirst = !isTight || !isSaved
    if (isFirst) {
        asWell()
    }
    val isNew = line is NextCheckIn.Line.WouldBe || line is NextCheckIn.Line.AlreadySaved
    val isShown = !isTight || next.lineMatters || room == RoomForTheLine.IF_IT_IS_NEW && isNew
    val text = saved?.text(today) ?: changed?.text(today) ?: line?.text(today).orEmpty()
    val spoken = if (!isSaved && line is NextCheckIn.Line.WouldBe) {
        val resources = LocalResources.current
        val wouldBe = line.text(today) { it.inWords(resources) }
        // The button has the time as well, but nothing reads that to who has just moved it. After
        // what the user has to hear, who goes on with the next tap before all of it is read.
        val time = stringResource(R.string.dayAndTime, line.moment.day(today), line.moment.time())
        if (line.needsALook) "$wouldBe $time" else "$time. $wouldBe"
    } else {
        text
    }.toSpeak()
    Status(
        if (isShown) text else "",
        // Also with no room to show it: who has just moved the time hears of that from nothing else
        spoken,
        look = when {
            !isShown -> Look.NOTHING
            isSaved -> Look.SAVED
            line is NextCheckIn.Line.LaterToday -> Look.WARNING
            line is NextCheckIn.Line.WouldBe && line.needsALook -> Look.WARNING
            else -> Look.PLAIN
        },
        leftHanded,
        most,
        // The total of a day that is still open goes up every minute, and nobody wants to hear that
        news = if (!isSaved && line is NextCheckIn.Line.WouldBe) {
            line.moment.toLocalDateTime() to line.needsALook
        } else {
            text
        },
        action = when {
            saved != null -> {
                { UndoButton(buttonFocus) { onUndo(saved.justSaved) } }
            }
            changed != null -> {
                { UndoButton(buttonFocus) { onUndoChanges(changed) } }
            }
            line != null && line == next.other?.line -> instead
            else -> null
        },
    )
    if (!isFirst) {
        asWell()
    }
}

/** For a button that goes away with its click: with a keyboard, the focus would be lost with it. */
internal class FocusToPassOn(private val to: FocusRequester) {
    var isHere = false

    fun pass() {
        if (isHere) {
            to.requestFocus()
        }
    }
}

@Composable
private fun InsteadButton(
    next: NextCheckIn,
    other: NextCheckIn.Other,
    buttonFocus: FocusRequester,
    isEnabled: () -> Boolean,
    onInstead: (next: NextCheckIn, other: NextCheckIn.Other) -> Unit,
) {
    val focus = remember { FocusToPassOn(buttonFocus) }
    val shown by rememberUpdatedState(next to other)
    // The minute may turn before the finger lifts
    var shownAtTouch by remember { mutableStateOf<Pair<NextCheckIn, NextCheckIn.Other>?>(null) }
    FilledTonalButton(
        onClick = {
            if (isEnabled()) {
                focus.pass()
                val (then, instead) = shownAtTouch ?: shown
                onInstead(then, instead)
            }
        },
        Modifier
            .onFocusChanged { focus.isHere = it.isFocused }
            .whileTouched { shownAtTouch = if (it) shown else null },
    ) {
        Text(
            stringResource(
                if (other.action == NextCheckIn.Action.CHECK_IN) R.string.checkInInsteadButton else R.string.checkOutInsteadButton,
            ),
        )
    }
}

@Composable
internal fun UndoButton(buttonFocus: FocusRequester, onClick: () -> Unit) {
    val focus = remember { FocusToPassOn(buttonFocus) }
    TextButton(
        onClick = {
            focus.pass()
            onClick()
        },
        Modifier.onFocusChanged { focus.isHere = it.isFocused },
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
    ) { Text(stringResource(R.string.undoButton)) }
}

internal enum class Look {
    PLAIN,
    WARNING,
    SAVED,

    /** Next to no room, but there: TalkBack hears of a change only from what was there before it. */
    NOTHING,
}

/**
 * @param news what TalkBack reads this for by itself, when it changes, or null for the one that it
 * does not. Any other change of the text is only there for who comes back to it.
 */
@Composable
internal fun Status(
    text: String,
    spoken: String,
    look: Look,
    leftHanded: Boolean,
    most: Dp,
    news: Any?,
    tag: String = TestTags.STATUS,
    action: (@Composable () -> Unit)? = null,
) {
    val isSaved = look == Look.SAVED
    val background = MaterialTheme.colorScheme.let { if (isSaved) it.primaryContainer else it.surfaceContainer.copy(alpha = 0f) }
    var isNews by remember(news) { mutableStateOf(true) }
    LaunchedEffect(news) {
        delay(NEWS_MILLIS)
        isNews = false
    }
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = background,
        contentColor = if (isSaved) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Layout(
            content = {
                Row(
                    // Clear of the edge of its background, where it takes several lines
                    Modifier.padding(vertical = if (isSaved && most == Dp.Infinity) 8.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSaved || look == Look.WARNING) {
                        Icon(
                            painterResource(if (isSaved) R.drawable.ic_check else R.drawable.ic_warning),
                            contentDescription = null,
                            Modifier.size(20.dp),
                            tint = if (isSaved) LocalContentColor.current else MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        text,
                        if (news != null) {
                            // Without a width it would not be there for TalkBack
                            (if (look == Look.NOTHING) Modifier.fillMaxWidth() else Modifier).testTag(tag).semantics {
                                contentDescription = spoken
                                if (isNews) {
                                    liveRegion = LiveRegionMode.Polite
                                }
                            }
                        } else {
                            Modifier
                        },
                        style = if (most != Dp.Infinity) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                    )
                }
                action?.invoke()
            },
            Modifier.padding(start = if (isSaved) 12.dp else 0.dp, end = if (isSaved) 4.dp else 0.dp),
        ) { parts, constraints ->
            val gap = Gap.roundToPx()
            val width = constraints.maxWidth
            val action = parts.getOrNull(1)?.measure(Constraints(maxWidth = width))
            val beside = if (action == null) width else width - action.width - gap
            // Not under each other just because the text goes on in a second line
            val isUnder = parts[0].maxIntrinsicWidth(Constraints.Infinity) > beside &&
                (beside < width / 2 && most == Dp.Infinity || parts[0].minIntrinsicWidth(Constraints.Infinity) > beside)
            val least = (if (look == Look.NOTHING) 1.dp else StatusHeight).roundToPx()
            val said = if (look == Look.NOTHING) {
                parts[0].measure(Constraints.fixed(width, least))
            } else {
                parts[0].measure(Constraints(maxWidth = if (isUnder) width else beside))
            }
            val row = maxOf(least, said.height, if (isUnder) 0 else action?.height ?: 0)
            // Where that is more than can be seen at once, the action is at the top, to be in view
            val actionAt = when {
                isUnder -> row
                most != Dp.Infinity && row > most.roundToPx() -> 0
                else -> (row - (action?.height ?: 0)) / 2
            }
            layout(width, if (isUnder) row + (action?.height ?: 0) else row) {
                val actionAtTheLeft = leftHanded && action != null && !isUnder
                said.placeRelative(if (actionAtTheLeft) action.width + gap else 0, (row - said.height) / 2)
                action?.placeRelative(if (leftHanded) 0 else width - action.width, actionAt)
            }
        }
    }
}

private val StatusHeight = 48.dp

// Time for TalkBack to be told
private const val NEWS_MILLIS = 1_000L

@Composable
private fun NextCheckIn.Saved.text(today: LocalDate): String {
    val day = justSaved.checkIn.day ?: moment.toLocalDate()
    return when {
        what == NextCheckIn.Action.CHECK_IN -> stringResource(R.string.checkedInAt, moment.timeInOnePiece())
        what == NextCheckIn.Action.CHECK_OUT -> stringResource(R.string.checkedOutAt, moment.timeInOnePiece())
        day == today -> stringResource(R.string.savedAt, moment.timeInOnePiece())
        else -> stringResource(R.string.savedAtOnDay, moment.timeInOnePiece(), day.asText(today))
    }
}

@Composable
internal fun JustChanged.text(today: LocalDate): String = stringResource(R.string.dayIsSaved, day.asText(today))

@Composable
private fun NextCheckIn.Line.text(today: LocalDate): String = when (this) {
    is NextCheckIn.Line.CheckedInSince -> stringResource(R.string.checkedInSince, moment.timeAndDay(today))
    is NextCheckIn.Line.CheckedOutAt -> if (goesOnWith == null) {
        stringResource(R.string.checkedOutAt, moment.timeInOnePiece())
    } else {
        stringResource(R.string.checkedOutAtGoesOn, moment.timeAndDay(today), goesOnWith.asText(today))
    }
    is NextCheckIn.Line.AlreadySaved -> if (moment.toLocalDate() == today) {
        stringResource(R.string.duplicateCheckInMessage, moment.timeInOnePiece())
    } else {
        stringResource(R.string.duplicateCheckInOnDayMessage, moment.timeInOnePiece(), moment.day(today))
    }
    is NextCheckIn.Line.LaterToday -> if (moment.toLocalDate() == today) {
        stringResource(R.string.laterToday, moment.timeInOnePiece())
    } else {
        stringResource(R.string.laterThanToday, moment.timeAndDay(today))
    }
    is NextCheckIn.Line.OpenSince -> stringResource(R.string.openSince, moment.timeAndDay(today))
    NextCheckIn.Line.NotCheckedInToday -> stringResource(R.string.notCheckedInToday)
    is NextCheckIn.Line.WouldBe -> text(today) { it.inShort().inOnePiece() }
}

/** @param write a total, to be read or to be spoken */
@Composable
internal fun NextCheckIn.Line.WouldBe.text(today: LocalDate, write: (Duration) -> String): String {
    val day = day.asText(today)
    val less = total ?: Duration.ZERO
    val totalOfTheDay = write(less).let {
        if (totalNow != null && less < totalNow) stringResource(R.string.lessThanNow, it, write(totalNow)) else it
    }
    return when {
        hasNoTimes -> stringResource(R.string.notSavedYetNoTimes, day)
        leaves is NextCheckIn.Line.CheckedInSince ->
            stringResource(R.string.notSavedYetCheckedIn, leaves.moment.timeAndDay(today), day, totalOfTheDay)
        leaves is NextCheckIn.Line.CheckedOutAt ->
            stringResource(R.string.notSavedYetCheckedOut, leaves.moment.timeAndDay(today), day, totalOfTheDay)
        isMissingATime && totalNow != null -> stringResource(R.string.notSavedYetChangesMissing, day, write(totalNow))
        isMissingATime -> stringResource(R.string.notSavedYetMissing, day)
        totalNow != null ->
            stringResource(R.string.notSavedYetChanges, day, write(totalNow), write(total ?: Duration.ZERO))
        total != null -> stringResource(R.string.notSavedYetTotal, day, write(total))
        else -> stringResource(R.string.notSavedYet)
    }
}

@Composable
private fun ZonedDateTime.time(): String = phoneClock().timeThere(this)

// As much of it as fits on a line of its own: the name of a zone can be long
@Composable
internal fun ZonedDateTime.timeInOnePiece(): String {
    val clock = phoneClock()
    return if (isOnTheClockOf(ZoneId.systemDefault())) clock.time(this).inOnePiece() else clock.timeAndZone(this)
}

/** Without the day if that is [today]: 5:22 PM, 10:00 PM yesterday, or Tue, Jan 6, 11:00 AM PT after a flight. */
@Composable
internal fun ZonedDateTime.timeAndDay(today: LocalDate): String {
    val time = timeInOnePiece()
    val date = toLocalDate()
    return when {
        date == today -> time
        // Yesterday here need not be yesterday there
        date == today.minusDays(1) && isOnTheClockOf(ZoneId.systemDefault()) -> stringResource(R.string.timeYesterday, time)
        else -> stringResource(R.string.dayAndTime, day(today), time)
    }
}

@Composable
private fun ZonedDateTime.day(today: LocalDate): String = toLocalDate().asText(today)

@Composable
internal fun LocalDate.asText(today: LocalDate): String =
    if (this == today) stringResource(R.string.today) else shortDate(LocalResources.current, today)

// ---- What changes the day and the time ----

/**
 * One of the five buttons above the big one, or of those that pick what the totals are of.
 *
 * @param startsAGroup whether its left edge is one of a group of them, and [endsAGroup] its right
 * @param isPicked whether it is why the button says what it does
 * @param isSelected the same for TalkBack, or null for a button that is not one of several to choose
 * from
 */
internal class Control(
    val text: String,
    val spoken: String,
    val tag: String?,
    val onClick: () -> Unit,
    val startsAGroup: Boolean = false,
    val endsAGroup: Boolean = false,
    @param:DrawableRes val icon: Int? = null,
    val action: String? = null,
    val isPicked: Boolean = false,
    val isSelected: Boolean? = null,
    val enabled: Boolean = true,
)

// The minute before now comes before it, and the one after comes after, whichever side of the
// screen they are on
@Composable
private fun controls(
    next: NextCheckIn,
    today: LocalDate,
    onNow: () -> Unit,
    onMoveBy: (Long) -> Unit,
    onTime: () -> Unit,
    onDay: () -> Unit,
): List<Control> {
    val isNow = next.pick == CheckInTime.NOW
    // Right after a check-in, the minute before it is one that would turn it from in to out, or back
    val isTaken = isNow && next.action == NextCheckIn.Action.NONE_AS_IT_IS_SAVED
    return listOf(
        Control(
            stringResource(R.string.dayButton),
            stringResource(R.string.dayButtonDescription, next.moment.day(today)),
            TestTags.DAY_BUTTON,
            onDay,
            startsAGroup = true,
            icon = R.drawable.ic_calendar,
            action = stringResource(R.string.changeDayAction),
            isPicked = next.moment.toLocalDate() != today,
        ),
        Control(
            stringResource(R.string.timeButton),
            stringResource(R.string.timeButtonDescription, next.moment.time()),
            TestTags.TIME_BUTTON,
            onTime,
            endsAGroup = true,
            icon = R.drawable.ic_clock,
            action = stringResource(R.string.changeTimeAction),
            isPicked = !isNow,
        ),
        Control(
            stringResource(R.string.minuteBefore),
            stringResource(R.string.minuteBeforeDescription),
            tag = null,
            onClick = { onMoveBy(-1) },
            startsAGroup = true,
            enabled = !isTaken,
        ),
        Control(
            stringResource(R.string.now),
            stringResource(R.string.now),
            tag = null,
            onClick = onNow,
            isPicked = isNow && !isTaken,
            isSelected = isNow,
            enabled = !isTaken,
        ),
        Control(
            stringResource(R.string.minuteAfter),
            stringResource(R.string.minuteAfterDescription),
            tag = null,
            onClick = { onMoveBy(1) },
            endsAGroup = true,
        ),
    )
}

private const val DAY_AND_TIME = 2

/** How much room there is in a control: beside the icon and the text. */
private class Fit(val padding: Dp, val icon: Dp, val iconGap: Dp)

private val RoomyFit = Fit(padding = 14.dp, icon = 20.dp, iconGap = 6.dp)
private val CloseFit = Fit(padding = 8.dp, icon = 16.dp, iconGap = 4.dp)
private val BareFit = Fit(padding = 8.dp, icon = 0.dp, iconGap = 0.dp)

@Composable
private fun segmentStyle(): TextStyle = MaterialTheme.typography.labelLarge

// How wide the text of each is, in pixels
@Composable
private fun textWidths(controls: List<Control>): List<Int> {
    val measurer = rememberTextMeasurer()
    val style = segmentStyle()
    return controls.map { measurer.measure(it.text, style, maxLines = 1, softWrap = false).size.width + 1 }
}

private fun Density.widthOf(control: Control, text: Int, fit: Fit): Int {
    val beside = fit.padding * 2 + if (control.icon != null) fit.icon + fit.iconGap else 0.dp
    return maxOf(text + beside.roundToPx(), LeastTarget.roundToPx())
}

// What a finger needs
private val LeastTarget = 48.dp

/**
 * Where the controls and the button go. In this order, whichever fits first:
 * - all in one row, on a phone on its side
 * - the controls in one row, and the button under them
 * - the day and the time above the minutes, and the button under those
 *
 * The keys and TalkBack go through them in the same order in each.
 */
@Composable
private fun Controls(
    controls: List<Control>,
    button: @Composable () -> Unit,
    leftHanded: Boolean,
    canBeOneRow: Boolean,
) {
    val texts = textWidths(controls)
    Layout(
        content = {
            controls.forEachIndexed { index, control ->
                Segment(control, texts[index], Modifier.semantics { traversalIndex = index.toFloat() })
            }
            Column(
                Modifier.semantics { isTraversalGroup = true; traversalIndex = controls.size.toFloat() },
            ) { button() }
        },
        Modifier.fillMaxWidth().semantics { isTraversalGroup = true },
    ) { parts, constraints ->
        val width = constraints.maxWidth
        val gap = Gap.roundToPx()
        val thin = SegmentGap.roundToPx()
        val segments = parts.dropLast(1)
        val buttonPart = parts.last()

        fun dayAndTime(fit: Fit) = List(DAY_AND_TIME) { widthOf(controls[it], texts[it], fit) }
        // As wide as the widest of the three
        fun minute(fit: Fit) =
            (DAY_AND_TIME until controls.size).maxOf { widthOf(controls[it], texts[it], fit) }
        val minutes = controls.size - DAY_AND_TIME
        fun allOf(fit: Fit) =
            dayAndTime(fit).sum() + thin + gap + minutes * minute(fit) + (minutes - 1) * thin

        // In one row with the button, where that has the room for what it says
        val buttonWidth = maxOf(buttonPart.maxIntrinsicWidth(Constraints.Infinity), LeastButton.roundToPx())
        val besideTheButton = listOf(RoomyFit, CloseFit, BareFit)
            .firstOrNull { canBeOneRow && allOf(it) + gap + buttonWidth <= width }
        val inOneRow = besideTheButton ?: listOf(RoomyFit, CloseFit, BareFit).firstOrNull { allOf(it) <= width }

        val widths = when {
            inOneRow == null -> {
                val day = (width - thin) / DAY_AND_TIME
                val each = (width - (minutes - 1) * thin) / minutes
                List(DAY_AND_TIME) { day } + List(minutes) { each }
            }
            besideTheButton != null -> dayAndTime(inOneRow) + List(minutes) { minute(inOneRow) }
            else -> {
                val dayAndTime = dayAndTime(inOneRow)
                val each = (width - gap - thin - dayAndTime.sum() - (minutes - 1) * thin) / minutes
                dayAndTime + List(minutes) { each }
            }
        }
        val placed = segments.mapIndexed { index, part ->
            part.measure(Constraints(minWidth = widths[index], maxWidth = widths[index]))
        }
        val segmentHeight = placed.maxOf { it.height }
        val buttonTakes = if (besideTheButton != null) {
            (width - allOf(besideTheButton) - gap).coerceAtMost(maxOf(buttonWidth, WideButton.roundToPx()))
        } else {
            width
        }
        val buttonAt = buttonPart.measure(Constraints(minWidth = buttonTakes, maxWidth = buttonTakes))

        val minutesWidth = widths.drop(DAY_AND_TIME).sum() + (minutes - 1) * thin
        val dayAndTimeWidth = widths.take(DAY_AND_TIME).sum() + thin
        val height = when {
            besideTheButton != null -> maxOf(segmentHeight, buttonAt.height)
            inOneRow != null -> segmentHeight + gap + buttonAt.height
            else -> 2 * (segmentHeight + gap) + buttonAt.height
        }
        layout(width, height) {
            // From the edge that is under the thumb
            fun place(x: Int, itsWidth: Int) = if (leftHanded) x else width - x - itsWidth
            val row = if (besideTheButton != null) height else segmentHeight
            val y = (row - segmentHeight) / 2
            fun placeAll(which: IntRange, from: Int, top: Int) {
                var x = from
                for (index in which) {
                    placed[index].placeRelative(x, top)
                    x += widths[index] + thin
                }
            }
            placeAll(
                0 until DAY_AND_TIME,
                from = if (leftHanded) width - dayAndTimeWidth else 0,
                top = y,
            )
            placeAll(
                DAY_AND_TIME until controls.size,
                from = place(if (besideTheButton != null) buttonAt.width + gap else 0, minutesWidth),
                top = if (inOneRow == null) segmentHeight + gap else y,
            )
            buttonAt.placeRelative(place(0, buttonAt.width), if (besideTheButton != null) (height - buttonAt.height) / 2 else height - buttonAt.height)
        }
    }
}

private val LeastButton = 168.dp
private val WideButton = 280.dp

/**
 * For a low screen with large text: the controls in one row that scrolls, for the list to be seen. It
 * fades where it goes on. The minutes are at the side of the thumb.
 */
@Composable
private fun TightControls(controls: List<Control>, button: @Composable () -> Unit, leftHanded: Boolean) {
    val texts = textWidths(controls)
    val scroll = rememberScrollState()
    val (dayAndTime, minutes) = controls.indices.partition { it < DAY_AND_TIME }
    Layout(
        content = {
            Row(
                Modifier
                    .semantics { isTraversalGroup = true; traversalIndex = 0f }
                    .fadesWhereItGoesOn(scroll, MaterialTheme.colorScheme.surfaceContainer)
                    .horizontalScroll(scroll),
                Arrangement.spacedBy(SegmentGap),
            ) {
                val groups = if (leftHanded) listOf(minutes, dayAndTime) else listOf(dayAndTime, minutes)
                groups.forEachIndexed { place, group ->
                    if (place > 0) {
                        Spacer(Modifier.width(Gap - SegmentGap * 2))
                    }
                    for (index in group) {
                        val width = with(LocalDensity.current) { widthOf(controls[index], texts[index], CloseFit).toDp() }
                        Segment(controls[index], texts[index], Modifier.width(width))
                    }
                }
            }
            Column(Modifier.semantics { isTraversalGroup = true; traversalIndex = 1f }) { button() }
        },
        Modifier.fillMaxWidth().semantics { isTraversalGroup = true },
    ) { (row, buttonPart): List<Measurable>, constraints ->
        val width = constraints.maxWidth
        val gap = Gap.roundToPx()
        val beside = width - buttonPart.maxIntrinsicWidth(Constraints.Infinity) - gap
        if (beside >= LeastScroller.roundToPx()) {
            val rowAt = row.measure(Constraints(maxWidth = beside))
            val buttonAt = buttonPart.measure(Constraints(minWidth = width - gap - beside, maxWidth = width - gap - rowAt.width))
            val height = maxOf(rowAt.height, buttonAt.height)
            layout(width, height) {
                rowAt.placeRelative(if (leftHanded) width - rowAt.width else 0, (height - rowAt.height) / 2)
                buttonAt.placeRelative(if (leftHanded) 0 else width - buttonAt.width, (height - buttonAt.height) / 2)
            }
        } else {
            val rowAt = row.measure(Constraints(maxWidth = width))
            val buttonAt = buttonPart.measure(Constraints(minWidth = width, maxWidth = width))
            layout(width, rowAt.height + SegmentGap.roundToPx() + buttonAt.height) {
                rowAt.placeRelative(0, 0)
                buttonAt.placeRelative(0, rowAt.height + SegmentGap.roundToPx())
            }
        }
    }
}

private val LeastScroller = 144.dp
private val FadeWidth = 16.dp
private val FadeHeight = 8.dp

internal fun Modifier.fadesWhereItGoesOn(
    scroll: ScrollState,
    into: Color,
    isVertical: Boolean = false,
): Modifier = drawWithContent {
    drawContent()
    if (isVertical) {
        val height = FadeHeight.toPx()
        val size = Size(size.width, height)
        if (scroll.canScrollForward) {
            val y = this.size.height - height
            drawRect(Brush.verticalGradient(listOf(into.copy(alpha = 0f), into), y, y + height), Offset(0f, y), size)
        }
        if (scroll.canScrollBackward) {
            drawRect(Brush.verticalGradient(listOf(into, into.copy(alpha = 0f)), 0f, height), Offset.Zero, size)
        }
        return@drawWithContent
    }
    val width = FadeWidth.toPx()
    val size = Size(width, size.height)
    if (scroll.canScrollForward) {
        val x = this.size.width - width
        drawRect(Brush.horizontalGradient(listOf(into.copy(alpha = 0f), into), x, x + width), Offset(x, 0f), size)
    }
    if (scroll.canScrollBackward) {
        drawRect(Brush.horizontalGradient(listOf(into, into.copy(alpha = 0f)), 0f, width), Offset.Zero, size)
    }
}

/**
 * One that is not enabled is not so for the keys, as with the big button: whoever has just pressed it
 * would lose their place.
 *
 * @param textWidth of its text at its full size, in pixels
 */
@Composable
internal fun Segment(control: Control, textWidth: Int, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val outside = 24.dp
    val inside = 8.dp
    val start = if (control.startsAGroup || control.isPicked) outside else inside
    val end = if (control.endsAGroup || control.isPicked) outside else inside
    // The one that is picked is dark where the others are light, or the other way round, and has
    // another shape: that can be told without seeing colours
    val content = if (control.isPicked) colors.onSecondary else colors.onSurface
    val isEnabled by rememberUpdatedState(control.enabled)
    Surface(
        onClick = {
            if (isEnabled) {
                control.onClick()
            }
        },
        modifier = modifier
            .ignoringTouchesThatBeginWhile { !isEnabled }
            .then(if (control.tag == null) Modifier else Modifier.testTag(control.tag))
            .heightIn(min = 48.dp)
            .semantics {
                role = Role.Button
                if (!control.enabled) {
                    disabled()
                }
                control.isSelected?.let { selected = it }
                control.action?.let { label ->
                    onClick(label) {
                        control.onClick()
                        true
                    }
                }
            },
        shape = RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end),
        color = if (control.isPicked) colors.secondary else colors.surfaceContainerHighest,
        contentColor = if (control.enabled) content else content.copy(alpha = DISABLED_ALPHA),
    ) {
        Layout(
            content = {
                Text(
                    control.text,
                    if (control.spoken == control.text) {
                        Modifier
                    } else {
                        Modifier.semantics { contentDescription = control.spoken }
                    },
                    autoSize = FullSizeOrSmaller(segmentStyle().fontSize),
                    softWrap = false,
                    maxLines = 1,
                    style = segmentStyle(),
                )
                control.icon?.let {
                    Icon(
                        painterResource(it),
                        contentDescription = null,
                        tint = if (control.isPicked) content else colors.primary,
                    )
                }
            },
        ) { parts, constraints ->
            val width = constraints.maxWidth
            // The icon is there where that leaves the text at its full size
            val fit = listOf(RoomyFit, CloseFit).firstOrNull {
                parts.size > 1 && width >= textWidth + (it.padding * 2 + it.icon + it.iconGap).roundToPx()
            } ?: BareFit
            val icon = if (fit === BareFit) {
                null
            } else {
                parts[1].measure(Constraints.fixed(fit.icon.roundToPx(), fit.icon.roundToPx()))
            }
            val beforeTheText = if (icon == null) 0 else icon.width + fit.iconGap.roundToPx()
            val room = width - beforeTheText - 2 * LeastPadding.roundToPx()
            val text = parts[0].measure(Constraints(maxWidth = room.coerceAtLeast(1)))
            val height = maxOf(constraints.minHeight, text.height)
            layout(width, height) {
                val x = (width - text.width - beforeTheText) / 2
                icon?.placeRelative(x, (height - icon.height) / 2)
                text.placeRelative(x + beforeTheText, (height - text.height) / 2)
            }
        }
    }
}

private val LeastPadding = 4.dp

// Material's own
private const val DISABLED_ALPHA = 0.38f

// StepBased by itself can stop just short of the full size, as its steps begin at the smallest
internal data class FullSizeOrSmaller(private val full: TextUnit) : TextAutoSize {
    private val smaller = TextAutoSize.StepBased(minFontSize = 4.sp, maxFontSize = full)

    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit =
        if (performLayout(constraints, text, full).hasVisualOverflow) {
            with(smaller) { getFontSize(constraints, text) }
        } else {
            full
        }
}

// ---- The button ----

/**
 * Saves the check-in, and says which: in or out, and its day and time. It saves what it said when
 * the finger went down on it. The clock may go on before the finger lifts, and make something else
 * of it.
 *
 * It is never disabled for the keys: what is disabled cannot have the focus, and someone who checks
 * in with a keyboard would lose their place. TalkBack is told that it is, and nothing comes of a
 * click.
 */
@Composable
private fun CheckInButton(
    next: NextCheckIn,
    today: LocalDate,
    openList: String?,
    enabled: Boolean,
    onCheckIn: (next: NextCheckIn, byTouch: Boolean) -> Unit,
    focus: FocusRequester,
    isTight: Boolean,
    isAlone: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val isSaved = next.action == NextCheckIn.Action.NONE_AS_IT_IS_SAVED
    val works = enabled && next.canBeSaved
    val worksNow by rememberUpdatedState(works)
    val shown by rememberUpdatedState(next)
    var shownAtTouch by remember { mutableStateOf<NextCheckIn?>(null) }
    val label = when (next.action) {
        NextCheckIn.Action.CHECK_IN -> stringResource(R.string.checkInButton)
        NextCheckIn.Action.CHECK_OUT -> stringResource(R.string.checkOutButton)
        NextCheckIn.Action.NONE_AS_IT_IS_SAVED ->
            stringResource(if (next.freeFrom != null) R.string.savedButton else R.string.alreadySavedButton)
        null -> null
    }
    // A check-in after a break in the night is for the day before. The line says so if it is there, whole, and about that.
    // Of a check-out, it always says since when it is.
    val goesOnWith = next.day?.takeIf {
        val isCheckIn = next.action == NextCheckIn.Action.CHECK_IN
        it != next.moment.toLocalDate() && next.canBeSaved &&
            (isAlone || isCheckIn && (next.isJustSaved || isTight || next.line is NextCheckIn.Line.LaterToday))
    }
    Surface(
        onClick = {
            if (worksNow) {
                onCheckIn(shownAtTouch ?: shown, shownAtTouch != null)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .testTag(TestTags.CHECK_IN_BUTTON)
            .heightIn(min = if (isTight) 48.dp else 64.dp)
            .ignoringTouchesThatBeginWhile { !worksNow }
            .whileTouched { shownAtTouch = if (it) shown else null }
            .semantics {
                role = Role.Button
                if (!works) {
                    disabled()
                }
            },
        shape = RoundedCornerShape(32.dp),
        color = when {
            isSaved -> colors.primaryContainer
            next.action == null -> colors.surfaceContainerHighest
            else -> colors.primary
        },
        contentColor = when {
            isSaved -> colors.onPrimaryContainer
            next.action == null -> colors.onSurfaceVariant
            else -> colors.onPrimary
        },
    ) {
        // No contentDescription: TalkBack and Voice Access use the text, and "tap Check In" only
        // works when the spoken name contains what is on the button
        Column(
            Modifier.padding(horizontal = if (isTight) 16.dp else 24.dp, vertical = if (isTight) 2.dp else 6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val style = if (isTight) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge
            if (label != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isSaved) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(label, style = style)
                }
            }
            val time = goesOnWith?.let { stringResource(R.string.timeForDay, next.moment.timeInOnePiece(), it.asText(today)) }
                ?: stringResource(R.string.dayAndTime, next.moment.day(today), next.moment.timeInOnePiece())
            Text(
                next.freeFrom?.let { stringResource(R.string.freeFrom, it.timeInOnePiece()) }
                    ?: openList?.let { stringResource(R.string.listAndTime, it, time) }
                    ?: time,
                Modifier.testTag(TestTags.CHECK_IN_WHEN),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * What the button calls the list [name], of all [names]. The start of a long one says which it is, and what comes after it
 * is what the button is for. If another starts in the same way, the end says it as well, or else all of it.
 */
internal fun nameOnTheButton(name: String, names: List<String>): String =
    listOf(String::shortened, String::shortenedInTheMiddle).firstNotNullOfOrNull { shortened ->
        shortened(name).takeIf { short -> names.count { shortened(it) == short } == 1 }
    } ?: name

private fun String.shortened(): String =
    if (length <= LONGEST_ON_THE_BUTTON) this else TimeList.cut(this, LONGEST_ON_THE_BUTTON - 1).trimEnd() + "…"

private fun String.shortenedInTheMiddle(): String {
    if (length <= LONGEST_ON_THE_BUTTON) {
        return this
    }
    val end = takeLast(LONGEST_ON_THE_BUTTON / 2 - 1).let { if (it.first().isLowSurrogate()) it.drop(1) else it }
    return TimeList.cut(this, LONGEST_ON_THE_BUTTON / 2).trimEnd() + "…" + end.trimStart()
}

private const val LONGEST_ON_THE_BUTTON = 20
