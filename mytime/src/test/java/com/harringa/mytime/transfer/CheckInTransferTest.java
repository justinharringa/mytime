package com.harringa.mytime.transfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentResolver;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.DatabaseHelper;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowContentResolver;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = CheckInTransferTest.DocumentsContentResolver.class)
public class CheckInTransferTest {

    private static final Uri DOCUMENT = Uri.parse("content://com.example.documents/document/7");

    private static final String HEADER = "mytime-check-ins-v1\r\n";

    private static final LocalDateTime NINE_AM = LocalDateTime.of(2026, 1, 5, 9, 0);
    private static final LocalDateTime NOON = LocalDateTime.of(2026, 1, 5, 12, 0);
    private static final LocalDateTime FIVE_PM = LocalDateTime.of(2026, 1, 5, 17, 0);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    private final Context context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;
    private CheckInTransfer transfer;

    @Before
    public void setUp() {
        DocumentsContentResolver.forget();
        provider = CheckInContentProvider.getInstance(context);
        transfer = new CheckInTransfer(context, provider);
    }

    // ---- Export ----

    @Test
    public void exportWritesEveryCheckInOldestFirst() {
        save(NOON, FIVE_PM, NINE_AM, NINE_AM.plusDays(1), NINE_AM.minusYears(3));

        final ByteArrayOutputStream document = new ByteArrayOutputStream();
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, document);

        assertEquals(new TransferOutcome.Exported(5), transfer.exportTo(DOCUMENT));
        assertEquals(
                HEADER
                        + "2023-01-05T09:00\r\n"
                        + "2026-01-05T09:00\r\n"
                        + "2026-01-05T12:00\r\n"
                        + "2026-01-05T17:00\r\n"
                        + "2026-01-06T09:00\r\n",
                text(document));
    }

    @Test
    public void exportWithoutCheckInsWritesAFileThatCanBeImported() {
        assertEquals(new TransferOutcome.Exported(0), transfer.exportTo(documentToWrite()));

        assertEquals(HEADER, text(DocumentsContentResolver.written));
        assertEquals(new TransferOutcome.Imported(0, 0), importing(text(DocumentsContentResolver.written)));
    }

    @Test
    public void exportLeavesTheCheckInsAsTheyWere() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM);
        final List<LocalDateTime> before = provider.getAll();

        transfer.exportTo(documentToWrite());

        assertEquals(before, provider.getAll());
    }

    // A document that held a longer export must not keep the end of it
    @Test
    public void exportReplacesWhatTheDocumentHeld() {
        transfer.exportTo(documentToWrite());

        assertEquals("wt", DocumentsContentResolver.outputMode);
    }

    @Test
    public void exportClosesTheDocument() {
        final AtomicBoolean closed = new AtomicBoolean();
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream() {
            @Override
            public void close() {
                closed.set(true);
            }
        });

        transfer.exportTo(DOCUMENT);

        assertTrue(closed.get());
    }

    @Test
    public void exportReportsADocumentThatCannotBeOpened() {
        save(NINE_AM);

        DocumentsContentResolver.failure = new FileNotFoundException("the document was deleted");
        assertEquals(TransferOutcome.ExportFailed.INSTANCE, transfer.exportTo(DOCUMENT));

        // What another app's documents provider throws comes through as it is
        DocumentsContentResolver.failure = new SecurityException("access was withdrawn");
        assertEquals(TransferOutcome.ExportFailed.INSTANCE, transfer.exportTo(DOCUMENT));

        DocumentsContentResolver.failure = new IllegalStateException("the provider has a bug");
        assertEquals(TransferOutcome.ExportFailed.INSTANCE, transfer.exportTo(DOCUMENT));
    }

    @Test
    public void exportReportsADocumentThatDoesNotOpen() {
        DocumentsContentResolver.opensNothing = true;

        assertEquals(TransferOutcome.ExportFailed.INSTANCE, transfer.exportTo(DOCUMENT));
    }

    @Test
    public void exportReportsAFailureToWrite() {
        save(NINE_AM);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("the disk is full");
            }
        });

        assertEquals(TransferOutcome.ExportFailed.INSTANCE, transfer.exportTo(DOCUMENT));
    }

    // Drive, for one, only uploads a document when it is closed
    @Test
    public void exportReportsAFailureToCloseTheDocument() {
        save(NINE_AM);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream() {
            @Override
            public void close() throws IOException {
                throw new IOException("the upload failed");
            }
        });

        assertEquals(TransferOutcome.ExportFailed.INSTANCE, transfer.exportTo(DOCUMENT));
    }

    // ---- Export, then import ----

    @Test
    public void anExportImportedIntoAnEmptyDatabaseBringsBackEveryCheckInExactly() {
        save(
                NINE_AM,
                // One minute apart: both are check-ins
                NINE_AM.plusMinutes(1),
                // As older versions of the app saved them
                NOON.withSecond(30),
                FIVE_PM.withSecond(59).withNano(999_000_000),
                // The first and the last minute of a day, a leap day, another year
                LocalDateTime.of(2026, 1, 6, 0, 0),
                LocalDateTime.of(2026, 1, 6, 23, 59),
                LocalDateTime.of(2024, 2, 29, 8, 15),
                LocalDateTime.of(2013, 12, 31, 18, 45));
        final List<LocalDateTime> exported = provider.getAll();
        assertEquals(8, exported.size());

        assertEquals(new TransferOutcome.Exported(8), transfer.exportTo(documentToWrite()));
        final String file = text(DocumentsContentResolver.written);
        startWithAnEmptyDatabase();

        assertEquals(new TransferOutcome.Imported(8, 0), importing(file));
        assertEquals(exported, provider.getAll());
        // And what it exports is the same file again
        transfer.exportTo(documentToWrite());
        assertEquals(file, text(DocumentsContentResolver.written));
    }

    // Where the clocks change. The file holds local times; the database holds instants.
    @Test
    public void theRoundTripIsExactAroundDaylightSavingChanges() {
        final TimeZone originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        try {
            assertEquals("America/New_York", ZoneId.systemDefault().getId());
            save(
                    // 9 March 2025: 02:00 to 03:00 does not exist
                    LocalDateTime.of(2025, 3, 9, 1, 59),
                    LocalDateTime.of(2025, 3, 9, 3, 0),
                    // 2 November 2025: 01:00 to 02:00 happens twice
                    LocalDateTime.of(2025, 11, 2, 0, 59),
                    LocalDateTime.of(2025, 11, 2, 1, 30),
                    LocalDateTime.of(2025, 11, 2, 2, 0));
            final List<LocalDateTime> exported = provider.getAll();

            transfer.exportTo(documentToWrite());
            final String file = text(DocumentsContentResolver.written);
            startWithAnEmptyDatabase();

            assertEquals(new TransferOutcome.Imported(5, 0), importing(file));
            assertEquals(exported, provider.getAll());
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    @Test
    public void importingTheSameFileAgainAddsNothing() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM);
        transfer.exportTo(documentToWrite());
        final String file = text(DocumentsContentResolver.written);
        startWithAnEmptyDatabase();
        assertEquals(new TransferOutcome.Imported(3, 0), importing(file));
        final List<LocalDateTime> afterTheFirstImport = provider.getAll();

        assertEquals(new TransferOutcome.Imported(0, 3), importing(file));
        assertEquals(afterTheFirstImport, provider.getAll());
    }

    @Test
    public void importingIntoTheDatabaseTheFileCameFromAddsNothing() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM);
        final List<LocalDateTime> before = provider.getAll();
        transfer.exportTo(documentToWrite());

        assertEquals(new TransferOutcome.Imported(0, 3), importing(text(DocumentsContentResolver.written)));
        assertEquals(before, provider.getAll());
    }

    // ---- Import ----

    @Test
    public void anOverlappingFileAddsOnlyTheNewCheckIns() {
        save(NINE_AM, NOON, FIVE_PM);

        assertEquals(
                new TransferOutcome.Imported(2, 3),
                importing(HEADER
                        + "2026-01-04T17:00\r\n"
                        + "2026-01-05T09:00\r\n"
                        + "2026-01-05T12:00\r\n"
                        + "2026-01-05T17:00\r\n"
                        + "2026-01-06T09:00\r\n"));

        assertEquals(
                Arrays.asList(NINE_AM.plusDays(1), FIVE_PM, NOON, NINE_AM, FIVE_PM.minusDays(1)),
                provider.getAll());
    }

    @Test
    public void importKeepsTheCheckInsThatAreNotInTheFile() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM);

        assertEquals(new TransferOutcome.Imported(1, 0), importing(HEADER + "2026-01-06T09:00\r\n"));

        assertEquals(
                Arrays.asList(NINE_AM.plusDays(1), FIVE_PM, NOON.withSecond(30), NINE_AM),
                provider.getAll());
    }

    // The app's duplicate rule: a saved check-in keeps its seconds, and the file's is skipped
    @Test
    public void aCheckInInTheSameMinuteAsASavedOneIsSkippedAsADuplicate() {
        save(NINE_AM.withSecond(30));

        assertEquals(
                new TransferOutcome.Imported(2, 1),
                importing(HEADER + "2026-01-05T08:59\r\n2026-01-05T09:00\r\n2026-01-05T09:01\r\n"));

        assertEquals(
                Arrays.asList(NINE_AM.plusMinutes(1), NINE_AM.withSecond(30), NINE_AM.minusMinutes(1)),
                provider.getAll());
    }

    @Test
    public void aMinuteThatIsInTheFileTwiceIsImportedOnce() {
        assertEquals(
                new TransferOutcome.Imported(2, 2),
                importing(HEADER
                        + "2026-01-05T09:00:10\r\n"
                        + "2026-01-05T09:00:50\r\n"
                        + "2026-01-05T09:00:10\r\n"
                        + "2026-01-05T09:01\r\n"));

        assertEquals(Arrays.asList(NINE_AM.plusMinutes(1), NINE_AM.withSecond(10)), provider.getAll());
    }

    @Test
    public void importsAFileAnotherProgramHasSaved() {
        save(NOON);

        // A byte order mark, Windows line endings, quotes, and a blank line at the end
        assertEquals(
                new TransferOutcome.Imported(2, 1),
                importing("\uFEFF\"mytime-check-ins-v1\"\r\n"
                        + "\"2026-01-05T09:00:00\"\r\n"
                        + "2026-01-05T12:00\r\n"
                        + "2026-01-05T17:00\r\n"
                        + "\r\n"));

        assertEquals(Arrays.asList(FIVE_PM, NOON, NINE_AM), provider.getAll());
    }

    @Test
    public void aFileWithOnlyTheHeaderImportsNothing() {
        save(NINE_AM);

        assertEquals(new TransferOutcome.Imported(0, 0), importing(HEADER));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    @Test
    public void importClosesTheDocument() {
        final AtomicBoolean closed = new AtomicBoolean();
        shadowOf(context.getContentResolver()).registerInputStream(
                DOCUMENT,
                new ByteArrayInputStream((HEADER + "2026-01-05T09:00\r\n").getBytes(StandardCharsets.UTF_8)) {
                    @Override
                    public void close() {
                        closed.set(true);
                    }
                });

        assertEquals(new TransferOutcome.Imported(1, 0), transfer.importFrom(DOCUMENT));
        assertTrue(closed.get());
    }

    // ---- Files that must change nothing ----

    @Test
    public void aFileWithAnythingWrongInItChangesNothing() {
        save(NINE_AM, NOON.withSecond(30));
        final List<LocalDateTime> before = provider.getAll();
        // Each has check-ins that could be imported, before or after what is wrong
        final String newCheckIns = "2026-01-06T09:00\r\n2026-01-06T17:00\r\n";

        assertRejected(CsvProblem.Empty.INSTANCE, "");
        assertRejected(CsvProblem.Empty.INSTANCE, "\r\n\r\n");
        assertRejected(new CsvProblem.NotAnExport(1), newCheckIns);
        assertRejected(new CsvProblem.NotAnExport(1), "check-ins\r\n" + newCheckIns);
        assertRejected(new CsvProblem.NewerFormat("2"), "mytime-check-ins-v2\r\n" + newCheckIns);
        assertRejected(
                new CsvProblem.NotACheckIn(2, "2026-02-30T09:00"), HEADER + "2026-02-30T09:00\r\n" + newCheckIns);
        assertRejected(new CsvProblem.NotACheckIn(4, "17:00"), HEADER + newCheckIns + "17:00\r\n");
        assertRejected(new CsvProblem.NotACheckIn(4, "2026-01-07T09:0"), HEADER + newCheckIns + "2026-01-07T09:0");
        assertRejected(
                new CsvProblem.LineTooLong(4),
                HEADER + newCheckIns + "9".repeat(CheckInCsv.MAX_LINE_LENGTH + 1) + "\r\n");
        assertRejected(new CsvProblem.NotAnExport(1), "{\"checkIns\": [\"2026-01-06T09:00\"]}");

        assertEquals(before, provider.getAll());
    }

    @Test
    public void aFileWithTooManyCheckInsChangesNothing() {
        save(NINE_AM);
        final StringBuilder file = new StringBuilder(HEADER);
        for (int i = 0; i <= CheckInCsv.MAX_CHECK_INS; i++) {
            file.append(NINE_AM.plusMinutes(i)).append("\r\n");
        }

        assertRejected(CsvProblem.TooManyCheckIns.INSTANCE, file.toString());
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    @Test
    public void importReportsADocumentThatCannotBeOpened() {
        save(NINE_AM);

        DocumentsContentResolver.failure = new FileNotFoundException("the document was deleted");
        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, transfer.importFrom(DOCUMENT));

        DocumentsContentResolver.failure = new SecurityException("access was withdrawn");
        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, transfer.importFrom(DOCUMENT));

        DocumentsContentResolver.failure = new IllegalArgumentException("the provider does not know it");
        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, transfer.importFrom(DOCUMENT));

        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    @Test
    public void importReportsADocumentThatDoesNotOpen() {
        DocumentsContentResolver.opensNothing = true;

        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, transfer.importFrom(DOCUMENT));
    }

    // A download that stops half way: the check-ins read so far are not imported
    @Test
    public void aFileThatCannotBeReadToItsEndChangesNothing() {
        save(NINE_AM);
        shadowOf(context.getContentResolver()).registerInputStream(DOCUMENT, new InputStream() {
            private final InputStream start = new ByteArrayInputStream(
                    (HEADER + "2026-01-06T09:00\r\n2026-01-06T17:00\r\n").getBytes(StandardCharsets.UTF_8));

            @Override
            public int read() throws IOException {
                final int next = start.read();
                if (next == -1) {
                    throw new IOException("the connection was lost");
                }
                return next;
            }
        });

        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, transfer.importFrom(DOCUMENT));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // One transaction: the database refuses the third check-in of the file, after it took two
    @Test
    public void anImportTheDatabaseDoesNotTakeInFullChangesNothing() {
        save(NINE_AM);
        refuseToSave(FIVE_PM.plusDays(1));

        assertEquals(
                TransferOutcome.ImportNotSaved.INSTANCE,
                importing(HEADER + "2026-01-06T09:00\r\n2026-01-06T12:00\r\n2026-01-06T17:00\r\n2026-01-07T09:00\r\n"));

        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
        // Without that check-in, the same file goes in
        assertEquals(
                new TransferOutcome.Imported(2, 0),
                importing(HEADER + "2026-01-06T09:00\r\n2026-01-06T12:00\r\n"));
        assertEquals(Arrays.asList(NOON.plusDays(1), NINE_AM.plusDays(1), NINE_AM), provider.getAll());
    }

    // ---- A very large file ----

    @Test(timeout = 120_000)
    public void importsAndExportsAsManyCheckInsAsAFileMayHold() {
        final List<LocalDateTime> checkIns = new ArrayList<>(CheckInCsv.MAX_CHECK_INS);
        final StringBuilder file = new StringBuilder(HEADER);
        // Four a day for sixty-eight years, at hours no time zone skips when its clocks change
        final int[] hours = {8, 12, 13, 17};
        for (int i = 0; i < CheckInCsv.MAX_CHECK_INS; i++) {
            final LocalDateTime checkIn = LocalDateTime.of(1958, 1, 1, hours[i % 4], 0).plusDays(i / 4);
            checkIns.add(checkIn);
            file.append(checkIn).append("\r\n");
        }

        assertEquals(new TransferOutcome.Imported(CheckInCsv.MAX_CHECK_INS, 0), importing(file.toString()));

        Collections.reverse(checkIns);
        assertEquals(checkIns, provider.getAll());
        assertEquals(new TransferOutcome.Imported(0, CheckInCsv.MAX_CHECK_INS), importing(file.toString()));
        assertEquals(new TransferOutcome.Exported(CheckInCsv.MAX_CHECK_INS), transfer.exportTo(documentToWrite()));
        assertEquals(file.toString(), text(DocumentsContentResolver.written));
    }

    private void save(LocalDateTime... checkIns) {
        for (LocalDateTime checkIn : checkIns) {
            assertTrue(provider.saveCheckIn(checkIn));
        }
    }

    /** As on a new phone: no database, and a process that has not opened one. */
    private void startWithAnEmptyDatabase() {
        ResetCheckInContentProviderRule.reset();
        assertTrue(context.deleteDatabase(DatabaseHelper.DATABASE_NAME));
        provider = CheckInContentProvider.getInstance(context);
        transfer = new CheckInTransfer(context, provider);
        assertEquals(Collections.emptyList(), provider.getAll());
    }

    private TransferOutcome importing(String file) {
        shadowOf(context.getContentResolver())
                .registerInputStream(DOCUMENT, new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8)));
        return transfer.importFrom(DOCUMENT);
    }

    private void assertRejected(CsvProblem problem, String file) {
        assertEquals(file, new TransferOutcome.ImportRejected(problem), importing(file));
    }

    /** A document that takes what is written to it into {@link DocumentsContentResolver#written}. */
    private Uri documentToWrite() {
        DocumentsContentResolver.written = new ByteArrayOutputStream();
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, DocumentsContentResolver.written);
        return DOCUMENT;
    }

    private static String text(ByteArrayOutputStream document) {
        return new String(document.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Makes the database fail to save {@code checkIn}, as a full disk would, from then on. */
    private void refuseToSave(LocalDateTime checkIn) {
        final long millis = checkIn.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        // Through a connection of its own. The provider's sees the trigger all the same.
        try (SQLiteDatabase database = SQLiteDatabase.openDatabase(
                context.getDatabasePath(DatabaseHelper.DATABASE_NAME).getPath(),
                null,
                SQLiteDatabase.OPEN_READWRITE)) {
            database.execSQL("CREATE TRIGGER refuse BEFORE INSERT ON " + DatabaseHelper.CHECKIN_TABLE
                    + " WHEN NEW." + DatabaseHelper.CHECKIN_DATETIME + " = " + millis
                    + " BEGIN SELECT RAISE(ABORT, 'refused by the test'); END");
        }
    }

    /**
     * The content resolver, with what a documents provider can do and Robolectric's does not
     * act out: fail to open a document, open nothing, and be told how to open one.
     */
    @Implements(ContentResolver.class)
    public static class DocumentsContentResolver extends ShadowContentResolver {

        static Exception failure;
        static boolean opensNothing;
        static String outputMode;
        static ByteArrayOutputStream written;

        static void forget() {
            failure = null;
            opensNothing = false;
            outputMode = null;
            written = null;
        }

        @Implementation
        @Override
        protected InputStream openInputStream(Uri uri) throws FileNotFoundException {
            failIfAsked();
            return opensNothing ? null : super.openInputStream(uri);
        }

        @Implementation
        @Override
        protected OutputStream openOutputStream(Uri uri, String mode) throws FileNotFoundException {
            failIfAsked();
            outputMode = mode;
            return opensNothing ? null : super.openOutputStream(uri, mode);
        }

        private static void failIfAsked() throws FileNotFoundException {
            if (failure instanceof FileNotFoundException) {
                throw (FileNotFoundException) failure;
            }
            if (failure != null) {
                throw (RuntimeException) failure;
            }
        }
    }
}
