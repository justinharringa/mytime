package com.harringa.mytime.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log

class DatabaseHelper(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, VERSION) {

    init {
        Log.d(TAG, "DatabaseHelper created")
    }

    override fun onCreate(db: SQLiteDatabase) {
        Log.d(TAG, "Creating database")
        // The same way as for someone who has had the app since its first version, so that a table
        // is never another one than the tests of the upgrade have seen
        db.execSQL(CREATE_CHECKIN)
        onUpgrade(db, 1, VERSION)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        Log.d(TAG, "Upgrading database from $oldVersion to $newVersion")
        // SQLiteOpenHelper runs this in a transaction, with the change of the version number. A
        // column is only added: no row is copied or rewritten, so no check-in can get lost. SQLite
        // on Android 8 to 10 cannot rename or drop a column, and the tests run a newer SQLite, so
        // they would not tell.
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $CHECKIN_TABLE ADD COLUMN $CHECKIN_ZONE TEXT")
            db.execSQL("ALTER TABLE $CHECKIN_TABLE ADD COLUMN $CHECKIN_DAY TEXT")
            db.execSQL("ALTER TABLE $CHECKIN_TABLE ADD COLUMN $CHECKIN_LIST INTEGER NOT NULL DEFAULT 1")
        }
        // Version 3 has the same table, and fills CHECKIN_DAY
        if (oldVersion < 4) {
            // All there is stays in the one list there was, whose number each row has had since version 2.
            // AUTOINCREMENT, for the number of a deleted list never to be given to another
            db.execSQL("CREATE TABLE $LIST_TABLE ($LIST_ID INTEGER PRIMARY KEY AUTOINCREMENT, $LIST_NAME TEXT)")
            db.execSQL("INSERT INTO $LIST_TABLE ($LIST_ID, $LIST_NAME) VALUES (${TimeList.FIRST}, NULL)")
        }
    }

    // No onDowngrade(): an older version of the app then fails to open a newer database, and leaves
    // it as it is. Android does not install one over a newer one, nor restore a newer backup to it.

    companion object {
        const val VERSION = 4
        const val DATABASE_NAME = "myTime.db"
        const val CHECKIN_TABLE = "CheckIn"

        const val CHECKIN_ID = "id"
        const val CHECKIN_DATETIME = "dateTime"

        /** The ID of the time zone the check-in was made in, or NULL if it is not known. */
        const val CHECKIN_ZONE = "zone"

        /**
         * The day the check-in counts for, 2026-01-05, as it was when it was saved: that is decided once,
         * and never worked out again. NULL where that is the date it has on the clock of its zone or, for
         * a check-out after a flight that version 2 has saved, or whose check-in was added after it, the day of
         * that: `byDay` has it.
         * A shift through midnight has it on each of its times, also on one whose date it is: without a
         * zone, the date of that one changes with the zone of the phone, and the shift would come apart.
         */
        const val CHECKIN_DAY = "day"

        /**
         * The number of the list it is in: a row of [LIST_TABLE]. Those from before there were others are in the first.
         * A version that starts to fill a column that an older one leaves out takes the next VERSION, also if the table
         * stays as it is: the older one would open the database, and drop what it does not know without a word.
         */
        const val CHECKIN_LIST = "list"

        /** The user's lists. What a day of each is measured by is in `Preferences`, as it was with one list. */
        const val LIST_TABLE = "TimeList"
        const val LIST_ID = "id"

        /** NULL while there has only been one: see [TimeList.name]. */
        const val LIST_NAME = "name"

        // As version 1 had it. What came later is in onUpgrade().
        private const val CREATE_CHECKIN = "CREATE TABLE $CHECKIN_TABLE" +
            "(" +
            "$CHECKIN_ID INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "$CHECKIN_DATETIME INTEGER NOT NULL " +
            ");"

        private const val TAG = "DatabaseHelper"
    }
}
