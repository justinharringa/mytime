package com.harringa.mytime.ui

import android.os.Bundle
import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.TimePickerSelectionMode
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.isInputValid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.window.DialogProperties
import com.harringa.mytime.R
import com.harringa.mytime.view.fullDate
import com.harringa.mytime.view.isOnTheClockOf
import com.harringa.mytime.view.shortDate
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

private const val ID = "id"
private const val DAY = "day"
private const val IS_FOR = "isFor"
private const val OPENED_WITH = "openedWith"
private const val HOUR = "hour"
private const val MINUTE = "minute"
private const val HOUR_INPUT = "hourInput"
private const val MINUTE_INPUT = "minuteInput"
private const val SETS_MINUTE = "setsMinute"
private const val IS_24_HOUR = "is24Hour"
private const val TYPED = "typed"
private const val TIMES_ON_THE_DIAL = "timesOnTheDial"
private const val ASKS_FOR = "asksFor"

/**
 * The time picker while it is open. Another one each time it opens.
 *
 * It belongs to the activity, which says how long it stays: `rememberTimePickerState` would
 * bring its time back by itself in the next activity, also in one that starts another stay in
 * the app.
 */
class CustomTime private constructor(
    /** Which one it is, also after a rotation, when another object stands for it. */
    internal val id: String,
    private val openedOn: LocalDate,
    private val openedWith: CheckInTime.Custom,
    /** The day that the user opened it for, which it sets a time of; or null if it is a guess. */
    internal val isFor: LocalDate?,
    internal val state: TimePickerState,
    typed: Boolean,
    internal val asksFor: AsksFor = AsksFor.A_TIME,
) {

    /** What the title says that the time is. */
    enum class AsksFor { A_TIME, THE_START_OF_A_BREAK, THE_END_OF_A_BREAK }

    /** Opens at [now] with the time that [shown] is then, on a clock of 24 hours or of 12. */
    constructor(shown: CheckInTime, now: ZonedDateTime, is24Hour: Boolean) :
        this(
            id = UUID.randomUUID().toString(),
            openedOn = now.toLocalDate(),
            openedWith = CheckInTime.custom(shown, now),
            isFor = null,
            state = stateOf(shown, now, is24Hour),
            typed = false,
        )

    /** Opens at [now] for a check-in on [day], with the time that it is, to be one in [zone]. */
    constructor(day: LocalDate, zone: ZoneId?, now: ZonedDateTime, is24Hour: Boolean) :
        this(CheckInTime.onDay(day, now, zone), day, now, is24Hour)

    /** Opens at [now] with [shown], for the sheet of a day. The user sets another time of the same day. */
    constructor(shown: ZonedDateTime, now: ZonedDateTime, is24Hour: Boolean, asksFor: AsksFor = AsksFor.A_TIME) :
        this(
            CheckInTime.custom(CheckInTime.NOW, shown)
                .copy(switched = true, zone = shown.zone.takeUnless { it == now.zone }),
            shown.toLocalDate(),
            now,
            is24Hour,
            asksFor,
        )

    private constructor(
        shown: CheckInTime.Custom,
        isFor: LocalDate,
        now: ZonedDateTime,
        is24Hour: Boolean,
        asksFor: AsksFor = AsksFor.A_TIME,
    ) :
        this(
            id = UUID.randomUUID().toString(),
            openedOn = now.toLocalDate(),
            openedWith = shown,
            isFor = isFor,
            state = stateOf(shown, now, is24Hour),
            typed = false,
            asksFor,
        )

    /**
     * The day to name, for a time that is one of there, or null. It stays on that day, unless it was just
     * being saved when this opened: see [picked].
     */
    internal val elsewhere: ZonedDateTime? = openedWith.zone?.let(openedWith.picked::atZone)

    /** Whether the user would rather type the time than set it on the dial. */
    internal var typed by mutableStateOf(typed)

    /** How often the dial has been there: what was typed before it is out of date. */
    internal var timesOnTheDial by mutableIntStateOf(0)

    private val openedAt = SystemClock.uptimeMillis()

    /**
     * Whether it had only just opened when a finger went down, at [wentDownAt], and that may be
     * the second tap of a double tap on what opened it: see [ignoringTouchesThatBeginWhile]
     */
    internal fun tooSoonToAnswer(wentDownAt: Long): Boolean =
        wentDownAt - openedAt < ViewConfiguration.getDoubleTapTimeout()

    /** The time it is set to. The last one there was, while what is typed is none. */
    internal val time: LocalTime get() = LocalTime.of(state.hour, state.minute)

    /**
     * What the user picks with OK at [now].
     *
     * @param isUsed whether there is a check-in for a pick already. If this opened with such a one,
     * the user sets the time of another check-in, also if it is the same time, and its day is
     * guessed anew. Not if the user opened this for that day.
     */
    fun picked(now: ZonedDateTime, isUsed: (CheckInTime.Custom) -> Boolean): CheckInTime.Custom =
        if (isFor == null && isUsed(openedWith)) {
            CheckInTime.confirmed(time, openedOn, now)
        } else {
            openedWith.changedTo(time, openedOn, now)
        }

    /** What [fromSaved] opens the same picker from. */
    fun toSaved() = Bundle().apply {
        putString(ID, id)
        putString(DAY, openedOn.toString())
        putString(OPENED_WITH, openedWith.toSaved())
        putString(IS_FOR, isFor?.toString())
        putInt(HOUR, state.hour)
        putInt(MINUTE, state.minute)
        // What is typed, which may be no time ("75"). The fields bring their text back by
        // themselves, and the picker must know as well that it cannot be confirmed.
        putInt(HOUR_INPUT, state.hourInput)
        putInt(MINUTE_INPUT, state.minuteInput)
        putBoolean(SETS_MINUTE, state.selection == TimePickerSelectionMode.Minute)
        putBoolean(IS_24_HOUR, state.is24hour)
        putBoolean(TYPED, typed)
        putInt(TIMES_ON_THE_DIAL, timesOnTheDial)
        putString(ASKS_FOR, asksFor.name)
    }

    companion object {
        private fun stateOf(shown: CheckInTime, now: ZonedDateTime, is24Hour: Boolean) =
            shown.at(now).let { TimePickerState(it.hour, it.minute, is24Hour) }

        fun fromSaved(saved: Bundle): CustomTime {
            val state = TimePickerState(
                initialHour = saved.getInt(HOUR),
                initialMinute = saved.getInt(MINUTE),
                is24Hour = saved.getBoolean(IS_24_HOUR),
                initialSelection =
                    if (saved.getBoolean(SETS_MINUTE)) {
                        TimePickerSelectionMode.Minute
                    } else {
                        TimePickerSelectionMode.Hour
                    },
            )
            state.hourInput = saved.getInt(HOUR_INPUT)
            state.minuteInput = saved.getInt(MINUTE_INPUT)
            return CustomTime(
                id = checkNotNull(saved.getString(ID)),
                openedOn = LocalDate.parse(saved.getString(DAY)),
                openedWith = CheckInTime.fromSaved(checkNotNull(saved.getString(OPENED_WITH))) as CheckInTime.Custom,
                isFor = saved.getString(IS_FOR)?.let(LocalDate::parse),
                state = state,
                typed = saved.getBoolean(TYPED),
                asksFor = AsksFor.valueOf(checkNotNull(saved.getString(ASKS_FOR))),
            ).apply { timesOnTheDial = saved.getInt(TIMES_ON_THE_DIAL) }
        }
    }
}

/**
 * The dialog of [custom]: a dial to set the time on, or two fields to type it in, where the
 * user would rather or the screen is too small for the dial.
 *
 * @param onPick called when the user confirms the time that is set
 * @param onClose called when the user closes it without: with Cancel or with Back
 */
@Composable
internal fun CustomTimeDialog(custom: CustomTime, onPick: () -> Unit, onClose: () -> Unit) {
    val room = roomForADialog()
    val dial = dialFor(room)
    val mode =
        if (dial == null || custom.typed) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker
    // By the size of the screen and not by whether the keyboard is there: a field that moves to
    // another place in the dialog loses the focus, and the keyboard with it
    val buttonsBesideTheFields = mode == TimePickerDisplayMode.Input &&
        room.isLowButWide()
    val cancel = @Composable {
        TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) }
    }
    val ok = @Composable {
        // While "75" is typed the picker's time is still the last one there was, which nothing
        // on the screen shows
        TextButton(onClick = onPick, enabled = custom.state.isInputValid) {
            Text(stringResource(android.R.string.ok))
        }
    }
    TimePickerDialog(
        onDismissRequest = onClose,
        // The picker opens under the finger that tapped Time, and the second tap of a double
        // tap there is on what the picker has in that place
        modifier = Modifier
            .ignoringTouchesThatBeginWhile(custom::tooSoonToAnswer)
            .inTheRoomAboveTheKeyboard(scrolls = mode == TimePickerDisplayMode.Input),
        properties = FullScreenWindow,
        title = {
            val day = custom.isFor ?: custom.elsewhere?.toLocalDate()
            if (day == null) {
                TimePickerDialogDefaults.Title(mode)
            } else {
                val isBesideTheDial = mode == TimePickerDisplayMode.Picker && dial == TimePickerLayoutType.Horizontal
                TitleWithTheDay(custom.asksFor, day, custom.elsewhere, if (isBesideTheDial) RoomBesideTheDial else Dp.Unspecified)
            }
        },
        modeToggleButton = {
            if (dial != null) {
                TimePickerDialogDefaults.DisplayModeToggle(
                    onDisplayModeChange = { custom.typed = !custom.typed },
                    displayMode = mode,
                )
            }
        },
        dismissButton = if (buttonsBesideTheFields) null else cancel,
        confirmButton = if (buttonsBesideTheFields) ({}) else ok,
    ) {
        if (dial != null && mode == TimePickerDisplayMode.Picker) {
            // The dial cannot show what is not a time, and shows the last one there was. That is
            // then what is set, not what was typed before.
            LaunchedEffect(custom) {
                custom.state.hour = custom.state.hour
                custom.state.minute = custom.state.minute
                custom.timesOnTheDial++
            }
            TimePicker(custom.state, layoutType = dial)
        } else {
            // Fields of their own after each time on the dial. A rotation brings back the text of
            // the ones there were, which is not the time any more that the dial was set to since.
            key(custom.timesOnTheDial) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    // The same one, whether the buttons are beside it or not. What is typed is saved
                    // for the place in the code: one of each would bring back a text of its own.
                    TimeInput(custom.state)
                    if (buttonsBesideTheFields) {
                        Column(horizontalAlignment = Alignment.End) {
                            ok()
                            cancel()
                        }
                    }
                }
            }
        }
    }
}

/** For a dialog that is placed with [inTheRoomAboveTheKeyboard]. */
internal val FullScreenWindow = DialogProperties(
    // A tap beside the dialog must not throw away what has been set so far
    dismissOnClickOutside = false,
    usePlatformDefaultWidth = false,
    // The window is the whole screen, and is told of the keyboard
    decorFitsSystemWindows = false,
)

// For a time of a day that is not the clock's: in the sheet of a day, or picked with Day. Only the day,
// and the zone where the time is in another one than the phone. On one line with large text too, as
// the dial takes nearly all the room there is: a zone with a long name is then written smaller, but
// not smaller than without large text. Otherwise as Material's own title is.
@Composable
private fun TitleWithTheDay(asksFor: CustomTime.AsksFor, day: LocalDate, elsewhere: ZonedDateTime?, maxWidth: Dp) {
    val resources = LocalResources.current
    // The phone may have come back there
    val zone = elsewhere?.takeUnless { it.isOnTheClockOf(ZoneId.systemDefault()) }?.let(phoneClock()::zoneInFull)
    @Composable
    fun withTheZone(day: String) = if (zone == null) day else stringResource(R.string.dayAndTime, day, zone)
    val inFull = withTheZone(day.fullDate(resources)).let {
        when (asksFor) {
            CustomTime.AsksFor.A_TIME -> stringResource(R.string.checkInOnDay, it)
            CustomTime.AsksFor.THE_START_OF_A_BREAK -> stringResource(R.string.breakStarts, it)
            CustomTime.AsksFor.THE_END_OF_A_BREAK -> stringResource(R.string.breakEnds, it)
        }
    }
    val dayInShort = day.shortDate(resources, LocalDate.now())
    val short = when (asksFor) {
        CustomTime.AsksFor.A_TIME -> withTheZone(dayInShort)
        // There is no room for all three. The day is that of the sheet, and only the zone is news.
        CustomTime.AsksFor.THE_START_OF_A_BREAK -> stringResource(R.string.breakStarts, zone ?: dayInShort)
        CustomTime.AsksFor.THE_END_OF_A_BREAK -> stringResource(R.string.breakEnds, zone ?: dayInShort)
    }
    // The space between the letters gets smaller with them
    val style = MaterialTheme.typography.labelMedium.let {
        it.copy(letterSpacing = (it.letterSpacing.value / it.fontSize.value).em)
    }
    Text(
        short,
        Modifier.padding(bottom = 20.dp).widthIn(max = maxWidth).semantics { contentDescription = inFull },
        autoSize = TextAutoSize.StepBased(
            minFontSize = with(LocalDensity.current) { style.fontSize.value.dp.toSp() },
            maxFontSize = style.fontSize,
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = style,
    )
}

/**
 * Puts the dialog in the middle of what the system bars, a display cutout and the keyboard leave
 * of the window. Material's dialog makes no room for the keyboard, which covered OK.
 *
 * @param scrolls whether what still has no room can be scrolled to. The dial is only shown where
 * there is room for it, and needs no keyboard.
 */
@Composable
internal fun Modifier.inTheRoomAboveTheKeyboard(scrolls: Boolean): Modifier {
    val room = fillMaxSize()
        // As the dialog's window is told of them. WindowInsets.ime, read here, would be those of the
        // screen under it.
        .safeDrawingPadding()
        .wrapContentSize()
    return if (scrolls) room.verticalScroll(rememberScrollState()) else room
}

/** The window, less the system bars and a display cutout: what a dialog has to itself. */
@Composable
internal fun roomForADialog(): DpSize {
    val direction = LocalLayoutDirection.current
    val bars = ScaffoldDefaults.contentWindowInsets.asPaddingValues()
    val size = LocalWindowInfo.current.containerSize
    val window = with(LocalDensity.current) { DpSize(size.width.toDp(), size.height.toDp()) }
    return DpSize(
        window.width - bars.calculateStartPadding(direction) - bars.calculateEndPadding(direction),
        window.height - bars.calculateTopPadding() - bars.calculateBottomPadding(),
    )
}

// With less height than this, and a keyboard, OK has no room under the fields. It goes beside them
// where the width allows it, with large text too: on a phone on its side.
private val RoomForTheFieldsAndAKeyboard = DpSize(500.dp, 480.dp)

/** Whether the buttons of a dialog with two fields to type in go beside them: see above. */
internal fun DpSize.isLowButWide(): Boolean =
    height < RoomForTheFieldsAndAKeyboard.height && width >= RoomForTheFieldsAndAKeyboard.width

// What Material's picker and the dialog around it take: the dial under the time, or beside it
private val DialUnderTheTime = DpSize(304.dp, 560.dp)
private val DialBesideTheTime = DpSize(556.dp, TimePickerDialogDefaults.MinHeightForTimePicker)

// Where the dial is beside the time, it goes up as far as the title. Material has the time 216 dp wide
// there, and 36 dp between the two.
private val RoomBesideTheDial = 240.dp

/** How the dial fits into [room], or null if it does not and the time has to be typed. */
private fun dialFor(room: DpSize): TimePickerLayoutType? = when {
    room.fits(DialUnderTheTime) -> TimePickerLayoutType.Vertical
    room.fits(DialBesideTheTime) -> TimePickerLayoutType.Horizontal
    else -> null
}

private fun DpSize.fits(what: DpSize): Boolean = width >= what.width && height >= what.height
