package com.harringa.mytime.ui

import android.os.Bundle
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.earliestFirst
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

private const val ID = "id"
private const val DAY = "day"
private const val CHANGES = "changes"
private const val PICKER = "picker"
private const val PICKS = "picks"
private const val PICKS_FOR = "picksFor"
private const val BREAK_FROM = "breakFrom"
private const val REFUSED = "refused"
private const val REFUSED_AT = "refusedAt"
private const val ASKS = "asks"

// What the end of a break is before the user has set it
private val A_BREAK: Duration = Duration.ofMinutes(30)

/**
 * The sheet of a day while it is open: its times, what the user has changed about them, and the
 * time picker in front of it. It belongs to the activity, which keeps it through a rotation.
 *
 * @param id which one it is, also after a rotation
 * @param changes what is not saved yet
 * @param picking the time that the user is setting, or null
 * @param refused why the last time that they have set is not there, or null
 * @param asksToDiscard whether they are being asked if the changes can go
 */
data class DaySheet(
    val id: String,
    val day: LocalDate,
    val changes: DayChanges = DayChanges.NONE,
    val picking: Picking? = null,
    val refused: Refused? = null,
    val asksToDiscard: Boolean = false,
) {

    constructor(day: LocalDate) : this(UUID.randomUUID().toString(), day)

    /**
     * The time picker over the sheet, and what its time is for.
     *
     * @param id the one that is to have another time, for [What.TIME_OF]
     * @param from the start of the break, for [What.BREAK_END]
     */
    class Picking(val picker: CustomTime, val what: What, val id: Long = 0, val from: ZonedDateTime? = null)

    enum class What { ANOTHER, TIME_OF, BREAK_START, BREAK_END }

    /** Why a time that the user has set is not there: [from] and [to] are the two of a break, or both that one. */
    data class Refused(val why: Why, val from: ZonedDateTime, val to: ZonedDateTime = from)

    enum class Why {
        /** There is one saved in that minute. */
        IS_SAVED,

        /** There is one in that minute which is not saved yet. */
        IS_THERE,

        /** A break cannot start then. */
        NOT_CHECKED_IN,

        /** The user was not checked in from the one to the other without a stop. */
        NOT_A_BREAK,

        /** It ends before it starts, or right then. */
        ENDS_TOO_EARLY,
    }

    fun with(changes: DayChanges, refused: Refused? = null): DaySheet = copy(changes = changes, refused = refused)

    /** Now that [list] is read again: without what that has, and it says so if one of the rest cannot be saved. */
    fun upToDateWith(list: CheckInList): DaySheet {
        val rest = changes.notYetIn(list)
        return with(rest, refused ?: whyNotSaved(rest, list))
    }

    /** Why the changes cannot be saved, for all that is known. */
    fun whyNotSaved(changes: DayChanges, list: CheckInList): Refused? =
        changes.alreadyIn(list)?.let { Refused(Why.IS_SAVED, it) }

    /** Whether closing it now loses nothing. */
    val canClose: Boolean get() = changes.isEmpty()

    /** One row of the sheet. */
    class Row(
        val id: Long,
        /** What it would be, or what it is if it is to be deleted. */
        val moment: ZonedDateTime,
        /** Null for one that is to be deleted. */
        val isCheckOut: Boolean?,
        /** What it is, if it is to be another time. */
        val was: ZonedDateTime?,
        val isNew: Boolean,
        /** The start and the end of the break that it is one of. */
        val breakOf: Pair<ZonedDateTime, ZonedDateTime>?,
    ) {
        val isDeleted: Boolean get() = isCheckOut == null

        val isChanged: Boolean get() = isDeleted || isNew || was != null
    }

    /**
     * The rows, earliest first, with those that are to be deleted in their places.
     *
     * @param then [checkIns] with the [changes]
     */
    fun rows(checkIns: CheckInList, then: CheckInList): List<Row> {
        // With those of the day before or after that a change has brought here, and that are changed now
        val saved = (checkIns.near(day).filter { it.id in changes.moved || it.id in changes.deleted } + checkIns.ofDay(day))
            .associateBy { it.id }
        val ofTheDay = then.ofDay(day)
        // One that the user has set can count for the day before, after a flight. It is still theirs.
        val elsewhere = (saved.keys + changes.moved.keys + changes.added.map { it.id }) - ofTheDay.mapTo(HashSet()) { it.id }
        val placed = ofTheDay.mapIndexed { place, checkIn -> checkIn to (place % 2 == 1) } +
            if (elsewhere.isEmpty()) {
                emptyList()
            } else {
                (-2L..2L).filter { it != 0L }.flatMap { then.ofDay(day.plusDays(it)).mapIndexed { place, checkIn -> checkIn to (place % 2 == 1) } }
                    .filter { (checkIn, _) -> checkIn.id in elsewhere }
            }
        val isOut = placed.associate { (checkIn, isOut) -> checkIn.id to isOut }
        val deleted = saved.values.filter { it.id in changes.deleted }
        val added = changes.added.associateBy { it.id }
        return (placed.map { it.first } + deleted).earliestFirst().map { checkIn ->
            Row(
                checkIn.id,
                checkIn.moment,
                isOut[checkIn.id],
                was = if (checkIn.id in changes.moved) saved[checkIn.id]?.moment else null,
                isNew = checkIn.id in added,
                breakOf = changes.breakOf(checkIn.id)?.let { (one, other) ->
                    listOf(added.getValue(one).moment, added.getValue(other).moment).sorted().let { it.first() to it.last() }
                },
            )
        }
    }

    /**
     * With the one with this [id] as it was. Not if another has got its minute since: only one of the two can be
     * saved, and which one is for the user to say.
     */
    fun takingBack(id: Long, checkIns: CheckInList): DaySheet {
        val was = checkIns.all().firstOrNull { it.id == id }?.moment
        val taken = (changes.moved.filterKeys { it != id }.values + changes.added.map { it.moment })
            .firstOrNull { was != null && it.isInTheMinuteOf(was) }
        return if (taken != null) with(changes, Refused(Why.IS_THERE, taken)) else with(changes.takingBack(id))
    }

    /** With the time picker for another time, which is one in [zone], or null for the phone's. */
    fun addingATime(zone: ZoneId?, now: ZonedDateTime, is24Hour: Boolean): DaySheet =
        asking(CustomTime(CheckInTime.onDay(day, now, zone).at(now), now, is24Hour), What.ANOTHER)

    fun changing(id: Long, moment: ZonedDateTime, now: ZonedDateTime, is24Hour: Boolean): DaySheet =
        asking(CustomTime(moment.truncatedTo(ChronoUnit.MINUTES), now, is24Hour), What.TIME_OF, id)

    /**
     * With the time picker for the start of a break. That opens at noon, where most have one, or at the
     * time that it is, if the user was only checked in then.
     */
    fun addingABreak(then: CheckInList, zone: ZoneId?, now: ZonedDateTime, is24Hour: Boolean): DaySheet {
        val time = CheckInTime.onDay(day, now, zone)
        val noon = time.changedTo(LocalTime.NOON, now.toLocalDate(), now).at(now)
        val at = time.at(now)
        // Not at one that is yet to come
        val shown = if (noon.isAfter(now) || !then.isCheckedInAt(noon) && then.isCheckedInAt(at)) at else noon
        return asking(CustomTime(shown, now, is24Hour, CustomTime.AsksFor.THE_START_OF_A_BREAK), What.BREAK_START)
    }

    private fun asking(picker: CustomTime, what: What, id: Long = 0) =
        copy(picking = Picking(picker, what, id), refused = null)

    /**
     * What it is once the user has confirmed the time that is set in the picker.
     *
     * @param checkIns the list as it is saved
     */
    fun picked(checkIns: CheckInList, now: ZonedDateTime, is24Hour: Boolean): DaySheet {
        val picking = picking ?: return this
        val then = checkIns.with(changes, day)
        val closed = copy(picking = null, refused = null)
        fun another() = picking.picker.picked(now) { false }.at(now)
        fun refusedAs(refused: Refused) = closed.copy(refused = refused)
        fun with(changes: DayChanges, vararg set: Long) =
            closed.copy(changes = changes.setIn(checkIns.with(changes, day), *set))
        fun isThere(moment: ZonedDateTime, notCounting: Long? = null): Refused? =
            then.near(moment).firstOrNull { it.id != notCounting && it.moment.isInTheMinuteOf(moment) }?.let {
                val isSaved = checkIns.near(moment).any { saved -> saved.id == it.id && saved.moment.isInTheMinuteOf(moment) }
                Refused(if (isSaved) Why.IS_SAVED else Why.IS_THERE, moment)
            }
        return when (picking.what) {
            What.ANOTHER -> {
                val moment = another()
                isThere(moment)?.let(::refusedAs) ?: changes.adding(moment).let { with(it, it.added.last().id) }
            }
            What.TIME_OF -> {
                // Gone since, with an import say, or an undo
                val saved = checkIns.near(day).firstOrNull { it.id == picking.id }
                    ?: changes.added.firstOrNull { it.id == picking.id } ?: return closed
                val shown = (changes.moved[picking.id] ?: saved.moment).truncatedTo(ChronoUnit.MINUTES)
                // On the clock that it is on. In an hour that this shows twice, the same one of the two.
                val moment = shown.with(picking.picker.time)
                when {
                    moment.isInTheMinuteOf(shown) -> closed
                    else -> isThere(moment, notCounting = picking.id)?.let(::refusedAs)
                        ?: with(changes.moving(saved, moment), saved.id)
                }
            }
            What.BREAK_START -> {
                val set = another()
                fun whyNot(from: ZonedDateTime) =
                    isThere(from) ?: Refused(Why.NOT_CHECKED_IN, from).takeUnless { then.isCheckedInAt(from) }
                // Where the clock shows it twice, the user may have been checked in at only one of the two
                val from = listOf(set, set.withEarlierOffsetAtOverlap(), set.withLaterOffsetAtOverlap())
                    .firstOrNull { whyNot(it) == null } ?: return refusedAs(checkNotNull(whyNot(set)))
                // Another picker, not this one with other words in it: a second tap on OK is not for that
                val to = from.plus(A_BREAK).takeIf { it.toLocalDate() == from.toLocalDate() } ?: from
                copy(
                    picking = Picking(
                        CustomTime(to, now, is24Hour, CustomTime.AsksFor.THE_END_OF_A_BREAK),
                        What.BREAK_END,
                        from = from,
                    ),
                    refused = null,
                )
            }
            What.BREAK_END -> {
                val from = checkNotNull(picking.from)
                // The first one after the start, where the clock shows it twice
                val to = from.with(picking.picker.time).let {
                    if (it.isAfter(from)) it.withEarlierOffsetAtOverlap().takeIf { first -> first.isAfter(from) } ?: it
                    else it.withLaterOffsetAtOverlap()
                }
                when {
                    !to.isAfter(from) -> refusedAs(Refused(Why.ENDS_TOO_EARLY, from))
                    else -> isThere(from)?.let(::refusedAs) ?: isThere(to)?.let(::refusedAs)
                        ?: if (then.isCheckedInAllOf(from, to)) {
                            changes.addingABreak(from, to).let { with(it, *it.breaks.last().toList().toLongArray()) }
                        } else {
                            refusedAs(Refused(Why.NOT_A_BREAK, from, to))
                        }
                }
            }
        }
    }

    /** What [fromSaved] opens the same sheet from. */
    fun toSaved() = Bundle().apply {
        putString(ID, id)
        putString(DAY, day.toString())
        putBundle(CHANGES, changes.toSaved())
        putBoolean(ASKS, asksToDiscard)
        picking?.let {
            putBundle(PICKER, it.picker.toSaved())
            putString(PICKS, it.what.name)
            putLong(PICKS_FOR, it.id)
            putString(BREAK_FROM, it.from?.toSaved())
        }
        refused?.let {
            putString(REFUSED, it.why.name)
            putStringArray(REFUSED_AT, arrayOf(it.from.toSaved(), it.to.toSaved()))
        }
    }

    companion object {

        fun fromSaved(saved: Bundle) = DaySheet(
            id = checkNotNull(saved.getString(ID)),
            day = LocalDate.parse(saved.getString(DAY)),
            changes = DayChanges.fromSaved(checkNotNull(saved.getBundle(CHANGES))),
            picking = saved.getBundle(PICKER)?.let {
                Picking(
                    CustomTime.fromSaved(it),
                    What.valueOf(checkNotNull(saved.getString(PICKS))),
                    saved.getLong(PICKS_FOR),
                    saved.getString(BREAK_FROM)?.let(::momentFromSaved),
                )
            },
            refused = saved.getString(REFUSED)?.let { why ->
                val (from, to) = checkNotNull(saved.getStringArray(REFUSED_AT)).map(::momentFromSaved)
                Refused(Why.valueOf(why), from, to)
            },
            asksToDiscard = saved.getBoolean(ASKS),
        )

        private fun CheckInList.near(moment: ZonedDateTime): List<ListedCheckIn> = near(moment.toLocalDate())

        // One of a day can have the date of the day before or after it
        private fun CheckInList.near(day: LocalDate): List<ListedCheckIn> =
            (-2L..2L).flatMap { ofDay(day.plusDays(it)) }

        private fun CheckInList.isCheckedInAt(moment: ZonedDateTime): Boolean = isCheckedInAllOf(moment, moment)

        // From one to the other, with no time in between, nor at either of them. On the day that they count
        // for: a day before it that is missing a time says nothing about this one.
        private fun CheckInList.isCheckedInAllOf(from: ZonedDateTime, to: ZonedDateTime): Boolean =
            dayWith(from).isCheckOut && dayWith(to).isCheckOut &&
                near(from).none { !it.moment.isBefore(from) && !it.moment.isAfter(to) }
    }
}
