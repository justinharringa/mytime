package com.harringa.mytime.repository

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.core.database.sqlite.transaction
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TreeSet

/**
 * The saved check-ins. There is one instance per process, shared by every activity instance, so
 * it has no `close()`: an activity that closed it would break the next one (the v1.1.5 crash).
 */
class CheckInContentProvider private constructor(context: Context) {

    private val databaseHelper = DatabaseHelper(context)

    // SQLiteOpenHelper keeps the database open between calls, and reopens it if it was closed.
    private val database: SQLiteDatabase
        get() = databaseHelper.writableDatabase

    /**
     * Saves a check-in at [moment], or returns null if it is a duplicate of one that is saved, as
     * [saveCheckIns] has it.
     *
     * What is saved is the moment, not what the clock shows then: when the clocks go back, that is
     * the same for two moments, an hour apart. With it goes the time zone, see [zoneFor].
     *
     * @param now what time it is for the user, on the phone's clock: that of the check-in, if it is
     * for now
     * @param day the day that it counts for, or null for the one that follows from its time
     * @param withThese the rows of that day. Those that have no [day] yet get it as well, in the same
     * transaction: a shift is of one day as a whole, or not at all.
     */
    @JvmOverloads
    fun saveNew(
        moment: ZonedDateTime,
        now: ZonedDateTime,
        day: LocalDate? = null,
        withThese: List<Long> = emptyList(),
    ): NewCheckIn? = database.transaction {
        if (TreeSet(savedMillis()).hasOneInTheMinuteOf(moment.toInstant().toEpochMilli())) {
            Log.d(TAG, "Not saving: a duplicate")
            null
        } else {
            val new = insert(CheckIn(moment.toInstant(), zoneFor(moment, now, withThese), day))
            NewCheckIn(new, gotADay = if (day == null) emptyList() else withThese.filter { setDay(it, day) })
        }
    }

    // Of a row that has none, and says whether there was one
    private fun SQLiteDatabase.setDay(id: Long, day: LocalDate): Boolean = update(
        DatabaseHelper.CHECKIN_TABLE,
        ContentValues().apply { put(DatabaseHelper.CHECKIN_DAY, day.toString()) },
        "$BY_ID AND ${DatabaseHelper.CHECKIN_DAY} IS NULL",
        arrayOf(id.toString()),
    ) > 0

    /**
     * The zone to save with a check-in at [moment]: the one on whose clock it is, which the screen
     * has named if that is not the phone's. But for a time on the phone's clock that is added to a day that is over, and
     * has no check-in of which that is known, it is not known either. Those are shown on the clock
     * of the phone, wherever it is by then, and this one would not go with them.
     *
     * @param withThese the rows of the day that it counts for, if that need not be its date
     */
    private fun SQLiteDatabase.zoneFor(moment: ZonedDateTime, now: ZonedDateTime, withThese: List<Long>): String? {
        val date = moment.toLocalDate()
        val isHere = moment.zone == now.zone
        val others = when {
            !isHere || !date.isBefore(now.toLocalDate()) -> emptyList()
            withThese.isEmpty() -> checkInsOn(date, moment.zone)
            else -> withThese.mapNotNull { row(it) }
                .map { CheckIn(Instant.ofEpochMilli(it.getAsLong(DatabaseHelper.CHECKIN_DATETIME)), it.getAsString(DatabaseHelper.CHECKIN_ZONE)) }
        }
        return if (others.isNotEmpty() && others.all { it.knownZone() == null }) others.last().zone else moment.zone.id
    }

    private fun SQLiteDatabase.checkInsOn(day: LocalDate, zone: ZoneId): List<CheckIn> = query(
        DatabaseHelper.CHECKIN_TABLE,
        arrayOf(DatabaseHelper.CHECKIN_DATETIME, DatabaseHelper.CHECKIN_ZONE),
        "${DatabaseHelper.CHECKIN_DATETIME} >= ? AND ${DatabaseHelper.CHECKIN_DATETIME} < ?",
        arrayOf(day, day.plusDays(1)).map { it.atStartOfDay(zone).toInstant().toEpochMilli().toString() }.toTypedArray(),
        null,
        null,
        DatabaseHelper.CHECKIN_DATETIME,
    ).use { cursor ->
        List(cursor.count) {
            cursor.moveToNext()
            CheckIn(Instant.ofEpochMilli(cursor.getLong(0)), cursor.getString(1))
        }
    }

    /**
     * Saves each of [checkIns] that is not a duplicate, and returns how many it saved. Only
     * ever adds: no saved check-in is changed or removed.
     *
     * A duplicate is a check-in in a minute that had one saved before this call, and has it
     * still: the minute of a check-in that was deleted since is free again. The
     * check-ins of the list are not held against each other: a list is an exported file,
     * and what was in the database it came from is to come back as it was. Before the app had
     * this rule, a second tap in the same minute was saved too, as the very same moment.
     *
     * Each is saved with the zone that it has, or without one. A duplicate does not change the one
     * that is saved, also if only the duplicate has a zone.
     *
     * All in one transaction. If anything fails, this throws and none of them is saved.
     */
    fun saveCheckIns(checkIns: List<CheckIn>): Int =
        (save(checkIns, limits = null) as SaveResult.Saved).count

    /**
     * As [saveCheckIns], unless that would leave more check-ins saved than [limits] allow:
     * then it saves none of them, and returns which limit it was.
     */
    fun saveCheckIns(checkIns: List<CheckIn>, limits: CheckInLimits): SaveResult =
        save(checkIns, limits)

    private fun save(checkIns: List<CheckIn>, limits: CheckInLimits?): SaveResult =
        database.transaction {
            // Read once: a query per check-in would read the whole table (it has no index) for
            // each line of an imported file
            val saved = savedCheckIns()
            val savedBefore = saved.mapTo(TreeSet()) { it.moment.toEpochMilli() }
            val toSave = checkIns.filterNot { savedBefore.hasOneInTheMinuteOf(it.moment.toEpochMilli()) }
            // Nothing to save is never too much, whatever is saved already
            if (limits != null && toSave.isNotEmpty()) {
                // Rows, not savedBefore.size: two saved at the same moment are one there
                if (toSave.size > limits.inAll - saved.size) {
                    Log.d(TAG, "Not saving ${toSave.size} on top of ${saved.size}: over ${limits.inAll}")
                    return@transaction SaveResult.TooManyInAll
                }
                val fullDay = firstDayOver(limits.onOneDay, saved, toSave)
                if (fullDay != null) {
                    Log.d(TAG, "Not saving ${toSave.size}: over ${limits.onOneDay} on $fullDay")
                    return@transaction SaveResult.TooManyOnOneDay(fullDay)
                }
            }
            toSave.forEach { insert(it) }
            Log.d(TAG, "Saved ${toSave.size}, skipped ${checkIns.size - toSave.size} as duplicates")
            SaveResult.Saved(toSave.size)
        }

    private fun SQLiteDatabase.insert(checkIn: CheckIn): SavedCheckIn {
        val millis = checkIn.moment.toEpochMilli()
        val contentValues = ContentValues()
        contentValues.put(DatabaseHelper.CHECKIN_DATETIME, millis)
        contentValues.put(DatabaseHelper.CHECKIN_ZONE, checkIn.zone)
        contentValues.put(DatabaseHelper.CHECKIN_DAY, checkIn.day?.toString())
        // insert() would only log a failure and carry on
        val id = insertOrThrow(DatabaseHelper.CHECKIN_TABLE, null, contentValues)
        return SavedCheckIn(id, Instant.ofEpochMilli(millis), checkIn.zone, checkIn.day)
    }

    // The first day that would have more than [most] check-ins with [toSave] on top of [saved]. Where a
    // check-in does not say which day it counts for, that is as the phone's time zone divides the days: much the
    // days that the list shows, where some can be those of another zone
    private fun firstDayOver(most: Int, saved: List<CheckIn>, toSave: List<CheckIn>): LocalDate? {
        val zone = ZoneId.systemDefault()
        fun dayOf(checkIn: CheckIn) = checkIn.day ?: checkIn.moment.atZone(zone).toLocalDate()
        val onEachDay = HashMap<LocalDate, Int>()
        for (checkIn in toSave) {
            onEachDay.merge(dayOf(checkIn), 1, Int::plus)
        }
        // Only the days that get a check-in can go over
        for (checkIn in saved) {
            onEachDay.computeIfPresent(dayOf(checkIn)) { _, count -> count + 1 }
        }
        return onEachDay.filterValues { it > most }.keys.minOrNull()
    }

    // Check-ins are shown and totalled by the minute, so a duplicate is an existing check-in in
    // the same minute. Match the whole minute rather than the exact time, because older versions
    // of the app saved seconds as well. The next minute is a real check-in (in at 09:00, out at
    // 09:01), and dropping it would flip the in/out pairing for the rest of the day.
    //
    // A minute of the clock is a minute since 1970 in every time zone in use, so this needs no
    // zone, and tells the two 01:30s of the night the clocks go back apart.
    private fun TreeSet<Long>.hasOneInTheMinuteOf(millis: Long): Boolean {
        val minuteStartMillis = Math.floorDiv(millis, ONE_MINUTE_IN_MILLIS) * ONE_MINUTE_IN_MILLIS
        val firstFromThere = ceiling(minuteStartMillis)
        return firstFromThere != null && firstFromThere < minuteStartMillis + ONE_MINUTE_IN_MILLIS
    }

    private fun SQLiteDatabase.savedMillis(): List<Long> = savedCheckIns().map { it.moment.toEpochMilli() }

    // Every row, so two check-ins saved at the same moment are two
    private fun SQLiteDatabase.savedCheckIns(): List<CheckIn> = query(
        DatabaseHelper.CHECKIN_TABLE,
        arrayOf(DatabaseHelper.CHECKIN_DATETIME, DatabaseHelper.CHECKIN_ZONE, DatabaseHelper.CHECKIN_DAY),
        null,
        null,
        null,
        null,
        null,
    ).use { cursor ->
        List(cursor.count) {
            cursor.moveToNext()
            CheckIn(Instant.ofEpochMilli(cursor.getLong(0)), cursor.getString(1), cursor.getString(2)?.let(CheckIn::dayOrNull))
        }
    }

    /**
     * Deletes the one check-in in the row [id], and returns whether there was one.
     *
     * By its row, never by its time: two check-ins can be saved at the very same moment (see
     * [saveCheckIns]), and deleting one of them must leave the other. A row that is gone stays
     * gone: the table's AUTOINCREMENT keeps its id from being given to a later check-in, so a
     * second delete of the same row deletes nothing.
     *
     * In one transaction, so it is done in full or, if it throws, not at all.
     *
     * @param gotADay the rows that got a day with it: see [NewCheckIn]. They have none again.
     */
    @JvmOverloads
    fun deleteCheckIn(id: Long, gotADay: List<Long> = emptyList()): Boolean {
        Log.d(TAG, "deleteCheckIn()")
        return database.transaction {
            val none = ContentValues().apply { putNull(DatabaseHelper.CHECKIN_DAY) }
            deleteRow(id).also { isDeleted ->
                if (isDeleted) {
                    gotADay.forEach { update(DatabaseHelper.CHECKIN_TABLE, none, BY_ID, arrayOf(it.toString())) }
                }
            }
        }
    }

    /**
     * Does all of [changes], or nothing. In one transaction: if anything fails, this throws, and every
     * check-in is as it was.
     *
     * Returns null, and changes nothing, if one of those to change is not there any more as the user has
     * seen it, if there are others by now around the day that they have seen, or if one would get into a
     * minute that has another check-in. One that is moved or deleted by this makes room for another.
     *
     * One that is moved stays in its row, with the time zone that it has. So does one that only counts for
     * another day.
     *
     * @param now as in [saveAllNew]
     */
    fun change(changes: CheckInChanges, now: ZonedDateTime): ChangedCheckIns? = database.transaction {
        val saved = millisOfRows()
        val isAsSeen = changes.seen.all { (id, moment) -> saved[id] == moment.toEpochMilli() } &&
            changes.days.keys.all { it in saved } &&
            saved.none { (id, millis) -> id !in changes.seen && changes.span?.contains(Instant.ofEpochMilli(millis)) == true }
        if (!isAsSeen) {
            Log.d(TAG, "Not changing the check-ins: they have changed")
            return@transaction null
        }
        val before = (changes.moved.keys + changes.days.keys + changes.deleted).mapNotNull { row(it) }
        val taken = TreeSet(saved.filterKeys { it !in changes.moved && it !in changes.deleted }.values)
        for (moment in changes.moved.values + changes.added.map { it.moment.toInstant() }) {
            if (taken.hasOneInTheMinuteOf(moment.toEpochMilli())) {
                Log.d(TAG, "Not changing the check-ins: a duplicate")
                return@transaction null
            }
            taken += moment.toEpochMilli()
        }
        // By what the day was to the user who added them
        val new = changes.added.map { CheckIn(it.moment.toInstant(), zoneFor(it.moment, now, it.withThese), it.day) }
        changes.deleted.forEach { deleteRow(it) }
        changes.moved.forEach { (id, moment) ->
            val time = ContentValues().apply { put(DatabaseHelper.CHECKIN_DATETIME, moment.toEpochMilli()) }
            check(update(DatabaseHelper.CHECKIN_TABLE, time, BY_ID, arrayOf(id.toString())) == 1) { "Row $id is gone" }
        }
        changes.days.forEach { (id, day) ->
            val counts = ContentValues().apply { put(DatabaseHelper.CHECKIN_DAY, day?.toString()) }
            check(update(DatabaseHelper.CHECKIN_TABLE, counts, BY_ID, arrayOf(id.toString())) == 1) { "Row $id is gone" }
        }
        val added = new.map { insert(it) }
        ChangedCheckIns(
            before,
            after = changes.days.keys.associateWith { saved.getValue(it) } +
                changes.moved.mapValues { (_, moment) -> moment.toEpochMilli() } +
                added.associate { it.id to it.moment.toEpochMilli() },
            added = added.map { it.id },
            lastRow = millisOfRows().keys.maxOrNull() ?: 0,
        )
    }

    /**
     * Takes back all of [changed], or nothing: each row is again what it was, with everything in it, and
     * what was added is gone. If anything fails, this throws, and every check-in is as it was.
     *
     * Returns false, and changes nothing, if that is not possible any more: one of them has changed
     * since, or another check-in has been saved for the minute of one that would come back.
     */
    fun undo(changed: ChangedCheckIns): Boolean = database.transaction {
        val saved = millisOfRows()
        val before = changed.before.associateBy { it.getAsLong(DatabaseHelper.CHECKIN_ID) }
        val isAsItWasLeft = changed.after.all { (id, millis) -> saved[id] == millis } &&
            before.keys.none { it !in changed.after && it in saved }
        // Two that were in one minute before go back there
        val since = TreeSet(saved.filterKeys { it > changed.lastRow }.values)
        if (!isAsItWasLeft || before.values.any { since.hasOneInTheMinuteOf(it.getAsLong(DatabaseHelper.CHECKIN_DATETIME)) }) {
            Log.d(TAG, "Not undoing ${before.size}: they have changed")
            return@transaction false
        }
        changed.added.forEach { deleteRow(it) }
        for ((id, row) in before) {
            // The id of a row that was deleted has not been given to another: see deleteCheckIn()
            deleteRow(id)
            insertOrThrow(DatabaseHelper.CHECKIN_TABLE, null, row)
        }
        true
    }

    // With every column, also those that this version does not use, for an undo to bring all of it back
    private fun SQLiteDatabase.row(id: Long): ContentValues? =
        query(DatabaseHelper.CHECKIN_TABLE, null, BY_ID, arrayOf(id.toString()), null, null, null).use { cursor ->
            if (!cursor.moveToFirst()) {
                return@use null
            }
            ContentValues().apply {
                for (column in 0 until cursor.columnCount) {
                    val name = cursor.getColumnName(column)
                    when (cursor.getType(column)) {
                        Cursor.FIELD_TYPE_NULL -> putNull(name)
                        Cursor.FIELD_TYPE_INTEGER -> put(name, cursor.getLong(column))
                        else -> put(name, cursor.getString(column))
                    }
                }
            }
        }

    private fun SQLiteDatabase.millisOfRows(): Map<Long, Long> = query(
        DatabaseHelper.CHECKIN_TABLE,
        arrayOf(DatabaseHelper.CHECKIN_ID, DatabaseHelper.CHECKIN_DATETIME),
        null,
        null,
        null,
        null,
        null,
    ).use { cursor ->
        val rows = HashMap<Long, Long>()
        while (cursor.moveToNext()) {
            rows[cursor.getLong(0)] = cursor.getLong(1)
        }
        rows
    }

    private fun SQLiteDatabase.deleteRow(id: Long): Boolean =
        delete(DatabaseHelper.CHECKIN_TABLE, BY_ID, arrayOf(id.toString())) > 0

    /** Every check-in, newest first, as the local time it is in the phone's time zone now. */
    fun getAll(): List<LocalDateTime> {
        val zone = ZoneId.systemDefault()
        return getAllInstants().map { it.atZone(zone).toLocalDateTime() }
    }

    /** Every check-in, newest first, as the moment that is saved. */
    fun getAllInstants(): List<Instant> = getAllSaved().map { it.moment }

    /**
     * Every check-in with the row it is saved in, newest first. Of two saved at the same
     * moment, the one saved later comes first, every time.
     */
    fun getAllSaved(): List<SavedCheckIn> {
        Log.d(TAG, "getAllSaved()")
        return database.query(
            DatabaseHelper.CHECKIN_TABLE,
            arrayOf(
                DatabaseHelper.CHECKIN_ID, DatabaseHelper.CHECKIN_DATETIME, DatabaseHelper.CHECKIN_ZONE, DatabaseHelper.CHECKIN_DAY,
            ),
            null,
            null,
            null,
            null,
            "${DatabaseHelper.CHECKIN_DATETIME} DESC, ${DatabaseHelper.CHECKIN_ID} DESC",
        ).use { cursor ->
            val id = cursor.getColumnIndexOrThrow(DatabaseHelper.CHECKIN_ID)
            val dateTime = cursor.getColumnIndexOrThrow(DatabaseHelper.CHECKIN_DATETIME)
            val zone = cursor.getColumnIndexOrThrow(DatabaseHelper.CHECKIN_ZONE)
            val day = cursor.getColumnIndexOrThrow(DatabaseHelper.CHECKIN_DAY)
            val saved = ArrayList<SavedCheckIn>(cursor.count)
            while (cursor.moveToNext()) {
                val moment = Instant.ofEpochMilli(cursor.getLong(dateTime))
                saved.add(
                    SavedCheckIn(cursor.getLong(id), moment, cursor.getString(zone), cursor.getString(day)?.let(CheckIn::dayOrNull)),
                )
            }
            saved
        }
    }

    companion object {
        private const val TAG = "CheckInContentProvider"
        private const val ONE_MINUTE_IN_MILLIS = 60_000L
        private const val BY_ID = "${DatabaseHelper.CHECKIN_ID} = ?"
        // ResetCheckInContentProviderRule clears this field by name between tests.
        private var instance: CheckInContentProvider? = null

        /** The process-wide instance, built from the application context on first use. */
        @JvmStatic
        fun getInstance(context: Context): CheckInContentProvider =
            instance ?: CheckInContentProvider(context.applicationContext).also {
                Log.d(TAG, "New instance created")
                instance = it
            }
    }
}

/**
 * A saved check-in: the [id] of its row, which is its alone for good, and the [moment], the
 * [zone] and the [day] that a [CheckIn] has. Two check-ins can have the same moment, but never the same row.
 */
data class SavedCheckIn @JvmOverloads constructor(
    val id: Long,
    val moment: Instant,
    val zone: String?,
    val day: LocalDate? = null,
)

/**
 * A check-in that [CheckInContentProvider.saveNew] has saved.
 *
 * @param gotADay the rows that count for its day since then, and that had none saved before
 */
class NewCheckIn(val checkIn: SavedCheckIn, val gotADay: List<Long>)

/**
 * Changes to the saved check-ins that belong together: see [CheckInContentProvider.change].
 *
 * @param seen each row that is to change or to go, with the moment that the user has seen for it. And
 * all others that they have seen in [span].
 * @param moved the rows that are to have another moment, with that
 * @param deleted the rows that are to go
 * @param added the new ones to save
 * @param span around the day that the user has seen. Another check-in in there turns In and Out around,
 * so what they have asked for is no longer what they would get.
 * @param days the rows that are to count for another day than they have saved, with that
 */
class CheckInChanges @JvmOverloads constructor(
    val seen: Map<Long, Instant>,
    val moved: Map<Long, Instant>,
    val deleted: Set<Long>,
    val added: List<Added>,
    val span: ClosedRange<Instant>? = null,
    val days: Map<Long, LocalDate?> = emptyMap(),
) {

    /**
     * @param moment on the clock that it is on
     * @param day the day that it counts for, or null for the one that follows from its time
     * @param withThese the rows of that day, if that need not be its date
     */
    data class Added @JvmOverloads constructor(
        val moment: ZonedDateTime,
        val day: LocalDate? = null,
        val withThese: List<Long> = emptyList(),
    )
}

/**
 * What [CheckInContentProvider.undo] takes back.
 *
 * @param before the rows as they were
 * @param after the moments of the rows that were moved or added
 * @param lastRow the last row that there was then: a later one has been saved since
 */
class ChangedCheckIns internal constructor(
    internal val before: List<ContentValues>,
    internal val after: Map<Long, Long>,
    internal val added: List<Long>,
    internal val lastRow: Long,
)

/**
 * The most check-ins an import may leave saved: [inAll], and [onOneDay] for any one day. That is the one
 * that a check-in counts for, or else as the phone's time zone divides the days.
 */
data class CheckInLimits(val inAll: Int, val onOneDay: Int)

/** How [CheckInContentProvider.saveCheckIns] with limits ended. */
sealed interface SaveResult {

    /** [count] of the check-ins were saved. The others were duplicates. */
    data class Saved(val count: Int) : SaveResult

    /** None was saved: there would have been more in all than the limits allow. */
    data object TooManyInAll : SaveResult

    /** None was saved: [day] would have had more than the limits allow, and is the first such. */
    data class TooManyOnOneDay(val day: LocalDate) : SaveResult
}
