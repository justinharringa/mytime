package com.harringa.mytime.widget

import com.harringa.mytime.math.TimeCalculator
import com.harringa.mytime.repository.SavedCheckIn
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.reminder.closes
import com.harringa.mytime.ui.CheckInList
import com.harringa.mytime.ui.CheckInTime
import com.harringa.mytime.ui.NextCheckIn
import com.harringa.mytime.ui.NextCheckIn.Action
import com.harringa.mytime.ui.NextCheckIn.Line
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * All that a widget shows, but for the minutes that go by on it.
 *
 * @param list the list that it is for, or null if there is none
 * @param name what that is called, or null while there is only one
 * @param says how things are
 * @param total what has been worked, or null if that is not to be said
 * @param today the day it is, and [zone] where: "Today" and "yesterday" go by it
 */
internal data class WidgetContent(
    val button: Button,
    val list: Long?,
    val name: String?,
    val says: Says,
    val total: Total?,
    val today: LocalDate,
    val zone: ZoneId,
) {

    /** What the button says, and does. Only the first two save something, and only [UNDO] takes something away. */
    enum class Button {
        CHECK_IN,
        CHECK_OUT,

        /** There is one in this minute. Nothing but to draw the widget again. */
        SAVED,
        UNDO,

        /** There is something to decide, or to read, for which the app is needed. */
        OPEN_THE_APP,
        PICK_A_LIST,
    }

    sealed interface Says {
        data class HowThingsAre(val line: Line) : Says

        /** Right after a tap. [row] is what Undo takes away. */
        data class JustSaved(val row: Long, val moment: ZonedDateTime, val isCheckIn: Boolean) : Says
        data object NotSaved : Says
        data object NotUndone : Says
        data object NotRead : Says
        data object ListIsGone : Says
        data object NoListPicked : Says
    }

    /** The total of [day]. */
    sealed interface Total {
        val day: LocalDate

        data class Fixed(override val day: LocalDate, val worked: Duration) : Total

        /** Goes up with the clock. At [since], it was nothing: that is the check-in that is open, less what was worked before. */
        data class Running(override val day: LocalDate, val since: Instant) : Total {
            fun at(now: Instant): Duration = Duration.between(since, now)
        }
    }

    /**
     * Stands for all of this. A tap comes with that of the widget it was on, and if that is not the one of how things are
     * then, it was on something else. Not the content itself: Android logs what a tap sends.
     */
    val key: String by lazy(LazyThreadSafetyMode.NONE) {
        keyOf(toString())
    }
}

private const val KEY_BYTES = 12

private fun keyOf(what: String): String =
    MessageDigest.getInstance("SHA-256").digest(what.toByteArray()).take(KEY_BYTES).joinToString("") { "%02x".format(it) }

/**
 * Stands for all the check-ins of [list]: [saved] has those of every list. If it is another one later, something has been
 * saved, changed or deleted there.
 */
internal fun keyOfAll(saved: List<SavedCheckIn>, list: Long): String =
    keyOf(saved.filter { it.list == list }.sortedBy { it.id }.joinToString("\n"))

/**
 * @param next what the button saves, if it checks in or out
 * @param otherNames what the other lists are called, for a name that is cut off not to look like one of them
 * @param changesBy see [until]. It takes longer than the rest, and a tap has no need of it.
 */
internal class WidgetLook(val content: WidgetContent, val next: NextCheckIn?, val otherNames: List<String>, changesBy: () -> Instant) {

    /** When the [content] is another one, at the latest: then it is time to look again. */
    val until: Instant by lazy(LazyThreadSafetyMode.NONE, changesBy)
}

/** What the widget has done last, for it to say so for a while. */
internal sealed interface Notice {
    /** When that was. */
    val at: Instant

    /** [keyOfAll] right after that. Once it is another one, this is not the last thing that happened to the list, and not true any more. */
    val all: String

    /**
     * @param row see [com.harringa.mytime.repository.NewCheckIn], as for [gotADay]
     * @param isCheckIn what the button said
     */
    data class Saved(
        override val at: Instant,
        override val all: String,
        val row: Long,
        val moment: Instant,
        val isCheckIn: Boolean,
        val gotADay: List<Long>,
    ) : Notice
    data class NotSaved(override val at: Instant, override val all: String) : Notice
    data class NotUndone(override val at: Instant, override val all: String) : Notice

    fun isShownAt(now: Instant): Boolean = isWithin(SHOWN_FOR, now)

    /** Android is late to take Undo away, and it does what it says until then. But nobody wants to lose what they saved a while ago. */
    fun isInTimeAt(now: Instant): Boolean = isWithin(IN_TIME_FOR, now)

    // Not if the clock has been set back since
    private fun isWithin(time: Duration, now: Instant) = !now.isBefore(at) && now.isBefore(at + time)

    companion object {
        val SHOWN_FOR: Duration = Duration.ofMinutes(1)
        val IN_TIME_FOR: Duration = Duration.ofMinutes(2)
    }
}

/**
 * What a widget for [list] is to show at [now].
 *
 * @param checkIns those of [list]
 * @param name what to call the list, or null while there is only one
 * @param otherNames those of the other lists
 * @param notice what the widget has done last, if nothing else has happened to the list since
 */
internal fun lookAt(
    list: Long,
    name: String?,
    otherNames: List<String>,
    checkIns: CheckInList,
    notice: Notice?,
    now: ZonedDateTime,
): WidgetLook {
    val minute = now.truncatedTo(ChronoUnit.MINUTES)
    val next = NextCheckIn.of(CheckInTime.NOW, now, checkIns, null)
    // One can be saved for the next minute already. Then that is how things are, and not "later today".
    val following = minute.plusMinutes(1)
    val at = if (next.action == Action.NONE_AS_IT_IS_SAVED && checkIns.hasOneAt(following)) following else minute
    val line = if (at == minute) next.line else NextCheckIn.of(CheckInTime.NOW, at, checkIns, null).line
    fun content(button: WidgetContent.Button, says: WidgetContent.Says, total: WidgetContent.Total? = null) =
        WidgetContent(button, list, name, says, total, now.toLocalDate(), now.zone)
    val shown = notice?.takeIf { it.isShownAt(now.toInstant()) }
    val content = when (shown) {
        is Notice.Saved -> content(
            WidgetContent.Button.UNDO,
            WidgetContent.Says.JustSaved(shown.row, checkIns.momentOf(shown.row) ?: shown.moment.atZone(now.zone), shown.isCheckIn),
        )
        is Notice.NotSaved -> content(WidgetContent.Button.OPEN_THE_APP, WidgetContent.Says.NotSaved)
        is Notice.NotUndone -> content(WidgetContent.Button.OPEN_THE_APP, WidgetContent.Says.NotUndone)
        null -> content(
            button = when {
                // Nobody can tell whether they have forgotten to check out, or what comes before a time that is set for later
                line is Line.OpenSince || line is Line.LaterToday -> WidgetContent.Button.OPEN_THE_APP
                next.action == Action.CHECK_IN -> WidgetContent.Button.CHECK_IN
                next.action == Action.CHECK_OUT -> WidgetContent.Button.CHECK_OUT
                else -> WidgetContent.Button.SAVED
            },
            WidgetContent.Says.HowThingsAre(checkNotNull(line)),
            checkIns.totalWith(line, at, now),
        )
    }
    return WidgetLook(content, next, otherNames) { checkIns.changesBy(now, content, shown) }
}

private fun CheckInList.hasOneAt(minute: ZonedDateTime): Boolean =
    near(minute.toLocalDate()).any { it.moment.truncatedTo(ChronoUnit.MINUTES).isEqual(minute) }

private fun CheckInList.momentOf(row: Long): ZonedDateTime? = days.firstNotNullOfOrNull { day -> day.firstOrNull { it.id == row } }?.moment

// The day that the line is about, and its total. Today without a check-in has none yet.
private fun CheckInList.totalWith(line: Line?, at: ZonedDateTime, now: ZonedDateTime): WidgetContent.Total? = when (line) {
    is Line.CheckedInSince -> openDay(at)?.let { day ->
        // None after the one that is open, or the line would be another
        val times = ofDay(day).map { it.moment }.filterNot { TimeCalculator.roundFloorOfMinute(it).isAfter(at) }
        val worked = times.dropLast(1).let { if (it.isEmpty()) Duration.ZERO else TimeCalculator.totalTime(it) }
        val since = line.moment.toInstant() - worked
        when {
            line.moment.isAfter(now) -> WidgetContent.Total.Fixed(day, worked)
            // The clock that counts would begin again, and nobody works for that long
            !now.toInstant().isBefore(since + A_DAY) -> null
            else -> WidgetContent.Total.Running(day, since)
        }
    }
    is Line.CheckedOutAt -> dates.firstOrNull { day -> ofDay(day).any { it.moment.truncatedTo(ChronoUnit.MINUTES).isEqual(line.moment) } }
        ?.let { day -> WidgetContent.Total.Fixed(day, TimeCalculator.totalTime(ofDay(day).map { it.moment })) }
    Line.NotCheckedInToday -> WidgetContent.Total.Fixed(at.toLocalDate(), Duration.ZERO)
    else -> null
}

// Nothing changes before the first of these. At some of them, nothing does either: then that was one look too many.
private fun CheckInList.changesBy(now: ZonedDateTime, content: WidgetContent, notice: Notice?): Instant {
    val atMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
    val recent = all().map { TimeCalculator.roundFloorOfMinute(it.moment) }.filter { it.isAfter(now - A_DAY.plusHours(2)) }
    // While it is taken, and the one before. Then the ends of a break in the night, and of a day by the clock.
    val around = recent.flatMap { time -> AROUND_A_CHECK_IN.map { time + it } }
    return buildList {
        add(atMidnight.toInstant())
        around.mapTo(this) { it.toInstant() }
        openDay(now)?.let { add(closes(it, now).toInstant()) }
        (content.total as? WidgetContent.Total.Running)?.let { add(it.since + A_DAY) }
        notice?.let { add(it.at + Notice.SHOWN_FOR) }
    }.filter { it.isAfter(now.toInstant()) }.min()
}

private val A_DAY: Duration = Duration.ofDays(1)

private val AROUND_A_CHECK_IN: List<Duration> =
    listOf(-1L, 0L, 1L, 2L, 3 * 60L, 3 * 60L + 1, 24 * 60L, 24 * 60L + 1).map(Duration::ofMinutes)

/** For a widget that has no list. */
internal fun lookWithoutAList(says: WidgetContent.Says, now: ZonedDateTime): WidgetLook = WidgetLook(
    WidgetContent(
        if (says == WidgetContent.Says.NotRead) WidgetContent.Button.OPEN_THE_APP else WidgetContent.Button.PICK_A_LIST,
        list = null,
        name = null,
        says,
        total = null,
        now.toLocalDate(),
        now.zone,
    ),
    next = null,
    otherNames = emptyList(),
) {
    // To try again, or for no reason at all
    now.toInstant() + Duration.ofMinutes(if (says == WidgetContent.Says.NotRead) 10 else 24 * 60)
}

/** The one of [lists] with the number [id]. */
internal fun List<TimeList>.withId(id: Long?): TimeList? = firstOrNull { it.id == id }
