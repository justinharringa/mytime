package com.harringa.mytime.ui

import android.content.res.Resources
import android.text.format.DateFormat
import android.view.ViewConfiguration
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.harringa.mytime.R
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.transfer.describe
import com.harringa.mytime.transfer.title
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.fullDate
import com.harringa.mytime.view.earliestFirst
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Date
import kotlinx.coroutines.withTimeoutOrNull
import com.harringa.mytime.view.shortDate

/**
 * The check-ins as they were read from the database, one row per day.
 *
 * @param checkInsByDate each day's check-ins, in any order. The rows follow the map's order,
 * and a day without check-ins gets no row.
 * @param keepsItsPlace whether the list stays where the user has scrolled it to, and TalkBack
 * on the day it was reading, when this takes the place of the check-ins it showed: after a
 * delete, that is the day whose total just changed. Otherwise the list shows its start, which
 * is where a new check-in is.
 * @param showing a day that the list shows instead: one further down that has a new check-in. The
 * list stays where it is if the day is in view.
 */
class CheckInList @JvmOverloads constructor(
    checkInsByDate: Map<LocalDate, List<ListedCheckIn>>,
    val keepsItsPlace: Boolean = false,
    val showing: LocalDate? = null,
) {
    private val shown = checkInsByDate.filterValues { it.isNotEmpty() }

    /** Each row's day */
    val dates: List<LocalDate> = shown.keys.toList()

    /**
     * Each row's check-ins, earliest first, and those at the same time in the order they were
     * saved: "the second 09:00" is the same one each time the list is read
     */
    val days: List<List<ListedCheckIn>> = shown.values.map { it.earliestFirst() }
}

/**
 * The main screen: the list of days, and under it the time of the next check-in, what there is
 * to pick for it, and the Check In button.
 *
 * Edge to edge: the top bar's colour goes up behind the status bar, and nothing that can be
 * read or tapped is under a system bar or a display cutout. Material's Scaffold and top bar
 * see to that for what they place, and the check-in bar does for itself.
 *
 * @param checkIns the list, or null until it has been read for the first time
 * @param dailyTarget the total at which a day has reached its target
 * @param leftHanded whether Check In is on the left of the screen, with the time on its right
 * @param checkInTime what the user has picked the check-in to be for
 * @param now the clock, which says what time that is
 * @param onPickTime called when the user picks one of the times that need no time picker, or
 * another day for the one that was set in it
 * @param onCustom called when the user picks to set the time
 * @param customTime the time picker while it is open, or null
 * @param onCustomPicked called when the user has set the time in the picker and confirmed it
 * @param onCustomClosed called when the user closes the picker without
 * @param onOtherDay called when the user picks to choose the day of the time they have set
 * @param otherDay the date picker for that while it is open, or null
 * @param onOtherDayPicked called when the user has selected the day in the picker and confirmed it
 * @param onOtherDayClosed called when the user closes the picker without
 * @param ignoresTaps whether a tap that begins now, in the list or under it, is dropped: see
 * [ignoringTouchesThatBeginWhile]
 * @param message the outcome of an export or import to tell the user now, or null
 * @param onMessageRead called when the user has dismissed the message about an outcome
 * @param onAddTo called with a day that is missing a check-in when the user taps it, or presses
 * Enter on the row that the keys have chosen
 * @param onNothingToAdd called instead for a day that is not missing one
 * @param onDeleteFrom called with a day's check-ins, as its row shows them, when the user asks
 * to delete one of them: by a long press on the row, by the action the row offers TalkBack, or
 * by holding Enter down on the row that the keys have chosen
 * @param deleteQuestion what the screen is asking about a delete now, or null. The other three
 * are [DeleteQuestionDialog]'s.
 */
@Composable
fun MainScreen(
    checkIns: CheckInList?,
    dailyTarget: Duration,
    leftHanded: Boolean,
    checkInTime: CheckInTime,
    now: ZonedDateTime,
    onPickTime: (CheckInTime) -> Unit,
    onCustom: () -> Unit,
    customTime: CustomTime?,
    onCustomPicked: (CustomTime) -> Unit,
    onCustomClosed: (CustomTime) -> Unit,
    onOtherDay: () -> Unit,
    otherDay: OtherDay?,
    onOtherDayPicked: (OtherDay, LocalDate) -> Unit,
    onOtherDayClosed: (OtherDay) -> Unit,
    checkInEnabled: Boolean,
    onCheckIn: () -> Unit,
    ignoresTaps: () -> Boolean,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onSettings: () -> Unit,
    onHelp: () -> Unit,
    onAbout: () -> Unit,
    message: TransferOutcomes.Unseen?,
    onMessageRead: (TransferOutcomes.Unseen) -> Unit,
    onAddTo: (LocalDate) -> Unit,
    onNothingToAdd: () -> Unit,
    onDeleteFrom: (List<ListedCheckIn>) -> Unit,
    deleteQuestion: DeleteQuestion?,
    onDeletePicked: (ListedCheckIn) -> Unit,
    onDelete: (ListedCheckIn) -> Unit,
    onDeleteQuestionClosed: (DeleteQuestion) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), Modifier.testTag(TestTags.SCREEN_TITLE)) },
                actions = { MainMenu(onExport, onImport, onSettings, onHelp, onAbout) },
            )
        },
        bottomBar = {
            CheckInBar(
                leftHanded = leftHanded,
                picked = checkInTime,
                now = now,
                onPick = onPickTime,
                onCustom = onCustom,
                onOtherDay = onOtherDay,
                enabled = checkInEnabled,
                onCheckIn = onCheckIn,
                ignoresTouch = ignoresTaps,
            )
        },
    ) { padding ->
        if (checkIns != null) {
            DayList(
                checkIns, dailyTarget, now, padding, ignoresTaps, onAddTo, onNothingToAdd, onDeleteFrom,
            )
            if (checkIns.days.isEmpty()) {
                NoCheckInsYet(Modifier.padding(padding))
            }
        }
    }
    if (customTime != null) {
        // A picker of its own each time it opens, and the same one after a rotation: its fields
        // find their text again by this
        key(customTime.id) {
            CustomTimeDialog(
                customTime,
                onPick = { onCustomPicked(customTime) },
                onClose = { onCustomClosed(customTime) },
            )
        }
    }
    if (otherDay != null) {
        key(otherDay.id) {
            OtherDayDialog(
                otherDay,
                onPick = { day -> onOtherDayPicked(otherDay, day) },
                onClose = { onOtherDayClosed(otherDay) },
            )
        }
    }
    if (deleteQuestion != null) {
        DeleteQuestionDialog(deleteQuestion, onDeletePicked, onDelete, onDeleteQuestionClosed)
    }
    if (message != null) {
        // A message of its own for each outcome, so TalkBack reads the next one when it opens
        key(message) {
            OutcomeMessage(message, onRead = { onMessageRead(message) })
        }
    }
}

// The overflow menu. To add an entry: an item here, and what it does in MyTimeMainActivity.
// About stays last.
@Composable
private fun MainMenu(
    onExport: () -> Unit,
    onImport: () -> Unit,
    onSettings: () -> Unit,
    onHelp: () -> Unit,
    onAbout: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                painterResource(R.drawable.ic_more_vert),
                contentDescription = stringResource(R.string.moreOptions),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // TalkBack reads an item's text: no contentDescription, which would replace it
            for ((title, action) in listOf(
                R.string.exportTitle to onExport,
                R.string.importTitle to onImport,
                R.string.settingsTitle to onSettings,
                R.string.helpTitle to onHelp,
                R.string.aboutTitle to onAbout,
            )) {
                DropdownMenuItem(
                    text = { Text(stringResource(title)) },
                    onClick = {
                        // Once: the menu takes a moment to close, with its items still
                        // under the finger
                        if (open) {
                            open = false
                            action()
                        }
                    },
                )
            }
        }
    }
}

// Who has just installed the app sees what to do, and not an empty screen
@Composable
private fun NoCheckInsYet(modifier: Modifier) {
    Text(
        stringResource(R.string.noCheckInsYet),
        modifier
            .fillMaxSize()
            // Large text on a low screen
            .verticalScroll(rememberScrollState())
            .padding(dimensionResource(R.dimen.activity_horizontal_margin))
            .testTag(TestTags.NO_CHECK_INS),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun DayList(
    checkIns: CheckInList,
    dailyTarget: Duration,
    now: ZonedDateTime,
    padding: PaddingValues,
    ignoresTaps: () -> Boolean,
    onAddTo: (LocalDate) -> Unit,
    onNothingToAdd: () -> Unit,
    onDeleteFrom: (List<ListedCheckIn>) -> Unit,
) {
    val state = rememberLazyListState()
    // Whenever the list has been read again, it shows its start: the newest day, which is
    // where a check-in just made has gone. Not after a delete, or for one of an earlier day.
    LaunchedEffect(checkIns) {
        val row = checkIns.dates.indexOf(checkIns.showing)
        if (row >= 0) {
            if (!state.showsAllOf(checkIns.dates[row].toEpochDay())) {
                state.scrollToItem(row)
            }
        } else if (!checkIns.keepsItsPlace) {
            state.scrollToItem(0)
        }
    }
    // Each row's day as it shows it, worked out when the row comes into view
    fun dayOf(row: Int, resources: Resources) = Day.of(checkIns.days[row].map { it.moment }, dailyTarget, resources)
    val listDescription = stringResource(R.string.checkInListDescription)
    val resources = LocalResources.current
    // For a keyboard or a D-pad the list is one stop, as the old list was: it takes the focus,
    // and the keys then go from row to row. The row they have chosen shows it, and Enter
    // on it is a tap, or held down what a long press is for a finger.
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    var chosen by remember { mutableIntStateOf(0) }
    val rowForKeys by remember { derivedStateOf { state.rowForKeys(chosen) } }
    // Only to who uses keys. The list keeps the focus when the user goes on with a finger,
    // and in touch mode the system may hand it the focus that something else gave up.
    val showsItsRow = focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val step = with(LocalDensity.current) { KeyboardScrollStep.toPx() }
    val press = remember { KeyPress() }
    LazyColumn(
        modifier = Modifier
            // Between the bars, not behind them: what is under the list is under it for a
            // D-pad too
            .padding(padding)
            .fillMaxSize()
            .testTag(TestTags.CHECK_IN_LIST)
            .semantics { contentDescription = listDescription }
            .rowsChosenByKeys(
                state,
                step = step,
                chosen = { rowForKeys },
                choose = { chosen = it },
                press = press,
                onClick = { row ->
                    if (row in checkIns.days.indices) {
                        if (dayOf(row, resources).isMissingACheckIn) onAddTo(checkIns.dates[row]) else onNothingToAdd()
                    }
                },
                onLongPress = { row -> checkIns.days.getOrNull(row)?.let(onDeleteFrom) },
            )
            // With no row there is nothing to show the focus, and nothing for a key to do
            .focusable(enabled = checkIns.days.isNotEmpty(), interactionSource = interactions),
        state = state,
    ) {
        // A row is its day's for as long as the day is in the list, whatever is read anew or
        // deleted around it. So TalkBack stays on the day it was reading, and a finger that
        // is held on a row while the list changes is still on that day, or on none.
        itemsIndexed(checkIns.days, key = { row, _ -> checkIns.dates[row].toEpochDay() }) { row, checkInsOfTheDay ->
            // Again when the list has been read again. And today's with every minute, as its total
            // counts up to now, and all when midnight has passed: what was open yesterday is
            // missing then.
            val today = now.toLocalDate()
            val minute = now.takeIf { checkIns.dates[row] == today }
            val day = remember(checkIns, checkInsOfTheDay, dailyTarget, resources, today, minute) {
                dayOf(row, resources)
            }
            DayRow(
                day,
                chosenByKeys = showsItsRow && row == rowForKeys,
                ignoresTaps = ignoresTaps,
                onTap = { if (day.isMissingACheckIn) onAddTo(day.date) else onNothingToAdd() },
                onDelete = { onDeleteFrom(checkInsOfTheDay) },
            )
        }
    }
}

// Whether all of the row with this key is in view
private fun LazyListState.showsAllOf(key: Any): Boolean = layoutInfo.visibleItemsInfo.any {
    it.key == key &&
        it.offset >= layoutInfo.viewportStartOffset && it.offset + it.size <= layoutInfo.viewportEndOffset
}

/**
 * One day's row. TalkBack reads it as one unit, [Day.spoken]: the three texts are hidden from
 * it, and none has a contentDescription of its own.
 *
 * @param chosenByKeys whether to show that the keys of a keyboard act on this row
 * @param ignoresTaps whether a tap that begins now is dropped. Not a long press, which is
 * nobody's second tap.
 * @param onTap called when the user taps the row. Accessibility services are told of it only
 * where it adds a check-in: what it says otherwise, they have as an action.
 * @param onDelete called when the user asks to delete one of the day's check-ins: with a long
 * press, or with the action that the row offers accessibility services for those who cannot
 * press and hold, or do not think to
 */
@Composable
private fun DayRow(
    day: Day,
    chosenByKeys: Boolean,
    ignoresTaps: () -> Boolean,
    onTap: () -> Unit,
    onDelete: () -> Unit,
) {
    val focusColor = MaterialTheme.colorScheme.primary
    val addLabel = stringResource(R.string.addMissingCheckInAction)
    val deleteLabel = stringResource(R.string.deleteCheckInTitle)
    // The row as it is now, for a press that began on an earlier one
    val tap by rememberUpdatedState(onTap)
    val delete by rememberUpdatedState(onDelete)
    val dropsTaps by rememberUpdatedState(ignoresTaps)
    val interactions = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(TestTags.DAY)
            .drawWithContent {
                drawContent()
                if (chosenByKeys) {
                    // All of it inside the row: none of it is on the days next to it
                    val width = FocusBorderWidth.toPx()
                    drawRect(
                        focusColor,
                        topLeft = Offset(width / 2, width / 2),
                        size = Size(size.width - width, size.height - width),
                        style = Stroke(width),
                    )
                }
            }
            // The row shows a finger that stays on it, and a tap
            .indication(interactions, LocalIndication.current)
            .pointerInput(Unit) {
                var dropped = false
                detectTapGestures(
                    onPress = { where ->
                        dropped = dropsTaps()
                        // Not at once: a finger that goes down to scroll the list, or for a
                        // tap, is not on its way to a long press
                        val gone = withTimeoutOrNull(ViewConfiguration.getTapTimeout().toLong()) {
                            tryAwaitRelease()
                        }
                        if (gone == null) {
                            val press = PressInteraction.Press(where)
                            interactions.emit(press)
                            val lifted = tryAwaitRelease()
                            interactions.emit(
                                if (lifted) PressInteraction.Release(press) else PressInteraction.Cancel(press),
                            )
                        } else if (gone && !dropped) {
                            val press = PressInteraction.Press(where)
                            interactions.emit(press)
                            interactions.emit(PressInteraction.Release(press))
                        }
                    },
                    onTap = {
                        if (!dropped) {
                            tap()
                        }
                    },
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        delete()
                    },
                )
            }
            .semantics(mergeDescendants = true) {
                contentDescription = day.spoken
                if (chosenByKeys) {
                    selected = true
                }
                if (day.isMissingACheckIn) {
                    onClick(addLabel) {
                        onTap()
                        true
                    }
                }
                // What a service does for a long press, and the same under its name in
                // TalkBack's menu of actions for the row
                onLongClick(deleteLabel) {
                    onDelete()
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction(deleteLabel) {
                        onDelete()
                        true
                    },
                )
            }
            .padding(dimensionResource(R.dimen.activity_horizontal_margin)),
    ) {
        // The total goes under the date where there is no room for both on one line, as with large
        // text. A date that is cut up to make room is hard to read.
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                day.dateText,
                modifier = Modifier
                    // At least this far from the total
                    .padding(end = 4.dp)
                    .testTag(TestTags.DAY_DATE)
                    .semantics { hideFromAccessibility() },
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium,
            )
            TotalOfTheDay(day)
        }
        Text(
            day.times,
            modifier = Modifier
                .testTag(TestTags.DAY_TIMES)
                .semantics { hideFromAccessibility() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun TotalOfTheDay(day: Day) {
    val totalColors = LocalTotalColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            day.total,
            modifier = Modifier
                .testTag(TestTags.DAY_TOTAL)
                .semantics { hideFromAccessibility() },
            color = if (day.reachedTarget) totalColors.reachedTarget else totalColors.belowTarget,
            style = MaterialTheme.typography.bodyLarge,
        )
        // Colour is not the only sign of a total at the target: it also gets a check mark.
        // Every row keeps the room for one, so the totals line up. A day to add a check-in to has
        // a plus sign there.
        Spacer(Modifier.width(4.dp))
        if (day.reachedTarget) {
            Icon(
                painterResource(R.drawable.ic_check),
                // TalkBack says the total in words
                contentDescription = null,
                modifier = Modifier
                    .size(CheckMarkSize)
                    .testTag(TestTags.TARGET_REACHED)
                    .semantics { hideFromAccessibility() },
                tint = totalColors.reachedTarget,
            )
        } else if (day.isMissingACheckIn) {
            Icon(
                painterResource(R.drawable.ic_add),
                // TalkBack says what a tap does
                contentDescription = null,
                modifier = Modifier
                    .size(CheckMarkSize)
                    .testTag(TestTags.ADDS_A_CHECK_IN)
                    .semantics { hideFromAccessibility() },
                tint = totalColors.belowTarget,
            )
        } else {
            Spacer(Modifier.size(CheckMarkSize))
        }
    }
}

private val CheckMarkSize = 18.dp

private val FocusBorderWidth = 2.dp

/**
 * @param spoken what TalkBack reads for it, where that is not the label
 * @param time what it picks, or null for Custom
 */
private class PickableTime(
    @param:StringRes val label: Int,
    val time: CheckInTime?,
    @param:StringRes val spoken: Int? = null,
)

// What a check-in can be for. The minute before now comes before it, and the one after comes after.
private val PickableTimes = listOf(
    PickableTime(R.string.customTime, null),
    PickableTime(R.string.minuteBefore, CheckInTime.FromNow(-1), R.string.minuteBeforeDescription),
    PickableTime(R.string.now, CheckInTime.NOW),
    PickableTime(R.string.minuteAfter, CheckInTime.FromNow(1), R.string.minuteAfterDescription),
)

// Under the list: what the check-in is for, the time that is, and the button that saves it
@Composable
private fun CheckInBar(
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
                // When the time picker, a question about a delete or the last message closes, nothing
                // opens in its place, and the second tap of a double tap on one of its buttons
                // reaches this screen. It must not check in, or pick another time than the one just set.
                .ignoringTouchesThatBeginWhile { ignoresTouch() }
                .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin)),
        ) {
            val density = LocalDensity.current
            val window = with(density) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }
            // Every row here is one that the list loses
            val savesHeight = window.height < LowScreen * density.fontScale
            val at = picked.at(now)
            // The day of the check-in, if that is not today, which nobody can tell from the time.
            // Of a time that the user has set always: it can be a guess, which they can put right.
            val anotherDay = at.toLocalDate() != now.toLocalDate()
            val showsTheDay = anotherDay || picked is CheckInTime.Custom
            // On a line of its own where it would be cut up between the time and the button
            val dayBesideTheTime = window.width >= WideScreen
            TimeOptions(picked, onPick, onCustom, inOneRow = savesHeight)
            if (showsTheDay && !dayBesideTheTime) {
                DayOfTheCheckIn(picked, now, onPick, onOtherDay)
            }
            TimeOfTheCheckIn(at, anotherDay, buttonsFirst = leftHanded) {
                // Always in the corner, with the day on its inner side
                if (leftHanded) {
                    CheckInButton(enabled, onCheckIn)
                }
                if (showsTheDay && dayBesideTheTime) {
                    DayOfTheCheckIn(picked, now, onPick, onOtherDay)
                }
                if (!leftHanded) {
                    CheckInButton(enabled, onCheckIn)
                }
            }
        }
    }
}

// Times the size of the text: a phone on its side, or a small one that is upright with large text
private val LowScreen = 300.dp
private val WideScreen = 500.dp

// "Now" and the minutes around it have the day that the clock gives them. The day of a time that
// the user has set is a button, which goes on to the next of yesterday, today and tomorrow, and
// has one beside it for any other day.
@Composable
private fun DayOfTheCheckIn(
    picked: CheckInTime,
    now: ZonedDateTime,
    onPick: (CheckInTime) -> Unit,
    onOtherDay: () -> Unit,
) {
    val resources = LocalResources.current
    val day = picked.at(now).toLocalDate()
    val shown = if (day == now.toLocalDate()) stringResource(R.string.today) else day.shortDate(resources, now.toLocalDate())
    if (picked !is CheckInTime.Custom) {
        Text(
            shown,
            modifier = Modifier
                .testTag(TestTags.CHECK_IN_DATE)
                // TalkBack says it with the time
                .semantics { hideFromAccessibility() },
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    // The calendar comes first: after the day, it would move to where the finger is when a shorter
    // date takes the place of a longer one
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onOtherDay) {
            Icon(
                painterResource(R.drawable.ic_calendar),
                contentDescription = stringResource(R.string.pickDay),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        SwitchedDay(picked, now, shown, onPick)
    }
}

@Composable
private fun SwitchedDay(
    picked: CheckInTime.Custom,
    now: ZonedDateTime,
    shown: String,
    onPick: (CheckInTime) -> Unit,
) {
    val resources = LocalResources.current
    val day = picked.at(now).toLocalDate()
    val spoken = if (day == now.toLocalDate()) shown else day.fullDate(resources)
    val switchTo = stringResource(R.string.switchDayAction, picked.nextDay(now).fullDate(resources))
    val switch = { onPick(picked.onTheNextDay(now)) }
    AssistChip(
        onClick = switch,
        label = {
            Text(
                shown,
                // In two lines rather than cut off, on a very narrow screen with large text
                Modifier.testTag(TestTags.CHECK_IN_DATE).semantics { contentDescription = spoken },
            )
        },
        modifier = Modifier.semantics {
            // "Double-tap to switch to ...", and the new day by itself once it is that
            onClick(switchTo) {
                switch()
                true
            }
            liveRegion = LiveRegionMode.Polite
        },
        trailingIcon = {
            Icon(
                painterResource(R.drawable.ic_switch),
                contentDescription = null,
                modifier = Modifier.size(AssistChipDefaults.IconSize),
            )
        },
    )
}

// One of four. They go on in a second row where the screen is not wide enough for all, or the
// text is large. Large text on a low screen leaves no room for more rows, which the list would
// lose: there they are in one that scrolls.
@Composable
private fun TimeOptions(
    picked: CheckInTime,
    onPick: (CheckInTime) -> Unit,
    onCustom: () -> Unit,
    inOneRow: Boolean,
) {
    val modifier = Modifier.testTag(TestTags.CHECK_IN_OPTIONS).selectableGroup()
    // With 8dp the four are just too wide for a phone of 360dp
    val space = Arrangement.spacedBy(4.dp)
    if (inOneRow) {
        Row(modifier.horizontalScroll(rememberScrollState()), space) {
            PickableTimes.forEach { TimeOption(it, picked, onPick, onCustom) }
        }
    } else {
        FlowRow(modifier, space) {
            PickableTimes.forEach { TimeOption(it, picked, onPick, onCustom) }
        }
    }
}

@Composable
private fun TimeOption(
    option: PickableTime,
    picked: CheckInTime,
    onPick: (CheckInTime) -> Unit,
    onCustom: () -> Unit,
) {
    val time = option.time
    val spoken = option.spoken?.let { stringResource(it) }
    val selected = if (time == null) picked is CheckInTime.Custom else picked == time
    // The one that is picked can be out of view, in a row that scrolls. All of it must be in view,
    // also what the check mark adds to it.
    val intoView = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(selected, size) {
        if (selected) {
            intoView.bringIntoView()
        }
    }
    FilterChip(
        selected = selected,
        // Custom opens the picker also when it is picked already, to change the time
        onClick = { if (time == null) onCustom() else onPick(time) },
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
        // Colour is not the only sign of the one that is picked
        leadingIcon = if (selected) {
            {
                Icon(
                    painterResource(R.drawable.ic_check),
                    // TalkBack says it is selected
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            }
        } else {
            null
        },
    )
}

// The time that Check In saves, as the system's clock shows a time, and the buttons for it.
// TalkBack is told its day with it if that is not today.
//
// The time is on one line: on two, or without its AM or PM, it would be hard to read, or wrong.
// With large text it gets smaller to stay beside the buttons, down to the size of the totals in
// the list. Where that is not enough the buttons go under it, all of them, so that the one for the
// day stays where it was tapped when the next day is shorter. In a window too low for that, the
// time gets as small as it must.
//
// The time is at the start of the line and the buttons are at its end, or the other way round
// with buttonsFirst.
@Composable
private fun TimeOfTheCheckIn(
    at: ZonedDateTime,
    anotherDay: Boolean,
    buttonsFirst: Boolean,
    buttons: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val shown = DateFormat.getTimeFormat(context)
        .format(Date.from(at.toInstant()))
    val spoken = if (anotherDay) {
        stringResource(R.string.checkInTimeAndDayDescription, shown, at.toLocalDate().fullDate(LocalResources.current))
    } else {
        stringResource(R.string.checkInTimeDescription, shown)
    }
    val style = MaterialTheme.typography.headlineSmall.run {
        copy(
            // Its lines get lower with the text. The theme's height in sp stays, or even grows: Android
            // makes large text grow less than small text.
            lineHeight = (lineHeight.value / fontSize.value).em,
            // As the screen, which autoSize does not see to: it goes by the language of the phone,
            // and has "PM 10:30" at the right in Urdu
            textDirection = when (LocalLayoutDirection.current) {
                LayoutDirection.Ltr -> TextDirection.Ltr
                LayoutDirection.Rtl -> TextDirection.Rtl
            },
            textAlign = if (buttonsFirst) TextAlign.End else TextAlign.Start,
        )
    }
    val measurer = rememberTextMeasurer()
    val fullHeight = measurer.measure(shown, style, maxLines = 1, softWrap = false).size.height
    val small = style.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize)
    val smallWidth = measurer.measure(shown, small, maxLines = 1, softWrap = false).size.width
    Layout(
        content = {
            Text(
                shown,
                modifier = Modifier
                    .testTag(TestTags.CHECK_IN_TIME)
                    .semantics { contentDescription = spoken },
                autoSize = FullSizeOrSmaller(style.fontSize),
                maxLines = 1,
                style = style,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                buttons()
            }
        },
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) { (timeText, buttonRow), constraints ->
        // First, so that Check In is there whatever the room
        val row = buttonRow.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val besideRow = (constraints.maxWidth - row.width - 8.dp.roundToPx()).coerceAtLeast(0)
        val under = smallWidth > besideRow && fullHeight + row.height <= constraints.maxHeight
        val timeWidth = if (under) constraints.maxWidth else besideRow
        val time = timeText.measure(
            Constraints(minWidth = timeWidth, maxWidth = timeWidth, maxHeight = constraints.maxHeight),
        )
        val height = if (under) time.height + row.height else maxOf(time.height, row.height)
        layout(constraints.maxWidth, height) {
            val middle = Alignment.CenterVertically
            time.placeRelative(
                if (buttonsFirst) constraints.maxWidth - time.width else 0,
                if (under) 0 else middle.align(time.height, height),
            )
            row.placeRelative(
                if (buttonsFirst) 0 else constraints.maxWidth - row.width,
                if (under) time.height else middle.align(row.height, height),
            )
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

@Composable
private fun CheckInButton(enabled: Boolean, onCheckIn: () -> Unit) {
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

// A dialog rather than a toast: it stays until the user has read it, and TalkBack reads its
// title and text when it opens.
@Composable
private fun OutcomeMessage(message: TransferOutcomes.Unseen, onRead: () -> Unit) {
    val resources = LocalResources.current
    AlertDialog(
        // Back, or OK. Not what takes the message away when another takes its place, or when
        // the screen is closed: the user has not read it then.
        onDismissRequest = onRead,
        // Enter may be down when the message opens, held on a day or on Check In. OK has the
        // focus then, and the key's release must not be the user's OK.
        modifier = Modifier.ignoringClickKeysHeldFromBefore(),
        confirmButton = {
            TextButton(onClick = onRead) { Text(stringResource(android.R.string.ok)) }
        },
        title = {
            Text(stringResource(message.outcome.title), Modifier.testTag(TestTags.MESSAGE_TITLE))
        },
        text = {
            // Scrolls where the screen is too low for it, as a phone on its side is for the
            // longer ones
            Text(
                message.outcome.describe(resources),
                Modifier.testTag(TestTags.MESSAGE_TEXT).verticalScroll(rememberScrollState()),
            )
        },
        // It opens when the export or import ends, which may be under a finger that is on its
        // way to Check In: a tap beside it must not count as having read it
        properties = DialogProperties(dismissOnClickOutside = false),
    )
}
