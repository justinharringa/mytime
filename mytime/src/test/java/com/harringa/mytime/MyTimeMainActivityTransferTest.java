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
import android.app.Application;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Looper;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Documents;
import com.harringa.mytime.testing.Message;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowActivity;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/** Export and import, from the menu to the message, with the system's file picker acted out. */
@RunWith(RobolectricTestRunner.class)
public class MyTimeMainActivityTransferTest {

    private static final Uri DOCUMENT = Uri.parse("content://com.example.documents/document/7");

    // The menu's items, by what they say
    static final String EXPORT = "Export check-ins";
    static final String IMPORT = "Import check-ins";

    private static final String HEADER = "mytime-check-ins-v2,zone,day,list\r\n";

    private static final LocalDateTime NINE_AM = LocalDateTime.of(2026, 1, 5, 9, 0);
    private static final LocalDateTime FIVE_PM = LocalDateTime.of(2026, 1, 5, 17, 0);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    // Five hours behind UTC in winter
    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    @Rule
    public final Screen screen = new Screen();

    private final Context context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;

    @Before
    public void saveTwoCheckIns() {
        provider = CheckInContentProvider.getInstance(context);
        assertTrue(CheckIns.save(provider, NINE_AM));
        assertTrue(CheckIns.save(provider, FIVE_PM));
    }

    // ---- The menu ----

    @Test
    public void menuOffersTotalsThenNewListThenExportThenImportThenSettingsThenHelpThenAbout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final List<String> items = new ArrayList<>();
            for (Node item : screen.openMenu()) {
                items.add(item.text());
            }

            assertEquals(List.of("Totals", "New list", EXPORT, IMPORT, "Settings", "Help", "About"), items);
        }
    }

    @Test
    public void exportAndImportAreAnnouncedByTheirTitles() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final List<Node> menu = screen.openMenu();

            // TalkBack reads a menu item's text
            assertEquals("Export check-ins", menu.get(2).text());
            assertEquals("Import check-ins", menu.get(3).text());
            for (Node item : menu) {
                assertNull(item.contentDescription());
                assertTrue(item.isEnabled());
                assertTrue(item.canBeClicked());
            }
        }
    }

    // ---- The pickers ----

    // ACTION_CREATE_DOCUMENT: the user chooses the place and the name, and the app needs no
    // storage permission
    @Test
    public void exportAsksTheSystemForANewCsvDocumentNamedAfterToday() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final LocalDate dayBefore = LocalDate.now();

            final Intent picker = choose(screen, scenario, EXPORT).intent;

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
            final Intent picker = choose(screen, scenario, IMPORT).intent;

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
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);

            final Message message = waitForMessage(screen);
            assertEquals("Export check-ins", message.title().text());
            assertEquals("Exported 2 check-ins", message.text());
            assertEquals(
                    HEADER
                            + "2026-01-05T09:00-05:00,America/New_York,,\r\n"
                            + "2026-01-05T17:00-05:00,America/New_York,,\r\n"
                            + "mytime-check-ins-end-2,,,\r\n",
                    new String(document.toByteArray(), StandardCharsets.UTF_8));
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void backingOutOfTheExportPickerWritesNothingAndSaysNothing() {
        final ByteArrayOutputStream document = new ByteArrayOutputStream();
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, document);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(screen, scenario, EXPORT);
            final Object listBefore = listOf(scenario);

            returnFromPicker(scenario, picker, null);

            // Loaded after anything the result would have started
            waitForTheListToBeReadAgain(scenario, listBefore);
            waitForListRows(1);
            assertNull(screen.latestMessage());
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
                        (export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00") + lines("2020-01-01T09:00-05:00"))
                                .getBytes(StandardCharsets.UTF_8)));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);

            final Message message = waitForMessage(screen);
            assertEquals("Export check-ins", message.title().text());
            assertEquals(
                    "The check-ins were written to the file, but My Time could not import that file again, so do"
                            + " not rely on it. Line 5 comes after the last line of the export. A file can hold"
                            + " one export only.",
                    message.text());
        }
    }

    // And here, half of it: as a cloud drive that is still uploading gives it back
    @Test
    public void anExportThatWasNotThereYetWhenReadBackSaysSo() {
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(
                DOCUMENT,
                () -> new ByteArrayInputStream((HEADER + lines("2026-01-05T09:00-05:00")).getBytes(StandardCharsets.UTF_8)));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);

            assertEquals(
                    "Exported 2 check-ins, but read back just now, the file did not hold them all yet. If the file"
                            + " is on a cloud drive, it may still be uploading. If it is not, do not rely on it.",
                    waitForMessage(screen).text());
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
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);

            final Message message = waitForMessage(screen);
            assertEquals("Export check-ins", message.title().text());
            assertEquals(
                    "The check-ins could not be written to the file. The file may be empty or incomplete, so do"
                            + " not rely on it. Export again.",
                    message.text());
        }
    }

    // ---- Import ----

    @Test
    public void importAddsTheNewCheckInsListsThemAndSaysHowMany() {
        registerFile(export("2026-01-05T09:00-05:00", "2026-01-06T09:00-05:00", "2026-01-07T09:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);

            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            final Message message = waitForMessage(screen);
            assertEquals("Import check-ins", message.title().text());
            assertEquals("Imported 2 check-ins and skipped 1 that was saved already", message.text());
            assertEquals(
                    Arrays.asList(NINE_AM.plusDays(2), NINE_AM.plusDays(1), FIVE_PM, NINE_AM),
                    provider.getAll());
            // The list shows the two new days without the user having to do anything
            waitForListRows(3);
        }
    }

    // The two saved check-ins exported before, imported back: the user is told that nothing
    // was missing, not "Imported 0 check-ins"
    @Test
    public void importOfCheckInsThatAreAllSavedSaysNothingWasAdded() {
        registerFile(export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);

            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            final Message message = waitForMessage(screen);
            assertEquals("Import check-ins", message.title().text());
            assertEquals(
                    "All 2 check-ins in the file are saved already, so nothing was added.",
                    message.text());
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
            final ShadowActivity.IntentForResult picker = choose(screen, scenario, IMPORT);
            final Object listBefore = listOf(scenario);
            returnFromPicker(scenario, picker, DOCUMENT);
            waitForTheListToBeReadAgain(scenario, listBefore);
            waitForListRows(1);

            fileIsThere.countDown();

            waitForMessage(screen);
            waitForListRows(2);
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
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
            waitForListRows(1);

            screen.checkInButton().click();

            waitUntil("the check-in to be saved", () -> provider.getAll().size() == 3);
            waitForListRows(2);
            assertNull(screen.latestMessage());

            // And the import still goes in when its file arrives
            fileIsThere.countDown();
            assertEquals(
                    "Imported 1 check-in",
                    waitForMessage(screen).text());
            assertEquals(4, provider.getAll().size());
        } finally {
            fileIsThere.countDown();
        }
    }

    @Test
    public void backingOutOfTheImportPickerChangesNothingAndSaysNothing() {
        registerFile(export("2026-01-06T09:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(screen, scenario, IMPORT);
            final Object listBefore = listOf(scenario);

            returnFromPicker(scenario, picker, null);

            // Loaded after anything the result would have started
            waitForTheListToBeReadAgain(scenario, listBefore);
            waitForListRows(1);
            assertNull(screen.latestMessage());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void aFileWithALineThatIsNotACheckInChangesNothingAndNamesTheLine() {
        registerFile(HEADER + lines("2026-01-06T09:00", "2026-01-06T17:00") + "lunch\r\n" + lines("2026-01-07T09:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            final Message message = waitForMessage(screen);
            assertEquals("Import check-ins", message.title().text());
            assertEquals(
                    "Line 4 is not a check-in time: lunch. A check-in time looks like"
                            + " 2026-01-05T09:00-05:00,America/New_York."
                            + " Nothing was imported, and your check-ins are unchanged.",
                    message.text());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void aFileThatIsNotAnExportChangesNothingAndSaysSo() {
        registerFile("Date,Hours\r\n2026-01-06,8\r\n");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            assertEquals(
                    "This is not a file exported from My Time. Line 1 should read mytime-check-ins-v2,zone,day,list."
                            + " Nothing was imported, and your check-ins are unchanged.",
                    waitForMessage(screen).text());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    // An upload that stopped half way leaves a file that reads well, line by line
    @Test
    public void aFileThatWasCutShortChangesNothingAndSaysSo() {
        registerFile(HEADER + lines("2026-01-06T09:00-05:00", "2026-01-06T17:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            assertEquals(
                    "The file stops after line 3, before the last line of an export, so part of it is missing."
                            + " Nothing was imported, and your check-ins are unchanged.",
                    waitForMessage(screen).text());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    // Cut in the middle of a line, the file still says it was cut short, not that the
    // line is wrong
    @Test
    public void aFileCutInTheMiddleOfALineChangesNothingAndSaysItWasCutShort() {
        registerFile(HEADER + lines("2026-12-21T00:02-05:00", "2026-12-21T12:02-05:00") + "2026-12-21T14");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            assertEquals(
                    "The file stops after line 3, before the last line of an export, so part of it is missing."
                            + " Nothing was imported, and your check-ins are unchanged.",
                    waitForMessage(screen).text());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    @Test
    public void anEmptyFileChangesNothingAndSaysSo() {
        registerFile("");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            assertEquals(
                    "The file is empty. Nothing was imported, and your check-ins are unchanged.",
                    waitForMessage(screen).text());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    // On a tablet the picker is a window over the app, which is paused under it, not stopped
    @Test
    public void aPickerThatDoesNotStopTheAppWorksTheSame() {
        registerFile(export("2026-01-06T09:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(screen, scenario, IMPORT);
            scenario.moveToState(Lifecycle.State.STARTED);
            deliver(scenario, picker, DOCUMENT);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertEquals(
                    "Imported 1 check-in",
                    waitForMessage(screen).text());
        }
    }

    // ---- The message ----

    @Test
    public void theMessageGoesAwayWithOk() {
        registerFile(export());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
            final Message message = waitForMessage(screen);
            assertEquals(
                    "The file has no check-ins in it, so there was nothing to import.",
                    message.text());

            message.ok();

            assertFalse(message.isShowing());
            // And stays away
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(screen.latestMessage().isShowing());
        }
    }

    // The message opens when the export or import ends, wherever the user's finger is then.
    // Only OK, or Back, says that it has been read.
    @Test
    public void aTapBesideTheMessageDoesNotDismissIt() {
        registerFile(export());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
            final Message message = waitForMessage(screen);

            assertFalse(message.goesOnATapBeside());
            // Back still closes it
            message.back();
            assertFalse(message.isShowing());
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(screen.latestMessage().isShowing());
        }
    }

    // Rotating the phone must not make the message unread
    @Test
    public void theMessageIsStillThereAfterTheActivityIsRecreated() {
        registerFile(export("2026-01-06T09:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
            final Message message = waitForMessage(screen);

            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();

            // The old activity's dialog went with it
            assertFalse(message.isShowing());
            final Message shownAgain = screen.latestMessage();
            assertNotSame(message, shownAgain);
            assertTrue(shownAgain.isShowing());
            assertEquals("Import check-ins", shownAgain.title().text());
            assertEquals("Imported 1 check-in", shownAgain.text());

            // However often
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            final Message shownOnceMore = screen.latestMessage();
            assertNotSame(shownAgain, shownOnceMore);
            assertFalse(shownAgain.isShowing());
            assertTrue(shownOnceMore.isShowing());

            // Until the user has read it
            shownOnceMore.ok();
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(screen.latestMessage().isShowing());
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
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);
            final Message first = waitForMessage(screen);
            assertTrue(first.text().startsWith("The check-ins could not be written"));

            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
            final TransferOutcomes outcomes = TransferOutcomes.of((Application) context);
            waitUntil("the import to report", () -> outcomes.getUnseen().getValue().size() == 2);
            shadowOf(Looper.getMainLooper()).idle();

            // The import's message is in line behind it, also after a rotation
            assertTrue(first.isShowing());
            assertEquals(first, screen.latestMessage());
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            final Message firstAgain = screen.latestMessage();
            assertTrue(firstAgain.isShowing());
            assertEquals("Export check-ins", firstAgain.title().text());
            assertTrue(firstAgain.text().startsWith("The check-ins could not be written"));

            firstAgain.ok();

            final Message second = screen.latestMessage();
            assertNotSame(firstAgain, second);
            assertFalse(firstAgain.isShowing());
            assertTrue(second.isShowing());
            assertEquals("Import check-ins", second.title().text());
            assertEquals("Imported 1 check-in", second.text());

            // And after that one, nothing is left
            second.ok();
            assertFalse(screen.latestMessage().isShowing());
            scenario.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(screen.latestMessage().isShowing());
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
            final Message first = waitForMessage(screen);

            first.ok();

            final Message second = screen.latestMessage();
            assertNotSame(first, second);
            assertTrue(second.isShowing());
            assertEquals("Exported 2 check-ins", second.text());
            second.ok();
            assertFalse(screen.latestMessage().isShowing());
        }
    }

    // The phone is rotated right after OK: the user did read the message, and the next in line
    // is what the new activity shows.
    @Test
    public void aMessageReadJustBeforeARotationDoesNotComeBack() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final TransferOutcomes outcomes = TransferOutcomes.of((Application) context);
            scenario.onActivity(activity -> {
                outcomes.add(new TransferOutcome.Exported(2));
                outcomes.add(new TransferOutcome.Imported(5, 0));
            });
            final Message first = waitForMessage(screen);
            assertEquals("Exported 2 check-ins", first.text());

            first.ok();
            scenario.recreate();

            final Message shown = screen.latestMessage();
            assertTrue(shown.isShowing());
            assertEquals("Imported 5 check-ins", shown.text());
            assertEquals(1, outcomes.getUnseen().getValue().size());
        }
    }

    // ---- Recreation while the picker is open, or while the file is read ----

    // Rotating the phone with the picker open: the file comes back to a new activity
    @Test
    public void aFileChosenWhileTheActivityWasRecreatedIsStillImported() {
        registerFile(export("2026-01-06T09:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final ShadowActivity.IntentForResult picker = choose(screen, scenario, IMPORT);
            scenario.moveToState(Lifecycle.State.CREATED);

            scenario.recreate();
            deliver(scenario, picker, DOCUMENT);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertEquals(
                    "Imported 1 check-in",
                    waitForMessage(screen).text());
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
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            scenario.recreate();
            assertNull(screen.latestMessage());
            fileIsThere.countDown();

            final Message message = waitForMessage(screen);
            assertEquals("Imported 1 check-in", message.text());
            scenario.onActivity(activity -> assertNotSame(first.get(), activity));
            assertTrue(first.get().isDestroyed());
            waitForListRows(2);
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
                returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
            }

            fileIsThere.countDown();

            waitUntil("the import to finish", () -> provider.getAll().size() == 3);
            assertEquals(Arrays.asList(NINE_AM.plusDays(1), FIVE_PM, NINE_AM), provider.getAll());
            assertNull(screen.latestMessage());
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
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            scenario.onActivity(Activity::finish);
            fileIsThere.countDown();

            final TransferOutcomes outcomes = TransferOutcomes.of((Application) context);
            waitUntil("the import to report", () -> outcomes.getUnseen().getValue().size() == 1);
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(screen.latestMessage());
            assertEquals(3, provider.getAll().size());
        } finally {
            fileIsThere.countDown();
        }

        try (ActivityScenario<MyTimeMainActivity> reopened = ActivityScenario.launch(MyTimeMainActivity.class)) {
            assertEquals(
                    "Imported 1 check-in",
                    waitForMessage(screen).text());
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
                returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
            }

            try (ActivityScenario<MyTimeMainActivity> reopened = ActivityScenario.launch(MyTimeMainActivity.class)) {
                waitForListRows(1);
                assertNull(screen.latestMessage());

                fileIsThere.countDown();

                final Message message = waitForMessage(screen);
                assertEquals("Import check-ins", message.title().text());
                assertEquals(
                        "Imported 1 check-in", message.text());
                waitForListRows(2);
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
                returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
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
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);

            final UriPermission access = contentResolver.getPersistedUriPermissions().get(0);
            assertTrue(access.isReadPermission());
            assertTrue(access.isWritePermission());

            readBack.countDown();
            assertEquals("Exported 2 check-ins", waitForMessage(screen).text());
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
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
            for (String menuItem : new String[] {IMPORT, EXPORT}) {
                final ShadowActivity.IntentForResult picker = choose(screen, scenario, menuItem);
                fileIsThere.countDown();
                waitForMessage(screen);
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
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);

            final Message stillRunning = waitForMessage(screen);
            assertEquals("Import check-ins", stillRunning.title().text());
            assertEquals(
                    "The import is still running. Do not rely on it until My Time tells you that it is done.",
                    stillRunning.text());

            fileIsThere.countDown();
            waitUntil("the outcome", () -> screen.latestMessage() != stillRunning);
            assertFalse(stillRunning.isShowing());
            assertEquals(
                    "Imported 1 check-in",
                    waitForMessage(screen).text());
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
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);
            final Message stillRunning = waitForMessage(screen);
            assertEquals("Export check-ins", stillRunning.title().text());
            dismiss(stillRunning);

            readBack.countDown();

            assertEquals("Exported 2 check-ins", waitForMessage(screen).text());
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
                returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);
                waitUntil("the export to start", () -> marks() == 1);
            }

            startANewProcess();
            try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                final Message message = waitForMessage(screen);
                assertEquals("Export check-ins", message.title().text());
                assertEquals(
                        "Your last export may not have worked: My Time was stopped before you had closed its"
                                + " message. The file may be empty or incomplete, so do not rely on it. Export"
                                + " again.",
                        message.text());
                // Not read yet when the app is stopped again: it is still to be told
                startANewProcess();
                scenario.recreate();
                final Message again = waitForMessage(screen);
                assertNotSame(message, again);
                dismiss(again);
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
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);
            assertEquals("Exported 2 check-ins", waitForMessage(screen).text());
        }

        startANewProcess();

        assertEquals(Collections.emptyList(), TransferOutcomes.of((Application) context).getUnseen().getValue());
    }

    private void exportThatIsNotAllThere(boolean dismissed) {
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        registerFile(HEADER);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);
            final Message message = waitForMessage(screen);
            if (dismissed) {
                dismiss(message);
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
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);
            waitUntil("the first export to open its file", () -> marks() == 1);

            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);
            waitForListRows(1);

            assertEquals(1, marks());

            // Both have ended when the test does. The second has yet to open the document,
            // and would write and read back whatever the next test has there by then, or
            // nothing that can be read at all.
            readBack.countDown();
            final TransferOutcomes outcomes = TransferOutcomes.of((Application) context);
            waitUntil("both exports to end", () -> outcomes.getUnseen().getValue().size() == 2);
        } finally {
            readBack.countDown();
        }
    }

    // An import that is cut off has changed nothing, and there is no file to warn about
    @Test
    public void anImportLeavesNoMark() {
        registerFile(export("2026-01-06T09:00-05:00"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            returnFromPicker(scenario, choose(screen, scenario, IMPORT), DOCUMENT);
            waitForMessage(screen);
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
            returnFromPicker(scenario, choose(screen, scenario, EXPORT), DOCUMENT);

            final Message message = waitForMessage(screen);
            assertEquals("Exported 2 check-ins", message.text());
            dismiss(message);
        }
    }

    // ---- A device without a file picker ----

    @Test
    public void exportOnADeviceWithoutAFilePickerSaysSo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            shadowOf((Application) context).checkActivities(true);

            screen.chooseFromMenu(EXPORT);

            final Message message = waitForMessage(screen);
            assertEquals("Export check-ins", message.title().text());
            assertEquals("This device has no app for choosing a file.", message.text());
        }
    }

    @Test
    public void importOnADeviceWithoutAFilePickerSaysSo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            shadowOf((Application) context).checkActivities(true);

            screen.chooseFromMenu(IMPORT);

            final Message message = waitForMessage(screen);
            assertEquals("Import check-ins", message.title().text());
            assertEquals("This device has no app for choosing a file.", message.text());
            assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());
        }
    }

    /** Chooses an item from the menu, and returns the request it opened the file picker with. */
    static ShadowActivity.IntentForResult choose(
            Screen screen, ActivityScenario<MyTimeMainActivity> scenario, String menuItem) {
        final AtomicReference<ShadowActivity.IntentForResult> picker = new AtomicReference<>();
        screen.chooseFromMenu(menuItem);
        scenario.onActivity(activity -> {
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

    private static void dismiss(Message message) {
        message.ok();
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

    /** Waits for the message about an export or import, and returns it. */
    static Message waitForMessage(Screen screen) {
        waitUntil("the message about the export or import", () -> {
            Message message = screen.latestMessage();
            return message != null && message.isShowing();
        });
        return screen.latestMessage();
    }

    /** The list as the screen has it now, for {@link #waitForTheListToBeReadAgain}. */
    private Object listOf(ActivityScenario<MyTimeMainActivity> scenario) {
        final AtomicReference<Object> list = new AtomicReference<>();
        scenario.onActivity(activity -> list.set(screen.listReadBy(activity)));
        return list.get();
    }

    /** Waits until the screen shows a list that it read from the database after {@code before}. */
    private void waitForTheListToBeReadAgain(ActivityScenario<MyTimeMainActivity> scenario, Object before) {
        waitUntil("the list to be read again", () -> listOf(scenario) != before);
    }

    /** A whole export of these check-ins, all made in the time zone of the test. */
    private static String export(String... checkIns) {
        return HEADER + lines(checkIns) + "mytime-check-ins-end-" + checkIns.length + ",,,\r\n";
    }

    private static String lines(String... checkIns) {
        final StringBuilder lines = new StringBuilder();
        for (String checkIn : checkIns) {
            lines.append(checkIn).append(",America/New_York,,\r\n");
        }
        return lines.toString();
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

    private void waitForListRows(int rows) {
        waitUntil("the list to show " + rows + " row(s)", () -> screen.rowCount() == rows);
    }
}
