package com.harringa.mytime.repository

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.core.database.sqlite.transaction
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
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
     * Saves [checkIn], unless its minute already has one. Returns whether it was saved.
     *
     * The moment, not what the clock shows then: when the clocks go back, that is the same for
     * two moments, an hour apart.
     */
    fun saveCheckIn(checkIn: Instant): Boolean {
        Log.d(TAG, "saveCheckIn()")
        return saveNew(checkIn) != null
    }

    /** As [saveCheckIn], and returns the check-in with its row, or null if it is a duplicate. */
    fun saveNew(checkIn: Instant): SavedCheckIn? = saveAllNew(listOf(checkIn))?.single()

    /**
     * Saves [checkIns], or none of them if one is a duplicate of one that is saved, as
     * [saveCheckIns] has it: then it returns null. They belong together, and one of them without the
     * others would turn checking in into checking out for the rest of the day.
     */
    fun saveAllNew(checkIns: List<Instant>): List<SavedCheckIn>? = database.transaction {
        val savedBefore = TreeSet(savedMillis())
        if (checkIns.any { savedBefore.hasOneInTheMinuteOf(it.toEpochMilli()) }) {
            Log.d(TAG, "Not saving ${checkIns.size}: a duplicate")
            null
        } else {
            checkIns.map { insert(it.toEpochMilli()) }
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
     * All in one transaction. If anything fails, this throws and none of them is saved.
     */
    fun saveCheckIns(checkIns: List<Instant>): Int =
        (save(checkIns, limits = null) as SaveResult.Saved).count

    /**
     * As [saveCheckIns], unless that would leave more check-ins saved than [limits] allow:
     * then it saves none of them, and returns which limit it was.
     */
    fun saveCheckIns(checkIns: List<Instant>, limits: CheckInLimits): SaveResult =
        save(checkIns, limits)

    private fun save(checkIns: List<Instant>, limits: CheckInLimits?): SaveResult =
        database.transaction {
            // Read once: a query per check-in would read the whole table (it has no index) for
            // each line of an imported file
            val saved = savedMillis()
            val savedBefore = TreeSet(saved)
            val toSave = checkIns.map { it.toEpochMilli() }
                .filterNot { savedBefore.hasOneInTheMinuteOf(it) }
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

    private fun SQLiteDatabase.insert(millis: Long): SavedCheckIn {
        val contentValues = ContentValues()
        contentValues.put(DatabaseHelper.CHECKIN_DATETIME, millis)
        // insert() would only log a failure and carry on
        val id = insertOrThrow(DatabaseHelper.CHECKIN_TABLE, null, contentValues)
        return SavedCheckIn(id, Instant.ofEpochMilli(millis))
    }

    // The first day, as the phone's time zone divides the days, that would have more than
    // [most] check-ins with [toSave] on top of [saved]: the days as the list shows them
    private fun firstDayOver(most: Int, saved: List<Long>, toSave: List<Long>): LocalDate? {
        val zone = ZoneId.systemDefault()
        fun dayOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val onEachDay = HashMap<LocalDate, Int>()
        for (millis in toSave) {
            onEachDay.merge(dayOf(millis), 1, Int::plus)
        }
        // Only the days that get a check-in can go over
        for (millis in saved) {
            onEachDay.computeIfPresent(dayOf(millis)) { _, count -> count + 1 }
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

    // Every row, so two check-ins saved at the same moment are two
    private fun SQLiteDatabase.savedMillis(): List<Long> = query(
        DatabaseHelper.CHECKIN_TABLE,
        arrayOf(DatabaseHelper.CHECKIN_DATETIME),
        null,
        null,
        null,
        null,
        null,
    ).use { cursor ->
        val millis = ArrayList<Long>(cursor.count)
        while (cursor.moveToNext()) {
            millis.add(cursor.getLong(0))
        }
        millis
    }

    /**
     * Deletes the one check-in in the row [id], and returns whether there was one.
     *
     * By its row, never by its time: two check-ins can be saved at the very same moment (see
     * [saveCheckIns]), and deleting one of them must leave the other. A row that is gone stays
     * gone: the table's AUTOINCREMENT keeps its id from being given to a later check-in, so a
     * second delete of the same row, from a question that was still on screen, deletes nothing.
     *
     * One statement, so it is done in full or, if it throws, not at all.
     */
    fun deleteCheckIn(id: Long): Boolean {
        Log.d(TAG, "deleteCheckIn()")
        return database.deleteRow(id)
    }

    /** Deletes the check-ins in these rows, as [deleteCheckIn] does one. If it throws, none. */
    fun deleteCheckIns(ids: List<Long>) {
        Log.d(TAG, "deleteCheckIns()")
        database.transaction { ids.forEach { deleteRow(it) } }
    }

    private fun SQLiteDatabase.deleteRow(id: Long): Boolean =
        delete(DatabaseHelper.CHECKIN_TABLE, "${DatabaseHelper.CHECKIN_ID} = ?", arrayOf(id.toString())) > 0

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
            arrayOf(DatabaseHelper.CHECKIN_ID, DatabaseHelper.CHECKIN_DATETIME),
            null,
            null,
            null,
            null,
            "${DatabaseHelper.CHECKIN_DATETIME} DESC, ${DatabaseHelper.CHECKIN_ID} DESC",
        ).use { cursor ->
            val id = cursor.getColumnIndexOrThrow(DatabaseHelper.CHECKIN_ID)
            val dateTime = cursor.getColumnIndexOrThrow(DatabaseHelper.CHECKIN_DATETIME)
            val saved = ArrayList<SavedCheckIn>(cursor.count)
            while (cursor.moveToNext()) {
                saved.add(SavedCheckIn(cursor.getLong(id), Instant.ofEpochMilli(cursor.getLong(dateTime))))
            }
            saved
        }
    }

    companion object {
        private const val TAG = "CheckInContentProvider"
        private const val ONE_MINUTE_IN_MILLIS = 60_000L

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
 * A saved check-in: the [id] of its row, which is its alone for good, and the [moment] it was
 * made. Two check-ins can have the same moment, but never the same row.
 */
data class SavedCheckIn(val id: Long, val moment: Instant)

/**
 * The most check-ins an import may leave saved: [inAll], and [onOneDay] for any one day as the
 * phone's time zone divides the days.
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
