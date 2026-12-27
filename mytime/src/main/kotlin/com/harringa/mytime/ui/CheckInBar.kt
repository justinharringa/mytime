package com.harringa.mytime.ui

import android.os.SystemClock
import android.text.format.DateFormat
import android.view.ViewConfiguration
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.harringa.mytime.JustSaved
import com.harringa.mytime.R
import com.harringa.mytime.view.shortDate
import java.time.ZonedDateTime
import java.util.Date

/** @param spoken what TalkBack reads for it, where that is not the label */
private class PickableTime(
    @param:StringRes val label: Int,
    val time: CheckInTime,
    @param:StringRes val spoken: Int? = null,
)

// What a check-in can be for without setting a time. The minute before now comes before it, and
// the one after comes after, whichever side of the screen they are on.
private val PickableTimes = listOf(
    PickableTime(R.string.minuteBefore, CheckInTime.FromNow(-1), R.string.minuteBeforeDescription),
    PickableTime(R.string.now, CheckInTime.NOW),
    PickableTime(R.string.minuteAfter, CheckInTime.FromNow(1), R.string.minuteAfterDescription),
)

/**
 * The bar under the list: the day and the time that the next check-in is for, each a button that
 * changes it, and across from them the button that saves it, with now and the minutes around it
 * above that.
 *
 * @param leftHanded whether Check In is on the left. The two sides change places; what is on them
 * keeps its order.
 */
@Composable
internal fun CheckInBar(
    leftHanded: Boolean,
    picked: CheckInTime,
    now: ZonedDateTime,
    onPick: (CheckInTime) -> Unit,
    onCustom: () -> Unit,
    onOtherDay: () -> Unit,
    enabled: Boolean,
    onCheckIn: () -> Unit,
    ignoresTouch: () -> Boolean,
) {
    // A surface, in the colour of the bar at the top: the list goes on behind this bar, to the
    // edge of the screen, and must not show through it
    Surface(Modifier.fillMaxWidth().testTag(TestTags.CHECK_IN_BAR)) {
        Column(
            Modifier
                // What the screen keeps its content clear of: the system bars and a display cutout
                .windowInsetsPadding(
                    ScaffoldDefaults.contentWindowInsets
                        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                )
                // When a picker, a question about a delete or the last message closes, nothing
                // opens in its place, and the second tap of a double tap on one of its buttons
                // reaches this screen. It must not check in, or pick another time than the one just set.
                // Nor may that of a double tap on Check In.
                .ignoringTouchesThatBeginWhile { ignoresTouch() }
                .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin))
                .padding(bottom = 8.dp),
        ) {
            val density = LocalDensity.current
            val window = with(density) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }
            // Every row here is one that the list loses
            val savesHeight = window.height < LowScreen * density.fontScale
            val onItsSide = window.height < PhoneOnItsSide
            val at = picked.at(now)
            val today = now.toLocalDate()
            val day = at.toLocalDate()
            BarLayout(
                leftHanded = leftHanded,
                canBeOneRow = onItsSide || savesHeight,
                savesHeight = savesHeight,
                canStack = window.height >= RoomToStack,
                day = when (day) {
                    today -> stringResource(R.string.today)
                    else -> day.shortDate(LocalResources.current, today)
                },
                time = DateFormat.getTimeFormat(LocalContext.current).format(Date.from(at.toInstant())),
                // It can be a guess, or change when midnight passes, and is worth a word then.
                // That it is today again is what anyone would think.
                saysTheDay = day != today,
                onDay = onOtherDay,
                onTime = onCustom,
                options = { TimeOptions(picked, onPick, leftHanded, inOneRow = savesHeight) },
                button = { CheckInButton(enabled, onCheckIn, if (onItsSide || savesHeight) 48.dp else 56.dp) },
            )
        }
    }
}

// Times the size of the text: a phone on its side, or a small one that is upright with large text
private val LowScreen = 300.dp

// Lower than this, the day above the time would leave nothing of the list with large text
private val RoomToStack = 400.dp

// Android's own measure for one
private val PhoneOnItsSide = 480.dp

private val Gap = 8.dp

/**
 * Where the parts of the bar go. In this order, whichever fits first:
 * - all in one row, on a phone on its side
 * - the options above Check In, and the day and the time across from it
 * - Check In under the day and the time, as wide as the screen
 *
 * The time is the largest text here, and gets smaller only where it would not be beside Check In
 * otherwise, down to the size of the day. The day and the time have their icons where they take no
 * room from that. Neither is ever cut off: where one line is too narrow for both they are under each
 * other, or, in a window too low for that, as small as they must be.
 */
@Composable
private fun BarLayout(
    leftHanded: Boolean,
    canBeOneRow: Boolean,
    savesHeight: Boolean,
    canStack: Boolean,
    day: String,
    time: String,
    saysTheDay: Boolean,
    onDay: () -> Unit,
    onTime: () -> Unit,
    options: @Composable () -> Unit,
    button: @Composable () -> Unit,
) {
    val dayStyle = MaterialTheme.typography.bodyLarge.onOneLine()
    val timeStyle = MaterialTheme.typography.headlineSmall.onOneLine()
    val measurer = rememberTextMeasurer()
    fun widthOf(text: String, style: TextStyle) =
        measurer.measure(text, style, maxLines = 1, softWrap = false).size.width + 1
    val dayText = widthOf(day, dayStyle)
    val timeText = widthOf(time, timeStyle)
    val smallTimeText = widthOf(time, timeStyle.copy(fontSize = dayStyle.fontSize))
    Layout(
        content = {
            // The keys go through them in this order, and so does TalkBack, on either side
            Column(Modifier.semantics { isTraversalGroup = true; traversalIndex = 0f }) { options() }
            ValueButton(
                day, dayStyle, dayText, R.drawable.ic_calendar, TestTags.CHECK_IN_DATE,
                spoken = stringResource(R.string.checkInDayDescription, day),
                action = stringResource(R.string.changeDayAction),
                onClick = onDay,
                modifier = Modifier.semantics {
                    traversalIndex = 1f
                    if (saysTheDay) {
                        liveRegion = LiveRegionMode.Polite
                    }
                },
            )
            ValueButton(
                time, timeStyle, timeText, R.drawable.ic_clock, TestTags.CHECK_IN_TIME,
                spoken = stringResource(R.string.checkInTimeDescription, time),
                action = stringResource(R.string.changeTimeAction),
                onClick = onTime,
                modifier = Modifier.semantics { traversalIndex = 2f },
            )
            // The button is as wide as this is told to be
            Box(
                Modifier.semantics { isTraversalGroup = true; traversalIndex = 3f },
                propagateMinConstraints = true,
            ) { button() }
        },
        modifier = Modifier.fillMaxWidth().semantics { isTraversalGroup = true },
    ) { (optionsPart, dayPart, timePart, buttonPart), constraints ->
        val width = constraints.maxWidth
        val gap = Gap.roundToPx()
        val rowGap = if (canBeOneRow) 0 else gap
        val bare = 2 * ValuePadding.roundToPx()
        val icon = (ValueIcon + ValueIconGap).roundToPx()
        val dayWidth = dayText + bare
        val timeWidth = timeText + bare
        val least = dayWidth + gap + smallTimeText + bare

        val buttonWidth = buttonPart.maxIntrinsicWidth(Constraints.Infinity)
        val beside = width - buttonWidth - gap
        // In a low window a little smaller is better than one more row that the list loses
        val enough = if (savesHeight) least * 0.9f else least.toFloat()
        val buttonUnder = beside < enough
        val room = if (buttonUnder) width else beside
        val wraps = room < enough && canStack

        val (dayTakes, timeTakes) = when {
            wraps -> minOf(dayWidth, room) to minOf(timeWidth, room)
            dayWidth + gap + timeWidth + 2 * icon <= room -> dayWidth + icon to timeWidth + icon
            dayWidth + gap + timeWidth <= room -> dayWidth to timeWidth
            least <= room -> dayWidth to room - gap - dayWidth
            else -> {
                val both = (room - gap).coerceAtLeast(2)
                val forTheDay = (both.toLong() * dayWidth / (least - gap)).toInt().coerceIn(1, both - 1)
                forTheDay to both - forTheDay
            }
        }
        val dayAt = dayPart.measure(Constraints(minWidth = dayTakes, maxWidth = dayTakes))
        val timeAt = timePart.measure(Constraints(minWidth = timeTakes, maxWidth = timeTakes))
        val buttonAt = buttonPart.measure(
            if (buttonUnder) Constraints(minWidth = width, maxWidth = width) else Constraints(maxWidth = width),
        )
        val valuesWidth = if (wraps) maxOf(dayTakes, timeTakes) else dayTakes + gap + timeTakes
        val valuesHeight = if (wraps) dayAt.height + gap + timeAt.height else maxOf(dayAt.height, timeAt.height)

        val left = beside - valuesWidth - 2 * gap
        val inOneRow = canBeOneRow && !buttonUnder && optionsPart.maxIntrinsicWidth(Constraints.Infinity) <= left
        val optionsAt = optionsPart.measure(Constraints(maxWidth = if (inOneRow) left else width))

        val firstRow = if (inOneRow) 0 else optionsAt.height + rowGap
        val row = when {
            buttonUnder -> valuesHeight + rowGap + buttonAt.height
            inOneRow -> maxOf(valuesHeight, buttonAt.height, optionsAt.height)
            else -> maxOf(valuesHeight, buttonAt.height)
        }
        layout(width, firstRow + row) {
            fun middle(height: Int) = firstRow + Alignment.CenterVertically.align(height, row)
            // From the edge that Check In is at
            fun place(x: Int, itsWidth: Int) = if (leftHanded) x else width - x - itsWidth
            optionsAt.placeRelative(
                place(if (inOneRow) buttonAt.width + gap else 0, optionsAt.width),
                if (inOneRow) middle(optionsAt.height) else 0,
            )
            val valuesX = if (leftHanded) width - valuesWidth else 0
            val valuesY = if (buttonUnder) firstRow else middle(valuesHeight)
            if (wraps) {
                dayAt.placeRelative(if (leftHanded) width - dayTakes else 0, valuesY)
                timeAt.placeRelative(if (leftHanded) width - timeTakes else 0, valuesY + dayAt.height + gap)
            } else {
                dayAt.placeRelative(valuesX, valuesY + (valuesHeight - dayAt.height) / 2)
                timeAt.placeRelative(valuesX + dayTakes + gap, valuesY + (valuesHeight - timeAt.height) / 2)
            }
            buttonAt.placeRelative(
                place(0, buttonAt.width),
                if (buttonUnder) firstRow + valuesHeight + rowGap else middle(buttonAt.height),
            )
        }
    }
}

@Composable
private fun TextStyle.onOneLine(): TextStyle = copy(
    // Its lines get lower with the text. The theme's height in sp stays, or even grows: Android
    // makes large text grow less than small text.
    lineHeight = (lineHeight.value / fontSize.value).em,
    // As the screen, which autoSize does not see to: it goes by the language of the phone, and has
    // "PM 10:30" at the right in Urdu
    textDirection = when (LocalLayoutDirection.current) {
        LayoutDirection.Ltr -> TextDirection.Ltr
        LayoutDirection.Rtl -> TextDirection.Rtl
    },
)

private val ValuePadding = 10.dp
private val ValueIcon = 18.dp
private val ValueIconGap = 6.dp

/**
 * The day or the time that Check In saves, as a button that changes it.
 *
 * It is as wide as it is told to be. The icon is there where that is enough for the whole text
 * beside it, at its full size. TalkBack and Voice Access get the text first: "tap Today".
 *
 * @param textWidth of [text] in [style], in pixels
 * @param spoken what TalkBack reads for it
 * @param action what a tap does, which TalkBack reads after "Double-tap to"
 */
@Composable
private fun ValueButton(
    text: String,
    style: TextStyle,
    textWidth: Int,
    @DrawableRes icon: Int,
    tag: String,
    spoken: String,
    action: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics {
            role = Role.Button
            onClick(action) {
                onClick()
                true
            }
        },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Layout(
            content = {
                Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text,
                    Modifier.testTag(tag).semantics { contentDescription = spoken },
                    autoSize = FullSizeOrSmaller(style.fontSize),
                    maxLines = 1,
                    style = style,
                )
            },
            modifier = Modifier.padding(horizontal = ValuePadding, vertical = 4.dp),
        ) { (iconPart, textPart), constraints ->
            val size = ValueIcon.roundToPx()
            val beforeTheText = size + ValueIconGap.roundToPx()
            val hasIcon = constraints.maxWidth >= textWidth + beforeTheText
            val iconAt = iconPart.measure(Constraints.fixed(size, size))
            val textAt = textPart.measure(
                Constraints(maxWidth = constraints.maxWidth - if (hasIcon) beforeTheText else 0),
            )
            val height = maxOf(constraints.minHeight, textAt.height)
            layout(constraints.maxWidth, height) {
                // The whole of them in the middle, for a button that is wider than they are
                val start = (constraints.maxWidth - textAt.width - if (hasIcon) beforeTheText else 0) / 2
                if (hasIcon) {
                    iconAt.placeRelative(start, (height - size) / 2)
                }
                textAt.placeRelative(start + if (hasIcon) beforeTheText else 0, (height - textAt.height) / 2)
            }
        }
    }
}

// StepBased by itself can stop just short of the full size, as its steps begin at the smallest
private data class FullSizeOrSmaller(private val full: TextUnit) : TextAutoSize {
    private val smaller = TextAutoSize.StepBased(minFontSize = 4.sp, maxFontSize = full)

    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit =
        if (performLayout(constraints, text, full).hasVisualOverflow) {
            with(smaller) { getFontSize(constraints, text) }
        } else {
            full
        }
}

// One of three, or none while the user has set another time. They go on in a second row where the
// screen is too narrow for large text. On a low screen that would leave too little for the list:
// there they are in one row that scrolls.
@Composable
private fun TimeOptions(
    picked: CheckInTime,
    onPick: (CheckInTime) -> Unit,
    leftHanded: Boolean,
    inOneRow: Boolean,
) {
    val modifier = Modifier.testTag(TestTags.CHECK_IN_OPTIONS).selectableGroup()
    val space = Arrangement.spacedBy(Gap, if (leftHanded) Alignment.Start else Alignment.End)
    if (inOneRow) {
        Row(modifier.horizontalScroll(rememberScrollState()), space) {
            PickableTimes.forEach { TimeOption(it, picked, onPick) }
        }
    } else {
        FlowRow(modifier, space) {
            PickableTimes.forEach { TimeOption(it, picked, onPick) }
        }
    }
}

@Composable
private fun TimeOption(option: PickableTime, picked: CheckInTime, onPick: (CheckInTime) -> Unit) {
    val spoken = option.spoken?.let { stringResource(it) }
    val selected = picked == option.time
    // The one that is picked can be out of view, in a row that scrolls
    val intoView = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(selected, size) {
        if (selected) {
            intoView.bringIntoView()
        }
    }
    FilterChip(
        selected = selected,
        onClick = { onPick(option.time) },
        label = {
            Text(
                stringResource(option.label),
                if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken },
                maxLines = 1,
            )
        },
        // A chip calls itself a box to tick, of which there can be more than one
        modifier = Modifier
            .bringIntoViewRequester(intoView)
            .onSizeChanged { size = it }
            .semantics { role = Role.RadioButton },
        // No check mark: in the list that is a day that has reached its target, and it would push
        // the others aside. The one that is picked is dark where the others are light, or the
        // other way round, which can be told without seeing colours.
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondary,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondary,
        ),
    )
}

@Composable
private fun CheckInButton(enabled: Boolean, onCheckIn: () -> Unit, height: Dp) {
    // With a keyboard: the button is disabled while a check-in is saved, and what is disabled
    // cannot have the focus, which goes elsewhere. The button gets it back with the next
    // check-in in mind, if the save is what took it away.
    val enabledNow by rememberUpdatedState(enabled)
    val buttonFocus = remember { FocusRequester() }
    var focusTakenByTheSave by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) {
        if (enabled && focusTakenByTheSave) {
            focusTakenByTheSave = false
            buttonFocus.requestFocus()
        }
    }
    // No contentDescription: TalkBack and Voice Access use the label, and "tap Check In" only
    // works when the spoken name contains the text on the button
    Button(
        onClick = onCheckIn,
        modifier = Modifier
            .heightIn(min = height)
            .focusRequester(buttonFocus)
            // Lost while disabled: the user's own Tab leaves an enabled button
            .onFocusChanged {
                if (!it.isFocused && !enabledNow) {
                    focusTakenByTheSave = true
                }
            },
        enabled = enabled,
    ) {
        Text(stringResource(R.string.checkInButton), maxLines = 1)
    }
}

/**
 * Says what was saved, and offers to undo it, for some ten seconds: Android makes that longer for
 * those who have asked it to. TalkBack reads it by itself.
 *
 * Once the user is done with it [onSeen] is called, but not when the screen goes: the next one,
 * after a rotation, shows it again.
 */
@Composable
internal fun JustSavedMessage(
    saved: JustSaved?,
    now: ZonedDateTime,
    onUndo: (JustSaved) -> Unit,
    onSeen: (JustSaved) -> Unit,
) {
    val host = remember { SnackbarHostState() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val undo = stringResource(R.string.undoButton)
    LaunchedEffect(saved) {
        if (saved != null) {
            val moment = saved.checkIn.moment
            // As the bar has shown it
            val time = DateFormat.getTimeFormat(context).format(Date.from(moment.toInstant()))
            val today = now.toLocalDate()
            val text = if (moment.toLocalDate() == today) {
                resources.getString(R.string.checkInSavedMessage, time)
            } else {
                resources.getString(
                    R.string.checkInSavedOnDayMessage, time, moment.toLocalDate().shortDate(resources, today),
                )
            }
            when (host.showSnackbar(text, undo, duration = SnackbarDuration.Long)) {
                SnackbarResult.ActionPerformed -> onUndo(saved)
                SnackbarResult.Dismissed -> onSeen(saved)
            }
        }
    }
    SnackbarHost(host) { message ->
        // It comes up over the end of the list, where a finger may be on its way to a day
        val shownAt = remember(message) { SystemClock.uptimeMillis() }
        key(message) {
            Snackbar(
                message,
                Modifier.ignoringTouchesThatBeginWhile { it - shownAt < ViewConfiguration.getDoubleTapTimeout() },
            )
        }
    }
}
