package com.harringa.mytime.ui

import android.os.Bundle
import com.harringa.mytime.view.LONGEST_BREAK_IN_THE_NIGHT
import com.harringa.mytime.view.LONGEST_TO_A_CHECK_OUT
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.earliestFirst
import com.harringa.mytime.view.isOnTheClockOf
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
private const val REFUSED_FOR = "refusedFor"
private const val ASKS = "asks"

// The days that a time of the sheet can meet, with one on each side of midnight
private const val DAYS_NEAR = 3L

// By how much someone puts the end of a long shift later
private val A_BIT: Duration = Duration.ofHours(1)

// By how much someone corrects a time over midnight. A slip between AM and PM is twice as much.
private val A_FEW_HOURS: Duration = Duration.ofHours(6)

// By how much a night of 9 hours is shorter than the day around it, and a bit less
private val CLEARLY: Duration = Duration.ofHours(5)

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

    /**
     * Why a time that the user has set is not there: [from] and [to] are the two of a break, or both that one.
     *
     * @param isOf the day that has that time already, if that is not the one of the sheet
     */
    data class Refused(val why: Why, val from: ZonedDateTime, val to: ZonedDateTime = from, val isOf: LocalDate? = null)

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
        /** Its date, if that is not the day of the sheet: a shift through midnight ends on the next one. */
        val date: LocalDate?,
        /**
         * The same time on the other date that it can have, if there is one to ask the user about. Then
         * [date] is only what they most likely mean.
         */
        val onTheOtherDate: ZonedDateTime?,
    ) {
        val isDeleted: Boolean get() = isCheckOut == null

        val isChanged: Boolean get() = isDeleted || isNew || was != null
    }

    /**
     * The rows, earliest first, with those that are to be deleted in their places.
     *
     * @param then [checkIns] with the [changes]
     */
    fun rows(checkIns: CheckInList, then: CheckInList, now: ZonedDateTime): List<Row> {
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
                (-3L..3L).filter { it != 0L }.flatMap { then.ofDay(day.plusDays(it)).mapIndexed { place, checkIn -> checkIn to (place % 2 == 1) } }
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
                date = checkIn.moment.toLocalDate().takeIf { it != day },
                onTheOtherDate = if ((checkIn.id in changes.moved || checkIn.id in added && changes.breakOf(checkIn.id) == null) &&
                    checkIn.id !in changes.deleted
                ) {
                    NightTime(then, checkIn.id, checkIn.moment, now).other()
                } else {
                    null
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

    /**
     * One time of the sheet, which can be of two dates in a shift through midnight. The user sets what the clock
     * shows, and this is for which one of the two they most likely mean.
     *
     * @param then the list with what they have changed
     * @param id the one that the time is of, or null for another one
     * @param time what they have set, on either date
     * @param clock that time as they have set it: in the night that the clocks go forward, one of the dates may skip it
     */
    private inner class NightTime(
        then: CheckInList,
        id: Long?,
        private val time: ZonedDateTime,
        private val now: ZonedDateTime,
        private val clock: LocalTime = time.toLocalTime(),
    ) {

        private val others = then.ofDay(day).filter { it.id != id }.map { it.moment }

        // Those of the days around it
        private val otherDays = then.dates.filter { it != day && it > day.minusDays(DAYS_NEAR) && it < day.plusDays(DAYS_NEAR) }
            .map { date -> then.ofDay(date).filter { it.id != id }.map { it.moment } }.filter { it.isNotEmpty() }

        /** On the day of the sheet. */
        private val here: ZonedDateTime = time.onDate(day, clock)

        private val next: ZonedDateTime = time.onDate(day.plusDays(1), clock)

        private val isOnTheNextDate = time.toLocalDate() == day.plusDays(1)

        // After a flight the clock is another one, and the date is not for this to say
        private val isOnOneClock: Boolean get() = others.all { it.isOnTheClockOf(time.zone) }

        // It is in the middle of the shift of another day, most likely the one of the night before
        private val hereIsOfAnotherDay = otherDays.any { it.first() <= here && here <= it.last() || here.isInTheMinuteOf(it.last()) }

        // Not if another day has begun by then. If that has a time in the very same minute, see nextIsTaken.
        private val canBeNext = others.isNotEmpty() && isOnOneClock &&
            otherDays.none { day -> day.any { it.isAfter(others.first()) && it.isBefore(next) && !it.isInTheMinuteOf(next) } }

        private val nextIsTaken = otherDays.any { day -> day.any { it.isInTheMinuteOf(next) } }

        // As on the main screen: a time that comes within the hour is meant for then
        private val nextIsNearNow get() = !next.isAfter(now.plusHours(1))

        /**
         * What a new one is. In the middle of the others it is of their shift. With one that has no pair, it goes to
         * the date where it is closer to them. And who is back after a short break goes on with the day before.
         */
        fun added(): ZonedDateTime = when {
            !canBeNext || !nextIsNearNow -> here
            // With nothing left on the day itself, it is the start that is missing. That can be after midnight too. Or it
            // is the end, if that makes no more than an ordinary night of it: from half past twelve to six.
            others.first().toLocalDate() != day && next.isBefore(others.first()) -> next
            others.first().toLocalDate() != day && others.size.isOdd() -> if (isCloser(time, by = CLEARLY)) next else here
            // At the end of the night before. Two nights in a row can be a bit longer than half a day.
            hereIsOfAnotherDay ->
                if (next.isBetweenTheOthers() || isBackAfterABreak || others.size.isOdd() && isCloser(time, by = A_BIT.negated())) next else here
            // That is most likely when the next day began, at the same time as this one. But from ten to six is a night, whose
            // end they have tapped as a check-in: they are told where that is.
            nextIsTaken -> if (others.size.isOdd() && isCloser(time, by = CLEARLY)) next else here
            // From seven to three, and from eleven to seven: the first seven is there already
            others.any { it.isInTheMinuteOf(here) } && others.size.isOdd() && Duration.between(others.last(), next) <= LONGEST_TO_A_CHECK_OUT -> next
            here.isBetweenTheOthers() -> here
            next.isBetweenTheOthers() -> next
            others.size.isOdd() -> theCloser(time)
            isBackAfterABreak -> next
            else -> here
        }

        /**
         * What one is that is saved at [saved]. As a new one, but in or out as it is, if it is that on one of the two
         * dates only.
         */
        fun insteadOf(saved: ZonedDateTime): ZonedDateTime {
            val wasNext = saved.toLocalDate() == day.plusDays(1)
            if (!wasNext && saved.toLocalDate() != day || !isOnOneClock) {
                return time
            }
            fun ZonedDateTime.isNear() = Duration.between(saved, this).abs() <= A_FEW_HOURS
            if (others.isEmpty()) {
                // The start of a night that they are still at work in
                val isFree = otherDays.none { day -> day.any { it.isAfter(saved) && (it.isBefore(next) || it.isInTheMinuteOf(next)) } }
                return if (wasNext) if (here.isNear()) here else next else if (next.isNear() && nextIsNearNow && isFree) next else here
            }
            val place = saved.placeAmongTheOthers()
            fun ZonedDateTime.isAsItWas() = placeAmongTheOthers().isOdd() == place.isOdd()
            val length = Duration.between(others.last(), next)
            return when {
                // From 11:55 PM to 12:05 AM, or back. Also past another one, if that is the next they will change: both
                // ends of a break, say.
                next.isNear() && (wasNext || canBeNext && nextIsNearNow && !nextIsTaken) -> next
                here.isNear() -> here
                // If another day has begun by then, this is what they have said, and the line tells what comes of it
                !canBeNext -> if (wasNext && here.isBefore(others.first()) && !(place == 0 && next.isAfter(others.first()))) next else here
                // It can be yet to come, as on any day
                !wasNext && (!nextIsNearNow || nextIsTaken || hereIsOfAnotherDay && !next.isAsItWas() && !next.isBetweenTheOthers()) -> here
                hereIsOfAnotherDay -> next
                here.isBetweenTheOthers() -> here
                next.isBetweenTheOthers() -> next
                // They can have been checked in for longer, and have said so with "Check out instead"
                length > LONGEST_TO_A_CHECK_OUT && !(wasNext && here.isBefore(others.first()) && length <= Duration.between(others.last(), saved) + A_BIT) -> here
                // But from half past five to half past eight, it is less far to that morning than to the next one: that is
                // when they had forgotten to check in
                here.isAsItWas() != next.isAsItWas() ->
                    if (next.isAsItWas() && (wasNext || Duration.between(saved, next) < Duration.between(here, saved))) next else here
                others.size.isOdd() && theCloser(saved).isEqual(saved) -> theCloser(time)
                else -> if (wasNext) next else here
            }
        }

        /** The one of the two that [time] is not, if there is one to ask the user about. */
        fun other(): ZonedDateTime? {
            val isOneOfTheTwo = isOnTheNextDate || time.toLocalDate() == day
            if (others.isEmpty()) {
                return here.takeIf { isOnTheNextDate && !hereIsOfAnotherDay }
            }
            // One of today is not for tomorrow
            val canBeEither = isOneOfTheTwo && canBeNext &&
                (isOnTheNextDate || nextIsNearNow || next.toLocalDate() <= now.toLocalDate()) &&
                !next.isBetweenTheOthers() && when {
                    here.isBefore(others.first()) -> others.size.isOdd() || isBackAfterABreak || next.isBefore(others.first())
                    // Not for one after the last: that is where the end of a day is
                    here.isBefore(others.last()) -> others.size.isOdd() && Duration.between(others.last(), next) <= LONGEST_TO_A_CHECK_OUT
                    else -> false
                }
            return if (canBeEither) if (isOnTheNextDate) here else next else null
        }

        private val isBackAfterABreak
            get() = next.isAfter(others.last()) && Duration.between(others.last(), next) <= LONGEST_BREAK_IN_THE_NIGHT

        private fun ZonedDateTime.placeAmongTheOthers() = others.count { !it.isAfter(this) }

        private fun ZonedDateTime.isBetweenTheOthers() = others.isNotEmpty() && isAfter(others.first()) && isBefore(others.last())

        // To the last of the others on the next date, or to the first of them on this one. As far from both, it is the end
        // of a night: that is what a day is missing more often than its start.
        private fun theCloser(time: ZonedDateTime): ZonedDateTime =
            time.onDate(if (isCloser(time)) day.plusDays(1) else day, if (time == this.time) clock else time.toLocalTime())

        // Whether that is the next date, by at least so much. As the clock shows it: seven to seven is as far from both
        // in the night that it changes as well.
        private fun isCloser(time: ZonedDateTime, by: Duration = Duration.ZERO): Boolean {
            val here = time.onDate(day)
            fun between(one: ZonedDateTime, other: ZonedDateTime) = Duration.between(one.toLocalDateTime(), other.toLocalDateTime())
            return here.isBefore(others.first()) &&
                between(others.last(), time.onDate(day.plusDays(1))) + by <= between(here, others.first())
        }

        private fun Int.isOdd() = this % 2 == 1
    }

    /** With the one with this [id] at [moment], the same time on the other date that it can have. */
    fun onTheOtherDate(id: Long, moment: ZonedDateTime, checkIns: CheckInList): DaySheet {
        val then = checkIns.with(changes, day)
        val checkIn = checkIns.near(day).firstOrNull { it.id == id } ?: changes.added.firstOrNull { it.id == id } ?: return this
        val refused = whyIsThere(moment, checkIns, then, notCounting = id)
        if (refused != null) {
            return copy(refused = refused)
        }
        val moved = changes.moving(checkIn, moment).stayingOnTheDate(id)
        return with(moved.setIn(checkIns.with(moved, day), id))
    }

    // Why there cannot be one at [moment], or null
    private fun whyIsThere(moment: ZonedDateTime, checkIns: CheckInList, then: CheckInList, notCounting: Long?): Refused? =
        then.near(moment).firstOrNull { it.id != notCounting && it.moment.isInTheMinuteOf(moment) }?.let {
            val isSaved = checkIns.near(moment).any { saved -> saved.id == it.id && saved.moment.isInTheMinuteOf(moment) }
            val itsDay = then.dates.firstOrNull { date -> then.ofDay(date).any { other -> other.id == it.id } }
            Refused(if (isSaved) Why.IS_SAVED else Why.IS_THERE, moment, isOf = itsDay.takeIf { it != day })
        }

    /** With the time picker for another time, which is one in [zone], or null for the phone's. */
    fun addingATime(zone: ZoneId?, now: ZonedDateTime, is24Hour: Boolean): DaySheet =
        asking(CustomTime(CheckInTime.onDay(day, now, zone).at(now), now, is24Hour), What.ANOTHER)

    fun changing(id: Long, moment: ZonedDateTime, now: ZonedDateTime, is24Hour: Boolean): DaySheet =
        asking(CustomTime(moment.truncatedTo(ChronoUnit.MINUTES), now, is24Hour), What.TIME_OF, id)

    /**
     * With the time picker for the start of a break. That opens at noon, where most have one, or at the
     * time that it is, if the user was only checked in then. For a shift through midnight, in the middle of it.
     */
    fun addingABreak(then: CheckInList, zone: ZoneId?, now: ZonedDateTime, is24Hour: Boolean): DaySheet {
        val time = CheckInTime.onDay(day, now, zone)
        val noon = time.changedTo(LocalTime.NOON, now.toLocalDate(), now).at(now)
        val at = time.at(now)
        // Not at one that is yet to come, or that they have a time at
        val shown = when {
            !noon.isAfter(now) && then.near(noon).none { it.moment.isInTheMinuteOf(noon) } && then.isCheckedInAt(noon, day) -> noon
            then.isCheckedInAt(at, day) -> at
            else -> then.middleOfTheNight() ?: if (noon.isAfter(now)) at else noon
        }
        return asking(CustomTime(shown, now, is24Hour, CustomTime.AsksFor.THE_START_OF_A_BREAK), What.BREAK_START)
    }

    // Of the time that they were checked in through midnight, in the sheet of the day it began on
    private fun CheckInList.middleOfTheNight(): ZonedDateTime? = ofDay(day).map { it.moment }.chunked(2)
        .firstOrNull { it.size == 2 && it.first().toLocalDate() == day && it.last().toLocalDate() != day }
        ?.let { (from, to) -> from.plus(Duration.between(from, to).dividedBy(2)).truncatedTo(ChronoUnit.MINUTES) }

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
            whyIsThere(moment, checkIns, then, notCounting)
        return when (picking.what) {
            What.ANOTHER -> {
                val moment = NightTime(then, id = null, another(), now, picking.picker.time).added()
                isThere(moment)?.let(::refusedAs) ?: changes.adding(moment).let { with(it, it.added.last().id) }
            }
            What.TIME_OF -> {
                // Gone since, with an import say, or an undo
                val saved = checkIns.near(day).firstOrNull { it.id == picking.id }
                    ?: changes.added.firstOrNull { it.id == picking.id } ?: return closed
                val shown = (changes.moved[picking.id] ?: saved.moment).truncatedTo(ChronoUnit.MINUTES)
                // On the clock that it is on. In an hour that this shows twice, the same one of the two.
                val time = shown.with(picking.picker.time)
                // From what is saved, not from what it was set to since: that can have been a slip, as 8 PM for 8 AM
                val isNew = changes.added.any { it.id == picking.id }
                val moment = when {
                    time == shown || changes.staysOnTheDate(picking.id) -> time
                    isNew -> NightTime(then, picking.id, time, now, picking.picker.time).added()
                    time.toLocalTime() == saved.moment.toLocalTime().truncatedTo(ChronoUnit.MINUTES) ->
                        saved.moment.truncatedTo(ChronoUnit.MINUTES)
                    else -> NightTime(then, picking.id, time, now, picking.picker.time).insteadOf(saved.moment)
                }
                when {
                    moment.isInTheMinuteOf(shown) -> closed
                    else -> isThere(moment, notCounting = picking.id)?.let(::refusedAs)
                        ?: with(changes.moving(saved, moment), saved.id)
                }
            }
            What.BREAK_START -> {
                val set = another().onDate(day)
                fun whyNot(from: ZonedDateTime) =
                    isThere(from) ?: Refused(Why.NOT_CHECKED_IN, from).takeUnless { then.isCheckedInAt(from, day) }
                // Where the clock shows it twice, the user may have been checked in at only one of the two. And in a shift
                // through midnight, on only one of the two dates.
                val both = listOfNotNull(set, set.onDate(day.plusDays(1), picking.picker.time).takeIf { then.goesOnTo(it, now) })
                    // The night before can have been at work at that time as well, and has a sheet of its own
                    .sortedBy { then.isOfAnotherDay(it, day) }
                val all = both.flatMap { listOf(it, it.withEarlierOffsetAtOverlap(), it.withLaterOffsetAtOverlap()) }
                val from = all.firstOrNull { whyNot(it) == null }
                    ?: return refusedAs(both.map { checkNotNull(whyNot(it)) }.let { why -> why.firstOrNull { it.why != Why.NOT_CHECKED_IN } ?: why.first() })
                // Another picker, not this one with other words in it: a second tap on OK is not for that
                val to = from.plus(A_BREAK).takeIf { it.toLocalDate() == from.toLocalDate() || then.isCheckedInAllOf(from, it) } ?: from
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
                // The first one after the start, where the clock shows it twice. After midnight that is on the next date.
                val sameDate = from.with(picking.picker.time).let {
                    if (it.isAfter(from)) it.withEarlierOffsetAtOverlap().takeIf { first -> first.isAfter(from) } ?: it
                    else it.withLaterOffsetAtOverlap()
                }
                val to = if (sameDate.isAfter(from)) {
                    sameDate
                } else {
                    sameDate.onDate(from.toLocalDate().plusDays(1), picking.picker.time).takeIf { it.toLocalDate() == day.plusDays(1) && then.goesOnTo(it, now) } ?: sameDate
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

    // Whether the day of the sheet goes on until [moment], on the next date: up to a time that it has, or while the
    // user may still have been checked in
    private fun CheckInList.goesOnTo(moment: ZonedDateTime, now: ZonedDateTime): Boolean {
        val last = ofDay(day).lastOrNull()?.moment ?: return false
        return !moment.isAfter(last) ||
            // The end of a break can be a few minutes ahead, as by day
            isCheckedInAt(moment, day) && !moment.isAfter(now.plusHours(1)) && Duration.between(last, moment) <= LONGEST_TO_A_CHECK_OUT &&
            near(day).none { it.moment.isAfter(last) && !it.moment.isAfter(moment) }
    }

    // From one to the other, with no time in between, nor at either of them. On the day that they count
    // for: a day before it that is missing a time says nothing about this one.
    private fun CheckInList.isCheckedInAllOf(from: ZonedDateTime, to: ZonedDateTime): Boolean =
        isCheckedInAt(from, day) && isCheckedInAt(to, day) &&
            near(from).none { !it.moment.isBefore(from) && !it.moment.isAfter(to) }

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
            putString(REFUSED_FOR, it.isOf?.toString())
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
                Refused(Why.valueOf(why), from, to, saved.getString(REFUSED_FOR)?.let(LocalDate::parse))
            },
            asksToDiscard = saved.getBoolean(ASKS),
        )

        private fun CheckInList.near(moment: ZonedDateTime): List<ListedCheckIn> = near(moment.toLocalDate())

        // The same one where it has that date. The clock may skip the time there, or show it twice.
        private fun ZonedDateTime.onDate(date: LocalDate, clock: LocalTime = toLocalTime()): ZonedDateTime =
            if (toLocalDate() == date) this else date.atTime(clock).atZone(zone)
    }
}
