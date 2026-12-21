package com.harringa.mytime.repository

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.core.database.sqlite.transaction
import java.time.Instant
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

    /** Saves [checkIn], unless its minute already has one. Returns whether it was saved. */
    fun saveCheckIn(checkIn: LocalDateTime): Boolean {
        Log.d(TAG, "saveCheckIn()")
        return saveCheckIns(listOf(checkIn.atZone(ZoneId.systemDefault()).toInstant())) == 1
    }

    /**
     * Saves each of [checkIns] that is not a duplicate, and returns how many it saved. Only
     * ever adds: no saved check-in is changed or removed.
     *
     * A duplicate is a check-in in a minute that had one saved before this call. The
     * check-ins of the list are not held against each other: a list is an exported file,
     * and what was in the database it came from is to come back as it was. Before the app had
     * this rule, a second tap in the same minute was saved too, as the very same moment.
     *
     * All in one transaction. If anything fails, this throws and none of them is saved.
     */
    fun saveCheckIns(checkIns: List<Instant>): Int =
        checkNotNull(saveCheckIns(checkIns, atMost = Int.MAX_VALUE))

    /**
     * As [saveCheckIns], unless it has check-ins to save and that would leave more than
     * [atMost] saved in all: then it saves none of them and returns null.
     */
    fun saveCheckIns(checkIns: List<Instant>, atMost: Int): Int? = database.transaction {
        // Read once: a query per check-in would read the whole table (it has no index) for
        // each line of an imported file
        val savedBefore = savedMillis()
        val toSave = checkIns.map { it.toEpochMilli() }
            .filterNot { savedBefore.hasOneInTheMinuteOf(it) }
        // Rows, not savedBefore.size: two check-ins saved at the same moment are one there
        val savedCount = DatabaseUtils.queryNumEntries(this, DatabaseHelper.CHECKIN_TABLE)
        if (toSave.isNotEmpty() && toSave.size > atMost - savedCount) {
            Log.d(TAG, "Not saving ${toSave.size} on top of $savedCount: over $atMost")
            return@transaction null
        }
        for (millis in toSave) {
            val contentValues = ContentValues()
            contentValues.put(DatabaseHelper.CHECKIN_DATETIME, millis)
            // insert() would only log a failure and carry on
            insertOrThrow(DatabaseHelper.CHECKIN_TABLE, null, contentValues)
        }
        Log.d(TAG, "Saved ${toSave.size}, skipped ${checkIns.size - toSave.size} as duplicates")
        toSave.size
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

    // Sorted, to find the check-ins of one minute without going through them all
    private fun SQLiteDatabase.savedMillis(): TreeSet<Long> = query(
        DatabaseHelper.CHECKIN_TABLE,
        arrayOf(DatabaseHelper.CHECKIN_DATETIME),
        null,
        null,
        null,
        null,
        null,
    ).use { cursor ->
        val millis = TreeSet<Long>()
        while (cursor.moveToNext()) {
            millis.add(cursor.getLong(0))
        }
        millis
    }

    /** Every check-in, newest first, as the local time it is in the phone's time zone now. */
    fun getAll(): List<LocalDateTime> {
        val zone = ZoneId.systemDefault()
        return getAllInstants().map { it.atZone(zone).toLocalDateTime() }
    }

    /** Every check-in, newest first, as the moment that is saved. */
    fun getAllInstants(): List<Instant> {
        Log.d(TAG, "getAllInstants()")
        return database.query(
            DatabaseHelper.CHECKIN_TABLE,
            arrayOf(DatabaseHelper.CHECKIN_ID, DatabaseHelper.CHECKIN_DATETIME),
            null,
            null,
            null,
            null,
            "${DatabaseHelper.CHECKIN_DATETIME} DESC",
        ).use { cursor ->
            val columnIndex = cursor.getColumnIndexOrThrow(DatabaseHelper.CHECKIN_DATETIME)
            val instants = ArrayList<Instant>(cursor.count)
            while (cursor.moveToNext()) {
                instants.add(Instant.ofEpochMilli(cursor.getLong(columnIndex)))
            }
            instants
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
