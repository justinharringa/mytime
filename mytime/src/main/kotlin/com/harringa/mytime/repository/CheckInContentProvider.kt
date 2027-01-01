package com.harringa.mytime.repository

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.core.database.sqlite.transaction
import com.harringa.mytime.somethingHasChanged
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
class CheckInContentProvider private constructor(private val context: Context) {

    private val databaseHelper = DatabaseHelper(context)

    // SQLiteOpenHelper keeps the database open between calls, and reopens it if it was closed.
    private val database: SQLiteDatabase
        get() = databaseHelper.writableDatabase

    // Every change goes through this: all of it is saved, or nothing. And what has to follow from a change follows.
    private inline fun <T> writing(crossinline changes: SQLiteDatabase.() -> T): T =
        database.transaction { changes() }.also { context.somethingHasChanged() }

    /**
     * Saves a check-in at [moment], or returns null if it is a duplicate of one that is saved, as
     * [saveCheckIns] has it.
     *
     * What is saved is the moment, not what the clock shows then: when the clocks go back, that is
     * the same for two moments, an hour apart. With it goes the time zone, see [zoneFor].
     *
     * @param list the list to save it in. Whatever the other lists have changes nothing about it.
     * @param now what time it is for the user, on the phone's clock: that of the check-in, if it is
     * for now
     * @param day the day that it counts for, or null for the one that follows from its time
     * @param withThese the rows of that day. Those that have no [day] yet get it as well, in the same
     * transaction: a shift is of one day as a whole, or not at all.
     * @throws SQLiteException if there is no such list any more
     */
    @JvmOverloads
    fun saveNew(
        list: Long,
        moment: ZonedDateTime,
        now: ZonedDateTime,
        day: LocalDate? = null,
        withThese: List<Long> = emptyList(),
    ): NewCheckIn? = writing {
        if (lists().none { it.id == list }) {
            // Nobody would ever see it
            throw SQLiteException("No list $list")
        }
        if (TreeSet(millisOfRows(list).values).hasOneInTheMinuteOf(moment.toInstant().toEpochMilli())) {
            Log.d(TAG, "Not saving: a duplicate")
            null
        } else {
            val new = insert(CheckIn(moment.toInstant(), zoneFor(list, moment, now, withThese), day), list)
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
    private fun SQLiteDatabase.zoneFor(list: Long, moment: ZonedDateTime, now: ZonedDateTime, withThese: List<Long>): String? {
        val date = moment.toLocalDate()
        val isHere = moment.zone == now.zone
        val others = when {
            !isHere || !date.isBefore(now.toLocalDate()) -> emptyList()
            withThese.isEmpty() -> checkInsOn(list, date, moment.zone)
            else -> withThese.mapNotNull { row(it) }
                .map { CheckIn(Instant.ofEpochMilli(it.getAsLong(DatabaseHelper.CHECKIN_DATETIME)), it.getAsString(DatabaseHelper.CHECKIN_ZONE)) }
        }
        return if (others.isNotEmpty() && others.all { it.knownZone() == null }) others.last().zone else moment.zone.id
    }

    private fun SQLiteDatabase.checkInsOn(list: Long, day: LocalDate, zone: ZoneId): List<CheckIn> = query(
        DatabaseHelper.CHECKIN_TABLE,
        arrayOf(DatabaseHelper.CHECKIN_DATETIME, DatabaseHelper.CHECKIN_ZONE),
        "$OF_LIST AND ${DatabaseHelper.CHECKIN_DATETIME} >= ? AND ${DatabaseHelper.CHECKIN_DATETIME} < ?",
        arrayOf(list.toString()) +
            listOf(day, day.plusDays(1)).map { it.atStartOfDay(zone).toInstant().toEpochMilli().toString() },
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
     * Each goes into the list whose name it has, which is made if there is none. One without a name goes into
     * [openList]. If there is only one list so far, the user sees no name of it, and it gets one when a second is made:
     * the first that the file has if it is empty, as on a new phone. Otherwise it is the one that it had when there were
     * others, or [nameForTheFirst], for nothing of what is saved to be mixed with another list.
     *
     * A duplicate is a check-in in a minute that had one saved in its list before this call, and has it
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
    @JvmOverloads
    fun saveCheckIns(checkIns: List<CheckIn>, openList: Long = TimeList.FIRST, nameForTheFirst: String = "1"): Int =
        (save(checkIns, limits = null, openList, nameForTheFirst) as SaveResult.Saved).count

    /**
     * As [saveCheckIns], unless that would leave more check-ins or lists saved than [limits] and [TimeList.MOST] allow:
     * then it saves none of them, and returns which limit it was.
     */
    fun saveCheckIns(checkIns: List<CheckIn>, limits: CheckInLimits, openList: Long, nameForTheFirst: String): SaveResult =
        save(checkIns, limits, openList, nameForTheFirst)

    private fun save(checkIns: List<CheckIn>, limits: CheckInLimits?, openList: Long, nameForTheFirst: String): SaveResult =
        writing {
            val lists = lists()
            if (checkIns.any { it.list == null } && lists.none { it.id == openList }) {
                return@writing SaveResult.NoSuchList
            }
            // Read once: a query per check-in would read the whole table (it has no index) for
            // each line of an imported file
            val saved = savedCheckIns()
            val names = checkIns.mapNotNull { it.list }.distinctBy(TimeList::key)
            val newNames = names.filter { name -> lists.none { it.name != null && TimeList.isSameName(it.name, name) } }
            // Nothing is written before it is known that all of it can be
            val only = lists.singleOrNull()?.takeIf { newNames.isNotEmpty() }
            val isToTakeAName = only != null && saved.isEmpty() && checkIns.all { it.list != null } &&
                // Not if it is one of those in the file
                names.size == newNames.size
            val nameOfTheOnly = when {
                only == null -> null
                isToTakeAName -> newNames.first()
                else -> only.name ?: freeName(nameForTheFirst, names)
            }
            val toMake = if (isToTakeAName) newNames.drop(1) else newNames
            val savedBefore = saved.groupBy({ it.list }, { it.moment.toEpochMilli() }).mapValues { (_, millis) -> TreeSet(millis) }
            val ids = lists.filter { it.name != null }.associateTo(HashMap()) { TimeList.key(it.name!!) to it.id }
            if (isToTakeAName) {
                ids[TimeList.key(newNames.first())] = only.id
            }
            fun listOf(checkIn: CheckIn): Long? = if (checkIn.list == null) openList else ids[TimeList.key(checkIn.list)]
            val toSave = checkIns.filterNot { savedBefore[listOf(it)]?.hasOneInTheMinuteOf(it.moment.toEpochMilli()) == true }
            if (lists.size + toMake.size > TimeList.MOST) {
                Log.d(TAG, "Not saving ${toSave.size}: ${toMake.size} lists on top of ${lists.size}")
                return@writing SaveResult.TooManyLists
            }
            // Nothing to save is never too much, whatever is saved already
            if (limits != null && toSave.isNotEmpty()) {
                // Rows, not savedBefore.size: two saved at the same moment are one there
                if (toSave.size > limits.inAll - saved.size) {
                    Log.d(TAG, "Not saving ${toSave.size} on top of ${saved.size}: over ${limits.inAll}")
                    return@writing SaveResult.TooManyInAll
                }
                // A list that is still to be made has only its name
                val fullDay = toSave.groupBy { listOf(it) ?: TimeList.key(checkNotNull(it.list)) }.firstNotNullOfOrNull { (list, itsOwn) ->
                    firstDayOver(limits.onOneDay, saved.filter { it.list == list }, itsOwn)
                }
                if (fullDay != null) {
                    Log.d(TAG, "Not saving ${toSave.size}: over ${limits.onOneDay} on $fullDay")
                    return@writing SaveResult.TooManyOnOneDay(fullDay)
                }
            }
            if (only != null) {
                rename(only.id, checkNotNull(nameOfTheOnly))
            }
            toMake.forEach { ids[TimeList.key(it)] = insertList(it) }
            toSave.forEach { insert(it, checkNotNull(listOf(it))) }
            Log.d(TAG, "Saved ${toSave.size}, skipped ${checkIns.size - toSave.size} as duplicates")
            val listsNow = lists()
            val into = checkIns.mapTo(LinkedHashSet()) { listOf(it) }
            SaveResult.Saved(
                toSave.size,
                // With one list, there is nothing to say about it
                if (listsNow.size == 1) {
                    null
                } else {
                    SaveResult.Lists(
                        into = into.map { id -> checkNotNull(listsNow.first { it.id == id }.name) },
                        new = newNames,
                        firstIsNow = nameOfTheOnly.takeIf { saved.isNotEmpty() },
                    )
                },
            )
        }

    // [name], or that with a number, if one of [names] or the check-ins of the file have that
    private fun freeName(name: String, names: List<String>): String =
        (sequenceOf(name) + generateSequence(2) { it + 1 }.map { "$name $it" })
            .first { free -> names.none { TimeList.isSameName(it, free) } }

    private fun SQLiteDatabase.insert(checkIn: CheckIn, list: Long): SavedCheckIn {
        val millis = checkIn.moment.toEpochMilli()
        val contentValues = ContentValues()
        contentValues.put(DatabaseHelper.CHECKIN_DATETIME, millis)
        contentValues.put(DatabaseHelper.CHECKIN_ZONE, checkIn.zone)
        contentValues.put(DatabaseHelper.CHECKIN_DAY, checkIn.day?.toString())
        contentValues.put(DatabaseHelper.CHECKIN_LIST, list)
        // insert() would only log a failure and carry on
        val id = insertOrThrow(DatabaseHelper.CHECKIN_TABLE, null, contentValues)
        return SavedCheckIn(id, Instant.ofEpochMilli(millis), checkIn.zone, checkIn.day, list)
    }

    // The first day of one list that would have more than [most] check-ins with [toSave] on top of [saved]. Where a
    // check-in does not say which day it counts for, that is as the phone's time zone divides the days: much the
    // days that the list shows, where some can be those of another zone
    private fun firstDayOver(most: Int, saved: List<SavedCheckIn>, toSave: List<CheckIn>): LocalDate? {
        val zone = ZoneId.systemDefault()
        fun dayOf(day: LocalDate?, moment: Instant) = day ?: moment.atZone(zone).toLocalDate()
        val onEachDay = HashMap<LocalDate, Int>()
        for (checkIn in toSave) {
            onEachDay.merge(dayOf(checkIn.day, checkIn.moment), 1, Int::plus)
        }
        // Only the days that get a check-in can go over
        for (checkIn in saved) {
            onEachDay.computeIfPresent(dayOf(checkIn.day, checkIn.moment)) { _, count -> count + 1 }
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
        return writing {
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
     * minute that has another check-in, or if their list is gone. One that is moved or deleted by this makes room for another.
     *
     * One that is moved stays in its row, with the time zone that it has. So does one that only counts for
     * another day.
     *
     * @param now as in [saveNew]
     */
    fun change(changes: CheckInChanges, now: ZonedDateTime): ChangedCheckIns? = writing {
        // A day that was emptied has nothing that could be missing with its list
        if (lists().none { it.id == changes.list }) {
            return@writing null
        }
        // Of its own list alone: one that is not in there is not as seen
        val saved = millisOfRows(changes.list)
        val isAsSeen = changes.seen.all { (id, moment) -> saved[id] == moment.toEpochMilli() } &&
            changes.days.keys.all { it in saved } &&
            saved.none { (id, millis) -> id !in changes.seen && changes.span?.contains(Instant.ofEpochMilli(millis)) == true }
        if (!isAsSeen) {
            Log.d(TAG, "Not changing the check-ins: they have changed")
            return@writing null
        }
        val before = (changes.moved.keys + changes.days.keys + changes.deleted).mapNotNull { row(it) }
        val taken = TreeSet(saved.filterKeys { it !in changes.moved && it !in changes.deleted }.values)
        for (moment in changes.moved.values + changes.added.map { it.moment.toInstant() }) {
            if (taken.hasOneInTheMinuteOf(moment.toEpochMilli())) {
                Log.d(TAG, "Not changing the check-ins: a duplicate")
                return@writing null
            }
            taken += moment.toEpochMilli()
        }
        // By what the day was to the user who added them
        val new = changes.added.map { CheckIn(it.moment.toInstant(), zoneFor(changes.list, it.moment, now, it.withThese), it.day) }
        changes.deleted.forEach { deleteRow(it) }
        changes.moved.forEach { (id, moment) ->
            val time = ContentValues().apply { put(DatabaseHelper.CHECKIN_DATETIME, moment.toEpochMilli()) }
            check(update(DatabaseHelper.CHECKIN_TABLE, time, BY_ID, arrayOf(id.toString())) == 1) { "Row $id is gone" }
        }
        changes.days.forEach { (id, day) ->
            val counts = ContentValues().apply { put(DatabaseHelper.CHECKIN_DAY, day?.toString()) }
            check(update(DatabaseHelper.CHECKIN_TABLE, counts, BY_ID, arrayOf(id.toString())) == 1) { "Row $id is gone" }
        }
        val added = new.map { insert(it, changes.list) }
        ChangedCheckIns(
            before,
            after = changes.days.keys.associateWith { saved.getValue(it) } +
                changes.moved.mapValues { (_, moment) -> moment.toEpochMilli() } +
                added.associate { it.id to it.moment.toEpochMilli() },
            added = added.map { it.id },
            lastRow = millisOfRows(changes.list).keys.maxOrNull() ?: 0,
            list = changes.list,
        )
    }

    /**
     * Takes back all of [changed], or nothing: each row is again what it was, with everything in it, and
     * what was added is gone. If anything fails, this throws, and every check-in is as it was.
     *
     * Returns false, and changes nothing, if that is not possible any more: one of them has changed
     * since, or another check-in has been saved for the minute of one that would come back.
     */
    fun undo(changed: ChangedCheckIns): Boolean = writing {
        if (lists().none { it.id == changed.list }) {
            return@writing false
        }
        val saved = millisOfRows(changed.list)
        val before = changed.before.associateBy { it.getAsLong(DatabaseHelper.CHECKIN_ID) }
        val isAsItWasLeft = changed.after.all { (id, millis) -> saved[id] == millis } &&
            before.keys.none { it !in changed.after && it in saved }
        // Two that were in one minute before go back there
        val since = TreeSet(saved.filterKeys { it > changed.lastRow }.values)
        if (!isAsItWasLeft || before.values.any { since.hasOneInTheMinuteOf(it.getAsLong(DatabaseHelper.CHECKIN_DATETIME)) }) {
            Log.d(TAG, "Not undoing ${before.size}: they have changed")
            return@writing false
        }
        changed.added.forEach { deleteRow(it) }
        for ((id, row) in before) {
            // The id of a row that was deleted has not been given to another: see deleteCheckIn()
            deleteRow(id)
            insertOrThrow(DatabaseHelper.CHECKIN_TABLE, null, row)
        }
        true
    }

    // With every column, also any that this version does not use, for an undo to bring all of it back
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

    private fun SQLiteDatabase.millisOfRows(list: Long): Map<Long, Long> = query(
        DatabaseHelper.CHECKIN_TABLE,
        arrayOf(DatabaseHelper.CHECKIN_ID, DatabaseHelper.CHECKIN_DATETIME),
        OF_LIST,
        arrayOf(list.toString()),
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

    /** Every check-in of every list, newest first, as the local time it is in the phone's time zone now. */
    fun getAll(): List<LocalDateTime> {
        val zone = ZoneId.systemDefault()
        return getAllInstants().map { it.atZone(zone).toLocalDateTime() }
    }

    /** Every check-in, newest first, as the moment that is saved. */
    fun getAllInstants(): List<Instant> = getAllSaved().map { it.moment }

    /**
     * Every check-in of every list with the row it is saved in, newest first. Of two saved at the same
     * moment, the one saved later comes first, every time.
     */
    fun getAllSaved(): List<SavedCheckIn> {
        Log.d(TAG, "getAllSaved()")
        return database.savedCheckIns()
    }

    // Every row, so two check-ins saved at the same moment are two
    private fun SQLiteDatabase.savedCheckIns(): List<SavedCheckIn> = query(
        DatabaseHelper.CHECKIN_TABLE,
        arrayOf(
            DatabaseHelper.CHECKIN_ID, DatabaseHelper.CHECKIN_DATETIME, DatabaseHelper.CHECKIN_ZONE, DatabaseHelper.CHECKIN_DAY,
            DatabaseHelper.CHECKIN_LIST,
        ),
        null,
        null,
        null,
        null,
        "${DatabaseHelper.CHECKIN_DATETIME} DESC, ${DatabaseHelper.CHECKIN_ID} DESC",
    ).use { cursor ->
        List(cursor.count) {
            cursor.moveToNext()
            SavedCheckIn(
                cursor.getLong(0),
                Instant.ofEpochMilli(cursor.getLong(1)),
                cursor.getString(2),
                cursor.getString(3)?.let(CheckIn::dayOrNull),
                cursor.getLong(4),
            )
        }
    }

    // ---- The lists ----

    /** Every list, in the order in which they were made. There is always one. */
    fun getLists(): List<TimeList> = database.lists()

    private fun SQLiteDatabase.lists(): List<TimeList> = query(
        DatabaseHelper.LIST_TABLE,
        arrayOf(DatabaseHelper.LIST_ID, DatabaseHelper.LIST_NAME),
        null,
        null,
        null,
        null,
        DatabaseHelper.LIST_ID,
    ).use { cursor ->
        List(cursor.count) {
            cursor.moveToNext()
            TimeList(cursor.getLong(0), cursor.getString(1))
        }
    }

    /**
     * Makes a list with this [name], and returns its number. Or returns null, and changes nothing, if two would have one
     * name then, or there are [TimeList.MOST].
     *
     * @param nameOfTheFirst what the first list is called from now on, or null for the name that it has.
     * Both are done, or neither.
     * @param inPlaceOf the name that the first list had when the user was asked for [nameOfTheFirst], or, if it had none,
     * what an import calls it. It may have another by now, from a file or from the user, or be gone: then the first list
     * keeps the name it has.
     */
    @JvmOverloads
    fun addList(name: String, nameOfTheFirst: String? = null, inPlaceOf: String? = null): Long? = writing {
        val lists = lists()
        val first = lists.first()
        val newName = nameOfTheFirst?.takeIf { first.name == null || first.name == inPlaceOf }
        val nameOfEach = listOf(checkNotNull(newName ?: first.name)) + lists.drop(1).map { checkNotNull(it.name) }
        if (lists.size >= TimeList.MOST || (nameOfEach + name).distinctBy(TimeList::key).size <= lists.size) {
            return@writing null
        }
        rename(first.id, nameOfEach.first())
        insertList(name)
    }

    /** Gives [list] another name. Returns false, and changes nothing, if another one has that, or there is no such list. */
    fun renameList(list: Long, name: String): Boolean = writing {
        val lists = lists()
        if (lists.none { it.id == list } || lists.any { it.id != list && it.name != null && TimeList.isSameName(it.name, name) }) {
            false
        } else {
            rename(list, name)
            true
        }
    }

    /** How many check-ins go with [list] when it is deleted. */
    fun countIn(list: Long): Int = database.countIn(list)

    private fun SQLiteDatabase.countIn(list: Long): Int = compileStatement(
        "SELECT COUNT(*) FROM ${DatabaseHelper.CHECKIN_TABLE} WHERE ${DatabaseHelper.CHECKIN_LIST} = $list",
    ).use { it.simpleQueryForLong().toInt() }

    /**
     * Deletes [list] and all of its check-ins, or nothing: if anything fails, this throws. No other list changes.
     *
     * Returns false, and deletes nothing, if it does not have the [count] check-ins that the user has been told of any
     * more, or if it is the only one, or gone.
     */
    fun deleteList(list: Long, count: Int): Boolean = writing {
        val lists = lists()
        if (lists.size < 2 || lists.none { it.id == list } || countIn(list) != count) {
            return@writing false
        }
        delete(DatabaseHelper.CHECKIN_TABLE, OF_LIST, arrayOf(list.toString()))
        delete(DatabaseHelper.LIST_TABLE, "${DatabaseHelper.LIST_ID} = ?", arrayOf(list.toString()))
        true
    }

    private fun SQLiteDatabase.insertList(name: String): Long =
        insertOrThrow(DatabaseHelper.LIST_TABLE, null, ContentValues().apply { put(DatabaseHelper.LIST_NAME, name) })

    private fun SQLiteDatabase.rename(list: Long, name: String) {
        val values = ContentValues().apply { put(DatabaseHelper.LIST_NAME, name) }
        check(update(DatabaseHelper.LIST_TABLE, values, "${DatabaseHelper.LIST_ID} = ?", arrayOf(list.toString())) == 1) {
            "List $list is gone"
        }
    }

    companion object {
        private const val TAG = "CheckInContentProvider"
        private const val ONE_MINUTE_IN_MILLIS = 60_000L
        private const val BY_ID = "${DatabaseHelper.CHECKIN_ID} = ?"
        private const val OF_LIST = "${DatabaseHelper.CHECKIN_LIST} = ?"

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
 * [zone] and the [day] that a [CheckIn] has, and the number of the [list] that it is in. Two check-ins can have the same moment, but never the same row.
 */
data class SavedCheckIn @JvmOverloads constructor(
    val id: Long,
    val moment: Instant,
    val zone: String?,
    val day: LocalDate? = null,
    val list: Long = TimeList.FIRST,
)

/**
 * A check-in that [CheckInContentProvider.saveNew] has saved.
 *
 * @param gotADay the rows that count for its day since then, and that had none saved before
 */
class NewCheckIn(val checkIn: SavedCheckIn, val gotADay: List<Long>)

/**
 * Changes to the saved check-ins of one list that belong together: see [CheckInContentProvider.change].
 *
 * @param list the list that all of them are in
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
    val list: Long,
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
 * @param list the list that all of them are in
 */
class ChangedCheckIns internal constructor(
    internal val before: List<ContentValues>,
    internal val after: Map<Long, Long>,
    internal val added: List<Long>,
    internal val lastRow: Long,
    internal val list: Long,
)

/**
 * The most check-ins an import may leave saved: [inAll], and [onOneDay] for any one day of a list. That is the one
 * that a check-in counts for, or else as the phone's time zone divides the days.
 */
data class CheckInLimits(val inAll: Int, val onOneDay: Int)

/** How [CheckInContentProvider.saveCheckIns] with limits ended. */
sealed interface SaveResult {

    /**
     * [count] of the check-ins were saved. The others were duplicates.
     *
     * @param lists where they are, if there is more than one list now
     */
    data class Saved @JvmOverloads constructor(val count: Int, val lists: Lists? = null) : SaveResult

    /**
     * @param into the names of the lists that the check-ins are in, also those of duplicates
     * @param new which of them the user has had none of before
     * @param firstIsNow what the list is called that has the check-ins from before, if it was the only one until now
     */
    data class Lists @JvmOverloads constructor(val into: List<String>, val new: List<String>, val firstIsNow: String? = null)

    /** None was saved: there would have been more in all than the limits allow. */
    data object TooManyInAll : SaveResult

    /** None was saved: there would have been more lists than [TimeList.MOST]. */
    data object TooManyLists : SaveResult

    /** None was saved: some are for the list that was open, and that is not there any more. */
    data object NoSuchList : SaveResult

    /** None was saved: [day] would have had more than the limits allow, and is the first such. */
    data class TooManyOnOneDay(val day: LocalDate) : SaveResult
}
