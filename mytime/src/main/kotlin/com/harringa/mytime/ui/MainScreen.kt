package com.harringa.mytime.ui

import android.view.ViewGroup
import android.widget.TimePicker
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import com.harringa.mytime.R
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.transfer.describe
import com.harringa.mytime.transfer.title
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The check-ins as they were read from the database, one row per day.
 *
 * @param checkInsByDate each day's check-ins, in any order. The rows follow the map's order,
 * and a day without check-ins gets no row.
 */
class CheckInList(checkInsByDate: Map<LocalDate, List<LocalDateTime>>) {

    /** Each row's check-ins, earliest first */
    val days: List<List<LocalDateTime>> =
        checkInsByDate.values.filter { it.isNotEmpty() }.map { it.sorted() }
}

/**
 * The main screen: the list of days, and under it the time picker and the Check In button.
 *
 * Edge to edge: the top bar's colour goes up behind the status bar, and nothing that can be
 * read or tapped is under a system bar or a display cutout. Material's Scaffold and top bar
 * see to that for what they place, and the check-in bar does for itself.
 *
 * @param checkIns the list, or null until it has been read for the first time
 * @param timePicker the picker, which belongs to the activity: its time is set there
 * @param message the outcome of an export or import to tell the user now, or null
 * @param onMessageRead called when the user has dismissed the message about an outcome
 */
@Composable
fun MainScreen(
    checkIns: CheckInList?,
    timePicker: TimePicker,
    checkInEnabled: Boolean,
    onCheckIn: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onAbout: () -> Unit,
    message: TransferOutcomes.Unseen?,
    onMessageRead: (TransferOutcomes.Unseen) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), Modifier.testTag(TestTags.SCREEN_TITLE)) },
                actions = { MainMenu(onExport = onExport, onImport = onImport, onAbout = onAbout) },
            )
        },
        bottomBar = {
            CheckInBar(timePicker = timePicker, enabled = checkInEnabled, onCheckIn = onCheckIn)
        },
    ) { padding ->
        if (checkIns != null) {
            DayList(checkIns, padding)
        }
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
private fun MainMenu(onExport: () -> Unit, onImport: () -> Unit, onAbout: () -> Unit) {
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

@Composable
private fun DayList(checkIns: CheckInList, padding: PaddingValues) {
    val state = rememberLazyListState()
    // Whenever the list has been read again, it shows its start: the newest day, which is
    // where a check-in just made has gone
    LaunchedEffect(checkIns) { state.scrollToItem(0) }
    val listDescription = stringResource(R.string.checkInListDescription)
    val resources = LocalResources.current
    // For a keyboard or a D-pad the list is one stop, as the old list was: it takes the focus,
    // shows that it has it, and the keys then scroll it. Nothing in it can be chosen.
    val scope = rememberCoroutineScope()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    // The border is for who uses keys. The list keeps the focus when the user goes on with a
    // finger, and in touch mode the system may hand it the focus that something else gave up.
    val inputMode = LocalInputModeManager.current
    val focusColor = MaterialTheme.colorScheme.primary
    val step = with(LocalDensity.current) { KeyboardScrollStep.toPx() }
    LazyColumn(
        modifier = Modifier
            // Between the bars, not behind them: what is under the list is under it for a
            // D-pad too
            .padding(padding)
            .fillMaxSize()
            .testTag(TestTags.CHECK_IN_LIST)
            .semantics { contentDescription = listDescription }
            .scrolledByKeys(
                state,
                scope,
                step = step,
                // A step less than what is in view, so the eye finds its place again
                page = { state.layoutInfo.viewportSize.height - step },
            )
            .drawWithContent {
                drawContent()
                if (focused && inputMode.inputMode == InputMode.Keyboard) {
                    drawRect(focusColor, style = Stroke(FocusBorderWidth.toPx()))
                }
            }
            .focusable(interactionSource = interactions),
        state = state,
    ) {
        items(checkIns.days) { day ->
            // Worked out when the row comes into view, and again when the list has been read
            // again: today's total counts up to now
            DayRow(remember(checkIns, day, resources) { Day.of(day, resources) })
        }
    }
}

/**
 * One day's row. TalkBack reads it as one unit, [Day.spoken]: the three texts are hidden from
 * it, and none has a contentDescription of its own.
 */
@Composable
internal fun DayRow(day: Day, modifier: Modifier = Modifier) {
    val totalColors = LocalTotalColors.current
    Column(
        modifier
            .fillMaxWidth()
            .testTag(TestTags.DAY)
            .semantics(mergeDescendants = true) { contentDescription = day.spoken }
            .padding(dimensionResource(R.dimen.activity_horizontal_margin)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                day.dateText,
                modifier = Modifier
                    .weight(1f)
                    .testTag(TestTags.DAY_DATE)
                    .semantics { hideFromAccessibility() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                day.total,
                modifier = Modifier
                    .testTag(TestTags.DAY_TOTAL)
                    .semantics { hideFromAccessibility() },
                color = if (day.reachedTarget) totalColors.reachedTarget else totalColors.belowTarget,
                style = MaterialTheme.typography.bodyLarge,
            )
            // Colour is not the only sign of a total at the target: it also gets a check mark.
            // Every row keeps the room for one, so the totals line up.
            Spacer(Modifier.width(4.dp))
            if (day.reachedTarget) {
                Icon(
                    painterResource(R.drawable.ic_target_reached),
                    // TalkBack says the total in words
                    contentDescription = null,
                    modifier = Modifier
                        .size(CheckMarkSize)
                        .testTag(TestTags.TARGET_REACHED)
                        .semantics { hideFromAccessibility() },
                    tint = totalColors.reachedTarget,
                )
            } else {
                Spacer(Modifier.size(CheckMarkSize))
            }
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

private val CheckMarkSize = 18.dp

private val NarrowScreen = 360.dp
private val NarrowScreenButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

// Drawn on the list's edge, half of it inside
private val FocusBorderWidth = 4.dp

// The framework's time picker, as spinners, until the Material time picker takes its place.
// It is a view of the activity's, which sets and reads its time; this only gives it its place.
@Composable
private fun CheckInBar(timePicker: TimePicker, enabled: Boolean, onCheckIn: () -> Unit) {
    // The three spinners of a 12-hour clock and a button of Material's size are wider than a
    // narrow screen. The button then gives up some of the room around its label.
    val narrow = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.width.toDp() < NarrowScreen
    }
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
    // A surface, in the colour of the bar at the top: the list goes on behind this bar, to the
    // edge of the screen, and must not show through it
    Surface(Modifier.fillMaxWidth().testTag(TestTags.CHECK_IN_BAR)) {
        Row(
            // What the screen keeps its content clear of, the system bars and a display
            // cutout, and the keyboard that a tap on the hour or the minute brings up. The
            // window draws behind the keyboard too, so nothing else moves the picker and the
            // button above it. The larger of the two at the bottom: the keyboard's height
            // has the navigation bar's in it.
            Modifier.windowInsetsPadding(
                ScaffoldDefaults.contentWindowInsets
                    .union(WindowInsets.ime)
                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AndroidView(
                factory = {
                    // A view has one parent: the last composition may not have let go of it yet
                    (timePicker.parent as? ViewGroup)?.removeView(timePicker)
                    timePicker
                },
                // The room the button leaves, and no more: where that is too little the
                // picker loses its end, some of the AM/PM spinner at worst, and the button
                // is still not on it. A tap meant for AM or PM must not make a check-in.
                modifier = Modifier.weight(1f, fill = false).height(120.dp),
            )
            // No contentDescription: TalkBack and Voice Access use the label, and "tap Check
            // In" only works when the spoken name contains the text on the button
            Button(
                onClick = onCheckIn,
                modifier = Modifier
                    .padding(end = dimensionResource(R.dimen.activity_horizontal_margin))
                    .focusRequester(buttonFocus)
                    // Lost while disabled: the user's own Tab leaves an enabled button
                    .onFocusChanged {
                        if (!it.isFocused && !enabledNow) {
                            focusTakenByTheSave = true
                        }
                    },
                enabled = enabled,
                contentPadding =
                    if (narrow) NarrowScreenButtonPadding else ButtonDefaults.ContentPadding,
            ) {
                Text(stringResource(R.string.checkInButton), maxLines = 1)
            }
        }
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
