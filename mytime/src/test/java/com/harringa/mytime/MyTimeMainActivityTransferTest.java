package com.harringa.mytime;

import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.ListAdapter;
import android.widget.ListView;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Export and import, from the menu to the message, with the system's file picker acted out. */
@RunWith(RobolectricTestRunner.class)
public class MyTimeMainActivityTransferTest {

    private static final Uri DOCUMENT = Uri.parse("content://com.example.documents/document/7");

    private static final String HEADER = "mytime-check-ins-v1\r\n";

    private static final LocalDateTime NINE_AM = LocalDateTime.of(2026, 1, 5, 9, 0);
    private static final LocalDateTime FIVE_PM = LocalDateTime.of(2026, 1, 5, 17, 0);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    // Five hours behind UTC in winter
    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    private final Context context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;

    @Before
    public void saveTwoCheckIns() {
        provider = CheckInContentProvider.getInstance(context);
        assertTrue(provider.saveCheckIn(NINE_AM));
        assertTrue(provider.saveCheckIn(FIVE_PM));
    }

    // ---- The menu ----

    @Test
    public void menuOffersExportThenImportThenAbout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            scenario.onActivity(activity -> {
                Menu menu = shadowOf(activity).getOptionsMenu();
                assertEquals(3, menu.size());
                assertEquals(R.id.action_export, menu.getItem(0).getItemId());
                assertEquals(R.id.action_import, menu.getItem(1).getItemId());
                assertEquals(R.id.action_about, menu.getItem(2).getItemId());
            });
        }
    }

    @Test
    public void exportAndImportAreAnnouncedByTheirTitles() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            scenario.onActivity(activity -> {
                Menu menu = shadowOf(activity).getOptionsMenu();
                MenuItem export = menu.findItem(R.id.action_export);
                MenuItem importItem = menu.findItem(R.id.action_import);
                // TalkBack reads a menu item's title
                assertEquals("Export check-ins", export.getTitle().toString());
                assertEquals("Import check-ins", importItem.getTitle().toString());
                for (MenuItem item : Arrays.asList(export, importItem)) {
                    assertNull(item.getContentDescription());
                    assertTrue(item.isVisible());
                    assertTrue(item.isEnabled());
                }
            });
        }
    }

    // ---- The pickers ----

    // ACTION_CREATE_DOCUMENT: the user chooses the place and the name, and the app needs no
    // storage permission
    @Test
    public void exportAsksTheSystemForANewCsvDocumentNamedAfterToday() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final LocalDate dayBefore = LocalDate.now();

            final Intent picker = choose(scenario, R.id.action_export).intent;

            assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.getAction());
            assertEquals("text/csv", picker.getType());
            assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
            assertNull(picker.getComponent());
            assertNull(picker.getPackage());
            // Allow for the test running across midnight
            final String name = picker.getStringExtra(Intent.EXTRA_TITLE);
            assertTrue(name, Arrays.asList(
                    "mytime-" + dayBefore + ".csv", "mytime-" + LocalDate.now() + ".csv").contains(name));
            assertTrue(name, name.matches("mytime-\\d{4}-\\d{2}-\\d{2}\\.csv"));
        }
    }

    @Test
    public void importAsksTheSystemForADocumentToOpen() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final Intent picker = choose(scenario, R.id.action_import).intent;

            assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.getAction());
            assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
            assertNull(picker.getComponent());
            assertNull(picker.getPackage());
            // Any file: the picker must not grey out an export that its app does not call CSV
            assertEquals("*/*", picker.getType());
            assertArrayEquals(new String[] {"*/*"}, picker.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
            assertFalse(picker.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));
        }
    }

    @Test
    public void theAppAsksForNoPermission() throws Exception {
        final String[] requested = context.getPackageManager()
                .getPackageInfo(context.getPackageName(), android.content.pm.PackageManager.GET_PERMISSIONS)
                .requestedPermissions;

        for (String permission : requested == null ? new String[0] : requested) {
            assertFalse(permission, permission.contains("STORAGE"));
            assertFalse(permission, permission.contains("MEDIA"));
            assertFalse(permission, permission.contains("MANAGE_DOCUMENTS"));
        }
    }

    // ---- Export ----

    @Test
    public void exportWritesTheCheckInsToTheChosenDocumentAndSaysHowMany() {
        final ByteArrayOutputStream document = new ByteArrayOutputStream();
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, document);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);

            final AlertDialog message = waitForMessage();
            assertEquals("Export check-ins", shadowOf(message).getTitle().toString());
            assertEquals("Exported 2 check-ins", shadowOf(message).getMessage().toString());
            assertEquals(
                    HEADER + "2026-01-05T09:00-05:00\r\n2026-01-05T17:00-05:00\r\n",
                    new String(document.toByteArray(), StandardCharsets.UTF_8));
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void backingOutOfTheExportPickerWritesNothingAndSaysNothing() {
        final ByteArrayOutputStream document = new ByteArrayOutputStream();
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, document);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(scenario, R.id.action_export);
            forgetTheList(scenario);

            returnFromPicker(scenario, picker, null);

            // Loaded after anything the result would have started
            waitForListRows(scenario, 1);
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            assertEquals(0, document.size());
        }
    }

    @Test
    public void anExportThatFailsSaysNotToRelyOnTheFile() {
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream() {
            @Override
            public void close() throws java.io.IOException {
                throw new java.io.IOException("the upload failed");
            }
        });
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);

            final AlertDialog message = waitForMessage();
            assertEquals("Export check-ins", shadowOf(message).getTitle().toString());
            assertEquals(
                    "The check-ins could not be written to the file. The file may be empty or incomplete, so do"
                            + " not rely on it. Export again.",
                    shadowOf(message).getMessage().toString());
        }
    }

    // ---- Import ----

    @Test
    public void importAddsTheNewCheckInsListsThemAndSaysHowMany() {
        registerFile(HEADER + "2026-01-05T09:00-05:00\r\n2026-01-06T09:00-05:00\r\n2026-01-07T09:00-05:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            final AlertDialog message = waitForMessage();
            assertEquals("Import check-ins", shadowOf(message).getTitle().toString());
            assertEquals("Imported 2 check-ins, skipped 1 duplicate", shadowOf(message).getMessage().toString());
            assertEquals(
                    Arrays.asList(NINE_AM.plusDays(2), NINE_AM.plusDays(1), FIVE_PM, NINE_AM),
                    provider.getAll());
            // The list shows the two new days without the user having to do anything
            waitForListRows(scenario, 3);
        }
    }

    // A file on a network drive can take a while to arrive. The list was loaded again long
    // before, on the way back from the picker, and has to be loaded once more.
    @Test
    public void theListShowsAnImportThatFinishesLongAfterTheUserIsBack() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, HEADER + "2026-01-06T09:00-05:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(scenario, R.id.action_import);
            forgetTheList(scenario);
            returnFromPicker(scenario, picker, DOCUMENT);
            waitForListRows(scenario, 1);

            fileIsThere.countDown();

            waitForMessage();
            waitForListRows(scenario, 2);
        } finally {
            fileIsThere.countDown();
        }
    }

    // Nor does a slow file hold up the database: a check-in made while it is being read is
    // saved and listed at once
    @Test
    public void aCheckInDoesNotWaitForAFileThatIsStillBeingRead() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, HEADER + "2026-01-06T09:00-05:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            waitForListRows(scenario, 1);

            scenario.onActivity(activity -> activity.findViewById(R.id.checkIn).performClick());

            waitUntil("the check-in to be saved", () -> provider.getAll().size() == 3);
            waitForListRows(scenario, 2);
            assertNull(ShadowAlertDialog.getLatestAlertDialog());

            // And the import still goes in when its file arrives
            fileIsThere.countDown();
            assertEquals(
                    "Imported 1 check-in, skipped 0 duplicates",
                    shadowOf(waitForMessage()).getMessage().toString());
            assertEquals(4, provider.getAll().size());
        } finally {
            fileIsThere.countDown();
        }
    }

    @Test
    public void backingOutOfTheImportPickerChangesNothingAndSaysNothing() {
        registerFile(HEADER + "2026-01-06T09:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(scenario, R.id.action_import);
            forgetTheList(scenario);

            returnFromPicker(scenario, picker, null);

            // Loaded after anything the result would have started
            waitForListRows(scenario, 1);
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void aFileWithALineThatIsNotACheckInChangesNothingAndNamesTheLine() {
        registerFile(HEADER + "2026-01-06T09:00\r\n2026-01-06T17:00\r\nlunch\r\n2026-01-07T09:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            final AlertDialog message = waitForMessage();
            assertEquals("Import check-ins", shadowOf(message).getTitle().toString());
            assertEquals(
                    "Line 4 is not a check-in time: lunch. A check-in time looks like 2026-01-05T09:00-05:00."
                            + " Nothing was imported, and your check-ins are unchanged.",
                    shadowOf(message).getMessage().toString());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void aFileThatIsNotAnExportChangesNothingAndSaysSo() {
        registerFile("Date,Hours\r\n2026-01-06,8\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            assertEquals(
                    "This is not a file exported from My Time. Line 1 should read mytime-check-ins-v1."
                            + " Nothing was imported, and your check-ins are unchanged.",
                    shadowOf(waitForMessage()).getMessage().toString());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void anEmptyFileChangesNothingAndSaysSo() {
        registerFile("");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            assertEquals(
                    "The file is empty. Nothing was imported, and your check-ins are unchanged.",
                    shadowOf(waitForMessage()).getMessage().toString());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    // On a tablet the picker is a window over the app, which is paused under it, not stopped
    @Test
    public void aPickerThatDoesNotStopTheAppWorksTheSame() {
        registerFile(HEADER + "2026-01-06T09:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(scenario, R.id.action_import);
            scenario.moveToState(Lifecycle.State.STARTED);
            deliver(scenario, picker, DOCUMENT);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertEquals(
                    "Imported 1 check-in, skipped 0 duplicates",
                    shadowOf(waitForMessage()).getMessage().toString());
        }
    }

    // ---- The message ----

    @Test
    public void theMessageGoesAwayWithOk() {
        registerFile(HEADER);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            final AlertDialog message = waitForMessage();
            assertEquals(
                    "The file has no check-ins in it, so there was nothing to import.",
                    shadowOf(message).getMessage().toString());

            scenario.onActivity(activity -> message.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            shadowOf(Looper.getMainLooper()).idle();

            assertFalse(message.isShowing());
            // And stays away
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        }
    }

    // Rotating the phone must not make the message unread
    @Test
    public void theMessageIsStillThereAfterTheActivityIsRecreated() {
        registerFile(HEADER + "2026-01-06T09:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            final AlertDialog message = waitForMessage();

            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();

            // The old activity's dialog went with it
            assertFalse(message.isShowing());
            final AlertDialog shownAgain = ShadowAlertDialog.getLatestAlertDialog();
            assertNotSame(message, shownAgain);
            assertTrue(shownAgain.isShowing());
            assertEquals("Import check-ins", shadowOf(shownAgain).getTitle().toString());
            assertEquals("Imported 1 check-in, skipped 0 duplicates", shadowOf(shownAgain).getMessage().toString());

            // However often
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            final AlertDialog shownOnceMore = ShadowAlertDialog.getLatestAlertDialog();
            assertNotSame(shownAgain, shownOnceMore);
            assertFalse(shownAgain.isShowing());
            assertTrue(shownOnceMore.isShowing());

            // Until the user has read it
            scenario.onActivity(activity -> shownOnceMore.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        }
    }

    @Test
    public void aLaterMessageTakesThePlaceOfOneStillShowing() {
        final ByteArrayOutputStream document = new ByteArrayOutputStream();
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, document);
        registerFile(HEADER + "2026-01-06T09:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            final AlertDialog first = waitForMessage();

            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);
            waitUntil("the second message", () -> ShadowAlertDialog.getLatestAlertDialog() != first);

            assertFalse(first.isShowing());
            final AlertDialog second = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(second.isShowing());
            assertEquals("Exported 3 check-ins", shadowOf(second).getMessage().toString());
            // Dismissing the second does not bring the first back
            scenario.onActivity(activity -> second.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        }
    }

    // A dialog reports that it has gone a moment after it went. By then the next outcome may
    // have arrived, and be the one that is waiting to be read.
    @Test
    public void aMessageDismissedJustAsTheNextArrivesDoesNotTakeTheNextWithIt() {
        registerFile(HEADER + "2026-01-06T09:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            final AlertDialog first = waitForMessage();

            // Both before the main thread gets to anything else
            scenario.onActivity(activity -> {
                first.dismiss();
                new ViewModelProvider(activity).get(TransferOutcomes.class).getUnseen()
                        .setValue(new TransferOutcome.Exported(3));
            });
            shadowOf(Looper.getMainLooper()).idle();

            final AlertDialog second = ShadowAlertDialog.getLatestAlertDialog();
            assertNotSame(first, second);
            assertTrue(second.isShowing());
            assertEquals("Exported 3 check-ins", shadowOf(second).getMessage().toString());
            // Still unread, and still the activity's to close
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(second.isShowing());
            final AlertDialog shownAgain = ShadowAlertDialog.getLatestAlertDialog();
            assertNotSame(second, shownAgain);
            assertTrue(shownAgain.isShowing());
            assertEquals("Exported 3 check-ins", shadowOf(shownAgain).getMessage().toString());
        }
    }

    // ---- Recreation while the picker is open, or while the file is read ----

    // Rotating the phone with the picker open: the file comes back to a new activity
    @Test
    public void aFileChosenWhileTheActivityWasRecreatedIsStillImported() {
        registerFile(HEADER + "2026-01-06T09:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(scenario, R.id.action_import);
            scenario.moveToState(Lifecycle.State.CREATED);

            scenario.recreate();
            deliver(scenario, picker, DOCUMENT);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertEquals(
                    "Imported 1 check-in, skipped 0 duplicates",
                    shadowOf(waitForMessage()).getMessage().toString());
            assertEquals(Arrays.asList(NINE_AM.plusDays(1), FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void anImportStillRunningWhenTheActivityIsRecreatedTellsTheNewOne() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, HEADER + "2026-01-06T09:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final AtomicReference<Activity> first = new AtomicReference<>();
            scenario.onActivity(first::set);
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            scenario.recreate();
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            fileIsThere.countDown();

            final AlertDialog message = waitForMessage();
            assertEquals("Imported 1 check-in, skipped 0 duplicates", shadowOf(message).getMessage().toString());
            scenario.onActivity(activity -> assertNotSame(first.get(), activity));
            assertTrue(first.get().isDestroyed());
            waitForListRows(scenario, 2);
        } finally {
            fileIsThere.countDown();
        }
    }

    // An import belongs to the process, like a check-in: the user chose the file, and its
    // document was opened as soon as they did, so it goes in even if they close the app while
    // it is still being read.
    @Test
    public void anImportStillBeingReadWhenTheActivityIsClosedIsFinished() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, HEADER + "2026-01-06T09:00-05:00\r\n");
        try {
            try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            }

            fileIsThere.countDown();

            waitUntil("the import to finish", () -> provider.getAll().size() == 3);
            assertEquals(Arrays.asList(NINE_AM.plusDays(1), FIVE_PM, NINE_AM), provider.getAll());
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
        } finally {
            fileIsThere.countDown();
        }
    }

    // Back pressed, the activity not yet destroyed: nobody is there to read a message
    @Test
    public void anImportThatFinishesWhileTheActivityIsClosingShowsNoMessage() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, HEADER + "2026-01-06T09:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            scenario.onActivity(Activity::finish);
            fileIsThere.countDown();

            waitUntil("the import to finish", () -> provider.getAll().size() == 3);
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
        } finally {
            fileIsThere.countDown();
        }
    }

    // ---- A device without a file picker ----

    @Test
    public void exportOnADeviceWithoutAFilePickerSaysSo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            shadowOf((Application) context).checkActivities(true);

            scenario.onActivity(activity -> assertTrue(shadowOf(activity).clickMenuItem(R.id.action_export)));

            final AlertDialog message = waitForMessage();
            assertEquals("Export check-ins", shadowOf(message).getTitle().toString());
            assertEquals("This device has no app for choosing a file.", shadowOf(message).getMessage().toString());
        }
    }

    @Test
    public void importOnADeviceWithoutAFilePickerSaysSo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            shadowOf((Application) context).checkActivities(true);

            scenario.onActivity(activity -> assertTrue(shadowOf(activity).clickMenuItem(R.id.action_import)));

            final AlertDialog message = waitForMessage();
            assertEquals("Import check-ins", shadowOf(message).getTitle().toString());
            assertEquals("This device has no app for choosing a file.", shadowOf(message).getMessage().toString());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    /** Chooses an item from the menu, and returns the request it opened the file picker with. */
    static ShadowActivity.IntentForResult choose(ActivityScenario<MyTimeMainActivity> scenario, int menuItem) {
        final AtomicReference<ShadowActivity.IntentForResult> picker = new AtomicReference<>();
        scenario.onActivity(activity -> {
            assertTrue(shadowOf(activity).clickMenuItem(menuItem));
            picker.set(shadowOf(activity).getNextStartedActivityForResult());
            assertNotNull("no picker was opened", picker.get());
            assertNull("more than one was opened", shadowOf(activity).getNextStartedActivityForResult());
        });
        return picker.get();
    }

    /**
     * Brings the user back from the file picker with {@code document}, or without one if they
     * backed out. As on a phone: the picker covered the activity, which starts again, is given
     * the result, and resumes.
     */
    static void returnFromPicker(
            ActivityScenario<MyTimeMainActivity> scenario, ShadowActivity.IntentForResult picker, Uri document) {
        scenario.moveToState(Lifecycle.State.CREATED);
        deliver(scenario, picker, document);
        scenario.moveToState(Lifecycle.State.RESUMED);
    }

    /** Gives the activity the picker's result, which it takes in once it has started. */
    static void deliver(
            ActivityScenario<MyTimeMainActivity> scenario, ShadowActivity.IntentForResult picker, Uri document) {
        scenario.onActivity(activity -> shadowOf(activity).callOnActivityResult(
                picker.requestCode,
                document == null ? Activity.RESULT_CANCELED : Activity.RESULT_OK,
                document == null ? null : new Intent().setData(document)));
    }

    /** Waits for the message about an export or import, and returns its dialog. */
    static AlertDialog waitForMessage() {
        waitUntil("the message about the export or import", () -> {
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            return dialog != null && dialog.isShowing();
        });
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    /** Empties the list, so that the test can wait for the next time it is loaded. */
    private static void forgetTheList(ActivityScenario<MyTimeMainActivity> scenario) {
        scenario.onActivity(activity -> ((ListView) activity.findViewById(R.id.checkInListView)).setAdapter(null));
    }

    private void registerFile(String file) {
        shadowOf(context.getContentResolver())
                .registerInputStream(DOCUMENT, new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8)));
    }

    /** A file whose first byte is only read once {@code ready} is counted down. */
    private void registerFileThatWaitsFor(CountDownLatch ready, String file) {
        shadowOf(context.getContentResolver()).registerInputStream(
                DOCUMENT,
                new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8)) {
                    @Override
                    public synchronized int read() {
                        await();
                        return super.read();
                    }

                    @Override
                    public synchronized int read(byte[] buffer, int offset, int length) {
                        await();
                        return super.read(buffer, offset, length);
                    }

                    private void await() {
                        try {
                            ready.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(e);
                        }
                    }
                });
    }

    private static void waitForListRows(ActivityScenario<MyTimeMainActivity> scenario, int rows) {
        waitUntil("the list to show " + rows + " row(s)", () -> {
            AtomicInteger count = new AtomicInteger();
            scenario.onActivity(activity -> {
                ListAdapter adapter = ((ListView) activity.findViewById(R.id.checkInListView)).getAdapter();
                count.set(adapter == null ? -1 : adapter.getCount());
            });
            return count.get() == rows;
        });
    }
}
