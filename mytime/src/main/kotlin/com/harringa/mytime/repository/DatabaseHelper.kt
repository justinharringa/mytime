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
        db.execSQL(CREATE_CHECKIN)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        Log.d(TAG, "Prepping database upgrade")
    }

    companion object {
        const val VERSION = 1
        const val DATABASE_NAME = "myTime.db"
        const val CHECKIN_TABLE = "CheckIn"

        const val CHECKIN_ID = "id"
        const val CHECKIN_DATETIME = "dateTime"

        private const val CREATE_CHECKIN = "CREATE TABLE $CHECKIN_TABLE" +
            "(" +
            "$CHECKIN_ID INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "$CHECKIN_DATETIME INTEGER NOT NULL " +
            ");"

        private const val TAG = "DatabaseHelper"
    }
}
