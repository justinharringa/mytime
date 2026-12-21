package com.harringa.mytime.repository

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.core.database.sqlite.transaction
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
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
        return saveCheckIns(listOf(checkIn)) == 1
    }

    /**
     * Saves each of [checkIns] whose minute does not have a check-in yet, going through them in
     * the order given, and returns how many it saved. Only ever adds: no saved check-in is
     * changed or removed.
     *
     * All in one transaction. If anything fails, this throws and none of them is saved.
     */
    fun saveCheckIns(checkIns: List<LocalDateTime>): Int = database.transaction {
        // Read once, and kept up to date below: a query per check-in would read the whole
        // table (it has no index) for each line of an imported file
        val savedMillis = savedMillis()
        var saved = 0
        for (checkIn in checkIns) {
            // Skip a second check-in for a minute that already has one
            if (savedMillis.hasOneInTheMinuteOf(checkIn)) {
                continue
            }
            val millis = checkIn.toEpochMilli()
            val contentValues = ContentValues()
            contentValues.put(DatabaseHelper.CHECKIN_DATETIME, millis)
            // insert() would only log a failure and carry on
            insertOrThrow(DatabaseHelper.CHECKIN_TABLE, null, contentValues)
            savedMillis += millis
            saved++
        }
        Log.d(TAG, "Saved $saved, skipped ${checkIns.size - saved} as duplicates")
        saved
    }

    // Check-ins are shown and totalled by the minute, so a duplicate is an existing check-in in
    // the same minute. Match the whole minute rather than the exact time, because older versions
    // of the app saved seconds as well. The next minute is a real check-in (in at 09:00, out at
    // 09:01), and dropping it would flip the in/out pairing for the rest of the day.
    private fun TreeSet<Long>.hasOneInTheMinuteOf(checkIn: LocalDateTime): Boolean {
        val minuteStartMillis = checkIn.truncatedTo(ChronoUnit.MINUTES).toEpochMilli()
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

    /** Every check-in, newest first. */
    fun getAll(): List<LocalDateTime> {
        Log.d(TAG, "getAll()")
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
            val dateTimes = ArrayList<LocalDateTime>(cursor.count)
            while (cursor.moveToNext()) {
                val millis = cursor.getLong(columnIndex)
                Log.d(TAG, "dateTime: $millis")
                dateTimes.add(
                    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime(),
                )
            }
            dateTimes
        }
    }

    private fun LocalDateTime.toEpochMilli(): Long =
        atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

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
