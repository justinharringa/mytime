package com.harringa.mytime.ui

import android.content.res.Resources
import android.view.ViewConfiguration
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.harringa.mytime.JustChanged
import com.harringa.mytime.JustSaved
import com.harringa.mytime.R
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.transfer.describe
import com.harringa.mytime.transfer.title
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.byDay
import com.harringa.mytime.view.dayByItsTime
import com.harringa.mytime.view.dayOfOneMore
import com.harringa.mytime.view.earliestFirst
import com.harringa.mytime.view.isOnTheClockOf
import com.harringa.mytime.view.toSpeak
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The check-ins as they were read from the database, one row per day.
 *
 * @param checkInsByDate each day's check-ins, in any order. The rows follow the map's order,
 * and a day without check-ins gets no row.
 * @param keepsItsPlace whether the list stays where the user has scrolled it to, and TalkBack
 * on the day it was reading, when this takes the place of the check-ins it showed: after a
 * change, that is the day whose total just changed. Otherwise the list shows its start, which
 * is where a new check-in is.
 * @param showing a day that the list shows instead: one further down that has a new check-in. The
 * list stays where it is if the day is in view.
 * @param list the number of the list of the user's that they are in
 */
class CheckInList @JvmOverloads constructor(
    checkInsByDate: Map<LocalDate, List<ListedCheckIn>>,
    val keepsItsPlace: Boolean = false,
    val showing: LocalDate? = null,
    val list: Long = TimeList.FIRST,
) {
    private val shown = checkInsByDate.filterValues { it.isNotEmpty() }.mapValues { (_, day) -> day.earliestFirst() }

    /** Each row's day */
    val dates: List<LocalDate> = shown.keys.toList()

    /**
     * Each row's check-ins, earliest first, and those at the same time in the order they were
     * saved: "the second 9:00 AM" is the same one each time the list is read
     */
    val days: List<List<ListedCheckIn>> = shown.values.toList()

    /** The same, for a list that starts at its top. */
    fun fromItsTop(): CheckInList = CheckInList(shown, list = list)

    /** The check-ins of [day], in the order of [days]: none if it has no row. */
    fun ofDay(day: LocalDate): List<ListedCheckIn> = shown[day].orEmpty()

    /** The check-ins of [date] and of the days around it. One can count for a day that is not its date. */
    fun near(date: LocalDate): List<ListedCheckIn> = daysNear(date).values.flatten()

    private fun daysNear(date: LocalDate): Map<LocalDate, List<ListedCheckIn>> =
        (-DAYS_AROUND..DAYS_AROUND).map { date.plusDays(it) }.filter { it in shown }.associateWith { ofDay(it) }

    // The one that is not saved comes after any that is saved for the very same moment
    private fun one(moment: ZonedDateTime, day: LocalDate?) = ListedCheckIn(Long.MAX_VALUE, moment, day)

    /**
     * The day that one more check-in at [moment] would count for, with it: that need not be its date
     * (see [dayOfOneMore]). Or [day], if that is given.
     */
    fun dayWith(moment: ZonedDateTime, day: LocalDate? = null): DayWithOneMore {
        val date = moment.toLocalDate()
        val near = daysNear(date).mapValues { (_, checkIns) -> checkIns.inMinutes() }
        val counts = near.dayOfOneMore(moment)
        val itsDay = day ?: counts.day
        val others = near[itsDay].orEmpty()
        // As the others of its day have it. One that is later, on that very date, can stay without: it counts for it.
        val toSave = itsDay.takeIf { day != null || it != date || others.any { other -> other.day != null } }
        val one = one(moment, toSave)
        val checkIns = (near.values.flatten() + one).byDay().getValue(itsDay)
        return DayWithOneMore(
            itsDay,
            checkIns.map { it.moment },
            // This can be a list that already has one that is not saved, for the very same moment
            checkIns.lastIndexOf(one),
            toSave,
            // One after it that has no day saved can be of its own then, as the first one after a flight
            others.filterNot { it.moment.isAfter(moment) }.map { it.id },
            counts.instead.takeIf { day == null },
        ) {
            // From one flight to the next, that can go on for any number of days, but never back
            val (after, before) = shown.entries.partition { it.key >= date.minusDays(DAYS_AROUND) }
            CheckInList(before.associate { it.toPair() } + (after.flatMap { it.value }.inMinutes() + one).byDay())
        }
    }

    /**
     * What this would be with [changes], which the user has made in the sheet of [day]. Each time that they
     * have set counts for that day, whatever its date: see [dayInTheSheet].
     */
    fun with(changes: DayChanges, day: LocalDate): CheckInList {
        if (changes.isEmpty()) {
            return this
        }
        // As in dayWith(): not only that day can change, but no earlier one than a flight takes
        val (after, before) = shown.entries.partition { it.key >= day.minusDays(DAYS_AROUND) }
        val (moved, others) = after.flatMap { it.value }.filterNot { it.id in changes.deleted }.partition { it.id in changes.moved }
        val otherDays = CheckInList(others.byDay())
        val hasADay = (moved + otherDays.ofDay(day)).any { it.day == day }
        val set = (moved.map { it.copy(moment = changes.moved.getValue(it.id)) } + changes.added).map {
            val itsDay = otherDays.dayInTheSheet(it.moment, day)
            val isItsDate = itsDay == day && it.dateTime.toLocalDate() == day && !hasADay
            // After a flight, that is still worked out
            it.copy(day = if (isItsDate || itsDay == null) null else itsDay)
        }
        val ids = set.mapTo(HashSet()) { it.id }
        val days = (others + set).byDay().mapValues { (itsDay, checkIns) ->
            // A shift is of one day as a whole
            if (checkIns.any { it.id in ids && it.day != null }) checkIns.map { it.copy(day = itsDay) } else checkIns
        }
        return CheckInList(days + before.associate { it.toPair() })
    }

    /**
     * The day that a time counts for which the user sets in the sheet of [day]. That is [day], also with the next
     * date. But one in the middle of a shift of another day is of that one, and after a flight it can be the
     * check-out of the day before: null, as that follows from the times.
     */
    private fun dayInTheSheet(moment: ZonedDateTime, day: LocalDate): LocalDate? {
        val near = daysNear(moment.toLocalDate())
        val around = near.entries.firstOrNull { (other, checkIns) ->
            other != day && checkIns.first().moment.isBefore(moment) && checkIns.last().moment.isAfter(moment)
        }
        return around?.key ?: day.takeIf { moment.toLocalDate() != day || near.dayByItsTime(moment) == day }
    }

    /** Since when the user is checked in at [now], or null if they are not. */
    fun checkedInSince(now: ZonedDateTime): ZonedDateTime? =
        dayWith(now.truncatedTo(ChronoUnit.MINUTES)).takeIf { it.isCheckOut }?.before

    /** Whether a time at [moment] is in the middle of the shift of another day than [day], in the sheet of that. */
    fun isOfAnotherDay(moment: ZonedDateTime, day: LocalDate): Boolean = dayInTheSheet(moment, day).let { it != null && it != day }

    /**
     * Whether a time at [moment] would be out, in the sheet of [day]. Whoever has forgotten to check out of the day
     * before is not checked in on this one.
     */
    fun isCheckedInAt(moment: ZonedDateTime, day: LocalDate): Boolean {
        val itsDay = dayInTheSheet(moment, day) ?: daysNear(moment.toLocalDate()).dayByItsTime(moment)
        return dayWith(moment, itsDay).isCheckOut
    }

    /** The place of the one in the row [id] in its day, or null if there is none. In and out take turns. */
    fun placeOf(id: Long): Int? = days.firstNotNullOfOrNull { day -> day.indexOfFirst { it.id == id }.takeIf { it >= 0 } }

    /** All of them, a day after another. */
    fun all(): List<ListedCheckIn> = days.flatten()

    // Older versions of the app saved seconds as well, and a time is a whole minute
    private fun List<ListedCheckIn>.inMinutes() = map { it.copy(moment = it.moment.truncatedTo(ChronoUnit.MINUTES)) }

    /**
     * The day that the user is checked in on at [now], or null: today, or the one that a shift through midnight
     * began on, or that they flew on.
     */
    fun openDay(now: ZonedDateTime): LocalDate? = dayWith(now.truncatedTo(ChronoUnit.MINUTES)).takeIf { it.isCheckOut }?.day

    /**
     * The zone that a time for [day] is in, if that is not today: where its last check-in was made. Not
     * that of a check-out after a flight into another date, where it was not [day] any more. A day
     * without check-ins is one of a stay, if the last one before it and the first one after it are on
     * the same clock. Null if none of that says where it was, or if the phone's clock, in [phone],
     * shows the same.
     */
    fun zoneOf(day: LocalDate, phone: ZoneId): ZoneId? {
        fun ListedCheckIn.isOf(date: LocalDate) = dateTime.toLocalDate() == date
        val last = ofDay(day).lastOrNull { it.isOf(day) }
            // One that checks out after a flight, or after midnight, is with the day before
            ?: near(day).filter { it.isOf(day) }.maxByOrNull { it.moment.toInstant() }
        return (last?.moment ?: inAStay(day))?.takeUnless { it.isOnTheClockOf(phone) }?.zone
    }

    // Noon of [day], on the clock of the check-ins on both sides of it
    private fun inAStay(day: LocalDate): ZonedDateTime? {
        val before = dates.filter { it < day }.maxOrNull()?.let { ofDay(it).last().moment.zone } ?: return null
        val after = dates.filter { it > day }.minOrNull()?.let { ofDay(it).first().moment.zone } ?: return null
        return day.atTime(LocalTime.NOON).atZone(before).takeIf { it.isOnTheClockOf(after) }
    }
}

// How far from its date the day of a check-in can be, in days: with a flight over the date line, or on a
// phone that is elsewhere by now
private const val DAYS_AROUND = 3L

/**
 * @param at the place in [checkIns] of the one that is not saved
 * @param toSave the day to save with it, or null if that follows from its time
 * @param withThese the rows before it that count for [day]
 * @param instead the other day that it could count for, if there is one to ask the user about
 * @param makeList makes the whole list as it would be, in no order. Later days can change as well: a
 * check-in that comes after this one may have been the check-out of a flight, and is then the first
 * of its own day.
 */
class DayWithOneMore(
    val day: LocalDate,
    val checkIns: List<ZonedDateTime>,
    private val at: Int,
    val toSave: LocalDate?,
    val withThese: List<Long>,
    val instead: LocalDate?,
    makeList: () -> CheckInList,
) {
    val list: CheckInList by lazy(LazyThreadSafetyMode.NONE, makeList)

    /** In and out take turns. */
    val isCheckOut: Boolean get() = at % 2 == 1

    /** The one before it in [checkIns], or null if it is the first. */
    val before: ZonedDateTime? get() = checkIns.getOrNull(at - 1)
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
 * @param lists what there is to say of each list, or none while the user has only one: then nothing on the screen says
 * that there are lists
 * @param onList called with the number of the list that the user picks
 * @param dailyTarget the total at which a day has reached its target, or null for none
 * @param leftHanded whether the minute buttons, Undo and Save are near the left thumb
 * @param checkInTime what the user has picked the check-in to be for
 * @param now the clock, which says what time that is
 * @param onNow called when the user picks the check-in to be for now
 * @param onMoveBy called when the user moves its time by a minute, with 1 or -1
 * @param onCustom called when the user picks to set the time
 * @param customTime the time picker while it is open, or null
 * @param onCustomPicked called when the user has set the time in the picker and confirmed it
 * @param onCustomClosed called when the user closes the picker without
 * @param onOtherDay called when the user picks to choose the day
 * @param otherDay the date picker for that while it is open, or null
 * @param onOtherDayPicked called when the user has selected the day in the picker and confirmed it
 * @param onOtherDayClosed called when the user closes the picker without
 * @param checkInEnabled whether the button does what it says. Not while a check-in is being saved, or
 * the list is behind on one.
 * @param onCheckIn called with what the button says when the user taps it: that is what is saved,
 * whatever the clock and the list are by then
 * @param onInstead called when the user says that the check-in counts for the other day of the two that it can
 * @param justSaved the check-in to tell the user of as saved, and to offer to undo, or null
 * @param onUndo called when the user takes it back
 * @param justChanged the same for the changes to a day, or null
 * @param onUndoChanges called when they take those back
 * @param ignoresTaps whether a tap that begins now in the list is dropped: see
 * [ignoringTouchesThatBeginWhile]
 * @param ignoresTouch the same for a touch under the list, or on the total of this week, that began at a
 * time, on the clock of [android.os.SystemClock.uptimeMillis]
 * @param onTotals called when the user asks for all the totals: with the one of this week in the top bar, or
 * in the menu
 * @param onNewList called when the user wants another list, and [onEditList] for the one that is open
 * @param message the outcome of an export or import to tell the user now, or null
 * @param onMessageRead called when the user has dismissed the message about an outcome
 * @param onOpenDay called with a day when the user taps it, or presses Enter on the row that the keys
 * have chosen
 * @param daySheet the sheet of a day while it is open, or null
 * @param daySheetActions what the user can do there
 * @param isSavingChanges whether what was changed there is being saved, or taken back
 */
@Composable
fun MainScreen(
    checkIns: CheckInList?,
    lists: List<ListTab>,
    onList: (Long) -> Unit,
    dailyTarget: Duration?,
    leftHanded: Boolean,
    checkInTime: CheckInTime,
    now: ZonedDateTime,
    onNow: () -> Unit,
    onMoveBy: (Long) -> Unit,
    onCustom: () -> Unit,
    customTime: CustomTime?,
    onCustomPicked: (CustomTime) -> Unit,
    onCustomClosed: (CustomTime) -> Unit,
    onOtherDay: () -> Unit,
    otherDay: OtherDay?,
    onOtherDayPicked: (OtherDay, LocalDate) -> Unit,
    onOtherDayClosed: (OtherDay) -> Unit,
    checkInEnabled: Boolean,
    onCheckIn: (next: NextCheckIn, byTouch: Boolean) -> Unit,
    onInstead: (next: NextCheckIn, other: NextCheckIn.Other) -> Unit,
    justSaved: JustSaved?,
    onUndo: (JustSaved) -> Unit,
    justChanged: JustChanged?,
    onUndoChanges: (JustChanged) -> Unit,
    ignoresTaps: () -> Boolean,
    ignoresTouch: (wentDownAt: Long) -> Boolean,
    onTotals: () -> Unit,
    onNewList: () -> Unit,
    onEditList: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onSettings: () -> Unit,
    onHelp: () -> Unit,
    onAbout: () -> Unit,
    message: TransferOutcomes.Unseen?,
    onMessageRead: (TransferOutcomes.Unseen) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    daySheet: DaySheet?,
    daySheetActions: DaySheetActions,
    isSavingChanges: Boolean,
) {
    val weekStart = Totals.weekStart(LocalResources.current.configuration.locales[0])
    val week = remember(checkIns, now, weekStart) {
        checkIns?.takeIf { it.days.isNotEmpty() }?.let { Totals(it, now, weekStart).current(Period.WEEK) }
    }
    val openList = lists.firstOrNull { it.isOpen }?.name
    Scaffold(
        topBar = {
            val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
            val bars = with(LocalDensity.current) {
                ScaffoldDefaults.contentWindowInsets.run { getTop(this@with) + getBottom(this@with) }.toDp()
            }
            // Every row is one that the days lose there, and the week is in the menu as well
            val isLow = height < maxOf(LowScreen * LocalDensity.current.fontScale, LowWithTabs + bars)
            Column {
                TopAppBar(
                    title = {
                        if (isLow && lists.isNotEmpty()) {
                            ListTabs(lists, now.toLocalDate(), ignoresTouch, onList, Modifier.padding(end = 8.dp))
                        } else {
                            TitleAndWeek(week, ignoresTouch, onTotals)
                        }
                    },
                    actions = {
                        MainMenu(
                            onTotals, onNewList, onEditList.takeIf { lists.isNotEmpty() }, onExport, onImport, onSettings, onHelp,
                            onAbout,
                        )
                    },
                )
                if (!isLow && lists.isNotEmpty()) {
                    ListTabs(
                        lists,
                        now.toLocalDate(),
                        ignoresTouch,
                        onList,
                        Modifier
                            .windowInsetsPadding(ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin))
                            .padding(bottom = 8.dp),
                    )
                }
            }
        },
        bottomBar = {
            CheckInBar(
                leftHanded = leftHanded,
                next = remember(checkInTime, now, checkIns, justSaved, justChanged) {
                    NextCheckIn.of(checkInTime, now, checkIns, justSaved, justChanged)
                },
                today = now.toLocalDate(),
                openList = openList?.let { nameOnTheButton(it, lists.map(ListTab::name)) },
                onNow = onNow,
                onMoveBy = onMoveBy,
                onTime = onCustom,
                onDay = onOtherDay,
                enabled = checkInEnabled,
                onCheckIn = onCheckIn,
                onInstead = onInstead,
                onUndo = onUndo,
                onUndoChanges = onUndoChanges,
                ignoresTouch = ignoresTouch,
            )
        },
    ) { padding ->
        if (checkIns != null) {
            // Each list from its start: the place that another was scrolled to is not one in this
            key(checkIns.list) {
                DayList(checkIns, dailyTarget, now, padding, ignoresTaps, onOpenDay)
            }
            if (checkIns.days.isEmpty()) {
                NoCheckInsYet(openList, Modifier.padding(padding))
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
    // With the list, which it shows a day of
    if (daySheet != null && checkIns != null) {
        key(daySheet.id) {
            DaySheetDialog(
                daySheet, checkIns, dailyTarget, leftHanded, now, justChanged, checkInEnabled, isSavingChanges, daySheetActions,
            )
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
private fun MainMenu(
    onTotals: () -> Unit,
    onNewList: () -> Unit,
    onEditList: (() -> Unit)?,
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
            for ((title, action) in listOfNotNull<Pair<Int, () -> Unit>>(
                R.string.totalsTitle to onTotals,
                R.string.newListTitle to onNewList,
                onEditList?.let { R.string.editListTitle to it },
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
private fun NoCheckInsYet(list: String?, modifier: Modifier) {
    Text(
        if (list == null) stringResource(R.string.noCheckInsYet) else stringResource(R.string.noCheckInsInListYet, list),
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
    dailyTarget: Duration?,
    now: ZonedDateTime,
    padding: PaddingValues,
    ignoresTaps: () -> Boolean,
    onOpenDay: (LocalDate) -> Unit,
) {
    val state = rememberLazyListState()
    val clock = phoneClock()
    // The day that the user is checked in on, which need not be today: midnight may have come since
    val openDay = remember(checkIns, now) { checkIns.openDay(now) }
    val today = now.toLocalDate()
    val headings = remember(checkIns, openDay, today, now.zone, clock) {
        ZoneHeadings(
            checkIns.dates.zip(checkIns.days) { date, day ->
                ZoneOfDay.of(day.map { it.moment }, goesOn = date == today || date == openDay, now.zone, clock)
            },
            here = clock.zoneInFull(now),
        )
    }
    // The one on top is one line, however long the name and large the text. In the list it can be more.
    val headingLine = MaterialTheme.typography.labelLarge.lineHeight
    val headingHeight = with(LocalDensity.current) {
        // Each by itself, as it is laid out
        headingLine.roundToPx() + HeadingPadding.calculateTopPadding().roundToPx() +
            HeadingPadding.calculateBottomPadding().roundToPx()
    }
    val headingHeightNow by rememberUpdatedState(headingHeight)
    val headingsNow by rememberUpdatedState(headings)
    // How much of the list's top the heading on top covers, when [row] is the first under it
    fun covered(row: Int) = if (headingsNow.of(row) != null && headingsNow.above(row) == null) headingHeightNow else 0
    // Whenever the list has been read again, it shows its start: the newest day, which is
    // where a check-in just made has gone. Not after a change, or for one of an earlier day.
    LaunchedEffect(checkIns) {
        val row = checkIns.dates.indexOf(checkIns.showing)
        if (row >= 0) {
            if (!state.showsAllOf(row, covered(row))) {
                state.scrollToItem(row, -covered(row))
            }
        } else if (!checkIns.keepsItsPlace) {
            state.scrollToItem(0)
        }
    }
    // Each row's day as it shows it, worked out when the row comes into view
    fun dayOf(row: Int, resources: Resources) = Day.of(
        checkIns.days[row].map { it.moment }, dailyTarget, resources, clock, isOpen = checkIns.dates[row] == openDay,
        date = checkIns.dates[row],
    )
    val listDescription = stringResource(R.string.checkInListDescription)
    val resources = LocalResources.current
    // For a keyboard or a D-pad the list is one stop, as the old list was: it takes the focus,
    // and the keys then go from row to row. The row they have chosen shows it, and Enter
    // on it is a tap.
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    var chosen by remember { mutableIntStateOf(0) }
    val rowForKeys by remember { derivedStateOf {
            state.rowForKeys(chosen, ::covered) { if (headingsNow.above(it) == null) 0 else headingHeightNow }
        } }
    // Only to who uses keys. The list keeps the focus when the user goes on with a finger,
    // and in touch mode the system may hand it the focus that something else gave up.
    val showsItsRow = focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val step = with(LocalDensity.current) { KeyboardScrollStep.toPx() }
    val press = remember { KeyPress() }
    val onTop by remember { derivedStateOf { state.headingOnTop(headingsNow, headingHeightNow) } }
    // Between the bars, not behind them: what is under the list is under it for a D-pad too
    Box(Modifier.padding(padding).fillMaxSize().clipToBounds()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                // The heading on top is not the row under it, but the list can be scrolled by it
                .notTappedAbove { onTop?.let { it.offset + headingHeightNow } ?: 0 }
                .testTag(TestTags.CHECK_IN_LIST)
                .semantics { contentDescription = listDescription }
                .rowsChosenByKeys(
                    state,
                    step = step,
                    chosen = { rowForKeys },
                    choose = { chosen = it },
                    covered = ::covered,
                    press = press,
                    onClick = { row -> checkIns.dates.getOrNull(row)?.let(onOpenDay) },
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
                // counts up to now. So does that of a day that is still open past midnight, and all
                // when it is not any more: it is missing a time then.
                val minute = now.takeIf { checkIns.dates[row].let { it == today || it == openDay } }
                val day = remember(
                    checkIns, checkInsOfTheDay, dailyTarget, resources, clock, today, openDay, now.zone, minute,
                ) {
                    dayOf(row, resources)
                }
                Column {
                    headings.above(row)?.let { zone ->
                        ZoneHeading(zone, Modifier.testTag(TestTags.ZONE).semantics { heading() })
                    }
                    DayRow(
                        day,
                        chosenByKeys = showsItsRow && row == rowForKeys,
                        ignoresTaps = ignoresTaps,
                        onTap = { onOpenDay(checkIns.dates[row]) },
                    )
                }
            }
        }
        onTop?.let { (zone, offset) ->
            ZoneHeading(
                zone,
                Modifier
                    .offset { IntOffset(0, offset) }
                    .height(with(LocalDensity.current) { headingHeight.toDp() })
                    .background(MaterialTheme.colorScheme.background)
                    .testTag(TestTags.ZONE_ON_TOP)
                    // It has the one in the list
                    .semantics { hideFromAccessibility() },
                maxLines = 1,
            )
        }
    }
}

/** What the time zone of the days under it is called. */
@Composable
private fun ZoneHeading(zone: String, modifier: Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(
        zone,
        modifier
            .fillMaxWidth()
            .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin))
            .padding(HeadingPadding),
        color = MaterialTheme.colorScheme.primary,
        overflow = TextOverflow.Ellipsis,
        maxLines = maxLines,
        style = MaterialTheme.typography.labelLarge,
    )
}

private val HeadingPadding = PaddingValues(top = 12.dp, bottom = 4.dp)

// Between the bars of the system. What the top bar, the tabs and the bar with the button take of it, of which the last
// hardly grows with the text, and one day.
private val LowWithTabs = 430.dp

/** The heading that stays at the top of the list while days under it are there, [offset] from there. */
private data class HeadingOnTop(val zone: String, val offset: Int)

// Only once its own place is out of view, or partly. The next days push it out, if it is not theirs.
private fun LazyListState.headingOnTop(headings: ZoneHeadings, height: Int): HeadingOnTop? {
    val start = layoutInfo.viewportStartOffset
    val inView = layoutInfo.visibleItemsInfo.filter { it.offset + it.size > start }
    val first = inView.firstOrNull() ?: return null
    val zone = headings.of(first.index)
    if (zone == null || headings.above(first.index) != null && first.offset >= start) {
        return null
    }
    val next = inView.firstOrNull { it.index > first.index && headings.of(it.index) != zone }
    return HeadingOnTop(zone, minOf(0, (next?.offset ?: height) - start - height))
}

// Drops a tap that begins less than this far from the top. Not a finger that goes on
// to scroll.
private fun Modifier.notTappedAbove(bottom: () -> Int): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.position.y < bottom()) {
            down.consume()
        }
    }
}

// Whether all of the row is in view, under what is [covered] at the top
private fun LazyListState.showsAllOf(row: Int, covered: Int): Boolean = layoutInfo.visibleItemsInfo.any {
    it.index == row &&
        it.offset >= layoutInfo.viewportStartOffset + covered && it.offset + it.size <= layoutInfo.viewportEndOffset
}

/**
 * One day's row. TalkBack reads it as one unit, [Day.spoken]: the three texts are hidden from
 * it, and none has a contentDescription of its own.
 *
 * @param chosenByKeys whether to show that the keys of a keyboard act on this row
 * @param ignoresTaps whether a tap that begins now is dropped
 * @param onTap called when the user taps the row
 */
@Composable
private fun DayRow(
    day: Day,
    chosenByKeys: Boolean,
    ignoresTaps: () -> Boolean,
    onTap: () -> Unit,
) {
    val focusColor = MaterialTheme.colorScheme.primary
    val openLabel = stringResource(R.string.openDayAction)
    // The row as it is now, for a press that began on an earlier one
    val tap by rememberUpdatedState(onTap)
    val dropsTaps by rememberUpdatedState(ignoresTaps)
    val interactions = remember { MutableInteractionSource() }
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
                        // Not at once: a finger that goes down to scroll the list is not on its way
                        // to a tap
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
                )
            }
            .semantics(mergeDescendants = true) {
                contentDescription = day.spoken
                if (chosenByKeys) {
                    selected = true
                }
                onClick(openLabel) {
                    onTap()
                    true
                }
            }
            .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin), vertical = 8.dp),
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
            TotalOfTheDay(day, MaterialTheme.typography.titleMedium, isInTheList = true)
        }
        val widthOfALine = LocalWindowInfo.current.containerSize.width / LocalDensity.current.let { it.density * it.fontScale }
        Text(
            // In a line with no room for one time and the next, a break between them after all
            if (widthOfALine < 160) day.times.toSpeak() else day.times,
            modifier = Modifier
                .testTag(TestTags.DAY_TIMES)
                .semantics { hideFromAccessibility() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** @param isInTheList whether there are more under each other, and a tap on this opens the day */
@Composable
internal fun TotalOfTheDay(day: Day, style: TextStyle, isInTheList: Boolean) {
    val totalColors = LocalTotalColors.current
    // Not in red while there is still time to get there
    val color = when {
        day.reachedTarget -> totalColors.reachedTarget
        day.isBelowTarget -> totalColors.belowTarget
        else -> LocalContentColor.current
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            day.total,
            modifier = Modifier
                .testTag(TestTags.DAY_TOTAL)
                .semantics { hideFromAccessibility() },
            color = color,
            // Digits of one width, for the totals to line up
            style = style.copy(fontFeatureSettings = "tnum"),
        )
        // Colour is not the only sign of a total at the target: it also gets a check mark.
        // Every row keeps the room for one, so the totals line up. A day to add a check-in to has
        // a plus sign there.
        if (day.reachedTarget || isInTheList) {
            Spacer(Modifier.width(4.dp))
        }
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
        } else if (isInTheList && day.isMissingACheckIn) {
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
        } else if (isInTheList) {
            Spacer(Modifier.size(CheckMarkSize))
        }
    }
}

private val CheckMarkSize = 18.dp

private val FocusBorderWidth = 2.dp

// A dialog rather than a toast: it stays until the user has read it, and TalkBack reads its
// title and text when it opens.
@Composable
private fun OutcomeMessage(message: TransferOutcomes.Unseen, onRead: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        // Back, or OK. Not what takes the message away when another takes its place, or when
        // the screen is closed: the user has not read it then.
        onDismissRequest = onRead,
        // Enter may be down when the message opens, held on Check In. OK has the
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
                message.outcome.describe(context),
                Modifier.testTag(TestTags.MESSAGE_TEXT).verticalScroll(rememberScrollState()),
            )
        },
        // It opens when the export or import ends, which may be under a finger that is on its
        // way to Check In: a tap beside it must not count as having read it
        properties = DialogProperties(dismissOnClickOutside = false),
    )
}
