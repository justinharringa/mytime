package com.harringa.mytime.ui

import android.os.Bundle
import com.harringa.mytime.repository.CheckInChanges
import com.harringa.mytime.view.ListedCheckIn
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Objects

private const val MOVED = "moved"
private const val MOVED_TO = "movedTo"
private const val DELETED = "deleted"
private const val ADDED = "added"
private const val ADDED_AT = "addedAt"
private const val BREAKS = "breaks"
private const val SET = "set"
private const val OUT_WHEN_SET = "outWhenSet"
private const val ON_THE_DATE = "onTheDate"

/**
 * What the user has changed about a day in its sheet, and has not saved yet. All of it is saved at
 * once, or none of it: a day that takes two changes to put right is never saved with one of them.
 *
 * Another object for each change. Nothing here is in the database, so none of it can be half done.
 *
 * @param moved the times that are to be other ones, by the row they are saved in
 * @param deleted the rows that are to go
 * @param added the times to be added, each with an id of its own that no row has
 * @param breaks which two of [added] are the start and the end of a break. They are added
 * together, and taken back together.
 * @param outWhenSet whether each time that the user has set was out right then. Another change can turn it
 * around later.
 * @param onTheDate those that the user has picked the date for as well, in a shift through midnight. They stay on it.
 */
class DayChanges private constructor(
    val moved: Map<Long, ZonedDateTime>,
    val deleted: Set<Long>,
    val added: List<ListedCheckIn>,
    val breaks: List<Pair<Long, Long>>,
    private val outWhenSet: Map<Long, Boolean>,
    private val onTheDate: Set<Long>,
) {

    /** Whether the two would do the same, also if one of them has been through a rotation. */
    override fun equals(other: Any?): Boolean = other is DayChanges && moved == other.moved &&
        deleted == other.deleted && added == other.added && breaks == other.breaks

    override fun hashCode(): Int = Objects.hash(moved, deleted, added, breaks)

    fun isEmpty(): Boolean = moved.isEmpty() && deleted.isEmpty() && added.isEmpty()

    /** With the one in the row [checkIn] is saved in at [moment], or as it was if that is its minute. */
    fun moving(checkIn: ListedCheckIn, moment: ZonedDateTime): DayChanges = when {
        added.any { it.id == checkIn.id } ->
            copy(added = added.map { if (it.id == checkIn.id) it.copy(moment = moment) else it })
        moment.isInTheMinuteOf(checkIn.moment) -> copy(moved = moved - checkIn.id)
        else -> copy(moved = moved + (checkIn.id to moment))
    }

    /** With what those of [ids] are now, which the user has just set, [list] being the check-ins with this. */
    fun setIn(list: CheckInList, vararg ids: Long): DayChanges =
        copy(outWhenSet = outWhenSet + ids.toList().mapNotNull { id -> list.placeOf(id)?.let { id to (it % 2 == 1) } })

    /** Null if the user has not set that one. */
    fun wasOutWhenSet(id: Long): Boolean? = outWhenSet[id]

    /** With the date of the one with this [id] as the user wants it. */
    fun stayingOnTheDate(id: Long): DayChanges = copy(onTheDate = onTheDate + id)

    fun staysOnTheDate(id: Long): Boolean = id in onTheDate

    /** Without the saved one in the row [id], whether or not it was to be another time. */
    fun deleting(id: Long): DayChanges = copy(moved = moved - id, deleted = deleted + id, onTheDate = onTheDate - id)

    fun adding(moment: ZonedDateTime): DayChanges =
        copy(added = added + ListedCheckIn(nextId(), moment))

    fun addingABreak(from: ZonedDateTime, to: ZonedDateTime): DayChanges {
        val id = nextId()
        return copy(
            added = added + ListedCheckIn(id, from) + ListedCheckIn(id + 1, to),
            breaks = breaks + (id to id + 1),
        )
    }

    /** Without what is changed about the one with this [id]. Of a break, that is both. */
    fun takingBack(id: Long): DayChanges {
        val gone = breakOf(id)?.toList() ?: listOf(id)
        return copy(
            moved = moved - id,
            deleted = deleted - id,
            added = added.filterNot { it.id in gone },
            breaks = breaks.filterNot { it.first in gone },
            onTheDate = onTheDate - gone.toSet(),
        )
    }

    fun breakOf(id: Long): Pair<Long, Long>? = breaks.firstOrNull { id == it.first || id == it.second }

    /**
     * What of this is still to be done, now that [saved] are the check-ins there are. Nothing, once it
     * has been saved: this goes by the check-ins alone, whoever has saved it, and whichever screen
     * has asked for that. Of a break, both or neither.
     */
    fun notYetIn(list: CheckInList): DayChanges {
        if (isEmpty()) {
            return this
        }
        val saved = list.all()
        val rows = saved.associateBy { it.id }
        val stillMoved = moved.filter { (id, to) -> rows[id]?.moment?.isInTheMinuteOf(to) == false }
        val stillDeleted = deleted.filterTo(LinkedHashSet()) { it in rows }
        val minutes = saved.filterNot { it.id in stillMoved || it.id in stillDeleted }
            .mapTo(HashSet()) { it.moment.minute() }
        fun isThere(id: Long) = added.first { it.id == id }.moment.minute() in minutes
        val stillAdded = added.filterNot { one ->
            val pair = breakOf(one.id)
            if (pair == null) isThere(one.id) else isThere(pair.first) && isThere(pair.second)
        }
        if (stillMoved.size == moved.size && stillDeleted.size == deleted.size && stillAdded.size == added.size) {
            return this
        }
        return DayChanges(
            stillMoved,
            stillDeleted,
            stillAdded,
            breaks.filter { (first, _) -> stillAdded.any { it.id == first } },
            outWhenSet,
            // The next one that is added gets the id of one that is saved now
            onTheDate.filterTo(HashSet()) { id -> id in stillMoved || stillAdded.any { it.id == id } },
        )
    }

    /**
     * One of the times of this that cannot be saved, as [list] has got another one in its minute since, from
     * an import say. Null if there is none.
     */
    fun alreadyIn(list: CheckInList): ZonedDateTime? {
        if (isEmpty()) {
            return null
        }
        val minutes = list.all().filterNot { it.id in moved || it.id in deleted }.mapTo(HashSet()) { it.moment.minute() }
        return (moved.values + added.map { it.moment }).firstOrNull { it.minute() in minutes }
    }

    /**
     * What to do in the database.
     *
     * @param list the check-ins as the user has seen them in the sheet of [day]. If those around it are
     * others by now, nothing is saved.
     */
    fun toSave(list: CheckInList, day: LocalDate): CheckInChanges {
        val saved = list.all().associateBy { it.id }
        val then = list.with(this, day)
        val setNow = then.all().associateBy { it.id }
        val days = setNow.filter { (id, checkIn) -> id in saved && saved[id]?.day != checkIn.day }.mapValues { (_, checkIn) -> checkIn.day }
        // Those of the day in any zone, and what can be with it after a flight or a night
        val span = day.minusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant()..
            day.plusDays(3).atStartOfDay(ZoneOffset.UTC).toInstant()
        val seen = saved.filter { (id, checkIn) -> id in moved || id in deleted || id in days || checkIn.moment.toInstant() in span }
        return CheckInChanges(
            list.list,
            seen.mapValues { (_, checkIn) -> checkIn.moment.toInstant() },
            moved = moved.mapValues { (_, to) -> to.toInstant() },
            deleted,
            added = added.map { setNow.getValue(it.id) }.sortedBy { it.moment.toInstant() }.map { new ->
                val withThese = new.day?.let { then.ofDay(it) }.orEmpty().map { it.id }.filter { it in saved }
                CheckInChanges.Added(new.moment, new.day, withThese)
            },
            span,
            days,
        )
    }

    private fun copy(
        moved: Map<Long, ZonedDateTime> = this.moved,
        deleted: Set<Long> = this.deleted,
        added: List<ListedCheckIn> = this.added,
        breaks: List<Pair<Long, Long>> = this.breaks,
        outWhenSet: Map<Long, Boolean> = this.outWhenSet,
        onTheDate: Set<Long> = this.onTheDate,
    ) = DayChanges(moved, deleted, added, breaks, outWhenSet, onTheDate)

    private fun nextId(): Long = (added.maxOfOrNull { it.id } ?: FIRST_ID) + 1

    fun toSaved() = Bundle().apply {
        putLongArray(MOVED, moved.keys.toLongArray())
        putStringArray(MOVED_TO, moved.values.map { it.toSaved() }.toTypedArray())
        putLongArray(DELETED, deleted.toLongArray())
        putLongArray(ADDED, added.map { it.id }.toLongArray())
        putStringArray(ADDED_AT, added.map { it.moment.toSaved() }.toTypedArray())
        putLongArray(BREAKS, breaks.flatMap { it.toList() }.toLongArray())
        putLongArray(SET, outWhenSet.keys.toLongArray())
        putBooleanArray(OUT_WHEN_SET, outWhenSet.values.toBooleanArray())
        putLongArray(ON_THE_DATE, onTheDate.toLongArray())
    }

    companion object {

        // No table gets as many rows. Those of the same minute, which only an old version of the app
        // has saved, come before these.
        private const val FIRST_ID = Long.MAX_VALUE / 2

        @JvmField
        val NONE = DayChanges(emptyMap(), emptySet(), emptyList(), emptyList(), emptyMap(), emptySet())

        fun fromSaved(saved: Bundle) = DayChanges(
            moved = saved.longs(MOVED).zip(saved.moments(MOVED_TO)).toMap(),
            deleted = saved.longs(DELETED).toSet(),
            added = saved.longs(ADDED).zip(saved.moments(ADDED_AT), ::ListedCheckIn),
            breaks = saved.longs(BREAKS).chunked(2) { (first, second) -> first to second },
            outWhenSet = saved.longs(SET).zip(checkNotNull(saved.getBooleanArray(OUT_WHEN_SET)).asList()).toMap(),
            onTheDate = saved.longs(ON_THE_DATE).toSet(),
        )

        private fun Bundle.longs(key: String): List<Long> = checkNotNull(getLongArray(key)).asList()

        private fun Bundle.moments(key: String): List<ZonedDateTime> =
            checkNotNull(getStringArray(key)).map(::momentFromSaved)
    }
}

/** Whether the two are the same time for the user. Older versions of the app saved seconds as well. */
internal fun ZonedDateTime.isInTheMinuteOf(other: ZonedDateTime): Boolean = minute() == other.minute()

// A minute of the clock is one since 1970 in every zone there is
private fun ZonedDateTime.minute(): Instant = toInstant().truncatedTo(ChronoUnit.MINUTES)

// By the moment: a time of day is two of them in the night that the clocks go back
internal fun ZonedDateTime.toSaved(): String = "${toInstant().toEpochMilli()} ${zone.id}"

internal fun momentFromSaved(saved: String): ZonedDateTime {
    val (millis, zone) = saved.split(" ", limit = 2)
    return Instant.ofEpochMilli(millis.toLong()).atZone(ZoneId.of(zone))
}
