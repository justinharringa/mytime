package com.harringa.mytime.repository;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.TimeZoneRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Opens the database of someone who updates the app from 1.5.0, whose table is that of every version
 * before it.
 *
 * <p>{@code databases/myTime-1.5.0.db} was made by the code of the v1.5.0 tag, and must never be made
 * again with a later one. {@code myTime-1.5.0.csv} is what that code read in it: a row and its
 * moment in milliseconds on each line. It has the nights the clocks change, two check-ins at one
 * moment, some with seconds, one from before 1970, a shift through midnight, a day that is missing a time,
 * and rows that were deleted, the newest among them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
public class DatabaseUpgradeTest {

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    private final Context context = ApplicationProvider.getApplicationContext();
    private File database;

    @Before
    public void installTheDatabaseOfVersion150() throws IOException {
        database = context.getDatabasePath(DatabaseHelper.DATABASE_NAME);
        assertTrue(database.getParentFile().isDirectory() || database.getParentFile().mkdirs());
        Files.write(database.toPath(), resource("myTime-1.5.0.db"));
        assertEquals(1, versionOfTheFile());
    }

    @Test
    public void everyCheckInIsThereAsItWas() throws IOException {
        final List<SavedCheckIn> before = rowsOfVersion150();
        assertEquals(74, before.size());

        final List<SavedCheckIn> after = new ArrayList<>(open().getAllSaved());

        // The same rows and moments, and no zone, which nobody knows
        after.sort(Comparator.comparing(SavedCheckIn::getId));
        assertEquals(before, after);
        restart();
        assertEquals(DatabaseHelper.VERSION, versionOfTheFile());
        assertEquals(74, open().getAllSaved().size());
    }

    // Also where the phone is somewhere else by then
    @Test
    public void theyAreShownInThePhonesZoneAsBefore() {
        final CheckInContentProvider provider = open();
        assertTrue(provider.getAll().contains(LocalDateTime.of(2026, 12, 1, 8, 58)));

        timeZone.moveTo("Europe/London");

        assertTrue(provider.getAll().contains(LocalDateTime.of(2026, 12, 1, 13, 58)));
    }

    @Test
    public void oneMoreIsSavedWithItsZoneInANewRow() {
        final CheckInContentProvider provider = open();
        final LocalDateTime now = LocalDate.now().plusDays(1).atTime(9, 0);

        assertTrue(CheckIns.save(provider, now));

        final SavedCheckIn saved = provider.getAllSaved().stream()
                .max(Comparator.comparing(SavedCheckIn::getId)).get();
        // 76 was the newest one, and was deleted: its row is not given out again
        assertEquals(77, saved.getId());
        assertEquals("America/New_York", saved.getZone());
        assertEquals(75, provider.getAllSaved().size());
        assertFalse(CheckIns.save(provider, now));
    }

    @Test
    public void anOldOneIsStillADuplicateAndCanBeDeleted() {
        final CheckInContentProvider provider = open();
        assertFalse(CheckIns.save(provider, LocalDateTime.of(2026, 12, 1, 8, 58)));
        final SavedCheckIn newest = provider.getAllSaved().get(0);

        assertTrue(provider.deleteCheckIn(newest.getId()));

        assertEquals(73, provider.getAllSaved().size());
    }

    // What is not known of the old ones stays empty, and all are in the first list
    @Test
    public void theNewColumnsSayNothingOfTheOldOnes() {
        open().getAllSaved();
        restart();
        try (SQLiteDatabase opened = SQLiteDatabase.openDatabase(database.getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor cursor = opened.rawQuery("SELECT DISTINCT zone, day, list FROM CheckIn", null)) {
            assertEquals(1, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertNull(cursor.getString(0));
            assertNull(cursor.getString(1));
            assertEquals(1, cursor.getInt(2));
        }
    }

    // Somebody who installs the app today has the same table as somebody who updates it
    @Test
    public void aNewDatabaseHasTheSameTable() {
        open().getAllSaved();
        restart();
        final String upgraded = tableOfTheFile();
        assertTrue(context.deleteDatabase(DatabaseHelper.DATABASE_NAME));

        assertEquals(0, open().getAllSaved().size());

        restart();
        assertEquals(upgraded, tableOfTheFile());
        assertEquals(DatabaseHelper.VERSION, versionOfTheFile());
    }

    // The disk is full, or the app is stopped: the whole upgrade is done, or none of it
    @Test
    public void anUpgradeThatFailsHalfwayChangesNothing() throws IOException {
        // The last of the columns is there already, so adding it fails after the others were added
        try (SQLiteDatabase opened = SQLiteDatabase.openDatabase(database.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            opened.execSQL("ALTER TABLE CheckIn ADD COLUMN list INTEGER NOT NULL DEFAULT 1");
        }
        final String before = tableOfTheFile();

        assertThrows(SQLiteException.class, () -> open().getAllSaved());

        restart();
        assertEquals(1, versionOfTheFile());
        assertEquals(before, tableOfTheFile());
        try (SQLiteDatabase opened = SQLiteDatabase.openDatabase(database.getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor cursor = opened.rawQuery("SELECT id, dateTime FROM CheckIn ORDER BY id", null)) {
            final List<SavedCheckIn> rows = new ArrayList<>();
            while (cursor.moveToNext()) {
                rows.add(new SavedCheckIn(cursor.getLong(0), Instant.ofEpochMilli(cursor.getLong(1)), null));
            }
            assertEquals(rowsOfVersion150(), rows);
        }
    }

    // Version 1.5.0 has no onDowngrade() either, so this is what it does with a database of this version
    @Test
    public void anOlderVersionOfTheAppLeavesTheDatabaseAsItIs() throws IOException {
        assertTrue(CheckIns.save(open(), LocalDate.now().atTime(9, 0)));
        restart();
        final byte[] before = Files.readAllBytes(database.toPath());

        try (SQLiteOpenHelper older = new SQLiteOpenHelper(context, DatabaseHelper.DATABASE_NAME, null, 1) {
            @Override
            public void onCreate(SQLiteDatabase db) {
                throw new AssertionError("there is a database");
            }

            @Override
            public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
                throw new AssertionError("it is a newer one");
            }
        }) {
            assertThrows(SQLiteException.class, older::getWritableDatabase);
        }

        assertArrayEquals(before, Files.readAllBytes(database.toPath()));
        assertEquals(75, open().getAllSaved().size());
    }

    // myTime-1.6.0.db was made by the code of the v1.6.0 tag. It has check-ins with and without a time zone, a flight, a shift
    // through midnight, two at one moment, a day that is missing a time, and rows that were deleted.
    @Test
    public void theDatabaseOfVersion160GetsOneListWithAllThereIs() throws IOException {
        Files.write(database.toPath(), resource("myTime-1.6.0.db"));
        assertEquals(2, versionOfTheFile());
        final String table = tableOfTheFile();

        final CheckInContentProvider provider = open();

        assertEquals(List.of(new TimeList(TimeList.FIRST, null)), provider.getLists());
        final List<SavedCheckIn> after = new ArrayList<>(provider.getAllSaved());
        after.sort(Comparator.comparing(SavedCheckIn::getId));
        assertEquals(rowsOf("myTime-1.6.0.csv"), after);
        assertEquals(26, provider.countIn(TimeList.FIRST));
        restart();
        assertEquals(DatabaseHelper.VERSION, versionOfTheFile());
        // No check-in was touched
        assertEquals(table, tableOfTheFile());
    }

    // As the versions between have left it, with a shift through midnight in it
    @Test
    public void aDatabaseOfVersion3GetsTheLists() {
        final CheckInContentProvider provider = open();
        final LocalDate day = LocalDate.now().minusDays(1);
        assertNotNull(provider.saveNew(TimeList.FIRST, day.plusDays(1).atTime(2, 0).atZone(ZoneId.systemDefault()), ZonedDateTime.now(), day));
        final List<SavedCheckIn> before = provider.getAllSaved();
        restart();
        final String table = tableOfTheFile();
        try (SQLiteDatabase opened = SQLiteDatabase.openDatabase(database.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            opened.execSQL("DROP TABLE TimeList");
            opened.setVersion(3);
        }

        assertEquals(before, open().getAllSaved());

        assertEquals(List.of(new TimeList(TimeList.FIRST, null)), open().getLists());
        restart();
        assertEquals(4, versionOfTheFile());
        assertEquals(table, tableOfTheFile());
    }

    // The same for a later version and this one, which would leave out what it does not know
    @Test
    public void thisVersionLeavesTheDatabaseOfALaterOneAsItIs() throws IOException {
        assertEquals(74, open().getAllSaved().size());
        restart();
        try (SQLiteDatabase opened = SQLiteDatabase.openDatabase(database.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            opened.setVersion(DatabaseHelper.VERSION + 1);
        }
        final byte[] before = Files.readAllBytes(database.toPath());

        assertThrows(SQLiteException.class, () -> open().getAllSaved());

        assertArrayEquals(before, Files.readAllBytes(database.toPath()));
    }

    private CheckInContentProvider open() {
        return CheckInContentProvider.getInstance(context);
    }

    /** As when the app is stopped: what it has written is all in the file. */
    private static void restart() {
        ResetCheckInContentProviderRule.reset();
    }

    private int versionOfTheFile() {
        try (SQLiteDatabase opened = SQLiteDatabase.openDatabase(database.getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
            return opened.getVersion();
        }
    }

    private String tableOfTheFile() {
        try (SQLiteDatabase opened = SQLiteDatabase.openDatabase(database.getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor cursor = opened.rawQuery("SELECT sql FROM sqlite_master WHERE name = 'CheckIn'", null)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getString(0);
        }
    }

    private static List<SavedCheckIn> rowsOfVersion150() throws IOException {
        return rowsOf("myTime-1.5.0.csv");
    }

    private static List<SavedCheckIn> rowsOf(String file) throws IOException {
        final List<SavedCheckIn> rows = new ArrayList<>();
        for (String line : new String(resource(file), StandardCharsets.UTF_8).split("\n")) {
            final String[] row = line.split(",");
            rows.add(new SavedCheckIn(
                    Long.parseLong(row[0]), Instant.ofEpochMilli(Long.parseLong(row[1])), row.length > 2 ? row[2] : null));
        }
        return rows;
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream resource = DatabaseUpgradeTest.class.getResourceAsStream("/databases/" + name)) {
            assertNotNull(name, resource);
            return resource.readAllBytes();
        }
    }
}
