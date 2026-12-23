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
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.ListAdapter;
import android.widget.ListView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.Documents;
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
import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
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
            // An earlier export can be picked to replace, whichever of its names for a .csv
            // file the provider gives it
            assertArrayEquals(new String[] {"text/csv", "text/comma-separated-values"},
                    picker.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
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
        final ByteArrayOutputStream document = Documents.writable(context, DOCUMENT);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);

            final AlertDialog message = waitForMessage();
            assertEquals("Export check-ins", shadowOf(message).getTitle().toString());
            assertEquals("Exported 2 check-ins", shadowOf(message).getMessage().toString());
            assertEquals(
                    export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00"),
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

    // The export reads its file back. Here what comes back has a line of an older file
    // behind it.
    @Test
    public void anExportThatCouldNotBeImportedAgainSaysNotToRelyOnTheFile() {
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(
                DOCUMENT,
                () -> new ByteArrayInputStream(
                        (export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00") + "2020-01-01T09:00-05:00\r\n")
                                .getBytes(StandardCharsets.UTF_8)));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);

            final AlertDialog message = waitForMessage();
            assertEquals("Export check-ins", shadowOf(message).getTitle().toString());
            assertEquals(
                    "The check-ins were written to the file, but My Time could not import that file again, so do"
                            + " not rely on it. Line 5 comes after the last line of the export. A file can hold"
                            + " one export only.",
                    shadowOf(message).getMessage().toString());
        }
    }

    // And here, half of it: as a cloud drive that is still uploading gives it back
    @Test
    public void anExportThatWasNotThereYetWhenReadBackSaysSo() {
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(
                DOCUMENT,
                () -> new ByteArrayInputStream((HEADER + "2026-01-05T09:00-05:00\r\n").getBytes(StandardCharsets.UTF_8)));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);

            assertEquals(
                    "Exported 2 check-ins, but read back just now, the file did not hold them all yet. If the file"
                            + " is on a cloud drive, it may still be uploading. If it is not, do not rely on it.",
                    shadowOf(waitForMessage()).getMessage().toString());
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
        registerFile(export("2026-01-05T09:00-05:00", "2026-01-06T09:00-05:00", "2026-01-07T09:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            final AlertDialog message = waitForMessage();
            assertEquals("Import check-ins", shadowOf(message).getTitle().toString());
            assertEquals("Imported 2 check-ins and skipped 1 that was saved already", shadowOf(message).getMessage().toString());
            assertEquals(
                    Arrays.asList(NINE_AM.plusDays(2), NINE_AM.plusDays(1), FIVE_PM, NINE_AM),
                    provider.getAll());
            // The list shows the two new days without the user having to do anything
            waitForListRows(scenario, 3);
        }
    }

    // The two saved check-ins exported before, imported back: the user is told that nothing
    // was missing, not "Imported 0 check-ins"
    @Test
    public void importOfCheckInsThatAreAllSavedSaysNothingWasAdded() {
        registerFile(export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            final AlertDialog message = waitForMessage();
            assertEquals("Import check-ins", shadowOf(message).getTitle().toString());
            assertEquals(
                    "All 2 check-ins in the file are saved already, so nothing was added.",
                    shadowOf(message).getMessage().toString());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    // A file on a network drive can take a while to arrive. The list was loaded again long
    // before, on the way back from the picker, and has to be loaded once more.
    @Test
    public void theListShowsAnImportThatFinishesLongAfterTheUserIsBack() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, export("2026-01-06T09:00-05:00"));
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
        registerFileThatWaitsFor(fileIsThere, export("2026-01-06T09:00-05:00"));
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
                    "Imported 1 check-in",
                    shadowOf(waitForMessage()).getMessage().toString());
            assertEquals(4, provider.getAll().size());
        } finally {
            fileIsThere.countDown();
        }
    }

    @Test
    public void backingOutOfTheImportPickerChangesNothingAndSaysNothing() {
        registerFile(export("2026-01-06T09:00"));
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

    // An upload that stopped half way leaves a file that reads well, line by line
    @Test
    public void aFileThatWasCutShortChangesNothingAndSaysSo() {
        registerFile(HEADER + "2026-01-06T09:00-05:00\r\n2026-01-06T17:00-05:00\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            assertEquals(
                    "The file stops after line 3, before the last line of an export, so part of it is missing."
                            + " Nothing was imported, and your check-ins are unchanged.",
                    shadowOf(waitForMessage()).getMessage().toString());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    // Cut in the middle of a line, the file still says it was cut short, not that the
    // line is wrong
    @Test
    public void aFileCutInTheMiddleOfALineChangesNothingAndSaysItWasCutShort() {
        registerFile(HEADER + "2026-12-21T00:02-08:00\r\n2026-12-21T12:02-08:00\r\n2026-12-21T14");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            assertEquals(
                    "The file stops after line 3, before the last line of an export, so part of it is missing."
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
        registerFile(export("2026-01-06T09:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(scenario, R.id.action_import);
            scenario.moveToState(Lifecycle.State.STARTED);
            deliver(scenario, picker, DOCUMENT);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertEquals(
                    "Imported 1 check-in",
                    shadowOf(waitForMessage()).getMessage().toString());
        }
    }

    // ---- The message ----

    @Test
    public void theMessageGoesAwayWithOk() {
        registerFile(export());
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

    // The message opens when the export or import ends, wherever the user's finger is then.
    // Only OK, or Back, says that it has been read.
    @Test
    public void aTapBesideTheMessageDoesNotDismissIt() {
        registerFile(export());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            final AlertDialog message = waitForMessage();

            assertFalse(shadowOf(message).isCancelableOnTouchOutside());
            // Back still closes it
            assertTrue(shadowOf(message).isCancelable());
            scenario.onActivity(activity -> message.cancel());
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(message.isShowing());
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        }
    }

    // Rotating the phone must not make the message unread
    @Test
    public void theMessageIsStillThereAfterTheActivityIsRecreated() {
        registerFile(export("2026-01-06T09:00"));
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
            assertEquals("Imported 1 check-in", shadowOf(shownAgain).getMessage().toString());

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

    // Two can end close together. The first stays until it has been read: it may be the
    // warning that an export failed.
    @Test
    public void aLaterMessageWaitsForTheOneStillShowing() {
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream() {
            @Override
            public void close() throws java.io.IOException {
                throw new java.io.IOException("the upload failed");
            }
        });
        registerFile(export("2026-01-06T09:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);
            final AlertDialog first = waitForMessage();
            assertTrue(shadowOf(first).getMessage().toString().startsWith("The check-ins could not be written"));

            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            final TransferOutcomes outcomes = TransferOutcomes.of((Application) context);
            waitUntil("the import to report", () -> outcomes.getUnseen().getValue().size() == 2);
            shadowOf(Looper.getMainLooper()).idle();

            // The import's message is in line behind it, also after a rotation
            assertTrue(first.isShowing());
            assertEquals(first, ShadowAlertDialog.getLatestAlertDialog());
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            final AlertDialog firstAgain = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(firstAgain.isShowing());
            assertEquals("Export check-ins", shadowOf(firstAgain).getTitle().toString());
            assertTrue(shadowOf(firstAgain).getMessage().toString().startsWith("The check-ins could not be written"));

            scenario.onActivity(activity -> firstAgain.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            shadowOf(Looper.getMainLooper()).idle();

            final AlertDialog second = ShadowAlertDialog.getLatestAlertDialog();
            assertNotSame(firstAgain, second);
            assertFalse(firstAgain.isShowing());
            assertTrue(second.isShowing());
            assertEquals("Import check-ins", shadowOf(second).getTitle().toString());
            assertEquals("Imported 1 check-in", shadowOf(second).getMessage().toString());

            // And after that one, nothing is left
            scenario.onActivity(activity -> second.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        }
    }

    // Two that say the same are two messages
    @Test
    public void twoOutcomesThatSayTheSameAreBothShown() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final TransferOutcomes outcomes = TransferOutcomes.of((Application) context);
            scenario.onActivity(activity -> {
                outcomes.add(new TransferOutcome.Exported(2));
                outcomes.add(new TransferOutcome.Exported(2));
            });
            final AlertDialog first = waitForMessage();

            scenario.onActivity(activity -> first.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            shadowOf(Looper.getMainLooper()).idle();

            final AlertDialog second = ShadowAlertDialog.getLatestAlertDialog();
            assertNotSame(first, second);
            assertTrue(second.isShowing());
            assertEquals("Exported 2 check-ins", shadowOf(second).getMessage().toString());
            scenario.onActivity(activity -> second.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        }
    }

    // A dialog reports that it has gone a moment after it went. The activity may have been
    // rotated in that moment: the user did dismiss it, and the next in line is what the new
    // activity shows.
    @Test
    public void aMessageDismissedJustBeforeARotationDoesNotComeBack() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final TransferOutcomes outcomes = TransferOutcomes.of((Application) context);
            scenario.onActivity(activity -> {
                outcomes.add(new TransferOutcome.Exported(2));
                outcomes.add(new TransferOutcome.Imported(5, 0));
            });
            final AlertDialog first = waitForMessage();
            assertEquals("Exported 2 check-ins", shadowOf(first).getMessage().toString());

            // Both before the main thread gets to anything else
            scenario.onActivity(activity -> {
                first.dismiss();
                activity.recreate();
            });
            shadowOf(Looper.getMainLooper()).idle();

            final AlertDialog shown = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(shown.isShowing());
            assertEquals("Imported 5 check-ins", shadowOf(shown).getMessage().toString());
            assertEquals(1, outcomes.getUnseen().getValue().size());
        }
    }

    // ---- Recreation while the picker is open, or while the file is read ----

    // Rotating the phone with the picker open: the file comes back to a new activity
    @Test
    public void aFileChosenWhileTheActivityWasRecreatedIsStillImported() {
        registerFile(export("2026-01-06T09:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(scenario, R.id.action_import);
            scenario.moveToState(Lifecycle.State.CREATED);

            scenario.recreate();
            deliver(scenario, picker, DOCUMENT);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertEquals(
                    "Imported 1 check-in",
                    shadowOf(waitForMessage()).getMessage().toString());
            assertEquals(Arrays.asList(NINE_AM.plusDays(1), FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void anImportStillRunningWhenTheActivityIsRecreatedTellsTheNewOne() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, export("2026-01-06T09:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final AtomicReference<Activity> first = new AtomicReference<>();
            scenario.onActivity(first::set);
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            scenario.recreate();
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            fileIsThere.countDown();

            final AlertDialog message = waitForMessage();
            assertEquals("Imported 1 check-in", shadowOf(message).getMessage().toString());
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
        registerFileThatWaitsFor(fileIsThere, export("2026-01-06T09:00-05:00"));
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

    // Back pressed, the activity not yet destroyed: it does not open a dialog on its way out.
    // The message is for whoever opens the app next.
    @Test
    public void anImportThatFinishesWhileTheActivityIsClosingKeepsItsMessageForTheNextOne() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, export("2026-01-06T09:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            scenario.onActivity(Activity::finish);
            fileIsThere.countDown();

            final TransferOutcomes outcomes = TransferOutcomes.of((Application) context);
            waitUntil("the import to report", () -> outcomes.getUnseen().getValue().size() == 1);
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            assertEquals(3, provider.getAll().size());
        } finally {
            fileIsThere.countDown();
        }

        try (ActivityScenario<MyTimeMainActivity> reopened = ActivityScenario.launch(MyTimeMainActivity.class)) {
            assertEquals(
                    "Imported 1 check-in",
                    shadowOf(waitForMessage()).getMessage().toString());
        }
    }

    // The user closes the app while a slow file is still being read, and opens it again
    // before the import is done. The screen that is there when it ends shows its check-ins
    // and its message.
    @Test
    public void anImportThatFinishesAfterTheAppWasClosedAndOpenedAgainIsShownThere() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, export("2026-01-06T09:00-05:00"));
        try {
            try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            }

            try (ActivityScenario<MyTimeMainActivity> reopened = ActivityScenario.launch(MyTimeMainActivity.class)) {
                waitForListRows(reopened, 1);
                assertNull(ShadowAlertDialog.getLatestAlertDialog());

                fileIsThere.countDown();

                final AlertDialog message = waitForMessage();
                assertEquals("Import check-ins", shadowOf(message).getTitle().toString());
                assertEquals(
                        "Imported 1 check-in", shadowOf(message).getMessage().toString());
                waitForListRows(reopened, 2);
            }
        } finally {
            fileIsThere.countDown();
        }
    }

    // The access the picker gave goes with the activity. The transfer needs it for longer.
    @Test
    public void theAccessToTheDocumentIsKeptWhileATransferRunsAndNoLonger() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, export("2026-01-06T09:00-05:00"));
        final ContentResolver contentResolver = context.getContentResolver();
        try {
            try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            }

            assertEquals(1, contentResolver.getPersistedUriPermissions().size());
            final UriPermission access = contentResolver.getPersistedUriPermissions().get(0);
            assertEquals(DOCUMENT, access.getUri());
            assertTrue(access.isReadPermission());
            assertFalse(access.isWritePermission());

            fileIsThere.countDown();
            waitUntil("the access to be given back", () -> contentResolver.getPersistedUriPermissions().isEmpty());
            assertEquals(3, provider.getAll().size());
        } finally {
            fileIsThere.countDown();
        }
    }

    // An export writes the document and then reads it back
    @Test
    public void anExportKeepsTheAccessToWriteAndToRead() {
        final CountDownLatch readBack = new CountDownLatch(1);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        registerFileThatWaitsFor(readBack, export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00"));
        final ContentResolver contentResolver = context.getContentResolver();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);

            final UriPermission access = contentResolver.getPersistedUriPermissions().get(0);
            assertTrue(access.isReadPermission());
            assertTrue(access.isWritePermission());

            readBack.countDown();
            assertEquals("Exported 2 check-ins", shadowOf(waitForMessage()).getMessage().toString());
            waitUntil("the access to be given back", () -> contentResolver.getPersistedUriPermissions().isEmpty());
        } finally {
            readBack.countDown();
        }
    }

    // The first transfer ends while the picker is open for the second, which may have been
    // given the same document already
    @Test
    public void theAccessIsNotGivenBackWhileAPickerIsOpen() {
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, export("2026-01-06T09:00-05:00"));
        final ContentResolver contentResolver = context.getContentResolver();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            for (int menuItem : new int[] {R.id.action_import, R.id.action_export}) {
                final ShadowActivity.IntentForResult picker = choose(scenario, menuItem);
                fileIsThere.countDown();
                waitForMessage();
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, contentResolver.getPersistedUriPermissions().size());

                returnFromPicker(scenario, picker, null);
                waitUntil("the access to be given back", () -> contentResolver.getPersistedUriPermissions().isEmpty());
                contentResolver.takePersistableUriPermission(DOCUMENT, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
        } finally {
            fileIsThere.countDown();
        }
    }

    // ---- A transfer that takes long ----

    // A network drive that does not answer. The user must not be left without a word, and the
    // transfer goes on: its outcome takes the place of the message.
    @Test
    public void aTransferThatTakesLongSaysThatItIsStillRunningUntilItEnds() {
        TransferOutcomes.of((Application) context).setSlowAfterMillis(50);
        final CountDownLatch fileIsThere = new CountDownLatch(1);
        registerFileThatWaitsFor(fileIsThere, export("2026-01-06T09:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);

            final AlertDialog stillRunning = waitForMessage();
            assertEquals("Import check-ins", shadowOf(stillRunning).getTitle().toString());
            assertEquals(
                    "The import is still running. Do not rely on it until My Time tells you that it is done.",
                    shadowOf(stillRunning).getMessage().toString());

            fileIsThere.countDown();
            waitUntil("the outcome", () -> ShadowAlertDialog.getLatestAlertDialog() != stillRunning);
            assertFalse(stillRunning.isShowing());
            assertEquals(
                    "Imported 1 check-in",
                    shadowOf(waitForMessage()).getMessage().toString());
        } finally {
            fileIsThere.countDown();
        }
    }

    // Also when the user had dismissed the message, and for an export
    @Test
    public void theOutcomeOfALongTransferIsShownAfterItsMessageWasDismissed() {
        TransferOutcomes.of((Application) context).setSlowAfterMillis(50);
        final CountDownLatch readBack = new CountDownLatch(1);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        registerFileThatWaitsFor(readBack, export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);
            final AlertDialog stillRunning = waitForMessage();
            assertEquals("Export check-ins", shadowOf(stillRunning).getTitle().toString());
            dismiss(scenario, stillRunning);

            readBack.countDown();

            assertEquals("Exported 2 check-ins", shadowOf(waitForMessage()).getMessage().toString());
        } finally {
            readBack.countDown();
        }
    }

    // ---- The app is stopped before the user has heard about an export ----

    // The export has emptied the old backup, and the system ends the app before the new one
    // is written. The next time the app opens, the user must hear of it, once.
    @Test
    public void anExportCutOffByTheEndOfTheProcessIsReportedTheNextTime() {
        final CountDownLatch readBack = new CountDownLatch(1);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        registerFileThatWaitsFor(readBack, export());
        try {
            try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);
                waitUntil("the export to start", () -> marks() == 1);
            }

            startANewProcess();
            try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                final AlertDialog message = waitForMessage();
                assertEquals("Export check-ins", shadowOf(message).getTitle().toString());
                assertEquals(
                        "Your last export may not have worked: My Time was stopped before you had closed its"
                                + " message. The file may be empty or incomplete, so do not rely on it. Export"
                                + " again.",
                        shadowOf(message).getMessage().toString());
                // Not read yet when the app is stopped again: it is still to be told
                startANewProcess();
                scenario.recreate();
                final AlertDialog again = waitForMessage();
                assertNotSame(message, again);
                dismiss(scenario, again);
            }
            assertEquals(0, marks());

            startANewProcess();
            assertEquals(Collections.emptyList(), TransferOutcomes.of((Application) context).getUnseen().getValue());
        } finally {
            readBack.countDown();
        }
    }

    // Also one that ended badly, and whose message nobody has dismissed
    @Test
    public void anExportWhoseWarningWasNotDismissedIsReportedTheNextTime() {
        exportThatIsNotAllThere(false);

        startANewProcess();

        assertEquals(
                TransferOutcome.ExportInterrupted.INSTANCE,
                TransferOutcomes.of((Application) context).getUnseen().getValue().get(0).getOutcome());
    }

    // The user reads "Exported 2 check-ins" and goes to the home screen without a tap on OK.
    // The file is good, and nothing may cast doubt on it later.
    @Test
    public void aGoodExportIsNotDoubtedTheNextTimeEvenIfItsMessageWasNotDismissed() {
        Documents.writable(context, DOCUMENT);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);
            assertEquals("Exported 2 check-ins", shadowOf(waitForMessage()).getMessage().toString());
        }

        startANewProcess();

        assertEquals(Collections.emptyList(), TransferOutcomes.of((Application) context).getUnseen().getValue());
    }

    private void exportThatIsNotAllThere(boolean dismissed) {
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        registerFile(HEADER);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);
            final AlertDialog message = waitForMessage();
            if (dismissed) {
                dismiss(scenario, message);
            }
        }
    }

    @Test
    public void anExportWhoseWarningWasDismissedIsNotMentionedAgain() {
        exportThatIsNotAllThere(true);

        startANewProcess();

        assertEquals(Collections.emptyList(), TransferOutcomes.of((Application) context).getUnseen().getValue());
    }

    // One that waits for its turn has not touched the file yet either. The first one has.
    @Test
    public void onlyAnExportThatHasOpenedItsFileIsMarked() {
        final CountDownLatch readBack = new CountDownLatch(1);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        registerFileThatWaitsFor(readBack, export());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);
            waitUntil("the first export to open its file", () -> marks() == 1);

            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);
            waitForListRows(scenario, 1);

            assertEquals(1, marks());
        } finally {
            readBack.countDown();
        }
    }

    // An import that is cut off has changed nothing, and there is no file to warn about
    @Test
    public void anImportLeavesNoMark() {
        registerFile(export("2026-01-06T09:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_import), DOCUMENT);
            waitForMessage();
        }

        assertEquals(0, marks());
    }

    // The full disk that keeps the mark from being made is no reason not to export to another
    @Test
    public void anExportThatCannotBeMarkedGoesOn() throws java.io.IOException {
        // A file where the directory of the marks should be
        assertTrue(new File(context.getNoBackupFilesDir(), "unfinished-exports").createNewFile());
        Documents.writable(context, DOCUMENT);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(scenario, R.id.action_export), DOCUMENT);

            final AlertDialog message = waitForMessage();
            assertEquals("Exported 2 check-ins", shadowOf(message).getMessage().toString());
            dismiss(scenario, message);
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

    private static void dismiss(ActivityScenario<MyTimeMainActivity> scenario, AlertDialog message) {
        scenario.onActivity(activity -> message.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(message.isShowing());
    }

    /** How many exports are marked as not heard about yet, in a place that is not backed up. */
    private int marks() {
        final String[] marks = new File(context.getNoBackupFilesDir(), "unfinished-exports").list();
        return marks == null ? 0 : marks.length;
    }

    /** What is in memory only is gone, as after the system ended the process. */
    private static void startANewProcess() {
        try {
            final Field kept = TransferOutcomes.class.getDeclaredField("kept");
            kept.setAccessible(true);
            kept.set(null, null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("TransferOutcomes.kept not found; update this test", e);
        }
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

    /** A whole export with these lines between its first line and its last. */
    private static String export(String... checkIns) {
        final StringBuilder file = new StringBuilder(HEADER);
        for (String checkIn : checkIns) {
            file.append(checkIn).append("\r\n");
        }
        return file.append("mytime-check-ins-end-").append(checkIns.length).append("\r\n").toString();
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
