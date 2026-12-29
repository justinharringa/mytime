package com.harringa.mytime.ui

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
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
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import com.harringa.mytime.JustChanged
import com.harringa.mytime.R
import com.harringa.mytime.view.PhoneClock
import com.harringa.mytime.view.fullDate
import com.harringa.mytime.view.inOnePiece
import com.harringa.mytime.view.inShort
import com.harringa.mytime.view.inWords
import com.harringa.mytime.view.isOnTheClockOf
import com.harringa.mytime.view.shortDate
import com.harringa.mytime.view.toSpeak
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

/** What the user can do in the sheet of a day. None of it but [save] and [undo] changes the database. */
interface DaySheetActions {

    /** Opens the time picker for the one with this [id], which is at [moment] now. */
    fun change(id: Long, moment: ZonedDateTime)

    fun delete(id: Long)

    /** Sets the one with this [id] to [moment]: the same time on the other date that it can have. */
    fun switchDate(id: Long, moment: ZonedDateTime)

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
 * Swiping it down, a tap beside it and Back close it. With something that is not saved, they ask first,
 * and the sheet stays where it is.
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
    dailyTarget: Duration?,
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
    // Material asks once more when the sheet has gone out of view. It is too late to say no then: it would
    // be there still, and not to be seen.
    var isOnItsWay by remember { mutableStateOf(false) }
    // The same one each time: with another one, the sheet would start anew
    val confirm = remember {
        { value: SheetValue ->
            when {
                value != SheetValue.Hidden -> {
                    // A finger can catch it, and take it back up
                    isOnItsWay = false
                    true
                }
                isClosing || isOnItsWay -> true
                // The second tap of a double tap on the day is beside the sheet
                actions.ignoresTouch(SystemClock.uptimeMillis()) -> false
                canCloseNow -> {
                    isOnItsWay = true
                    true
                }
                else -> {
                    actions.askToDiscard()
                    false
                }
            }
        }
    }
    val state = rememberBottomSheetState(SheetValue.Hidden, SheetValues, confirm)
    LaunchedEffect(sheet.changes) {
        if (!sheet.canClose) {
            // Only for what there was to lose then
            isOnItsWay = false
            // It may be on its way back up after a finger. That ends with the gestures.
            if (state.isVisible && !isClosing) {
                state.expand()
            }
        }
    }
    val scope = rememberCoroutineScope()
    val close = {
        if (!isClosing) {
            isClosing = true
            scope.launch { state.hide() }.invokeOnCompletion { actions.close() }
        }
    }
    ModalBottomSheet(
        onDismissRequest = actions::close,
        sheetState = state,
        // It would follow the finger, and then not go: see askingWhenPulledDown()
        sheetGesturesEnabled = canClose,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = null,
        contentWindowInsets = { WindowInsets.safeDrawing },
        // It would shrink with the gesture, and stay like that where it does not go: with changes, or right
        // after a tap, which is for a second one beside it. Back is no such tap.
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
    ) {
        val closeOrAsk = { if (canClose) close() else actions.askToDiscard() }
        BackHandler(onBack = closeOrAsk)
        EscapeHandler(closeOrAsk)
        SheetContent(
            sheet,
            checkIns,
            dailyTarget,
            leftHanded,
            now,
            justChanged?.takeIf { it.day == sheet.day && sheet.changes.isEmpty() },
            isEnabled = enabled && !isClosing,
            // Also while the list cannot be read
            canCancel = !isClosing && (enabled || !isSaving),
            canClose,
            actions,
            closeOrAsk,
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
    dailyTarget: Duration?,
    leftHanded: Boolean,
    now: ZonedDateTime,
    justChanged: JustChanged?,
    isEnabled: Boolean,
    canCancel: Boolean,
    canClose: Boolean,
    actions: DaySheetActions,
    closeOrAsk: () -> Unit,
    onCancel: () -> Unit,
) {
    val density = LocalDensity.current
    val bars = WindowInsets.safeDrawing
    val windowHeight = with(density) {
        (LocalWindowInfo.current.containerSize.height - bars.getTop(this) - bars.getBottom(this)).toDp()
    }
    val isTight = windowHeight < LowScreen * density.fontScale
    // A strip of a split screen, or a phone on its side with very large text
    val isTiny = windowHeight < TinySheet * density.fontScale
    val then = remember(checkIns, sheet.changes, sheet.day) { checkIns.with(sheet.changes, sheet.day) }
    val rows = remember(checkIns, then, sheet.changes, sheet.day, now) { sheet.rows(checkIns, then, now) }
    val clock = phoneClock()
    val zone = remember(rows, now, clock) {
        rows.takeIf { it.isNotEmpty() }?.let {
            ZoneOfDay.of(it.map { row -> row.moment }, goesOn = sheet.day == now.toLocalDate(), now.zone, clock)
        }
    }
    val works by rememberUpdatedState(isEnabled)
    val cancelWorks by rememberUpdatedState(canCancel)
    fun ifEnabled(action: () -> Unit): () -> Unit = { if (works) action() }
    val whileItWorks = Modifier.ignoringTouchesThatBeginWhile { !works }
    // The keys are on the handle at first, and the second Enter on the day is not for that
    val clicks = remember { SecondClicks().apply { becomesOther(HANDLE) } }
    // What has the focus can go with the click on it. It is then on what stays.
    val titleFocus = remember { FocusRequester() }
    val list = rememberLazyListState()
    val shownRow = list.showsWhatHasChanged(rows, before = if (isTiny) 1 else 0, checkIns)
    val scope = rememberCoroutineScope()
    // Without room for the title, the focus goes to the handle, and that is a button
    val passFocus = {
        if (isTiny) {
            clicks.becomesOther(HANDLE)
        }
    }
    val statusScroll = rememberScrollState()
    val title = @Composable { Title(sheet, checkIns, dailyTarget, now, titleFocus.takeUnless { isTiny }, isTight) }

    Column(
        Modifier
            .weight(1f, fill = false)
            // Here, and not on the whole sheet: that would count as all of the window, and TalkBack and Switch
            // Access would have what closes the sheet, beside it, on top of it
            .testTag(TestTags.SHEET)
            .ignoringTouchesThatBeginWhile(actions::ignoresTouch)
            .then(clicks.seesTouches)
            .askingWhenPulledDown(!canClose, actions::askToDiscard)
            // The one that opened the sheet
            .ignoringClickKeysHeldFromBefore(),
    ) {
        Handle(
            if (isTight) 24.dp else 40.dp,
            if (isTiny) {
                // The keys cannot go to the title, which is under it
                Modifier.focusRequester(titleFocus).onFocusChanged { if (it.isFocused) scope.launch { list.scrollToItem(0) } }
            } else {
                Modifier
            },
            onClick = { if (!clicks.isSecondOn(HANDLE)) closeOrAsk() },
        )
        if (!isTiny) {
            title()
        }
        val times = @Composable {
            LazyColumn(whileItWorks.testTag(TestTags.SHEET_LIST), list) {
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
                        now.toLocalDate(),
                        leftHanded,
                        titleFocus,
                        shownRow.focus.takeIf { shownRow.id == row.id },
                        onChange = ifEnabled { actions.change(row.id, row.moment) },
                        onDate = {
                            val other = row.onTheOtherDate
                            if (works && other != null && !clicks.isSecondOn("date ${row.id}")) {
                                clicks.becomesOther("date ${row.id}")
                                actions.switchDate(row.id, other)
                            }
                        },
                        onButton = {
                            if (works && !clicks.isSecondOn(row.id)) {
                                clicks.becomesOther(row.id)
                                if (row.isNew) {
                                    passFocus()
                                }
                                if (row.isChanged) actions.takeBack(row.id) else actions.delete(row.id)
                            }
                        },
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
        }
        val margins = Modifier.padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin))
        ListAndStatus(
            Modifier.weight(1f, fill = false),
            list,
            times,
            status = {
                SheetStatus(
                    sheet, checkIns, then, now,
                    // Beside why a time is not there, Undo would seem to be about that
                    justChanged.takeIf { sheet.refused == null },
                    leftHanded,
                    isTight,
                    statusScroll,
                    { clock.time(it, zone) },
                    titleFocus,
                    onUndo = { changed ->
                        if (works) {
                            passFocus()
                            actions.undo(changed)
                        }
                    },
                    whileItWorks.then(margins).padding(top = 4.dp),
                )
            },
        )
        if (statusScroll.canScrollForward) {
            HorizontalDivider()
        }
        Column(margins.padding(top = if (isTight) 4.dp else 8.dp, bottom = if (isTight) 4.dp else 16.dp)) {
            if (!sheet.changes.isEmpty()) {
                val height = Modifier.heightIn(min = if (isTight) 48.dp else 56.dp)
                val padding = PaddingValues(horizontal = 16.dp)
                val focus = remember { FocusToPassOn(titleFocus) }
                val save = @Composable {
                    Button(
                        ifEnabled {
                            focus.pass()
                            passFocus()
                            actions.save()
                        },
                        whileItWorks.then(height).onFocusChanged { focus.isHere = it.isFocused }.inertUnless(isEnabled),
                        contentPadding = padding,
                    ) {
                        Text(stringResource(R.string.saveButton), style = MaterialTheme.typography.titleMedium)
                    }
                }
                val cancel = @Composable {
                    OutlinedButton(
                        { if (cancelWorks) onCancel() },
                        Modifier.ignoringTouchesThatBeginWhile { !cancelWorks }.then(height).inertUnless(canCancel),
                        contentPadding = padding,
                    ) {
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

private const val HANDLE = "handle"

/**
 * The [times], and the [status] under them, with whatever room there is for the two. The status scrolls where it
 * takes so much that no time could be reached: with large text, why a time is not there and what the day
 * would be are longer than a small screen is high.
 */
@Composable
private fun ListAndStatus(
    modifier: Modifier,
    list: LazyListState,
    times: @Composable () -> Unit,
    status: @Composable () -> Unit,
) {
    Layout(
        {
            Column {
                if (list.canScrollBackward) {
                    HorizontalDivider()
                }
                Box(Modifier.weight(1f, fill = false)) { times() }
                if (list.canScrollForward) {
                    HorizontalDivider()
                }
            }
            Box { status() }
        },
        modifier,
    ) { (above, below), constraints ->
        val height = constraints.maxHeight
        val part = height * 2 / 5
        val said = below.measure(constraints.copy(minHeight = 0, maxHeight = maxOf(height - maxOf(part, 64.dp.roundToPx()), part)))
        val listed = above.measure(constraints.copy(minHeight = 0, maxHeight = height - said.height))
        layout(constraints.maxWidth, listed.height + said.height) {
            listed.placeRelative(0, 0)
            said.placeRelative(0, listed.height)
        }
    }
}

// As far, or as fast, as Material takes for a swipe that closes a sheet
private val PulledFar = 56.dp
private val PulledFast = 125.dp

// The last of a finger's way comes a little after it has lifted
private const val AFTER_THE_FINGER_MILLIS = 100L

/**
 * Calls [ask] for a swipe down that would close the sheet if nothing was to be lost. As there, one in the
 * list first scrolls that to its start.
 *
 * And keeps the sheet where it is when something else scrolls the list to its start: a key, a wheel, TalkBack
 * or Switch Access. Material takes what is left of that for a finger that pulls the sheet down, but none lifts
 * then, and the sheet would stay halfway.
 */
@Composable
private fun Modifier.askingWhenPulledDown(isEnabled: Boolean, ask: () -> Unit): Modifier {
    val density = LocalDensity.current
    val asks by rememberUpdatedState(isEnabled)
    val askNow by rememberUpdatedState(ask)
    val pull = remember(density) {
        object : NestedScrollConnection {
            private var pulled = 0f
            private var isTouched = false
            private var liftedAt = 0L

            fun touched(isDown: Boolean) {
                if (isDown && !isTouched) {
                    pulled = 0f
                } else if (!isDown && isTouched) {
                    liftedAt = SystemClock.uptimeMillis()
                }
                isTouched = isDown
            }

            private fun isByAFinger() = isTouched || SystemClock.uptimeMillis() - liftedAt < AFTER_THE_FINGER_MILLIS

            fun by(delta: Float) {
                pulled = maxOf(0f, pulled + delta)
            }

            fun ends(velocity: Float) {
                val isFar = with(density) { pulled >= PulledFar.toPx() || pulled > 0 && velocity >= PulledFast.toPx() }
                pulled = 0f
                if (isFar && asks) {
                    askNow()
                }
            }

            // On its way back up, the finger first takes back what it has pulled
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val back = if (source == NestedScrollSource.UserInput) available.y.coerceIn(-pulled, 0f) else 0f
                by(back)
                return Offset(0f, back)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = when {
                source != NestedScrollSource.UserInput -> Offset.Zero
                !isByAFinger() -> available
                asks -> available.also { by(it.y) }
                else -> Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                ends(available.y)
                return Velocity.Zero
            }
        }
    }
    return pointerInput(pull) {
        awaitPointerEventScope {
            while (true) {
                pull.touched(awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed })
            }
        }
    }.nestedScroll(pull).draggable(
        rememberDraggableState(pull::by),
        Orientation.Vertical,
        isEnabled,
        onDragStopped = { velocity -> pull.ends(velocity) },
    )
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
        // The name of a zone can be long, and a row has little room beside its button: a line can end before it
        zone == ZoneOfDay.Several || !moment.isOnTheClockOf(ZoneId.systemDefault()) ->
            "${time(moment).inOnePiece()} ${zoneInShort(moment)}"
        else -> time(moment).inOnePiece()
    }
}

/** The row with this [id] is where the list has gone to. */
private class ShownRow {
    var id by mutableStateOf<Long?>(null)
    val focus = FocusRequester()
}

// From Android 15 on, Escape is no Back for a dialog any more, and Material's sheet does nothing with it. This is
// not onKeyEvent(), which hears of no key while nothing has the focus, as after a touch.
@Composable
private fun EscapeHandler(onEscape: () -> Unit) {
    val view = LocalView.current
    val action by rememberUpdatedState(onEscape)
    DisposableEffect(view) {
        val listener = ViewCompat.OnUnhandledKeyEventListenerCompat { _, event ->
            val isEscape = event.keyCode == KeyEvent.KEYCODE_ESCAPE
            // What is over the sheet may have closed when it went down, and leave the rest of the press to the sheet
            if (isEscape && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                action()
            }
            isEscape
        }
        ViewCompat.addOnUnhandledKeyEventListener(view, listener)
        onDispose { ViewCompat.removeOnUnhandledKeyEventListener(view, listener) }
    }
}

// No further than it takes: a second tap in the same place would be for another time. Where not all of them have
// room, [first] is at the top.
private suspend fun LazyListState.bringIntoView(first: Int, last: Int) {
    fun find(index: Int) = layoutInfo.visibleItemsInfo.find { it.index == index }
    val isBelow = find(last) == null && layoutInfo.visibleItemsInfo.any { it.index < last }
    if (isBelow) {
        // How high it is shows only then
        scrollToItem(last)
    }
    find(last)?.let {
        val below = it.offset + it.size - layoutInfo.viewportEndOffset
        scrollBy((if (isBelow) below else below.coerceAtLeast(0)).toFloat())
    }
    val start = find(first)
    if (start == null || start.offset < layoutInfo.viewportStartOffset) {
        scrollToItem(first)
    }
}

// Brings the rows into view that the user has just changed, added, deleted or changed back. Not when [checkIns] are
// others: that is a save, an undo or an import. The keys go to a new one, as it can push the button out of view
// that they were on.
@Composable
private fun LazyListState.showsWhatHasChanged(rows: List<DaySheet.Row>, before: Int, checkIns: CheckInList): ShownRow {
    val inputMode = LocalInputModeManager.current
    val shownRow = remember { ShownRow() }
    val shown = remember { mutableListOf(checkIns to rows) }
    SideEffect {
        // The list would go with the row at its top, and hide those that this one goes past
        val (checkInsBefore, rowsBefore) = shown.single()
        val top = rowsBefore.getOrNull(firstVisibleItemIndex - before)
        if (checkIns === checkInsBefore && top != null && rows.any { it.id == top.id && it.moment != top.moment }) {
            requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset)
        }
    }
    LaunchedEffect(rows) {
        val (checkInsBefore, rowsBefore) = shown.single()
        val earlier = rowsBefore.associate { it.id to (it.moment to it.isDeleted) }
        shown[0] = checkIns to rows
        fun DaySheet.Row.hasChanged() = earlier[id] != moment to isDeleted
        val changed = rows.indexOfFirst { it.hasChanged() }
        if (checkIns !== checkInsBefore || changed < 0) {
            return@LaunchedEffect
        }
        // Once it is laid out, with what is under the list
        repeat(2) { withFrameNanos { } }
        bringIntoView(changed + before, rows.indexOfLast { it.hasChanged() } + before)
        val row = rows[changed]
        if (inputMode.inputMode == InputMode.Keyboard && row.isNew && row.id !in earlier) {
            shownRow.id = row.id
            withFrameNanos { }
            shownRow.focus.requestFocus()
        }
    }
    return shownRow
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
    dailyTarget: Duration?,
    now: ZonedDateTime,
    focus: FocusRequester?,
    isTight: Boolean,
) {
    val resources = LocalResources.current
    val clock = phoneClock()
    val today = now.toLocalDate()
    val day = remember(checkIns, sheet.day, dailyTarget, resources, clock, now) {
        checkIns.ofDay(sheet.day).takeIf { it.isNotEmpty() }?.let { ofTheDay ->
            Day.of(ofTheDay.map { it.moment }, dailyTarget, resources, clock, isOpen = checkIns.openDay(now) == sheet.day, sheet.day)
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
 * changed about it. With its date where that is the next one, and a tap on that makes it the other one of the two
 * that it can be.
 *
 * @param focus what gets the focus of the button when the row goes with the click on it
 * @param ownFocus gives this row the focus, or null
 */
@Composable
private fun TimeRow(
    row: DaySheet.Row,
    write: (ZonedDateTime) -> String,
    today: LocalDate,
    leftHanded: Boolean,
    focus: FocusRequester,
    ownFocus: FocusRequester?,
    onChange: () -> Unit,
    onDate: () -> Unit,
    onButton: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val time = write(row.moment)
    val direction = when (row.isCheckOut) {
        null -> null
        true -> stringResource(R.string.outMark)
        false -> stringResource(R.string.inMark)
    }
    val resources = LocalResources.current
    // With its date only if that was another one
    val was = row.was?.let { was ->
        val date = was.toLocalDate().takeIf { it != row.moment.toLocalDate() }?.shortDate(resources, today)
        listOfNotNull(write(was), date).joinToString(", ")
    }
    val note = when {
        row.isDeleted -> stringResource(R.string.deletedNote)
        row.isNew -> stringResource(R.string.newNote)
        was != null -> stringResource(R.string.wasNote, was)
        else -> null
    }
    val date = (row.date ?: row.moment.toLocalDate().takeIf { row.onTheOtherDate != null })
        ?.shortDate(resources, today)
    val spoken = listOfNotNull(direction, time, date, note).joinToString(", ").toSpeak()
    val margin = dimensionResource(R.dimen.activity_horizontal_margin)
    val button = @Composable {
        val passOn = remember { FocusToPassOn(focus) }
        val description = when {
            row.isDeleted -> stringResource(R.string.keepTimeDescription, time)
            row.breakOf != null ->
                stringResource(R.string.doNotAddBreakDescription, write(row.breakOf.first), write(row.breakOf.second))
            row.isNew -> stringResource(R.string.doNotAddTimeDescription, time)
            was != null -> stringResource(R.string.changeBackDescription, was)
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
                .then(if (ownFocus == null) Modifier else Modifier.focusRequester(ownFocus))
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
            FlowRow(Modifier.weight(1f), itemVerticalAlignment = Alignment.CenterVertically) {
                // The row says all of it
                val unspoken = Modifier.clearAndSetSemantics { }
                Text(
                    time,
                    unspoken.padding(end = 12.dp),
                    textDecoration = if (row.isDeleted) TextDecoration.LineThrough else null,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (date != null && row.onTheOtherDate != null) {
                    DateButton(date, onDate)
                } else if (date != null) {
                    Text(date, unspoken.padding(end = 12.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                if (note != null) {
                    Text(note, unspoken, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!leftHanded) {
            button()
            Spacer(Modifier.width(4.dp))
        }
    }
}

// The date of a time that can be of either of two
@Composable
private fun DateButton(date: String, onClick: () -> Unit) {
    val description = stringResource(R.string.dayButtonDescription, date)
    val action = stringResource(R.string.changeDayAction)
    Box(
        Modifier
            .testTag(TestTags.SHEET_TIME_DATE)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = action, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .heightIn(min = 48.dp)
            .padding(end = 12.dp),
        Alignment.CenterStart,
    ) {
        Text(
            date,
            Modifier
                .clearAndSetSemantics { }
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge,
        )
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
    isTight: Boolean,
    scroll: ScrollState,
    write: (ZonedDateTime) -> String,
    focus: FocusRequester,
    onUndo: (JustChanged) -> Unit,
    modifier: Modifier,
) {
    val today = now.toLocalDate()
    val resources = LocalResources.current
    val wouldBe = remember(sheet.day, sheet.changes, now, checkIns, then) {
        if (sheet.changes.isEmpty()) null else NextCheckIn.ofChanges(sheet.day, sheet.changes, now, checkIns, then)
    }
    val refused = sheet.refused?.text(today, write)
    val texts = listOfNotNull(refused, wouldBe?.text(today) { it.inShort().inOnePiece() })
    val spoken = listOfNotNull(refused, wouldBe?.text(today) { it.inWords(resources) })
    val saved = justChanged?.text(today)
    val look = when {
        refused != null || wouldBe?.needsALook == true -> Look.WARNING
        wouldBe != null -> Look.PLAIN
        saved != null -> Look.SAVED
        else -> Look.NOTHING
    }
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { KeyboardScrollStep.toPx() }
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    val showsFocus = isFocused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    BoxWithConstraints(
        modifier
            .then(if (showsFocus) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .fadesWhereItGoesOn(scroll, MaterialTheme.colorScheme.surfaceContainerLow, isVertical = true)
            .then(
                // A stop for the keys only where they have something to do there
                if (scroll.maxValue in 1..<Int.MAX_VALUE) {
                    Modifier
                        .scrolledByKeys(scroll, scope, step) { scroll.viewportSize - step }
                        .focusable(interactionSource = interactions)
                } else {
                    Modifier
                },
            ),
    ) {
        val most = if (isTight) maxHeight else Dp.Infinity
        Column(Modifier.verticalScroll(scroll)) {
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
}

@Composable
private fun DaySheet.Refused.text(today: LocalDate, write: (ZonedDateTime) -> String): String = when (why) {
    DaySheet.Why.IS_SAVED ->
        if (isOf == null) stringResource(R.string.alreadySavedNotice, write(from))
        else stringResource(R.string.alreadySavedForNotice, write(from), isOf.shortDate(LocalResources.current, today))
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
