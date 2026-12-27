package com.harringa.mytime;

import static com.harringa.mytime.MyTimeMainActivityTransferTest.waitForMessage;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static com.harringa.mytime.testing.Waits.waitUntilWithTheClockStill;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.DatabaseHelper;
import com.harringa.mytime.testing.Message;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.transfer.TransferOutcomes;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLog;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Duration;

/** The first start after an update from 1.5.0. What becomes of the database is in DatabaseUpgradeTest. */
@RunWith(RobolectricTestRunner.class)
public class MyTimeMainActivityUpgradeTest {

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    @Rule
    public final Screen screen = new Screen();

    private final Context context = ApplicationProvider.getApplicationContext();
    private File database;

    @Before
    public void installTheDatabaseOfVersion150() throws IOException {
        database = context.getDatabasePath(DatabaseHelper.DATABASE_NAME);
        assertTrue(database.getParentFile().isDirectory() || database.getParentFile().mkdirs());
        try (InputStream file = getClass().getResourceAsStream("/databases/myTime-1.5.0.db")) {
            Files.write(database.toPath(), file.readAllBytes());
        }
    }

    // On a full disk, say. Version 1.5.0 only had to read the database then, and still showed the list:
    // whoever has no list now must not think that the check-ins are gone, and take the app off the phone.
    @Test
    public void anUpgradeThatFailsIsToldAndIsTriedAgainTheNextTime() {
        // One of the new columns is there already, so it cannot be added
        execute("ALTER TABLE CheckIn ADD COLUMN list INTEGER NOT NULL DEFAULT 1");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final Message message = waitForMessage(screen);
            assertEquals("Check-ins not opened", message.title().text());
            assertEquals(
                    "Your check-ins could not be opened. The phone may be out of space: free some up, then open My Time"
                            + " again. Do not uninstall My Time or clear its storage, as that deletes your check-ins.",
                    message.text());
            assertFalse(screen.checkInButton().isEnabled());

            // As the message says, without a tap on OK
            execute("ALTER TABLE CheckIn DROP COLUMN list");
            leaveAndComeBack(scenario);

            waitUntilWithTheClockStill("the list", () -> screen.rowCount() > 0 && !message.isShowing());
            waitUntilWithTheClockStill("the button", () -> screen.checkInButton().isEnabled());

            // The tap was for the message's OK
            screen.checkInButton().click();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        }
        assertEquals(74, CheckInContentProvider.getInstance(context).getAllSaved().size());
    }

    @Test
    public void anUpgradeThatFailsAgainIsToldAgainButNotTwice() {
        execute("ALTER TABLE CheckIn ADD COLUMN list INTEGER NOT NULL DEFAULT 1");
        final TransferOutcomes outcomes = TransferOutcomes.of(ApplicationProvider.getApplicationContext());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final Message message = waitForMessage(screen);
            leaveAndComeBack(scenario);
            waitUntil("it to be tried again", () -> failures() == 2);
            assertEquals(1, outcomes.getUnseen().getValue().size());

            message.ok();
            leaveAndComeBack(scenario);
            assertEquals("Check-ins not opened", waitForMessage(screen).title().text());
        }
    }

    private static long failures() {
        return ShadowLog.getLogsForTag("MyTimeMainActivity").stream()
                .filter(item -> item.msg.equals("Could not read the check-ins"))
                .count();
    }

    private static void leaveAndComeBack(ActivityScenario<MyTimeMainActivity> scenario) {
        scenario.moveToState(Lifecycle.State.CREATED);
        scenario.moveToState(Lifecycle.State.RESUMED);
    }

    private void execute(String sql) {
        try (SQLiteDatabase opened = SQLiteDatabase.openDatabase(database.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            opened.execSQL(sql);
        }
    }
}
