package com.harringa.mytime.testing;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import com.harringa.mytime.repository.DatabaseHelper;

import java.time.Instant;

/** Ways to make the check-in database misbehave. */
public final class Databases {

    private Databases() {
    }

    /**
     * Makes the database fail to save a check-in at {@code checkIn} from now on, as a full disk
     * would, and leaves it working otherwise. The database must exist already.
     */
    public static void refuseToSave(Context context, Instant checkIn) {
        addTrigger(context, "WHEN NEW." + DatabaseHelper.CHECKIN_DATETIME + " = " + checkIn.toEpochMilli());
    }

    /** Makes the database fail to save any check-in from now on. The database must exist already. */
    public static void refuseToSaveAnything(Context context) {
        addTrigger(context, "");
    }

    private static void addTrigger(Context context, String when) {
        // Through a connection of its own. The app's connection sees the trigger all the same.
        try (SQLiteDatabase database = SQLiteDatabase.openDatabase(
                context.getDatabasePath(DatabaseHelper.DATABASE_NAME).getPath(),
                null,
                SQLiteDatabase.OPEN_READWRITE)) {
            database.execSQL("CREATE TRIGGER refuse BEFORE INSERT ON " + DatabaseHelper.CHECKIN_TABLE + " " + when
                    + " BEGIN SELECT RAISE(ABORT, 'refused by the test'); END");
        }
    }
}
