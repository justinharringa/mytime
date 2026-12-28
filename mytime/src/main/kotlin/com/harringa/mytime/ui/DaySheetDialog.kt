package com.harringa.mytime.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.harringa.mytime.JustChanged
import com.harringa.mytime.R
import com.harringa.mytime.view.PhoneClock
import com.harringa.mytime.view.fullDate
import com.harringa.mytime.view.inOnePiece
import com.harringa.mytime.view.inShort
import com.harringa.mytime.view.inWords
import com.harringa.mytime.view.isOnTheClockOf
import com.harringa.mytime.view.toSpeak
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

/** What the user can do in the sheet of a day. None of it but [save] and [undo] changes the database. */
interface DaySheetActions {

    /** Opens the time picker for the one with this [id], which is at [moment] now. */
    fun change(id: Long, moment: ZonedDateTime)

    fun delete(id: Long)

    /** Makes the one with this [id] what it was. A new one goes, and of a break the other one with it. */
    fun takeBack(id: Long)

    fun addATime()

    fun addABreak()

    /** The user has confirmed the time that is set in [picker]. */
    fun picked(picker: CustomTime)

    fun close(picker: CustomTime)

    fun save()

    fun undo(changed: JustChanged)

    /** Asks whether the changes can go. */
    fun askToDiscard()

    /** The answer is that they stay. */
    fun keepEditing()

    /** Closes the sheet, with what is not saved. */
    fun close()

    /** Whether a touch that began then is dropped: see [ignoringTouchesThatBeginWhile]. */
    fun ignoresTouch(wentDownAt: Long): Boolean
}

@OptIn(ExperimentalMaterial3Api::class)
private val SheetValues = setOf(SheetValue.Hidden, SheetValue.Expanded)

/**
 * The sheet of a day: a row for each of its times, to change or delete it, and buttons to add a time
 * or a break. What the user changes adds up here, with what the day would be then, until one Save
 * writes all of it.
 *
 * Swiping it down, a tap beside it and Back close it. With something that is not saved, they ask first.
 *
 * @param checkIns the list as it is saved
 * @param justChanged what was saved here last, if it can be undone
 * @param enabled whether its buttons do what they say. Not while something is being saved, or the list
 * is behind on that.
 * @param isSaving whether that is what was changed here. Then it can be closed: a message says so if
 * it fails.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DaySheetDialog(
    sheet: DaySheet,
    checkIns: CheckInList,
    dailyTarget: Duration,
    leftHanded: Boolean,
    now: ZonedDateTime,
    justChanged: JustChanged?,
    enabled: Boolean,
    isSaving: Boolean,
    actions: DaySheetActions,
) {
    var isClosing by remember { mutableStateOf(false) }
    val canClose = sheet.canClose || isSaving
    val canCloseNow by rememberUpdatedState(canClose)
    // The same one each time: with another one, the sheet would start anew
    val confirm = remember {
        { value: SheetValue ->
            when {
                value != SheetValue.Hidden || isClosing -> true
                // The second tap of a double tap on the day is beside the sheet
                actions.ignoresTouch(SystemClock.uptimeMillis()) -> false
                canCloseNow -> true
                else -> {
                    actions.askToDiscard()
                    false
                }
            }
        }
    }
    val state = rememberBottomSheetState(SheetValue.Hidden, SheetValues, confirm)
    val scope = rememberCoroutineScope()
    val close = {
        isClosing = true
        scope.launch { state.hide() }.invokeOnCompletion { actions.close() }
        Unit
    }
    ModalBottomSheet(
        onDismissRequest = actions::close,
        modifier = Modifier.testTag(TestTags.SHEET),
        sheetState = state,
        // It would follow the finger, and then not go
        sheetGesturesEnabled = canClose,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = null,
        contentWindowInsets = { WindowInsets.safeDrawing },
        // It would shrink with the gesture, and stay like that
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = canClose),
    ) {
        BackHandler(enabled = !canClose, onBack = actions::askToDiscard)
        SheetContent(
            sheet,
            checkIns,
            dailyTarget,
            leftHanded,
            now,
            justChanged?.takeIf { it.day == sheet.day && sheet.changes.isEmpty() },
            isEnabled = enabled && !isClosing,
            actions,
            onHandle = { if (canClose) close() else actions.askToDiscard() },
            onCancel = close,
        )
    }
    sheet.picking?.picker?.let { picker ->
        key(picker.id) {
            CustomTimeDialog(picker, onPick = { actions.picked(picker) }, onClose = { actions.close(picker) })
        }
    }
    if (sheet.asksToDiscard) {
        DiscardQuestion(
            actions,
            onDiscard = {
                actions.keepEditing()
                close()
            },
        )
    }
}

@Composable
private fun DiscardQuestion(actions: DaySheetActions, onDiscard: () -> Unit) {
    AlertDialog(
        onDismissRequest = actions::keepEditing,
        modifier = Modifier.ignoringClickKeysHeldFromBefore(),
        confirmButton = {
            TextButton(onDiscard, Modifier.ignoringTouchesThatBeginWhile(actions::ignoresTouch)) {
                Text(stringResource(R.string.discardButton))
            }
        },
        dismissButton = {
            TextButton(actions::keepEditing, Modifier.ignoringTouchesThatBeginWhile(actions::ignoresTouch)) {
                Text(stringResource(R.string.keepEditingButton))
            }
        },
        title = { Text(stringResource(R.string.discardTitle), Modifier.testTag(TestTags.MESSAGE_TITLE)) },
        text = {
            Text(
                stringResource(R.string.discardQuestion),
                Modifier.testTag(TestTags.MESSAGE_TEXT).verticalScroll(rememberScrollState()),
            )
        },
    )
}

@Composable
private fun ColumnScope.SheetContent(
    sheet: DaySheet,
    checkIns: CheckInList,
    dailyTarget: Duration,
    leftHanded: Boolean,
    now: ZonedDateTime,
    justChanged: JustChanged?,
    isEnabled: Boolean,
    actions: DaySheetActions,
    onHandle: () -> Unit,
    onCancel: () -> Unit,
) {
    val density = LocalDensity.current
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val isTight = windowHeight < LowScreen * density.fontScale
    // A strip of a split screen, or a phone on its side with very large text
    val isTiny = windowHeight < TinySheet * density.fontScale
    val then = remember(checkIns, sheet.changes, sheet.day) { checkIns.with(sheet.changes, sheet.day) }
    val rows = remember(checkIns, then, sheet.changes, sheet.day) { sheet.rows(checkIns, then) }
    val clock = phoneClock()
    val zone = remember(rows, now, clock) {
        rows.takeIf { it.isNotEmpty() }?.let {
            ZoneOfDay.of(it.map { row -> row.moment }, goesOn = sheet.day == now.toLocalDate(), now.zone, clock)
        }
    }
    val works by rememberUpdatedState(isEnabled)
    fun ifEnabled(action: () -> Unit): () -> Unit = { if (works) action() }
    // What has the focus can go with the click on it. It is then on what stays.
    val titleFocus = remember { FocusRequester() }
    val list = rememberLazyListState()
    list.ShowsWhatHasChanged(rows, before = if (isTiny) 1 else 0, isEdited = !sheet.changes.isEmpty())
    val title = @Composable { Title(sheet, checkIns, dailyTarget, now, titleFocus.takeUnless { isTiny }, isTight) }

    Column(
        Modifier
            .weight(1f, fill = false)
            .ignoringTouchesThatBeginWhile { !works || actions.ignoresTouch(it) }
            // The one that opened the sheet
            .ignoringClickKeysHeldFromBefore(),
    ) {
        Handle(if (isTight) 24.dp else 40.dp, if (isTiny) Modifier.focusRequester(titleFocus) else Modifier, onHandle)
        if (!isTiny) {
            title()
        }
        if (list.canScrollBackward) {
            HorizontalDivider()
        }
        LazyColumn(Modifier.weight(1f, fill = false).testTag(TestTags.SHEET_LIST), list) {
            if (isTiny) {
                item(key = "title") { title() }
            }
            if (rows.isEmpty()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.noTimes),
                        Modifier.padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin), vertical = 16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            items(rows, key = { it.id }) { row ->
                TimeRow(
                    row,
                    { clock.time(it, zone) },
                    leftHanded,
                    titleFocus,
                    onChange = ifEnabled { actions.change(row.id, row.moment) },
                    onButton = ifEnabled { if (row.isChanged) actions.takeBack(row.id) else actions.delete(row.id) },
                )
            }
            item(key = "add") {
                SideBySide(
                    Modifier.padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin), vertical = 8.dp),
                    isEqual = true,
                ) {
                    FilledTonalButton(ifEnabled(actions::addATime), Modifier.heightIn(min = 48.dp).inertUnless(isEnabled)) {
                        Text(stringResource(R.string.addATimeButton))
                    }
                    FilledTonalButton(ifEnabled(actions::addABreak), Modifier.heightIn(min = 48.dp).inertUnless(isEnabled)) {
                        Text(stringResource(R.string.addABreakButton))
                    }
                }
            }
        }
        if (list.canScrollForward) {
            HorizontalDivider()
        }
        Column(
            Modifier
                .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin))
                .padding(top = 4.dp, bottom = if (isTight) 4.dp else 16.dp),
            Arrangement.spacedBy(if (isTight) 4.dp else 8.dp),
        ) {
            SheetStatus(
                sheet, checkIns, then, now, justChanged, leftHanded,
                most = if (isTight) maxOf(windowHeight * 0.25f, 48.dp) else Dp.Infinity,
                { clock.time(it, zone) },
                titleFocus,
                onUndo = { changed -> if (works) actions.undo(changed) },
            )
            if (!sheet.changes.isEmpty()) {
                val height = Modifier.heightIn(min = if (isTight) 48.dp else 56.dp)
                val padding = PaddingValues(horizontal = 16.dp)
                val focus = remember { FocusToPassOn(titleFocus) }
                val save = @Composable {
                    Button(
                        ifEnabled {
                            focus.pass()
                            actions.save()
                        },
                        height.onFocusChanged { focus.isHere = it.isFocused }.inertUnless(isEnabled),
                        contentPadding = padding,
                    ) {
                        Text(stringResource(R.string.saveButton), style = MaterialTheme.typography.titleMedium)
                    }
                }
                val cancel = @Composable {
                    OutlinedButton(ifEnabled(onCancel), height.inertUnless(isEnabled), contentPadding = padding) {
                        Text(stringResource(android.R.string.cancel))
                    }
                }
                SideBySide(widerOne = if (leftHanded) 0 else 1) {
                    if (leftHanded) {
                        save()
                        cancel()
                    } else {
                        cancel()
                        save()
                    }
                }
            }
        }
    }
}

// Times the size of the text: with less height than this, the title goes with the list
private val TinySheet = 180.dp

// Not disabled for the keys, as with the button of the main screen: what is disabled cannot have the
// focus, and it is for a moment
private fun Modifier.inertUnless(isEnabled: Boolean): Modifier = semantics {
    if (!isEnabled) {
        disabled()
    }
}

// With its zone where the phone's clock shows another time, and for each time of a day that is in more than
// one. Each of the two times that a clock shows twice is told apart.
private fun PhoneClock.time(moment: ZonedDateTime, zone: ZoneOfDay?): String {
    val isTwice = moment.withEarlierOffsetAtOverlap() != moment.withLaterOffsetAtOverlap()
    return when {
        isTwice -> timeOnce(moment).inOnePiece()
        // The name of a zone can be long
        zone == ZoneOfDay.Several || !moment.isOnTheClockOf(ZoneId.systemDefault()) -> timeAndZone(moment)
        else -> time(moment).inOnePiece()
    }
}

// Brings the row into view that the user has just changed or added
@Composable
private fun LazyListState.ShowsWhatHasChanged(rows: List<DaySheet.Row>, before: Int, isEdited: Boolean) {
    val shown = remember { mutableListOf(rows) }
    LaunchedEffect(rows) {
        val earlier = shown.single().associate { it.id to it.moment }
        shown[0] = rows
        val changed = rows.indexOfFirst { earlier[it.id] != it.moment }
        if (!isEdited || changed < 0) {
            return@LaunchedEffect
        }
        // Once it is laid out, with what is under the list
        repeat(2) { withFrameNanos { } }
        val isInView = layoutInfo.visibleItemsInfo.any {
            it.index == changed + before && it.offset >= layoutInfo.viewportStartOffset &&
                it.offset + it.size <= layoutInfo.viewportEndOffset
        }
        if (!isInView) {
            scrollToItem(changed + before)
        }
    }
}

// Also a button: a swipe is not for everyone, and with a tall sheet there is little to tap beside it
@Composable
private fun ColumnScope.Handle(height: Dp, modifier: Modifier, onClick: () -> Unit) {
    val description = stringResource(R.string.closeButton)
    Box(
        modifier
            .align(Alignment.CenterHorizontally)
            .clickable(role = Role.Button, onClick = onClick)
            .size(96.dp, height)
            .semantics { contentDescription = description },
        Alignment.Center,
    ) {
        Box(Modifier.size(32.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(2.dp)))
    }
}

@Composable
private fun Title(
    sheet: DaySheet,
    checkIns: CheckInList,
    dailyTarget: Duration,
    now: ZonedDateTime,
    focus: FocusRequester?,
    isTight: Boolean,
) {
    val resources = LocalResources.current
    val clock = phoneClock()
    val today = now.toLocalDate()
    val day = remember(checkIns, sheet.day, dailyTarget, resources, clock, now) {
        checkIns.ofDay(sheet.day).takeIf { it.isNotEmpty() }?.let { ofTheDay ->
            Day.of(ofTheDay.map { it.moment }, dailyTarget, resources, clock, isOpen = checkIns.openDay(now) == sheet.day)
        }
    }
    val inFull = sheet.day.fullDate(resources)
    val spoken = if (day == null) inFull else stringResource(R.string.sheetTitleDescription, inFull, day.spokenTotal)
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    val showsFocus = isFocused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val style = if (isTight) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge
    FlowRow(
        Modifier
            .fillMaxWidth()
            .testTag(TestTags.SHEET_TITLE)
            .then(if (focus == null) Modifier else Modifier.focusRequester(focus).focusable(interactionSource = interactions))
            .then(if (showsFocus) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .clearAndSetSemantics {
                contentDescription = spoken
                heading()
            }
            .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin))
            .padding(top = if (isTight) 0.dp else 4.dp, bottom = if (isTight) 4.dp else 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(sheet.day.asText(today), Modifier.padding(end = 8.dp), style = style)
        if (day != null) {
            TotalOfTheDay(day, style, isInTheList = false)
        }
    }
}

/**
 * One time of the day. A tap on it changes it. The button beside it deletes it, or takes back what is
 * changed about it.
 *
 * @param focus what gets the focus of the button when the row goes with the click on it
 */
@Composable
private fun TimeRow(
    row: DaySheet.Row,
    write: (ZonedDateTime) -> String,
    leftHanded: Boolean,
    focus: FocusRequester,
    onChange: () -> Unit,
    onButton: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val time = write(row.moment)
    val direction = when (row.isCheckOut) {
        null -> null
        true -> stringResource(R.string.outMark)
        false -> stringResource(R.string.inMark)
    }
    val note = when {
        row.isDeleted -> stringResource(R.string.deletedNote)
        row.isNew -> stringResource(R.string.newNote)
        row.was != null -> stringResource(R.string.wasNote, write(row.was))
        else -> null
    }
    val spoken = listOfNotNull(direction, time, note).joinToString(", ").toSpeak()
    val margin = dimensionResource(R.dimen.activity_horizontal_margin)
    val button = @Composable {
        val passOn = remember { FocusToPassOn(focus) }
        val description = when {
            row.isDeleted -> stringResource(R.string.keepTimeDescription, time)
            row.breakOf != null ->
                stringResource(R.string.doNotAddBreakDescription, write(row.breakOf.first), write(row.breakOf.second))
            row.isNew -> stringResource(R.string.doNotAddTimeDescription, time)
            row.was != null -> stringResource(R.string.changeBackDescription, write(row.was))
            else -> stringResource(R.string.deleteTimeDescription, time)
        }.toSpeak()
        IconButton(
            onClick = {
                if (row.isNew) {
                    passOn.pass()
                }
                onButton()
            },
            Modifier
                .testTag(TestTags.SHEET_TIME_ACTION)
                .onFocusChanged { passOn.isHere = it.isFocused }
                .semantics { traversalIndex = 1f },
        ) {
            Icon(
                painterResource(if (row.isChanged) R.drawable.ic_undo else R.drawable.ic_delete),
                contentDescription = description,
                tint = colors.onSurfaceVariant,
            )
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (row.isChanged) Modifier.background(colors.secondaryContainer.copy(alpha = 0.55f)) else Modifier)
            .semantics { isTraversalGroup = true },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leftHanded) {
            Spacer(Modifier.width(4.dp))
            button()
        }
        Row(
            Modifier
                .weight(1f)
                .testTag(TestTags.SHEET_TIME)
                .clickable(
                    enabled = !row.isDeleted,
                    onClickLabel = stringResource(R.string.changeTimeAction),
                    role = Role.Button,
                    onClick = onChange,
                )
                .semantics(mergeDescendants = true) { contentDescription = spoken }
                .heightIn(min = 56.dp)
                .padding(start = if (leftHanded) 8.dp else margin, end = if (leftHanded) margin else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Mark(direction, isIn = row.isCheckOut == false)
            Spacer(Modifier.width(16.dp))
            FlowRow(
                Modifier.weight(1f).clearAndSetSemantics { },
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    time,
                    Modifier.padding(end = 12.dp),
                    textDecoration = if (row.isDeleted) TextDecoration.LineThrough else null,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (note != null) {
                    Text(note, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!leftHanded) {
            button()
            Spacer(Modifier.width(4.dp))
        }
    }
}

// In or Out. A dash for one that is to be deleted, which is neither.
@Composable
private fun Mark(direction: String?, isIn: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.widthIn(min = 44.dp * LocalDensity.current.fontScale).clearAndSetSemantics { },
        shape = RoundedCornerShape(8.dp),
        color = when {
            direction == null -> colors.surfaceContainerLow.copy(alpha = 0f)
            isIn -> colors.primaryContainer
            else -> colors.surfaceContainerHighest
        },
        contentColor = when {
            direction == null -> colors.onSurfaceVariant
            isIn -> colors.onPrimaryContainer
            else -> colors.onSurface
        },
    ) {
        Text(
            direction ?: "–",
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp).wrapContentWidth(),
            maxLines = 1,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/**
 * What the day would be, in the words of the main screen; why a time is not there that the user has set;
 * or that the day is saved, with Undo. Always there for TalkBack, which only hears of a change that way.
 */
@Composable
private fun SheetStatus(
    sheet: DaySheet,
    checkIns: CheckInList,
    then: CheckInList,
    now: ZonedDateTime,
    justChanged: JustChanged?,
    leftHanded: Boolean,
    most: Dp,
    write: (ZonedDateTime) -> String,
    focus: FocusRequester,
    onUndo: (JustChanged) -> Unit,
) {
    val today = now.toLocalDate()
    val resources = LocalResources.current
    val wouldBe = remember(sheet.day, sheet.changes, now, checkIns, then) {
        if (sheet.changes.isEmpty()) null else NextCheckIn.ofChanges(sheet.day, sheet.changes, now, checkIns, then)
    }
    val refused = sheet.refused?.text(write)
    val texts = listOfNotNull(refused, wouldBe?.text(today) { it.inShort().inOnePiece() })
    val spoken = listOfNotNull(refused, wouldBe?.text(today) { it.inWords(resources) })
    val saved = justChanged?.text(today)
    val look = when {
        refused != null || wouldBe?.needsALook == true -> Look.WARNING
        wouldBe != null -> Look.PLAIN
        saved != null -> Look.SAVED
        else -> Look.NOTHING
    }
    val scroll = rememberScrollState()
    Column(
        if (most == Dp.Infinity) {
            Modifier
        } else {
            Modifier
                .heightIn(max = most)
                .fadesWhereItGoesOn(scroll, MaterialTheme.colorScheme.surfaceContainerLow, isVertical = true)
                .verticalScroll(scroll)
        },
    ) {
        Status(
            texts.ifEmpty { listOfNotNull(saved) }.joinToString(" "),
            spoken.ifEmpty { listOf(saved ?: stringResource(R.string.nothingToSave)) }.joinToString(" ").toSpeak(),
            look,
            leftHanded,
            most,
            // Not for a total that goes up with the time
            news = Triple(sheet.changes, sheet.refused, justChanged),
            tag = TestTags.SHEET_STATUS,
            action = justChanged?.let { { UndoButton(focus) { onUndo(it) } } },
        )
    }
}

@Composable
private fun DaySheet.Refused.text(write: (ZonedDateTime) -> String): String = when (why) {
    DaySheet.Why.IS_SAVED -> stringResource(R.string.alreadySavedNotice, write(from))
    DaySheet.Why.IS_THERE -> stringResource(R.string.alreadyThereNotice, write(from))
    DaySheet.Why.NOT_CHECKED_IN -> stringResource(R.string.notCheckedInNotice, write(from))
    DaySheet.Why.NOT_A_BREAK -> stringResource(R.string.notABreakNotice, write(from), write(to))
    DaySheet.Why.ENDS_TOO_EARLY -> stringResource(R.string.endsTooEarlyNotice, write(from))
}

/**
 * Two buttons beside each other, or under each other where what they say does not fit.
 *
 * @param isEqual whether they are as wide as each other
 * @param widerOne the one that takes what the other leaves, otherwise
 */
@Composable
private fun SideBySide(
    modifier: Modifier = Modifier,
    isEqual: Boolean = false,
    widerOne: Int = 1,
    buttons: @Composable () -> Unit,
) {
    Layout(buttons, modifier.fillMaxWidth()) { parts, constraints ->
        val width = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val needed = parts.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val widths = if (isEqual) {
            List(2) { (width - gap) / 2 }
        } else {
            val other = maxOf(needed[1 - widerOne], 120.dp.roundToPx())
            List(2) { if (it == widerOne) width - gap - other else other }
        }
        val fits = needed.zip(widths).all { (needs, has) -> needs <= has }
        val placed = parts.zip(widths) { part, has -> (if (fits) has else width).let { part.measure(Constraints(minWidth = it, maxWidth = it)) } }
        val height = if (fits) placed.maxOf { it.height } else placed.sumOf { it.height } + gap
        layout(width, height) {
            placed[0].placeRelative(0, 0)
            placed[1].placeRelative(if (fits) widths[0] + gap else 0, if (fits) 0 else placed[0].height + gap)
        }
    }
}
