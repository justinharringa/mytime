package com.harringa.mytime.repository

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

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

        // Skip a second check-in for a minute that already has one
        if (isDuplicateCheckIn(checkIn)) {
            Log.d(TAG, "Duplicate check-in detected, skipping")
            return false
        }

        val millis = checkIn.toEpochMilli()
        val contentValues = ContentValues()
        contentValues.put(DatabaseHelper.CHECKIN_DATETIME, millis)
        Log.d(TAG, "millis: $millis")
        Log.d(TAG, "date: ${checkIn.year}-${checkIn.monthValue}-${checkIn.dayOfMonth}")

        val db = database
        db.beginTransaction()
        try {
            db.insert(DatabaseHelper.CHECKIN_TABLE, null, contentValues)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    // Check-ins are shown and totalled by the minute, so a duplicate is an existing check-in in
    // the same minute. Match the whole minute rather than the exact time, because older versions
    // of the app saved seconds as well. The next minute is a real check-in (in at 09:00, out at
    // 09:01), and dropping it would flip the in/out pairing for the rest of the day.
    private fun isDuplicateCheckIn(checkIn: LocalDateTime): Boolean {
        val minuteStartMillis = checkIn.truncatedTo(ChronoUnit.MINUTES).toEpochMilli()
        return database.query(
            DatabaseHelper.CHECKIN_TABLE,
            arrayOf(DatabaseHelper.CHECKIN_ID),
            "${DatabaseHelper.CHECKIN_DATETIME} >= ? AND ${DatabaseHelper.CHECKIN_DATETIME} < ?",
            arrayOf(
                minuteStartMillis.toString(),
                (minuteStartMillis + ONE_MINUTE_IN_MILLIS).toString(),
            ),
            null,
            null,
            null,
        ).use { cursor -> cursor.count > 0 }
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
