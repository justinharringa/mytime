package com.harringa.mytime.testing;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import com.harringa.mytime.repository.DatabaseHelper;

import java.lang.reflect.Field;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;

import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.CoroutineDispatcher;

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

    /** Ends {@link #refuseToSaveAnything}. */
    public static void saveAgain(Context context) {
        execute(context, "DROP TRIGGER refuse");
    }

    /** Makes the database fail to delete any check-in from now on. The database must exist already. */
    public static void refuseToDelete(Context context) {
        execute(context, "CREATE TRIGGER refuseDelete BEFORE DELETE ON " + DatabaseHelper.CHECKIN_TABLE
                + " BEGIN SELECT RAISE(ABORT, 'refused by the test'); END");
    }

    /**
     * Makes every check-in older. The tests set the clock forward by going to another time zone, where
     * a check-in is later by the clock as well: with this it is as if the time had passed.
     */
    public static void makeOlder(Context context, Duration by) {
        execute(context, "UPDATE " + DatabaseHelper.CHECKIN_TABLE + " SET " + DatabaseHelper.CHECKIN_DATETIME
                + " = " + DatabaseHelper.CHECKIN_DATETIME + " - " + by.toMillis());
    }

    /** Makes every check-in one without a time zone, if there are any. */
    public static void forgetTheZones(Context context) {
        if (context.getDatabasePath(DatabaseHelper.DATABASE_NAME).exists()) {
            execute(context, "UPDATE " + DatabaseHelper.CHECKIN_TABLE + " SET " + DatabaseHelper.CHECKIN_ZONE + " = NULL");
        }
    }

    /** Makes the database fail to change any check-in from now on. The database must exist already. */
    public static void refuseToChange(Context context) {
        execute(context, "CREATE TRIGGER refuseChange BEFORE UPDATE ON " + DatabaseHelper.CHECKIN_TABLE
                + " BEGIN SELECT RAISE(ABORT, 'refused by the test'); END");
    }

    /** Makes the database fail to save a new list from now on. The database must exist already. */
    public static void refuseLists(Context context) {
        execute(context, "CREATE TRIGGER refuseList BEFORE INSERT ON " + DatabaseHelper.LIST_TABLE
                + " BEGIN SELECT RAISE(ABORT, 'refused by the test'); END");
    }

    /** Makes every read and write of the check-ins fail from now on. The database must exist already. */
    public static void loseTheCheckIns(Context context) {
        execute(context, "DROP TABLE " + DatabaseHelper.CHECKIN_TABLE);
    }

    /**
     * Keeps every save waiting from now on, as a slow disk would, until the returned hold is
     * closed. SQLite gives up on a save that has waited for 2.5 seconds, so close it soon. The
     * database must exist already.
     */
    public static Hold holdUpSaves(Context context) {
        final SQLiteDatabase database = SQLiteDatabase.openDatabase(
                context.getDatabasePath(DatabaseHelper.DATABASE_NAME).getPath(),
                null,
                SQLiteDatabase.OPEN_READWRITE);
        // Takes the lock a save needs, and writes nothing
        database.beginTransaction();
        return () -> {
            database.endTransaction();
            database.close();
        };
    }

    /** What {@link #holdUpSaves} gives: saves wait until it is closed. */
    public interface Hold extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * Gives the app's one database thread something to do that does not end until the latch
     * this returns is counted down.
     */
    public static CountDownLatch occupyTheDatabaseThread() throws Exception {
        final CountDownLatch occupied = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        nextOnTheDatabaseThread(() -> {
            occupied.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        occupied.await();
        return release;
    }

    /**
     * Does this on the app's one database thread, after what that has to do already. The dispatcher is
     * found by its name in MyTimeMainActivity.kt.
     */
    public static void nextOnTheDatabaseThread(Runnable work) throws Exception {
        final Field field = Class.forName("com.harringa.mytime.MyTimeMainActivityKt")
                .getDeclaredField("databaseDispatcher");
        field.setAccessible(true);
        ((CoroutineDispatcher) field.get(null)).dispatch(EmptyCoroutineContext.INSTANCE, work);
    }

    private static void addTrigger(Context context, String when) {
        execute(context, "CREATE TRIGGER refuse BEFORE INSERT ON " + DatabaseHelper.CHECKIN_TABLE + " " + when
                + " BEGIN SELECT RAISE(ABORT, 'refused by the test'); END");
    }

    private static void execute(Context context, String sql) {
        // Through a connection of its own. The app's connection sees the trigger all the same.
        try (SQLiteDatabase database = SQLiteDatabase.openDatabase(
                context.getDatabasePath(DatabaseHelper.DATABASE_NAME).getPath(),
                null,
                SQLiteDatabase.OPEN_READWRITE)) {
            database.execSQL(sql);
        }
    }
}
