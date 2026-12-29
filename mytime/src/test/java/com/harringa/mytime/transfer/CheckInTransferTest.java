package com.harringa.mytime.transfer;

import static com.harringa.mytime.testing.CheckIns.withoutZone;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.Preferences;
import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.repository.CheckIn;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.DatabaseHelper;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.Documents;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.TimeZoneRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLog;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.CoroutineDispatcher;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = CheckInTransferTest.DocumentsContentResolver.class)
public class CheckInTransferTest {

    private static final Uri DOCUMENT = Uri.parse("content://com.example.documents/document/7");

    // Of a file from an older version of the app
    private static final String HEADER = "mytime-check-ins-v1\r\n";
    private static final String HEADER_V2 = "mytime-check-ins-v2,zone,day,list\r\n";

    private static final LocalDateTime NINE_AM = LocalDateTime.of(2026, 1, 5, 9, 0);
    private static final LocalDateTime NOON = LocalDateTime.of(2026, 1, 5, 12, 0);
    private static final LocalDateTime FIVE_PM = LocalDateTime.of(2026, 1, 5, 17, 0);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    // Five hours behind UTC in winter, four in summer
    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    private final Context context = ApplicationProvider.getApplicationContext();
    private final DatabaseThread databaseThread = new DatabaseThread();
    private CheckInContentProvider provider;
    private CheckInTransfer transfer;

    @Before
    public void setUp() {
        DocumentsContentResolver.forget();
        provider = CheckInContentProvider.getInstance(context);
        transfer = new CheckInTransfer(context, provider, databaseThread);
    }

    @After
    public void stopTheDatabaseThread() {
        databaseThread.stop();
    }

    // ---- Export ----

    @Test
    public void exportWritesEveryCheckInOldestFirst() {
        save(NOON, FIVE_PM, NINE_AM, NINE_AM.plusDays(1), NINE_AM.minusYears(3));

        assertEquals(new TransferOutcome.Exported(5), exportTo(documentToWrite()));
        assertEquals(
                written(
                        "2023-01-05T09:00-05:00",
                        "2026-01-05T09:00-05:00",
                        "2026-01-05T12:00-05:00",
                        "2026-01-05T17:00-05:00",
                        "2026-01-06T09:00-05:00"),
                text(DocumentsContentResolver.written));
    }

    // Each time with the offset New York had then, and the seconds a check-in has
    @Test
    public void exportWritesLocalTimesWithTheirOffsets() {
        save(NINE_AM.withSecond(30), LocalDateTime.of(2026, 7, 6, 9, 0));

        exportTo(documentToWrite());

        assertEquals(
                written("2026-01-05T09:00:30-05:00", "2026-07-06T09:00-04:00"),
                text(DocumentsContentResolver.written));
    }

    // The database is read on its own thread, once, and the document is written on the
    // caller's, which is one that may wait for a slow document
    @Test
    public void exportGoesToTheDatabaseThreadOnlyToReadTheCheckIns() {
        save(NINE_AM);
        final List<Thread> writers = new ArrayList<>();
        final Set<Thread> readers = Collections.synchronizedSet(new HashSet<>());
        final ByteArrayOutputStream document = new ByteArrayOutputStream() {
            @Override
            public synchronized void write(byte[] bytes, int offset, int length) {
                writers.add(Thread.currentThread());
                super.write(bytes, offset, length);
            }
        };
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, document);
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(
                DOCUMENT,
                () -> new ByteArrayInputStream(document.toByteArray()) {
                    @Override
                    public synchronized int read(byte[] bytes, int offset, int length) {
                        readers.add(Thread.currentThread());
                        return super.read(bytes, offset, length);
                    }
                });

        assertEquals(new TransferOutcome.Exported(1), exportTo(DOCUMENT));

        assertEquals(1, databaseThread.jobs());
        assertEquals(Collections.singletonList(Thread.currentThread()), writers);
        // And read back without the database thread, whose one job was to read the check-ins
        assertFalse(readers.isEmpty());
    }

    @Test
    public void exportWithoutCheckInsWritesAFileThatCanBeImported() {
        assertEquals(new TransferOutcome.Exported(0), exportTo(documentToWrite()));

        assertEquals(written(), text(DocumentsContentResolver.written));
        assertEquals(new TransferOutcome.Imported(0, 0), importing(text(DocumentsContentResolver.written)));
    }

    @Test
    public void exportLeavesTheCheckInsAsTheyWere() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM);
        final List<LocalDateTime> before = provider.getAll();

        exportTo(documentToWrite());

        assertEquals(before, provider.getAll());
    }

    // A document that held a longer export must not keep the end of it
    @Test
    public void exportReplacesWhatTheDocumentHeld() {
        exportTo(documentToWrite());

        assertEquals(Collections.singletonList("wt"), DocumentsContentResolver.outputModes);
    }

    // Some file managers and cloud drives do not know the mode that empties a document, and
    // refuse it. An export to them must still work.
    @Test
    public void exportToAProviderThatRefusesToEmptyADocumentWritesItAllTheSame() {
        save(NINE_AM);
        DocumentsContentResolver.unsupportedModes.add("wt");

        assertEquals(new TransferOutcome.Exported(1), exportTo(documentToWrite()));

        assertEquals(Arrays.asList("wt", "w"), DocumentsContentResolver.outputModes);
        assertEquals(written("2026-01-05T09:00-05:00"), text(DocumentsContentResolver.written));
    }

    // Opened without being emptied, a document that held a longer export would keep the end
    // of it. Where the document is a file, the export cuts that off itself.
    @Test
    public void exportEmptiesAFileThatItsProviderDidNotEmpty() throws IOException {
        save(NINE_AM);
        DocumentsContentResolver.unsupportedModes.add("wt");
        final File file = new File(context.getCacheDir(), "older-export.csv");
        Files.write(file.toPath(), written(
                "2020-01-01T09:00-05:00", "2020-01-01T12:00-05:00", "2020-01-01T13:00-05:00",
                "2020-01-01T17:00-05:00").getBytes(StandardCharsets.UTF_8));
        // As a provider opens a file for "w": from the start, with what it holds left in place
        try (RandomAccessFile opened = new RandomAccessFile(file, "rw")) {
            shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new FileOutputStream(opened.getFD()));
            shadowOf(context.getContentResolver()).registerInputStreamSupplier(DOCUMENT, () -> reading(file));

            assertEquals(new TransferOutcome.Exported(1), exportTo(DOCUMENT));
        }

        final String inTheFile = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        assertEquals(written("2026-01-05T09:00-05:00"), inTheFile);
        assertEquals(new TransferOutcome.Imported(0, 1), importing(inTheFile));
    }

    // A document that is not a file to cut short, such as a pipe to a cloud drive's upload:
    // the export is written as it is
    @Test
    public void exportGoesOnWhenTheDocumentCannotBeEmptied() throws IOException {
        save(NINE_AM);
        DocumentsContentResolver.unsupportedModes.add("wt");
        final File file = new File(context.getCacheDir(), "upload.csv");
        final FileOutputStream closed = new FileOutputStream(new File(context.getCacheDir(), "closed"));
        closed.close();
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new FileOutputStream(file) {
            @Override
            public FileChannel getChannel() {
                // Its truncate fails, as a pipe's does
                return closed.getChannel();
            }
        });
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(DOCUMENT, () -> reading(file));

        assertEquals(new TransferOutcome.Exported(1), exportTo(DOCUMENT));

        assertEquals(
                written("2026-01-05T09:00-05:00"),
                new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void exportToAProviderThatRefusesBothWaysToWriteFails() {
        save(NINE_AM);
        DocumentsContentResolver.unsupportedModes.addAll(Arrays.asList("wt", "w"));

        assertEquals(TransferOutcome.ExportNotOpened.INSTANCE, exportTo(documentToWrite()));

        assertEquals(Arrays.asList("wt", "w"), DocumentsContentResolver.outputModes);
        assertEquals(0, DocumentsContentResolver.written.size());
    }

    @Test
    public void exportClosesTheDocumentAfterWritingItAndAfterReadingItBack() {
        final AtomicBoolean closed = new AtomicBoolean();
        final AtomicBoolean closedAfterReadingBack = new AtomicBoolean();
        final ByteArrayOutputStream document = new ByteArrayOutputStream() {
            @Override
            public void close() {
                closed.set(true);
            }
        };
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, document);
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(
                DOCUMENT,
                () -> new ByteArrayInputStream(document.toByteArray()) {
                    @Override
                    public void close() {
                        closedAfterReadingBack.set(true);
                    }
                });

        assertEquals(new TransferOutcome.Exported(0), exportTo(DOCUMENT));

        assertTrue(closed.get());
        assertTrue(closedAfterReadingBack.get());
    }

    // ---- An export is read back ----

    // What the user is told is an export must be a file the app imports: they find out
    // otherwise only when they need the backup. Here the provider does not empty a document
    // ("wt" refused), and the document is not a file that the export can cut short itself: the
    // end of the older, longer export that was in it stays behind the new one.
    @Test
    public void anExportWithTheEndOfAnOlderFileBehindItIsNotCalledAnExport() {
        save(NINE_AM);
        DocumentsContentResolver.unsupportedModes.add("wt");
        final byte[] older = written(
                "2020-01-01T09:00-05:00", "2020-01-01T12:00-05:00", "2020-01-01T13:00-05:00",
                "2020-01-01T17:00-05:00").getBytes(StandardCharsets.UTF_8);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new OutputStream() {
            private int position;

            @Override
            public void write(int b) {
                older[position++] = (byte) b;
            }
        });
        shadowOf(context.getContentResolver())
                .registerInputStreamSupplier(DOCUMENT, () -> new ByteArrayInputStream(older));

        // Its three lines, and then the end of the older file
        assertEquals(new TransferOutcome.ExportNotImportable(new CsvProblem.AfterTheEnd(4)), exportTo(DOCUMENT));

        assertTrue(new String(older, StandardCharsets.UTF_8).startsWith(written("2026-01-05T09:00-05:00")));
        assertTrue(new String(older, StandardCharsets.UTF_8).endsWith("mytime-check-ins-end-4,,,\r\n"));
        assertEquals(new TransferOutcome.ImportRejected(new CsvProblem.AfterTheEnd(4)), importFrom(DOCUMENT));
    }

    // More check-ins than an import takes cannot come in by an import, only by hand, one a
    // minute. If they did, the user is not told that the file is a backup.
    @Test(timeout = 120_000)
    public void anExportOfMoreCheckInsThanAnImportTakesIsNotCalledAnExport() {
        final List<Instant> oneTooMany = new ArrayList<>(CheckInCsv.MAX_CHECK_INS + 1);
        for (int i = 0; i <= CheckInCsv.MAX_CHECK_INS; i++) {
            oneTooMany.add(Instant.parse("2000-01-01T00:00:00Z").plusSeconds(60L * i));
        }
        assertEquals(CheckInCsv.MAX_CHECK_INS + 1, provider.saveCheckIns(withoutZone(oneTooMany)));

        assertEquals(
                new TransferOutcome.ExportNotImportable(CsvProblem.TooManyCheckIns.INSTANCE),
                exportTo(documentToWrite()));

        // One fewer is an export
        startWithAnEmptyDatabase();
        assertEquals(CheckInCsv.MAX_CHECK_INS, provider.saveCheckIns(withoutZone(oneTooMany.subList(1, oneTooMany.size()))));
        assertEquals(new TransferOutcome.Exported(CheckInCsv.MAX_CHECK_INS), exportTo(documentToWrite()));
    }

    // The days are the phone's: these are one evening in New York, and two days on UTC
    @Test
    public void anExportOfADayWithMoreCheckInsThanAnImportTakesIsNotCalledAnExport() {
        final List<Instant> oneTooManyOnOneDay = new ArrayList<>();
        for (int i = 0; i <= CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY; i++) {
            oneTooManyOnOneDay.add(Instant.parse("2026-01-06T23:30:00Z").plusSeconds(i));
        }
        assertEquals(CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY + 1, provider.saveCheckIns(withoutZone(oneTooManyOnOneDay)));

        assertEquals(
                new TransferOutcome.ExportNotImportable(new CsvProblem.TooManyOnOneDay(
                        CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY + 2, LocalDate.of(2026, 1, 6))),
                exportTo(documentToWrite()));
    }

    // A cloud drive takes the file in and uploads it afterwards. Read back at once, it may
    // give nothing yet, or the first part. That is not a file to call bad, nor one to call
    // good, wherever it is cut.
    @Test
    public void anExportThatIsNotAllThereWhenReadBackIsCalledNeitherGoodNorBad() {
        save(NINE_AM.withSecond(30), FIVE_PM);
        final byte[] whole =
                written("2026-01-05T09:00:30-05:00", "2026-01-05T17:00-05:00").getBytes(StandardCharsets.UTF_8);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());

        for (int length = 0; length <= whole.length; length++) {
            final byte[] start = Arrays.copyOf(whole, length);
            shadowOf(context.getContentResolver())
                    .registerInputStreamSupplier(DOCUMENT, () -> new ByteArrayInputStream(start));

            // Without its last line ending it is still the whole export
            assertEquals(
                    new String(start, StandardCharsets.UTF_8),
                    length < whole.length - 2
                            ? new TransferOutcome.ExportNotThereYet(2) : new TransferOutcome.Exported(2),
                    exportTo(DOCUMENT));
        }
    }

    // Cut in the middle of a line, the first part is one that a cloud drive is still
    // uploading: the export does not call it bad, and an import says it was cut short
    @Test
    public void anExportReadBackCutInTheMiddleOfALineIsNotCalledBad() {
        save(NINE_AM, FIVE_PM);
        final String whole = written("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00");
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());

        for (String start : Arrays.asList(
                HEADER_V2 + "2026-01-05T09:00-05:00,America/New_York,,\r\n2026-01-05T17",
                HEADER_V2 + "2026-01-05T09:00-05:00,America/New_York,,\r\n2026-01-05T17:00-0",
                HEADER_V2 + "2026-01-05T09:00-05:00,America/New_York,,\r\n2026-01-05T17:00-05:00,America/New_York,,\r\nmytime-check-ins-en",
                HEADER_V2 + "2026-01-05T09:00-05:00,America/New_York,,\r\n2026-01-05T17:00-05:00,America/New_York,,\r\nmytime-check-ins-end-")) {
            assertTrue(whole.startsWith(start));
            shadowOf(context.getContentResolver()).registerInputStreamSupplier(
                    DOCUMENT, () -> new ByteArrayInputStream(start.getBytes(StandardCharsets.UTF_8)));

            assertEquals(start, new TransferOutcome.ExportNotThereYet(2), exportTo(DOCUMENT));
            assertEquals(
                    start,
                    new TransferOutcome.ImportRejected(new CsvProblem.CutShort(start.contains("mytime-check-ins-en") ? 3 : 2)),
                    importFrom(DOCUMENT));
        }
    }

    // Or it gives the file that the export replaces, until the new one has arrived: last
    // month's export, which is a good file, or anything else the user chose to replace
    @Test
    public void anExportThatReadsBackAsAnotherFileIsCalledNeitherGoodNorBad() {
        save(NINE_AM, FIVE_PM);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());

        for (String stored : Arrays.asList(
                written("2026-01-05T09:00-05:00"),
                written("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00", "2026-01-06T09:00-05:00"),
                written("2026-01-05T09:00-05:00", "2026-01-05T17:01-05:00"),
                written("2026-01-05T17:00-05:00", "2026-01-05T09:00-05:00"),
                // The same moments, and not where they were made
                written("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00").replace("America/New_York", ""),
                "x", "Date,Hours\r\n2026-01-05,8\r\n", HEADER + "lunch\r\n", "mytime-check-ins-v2\r\n")) {
            shadowOf(context.getContentResolver()).registerInputStreamSupplier(
                    DOCUMENT, () -> new ByteArrayInputStream(stored.getBytes(StandardCharsets.UTF_8)));

            assertEquals(stored, new TransferOutcome.ExportNotThereYet(2), exportTo(DOCUMENT));
        }
    }

    // ---- One at a time ----

    // Two exports to one document. The first is slow to write; the second has one check-in
    // more, and must be the one that the document ends up with.
    @Test(timeout = 60_000)
    public void transfersOfOneDocumentTakeTurnsAndOthersDoNotWait() throws Exception {
        save(NINE_AM);
        final CountDownLatch writing = new CountDownLatch(1);
        final CountDownLatch goOn = new CountDownLatch(1);
        final List<String> writes = Collections.synchronizedList(new ArrayList<>());
        shadowOf(context.getContentResolver()).registerOutputStreamSupplier(DOCUMENT, () -> new ByteArrayOutputStream() {
            @Override
            public void close() {
                final boolean first = writing.getCount() == 1;
                writing.countDown();
                if (first) {
                    awaiting(goOn);
                }
                writes.add(text(this));
            }
        });
        shadowOf(context.getContentResolver())
                .registerInputStreamSupplier(DOCUMENT, () -> new ByteArrayInputStream(new byte[0]));
        final ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            final Future<TransferOutcome> first = threads.submit(() -> exportTo(DOCUMENT));
            awaiting(writing);
            save(FIVE_PM);
            final Future<TransferOutcome> second = threads.submit(() -> exportTo(DOCUMENT));

            // Another document is not held up by this one
            final Uri another = Uri.parse("content://com.example.documents/document/8");
            Documents.writable(context, another);
            assertEquals(new TransferOutcome.Exported(2), exportTo(another));
            // Time for the second to write, if nothing held it back
            Thread.sleep(200);
            assertEquals(Collections.emptyList(), writes);
            assertFalse(second.isDone());

            goOn.countDown();
            first.get();
            second.get();
            assertEquals(
                    Arrays.asList(
                            written("2026-01-05T09:00-05:00"),
                            written("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00")),
                    writes);
        } finally {
            goOn.countDown();
            threads.shutdown();
        }
    }

    // A provider that blocks when the document is read back. The export is written, and the
    // user must be told, and be able to export to the same document again.
    @Test(timeout = 60_000)
    public void anExportWhoseReadBackHangsIsReportedAsNotChecked() {
        save(NINE_AM, FIVE_PM);
        transfer = new CheckInTransfer(context, provider, databaseThread, 200);
        final CountDownLatch never = new CountDownLatch(1);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(DOCUMENT, () -> new InputStream() {
            @Override
            public int read() {
                awaiting(never);
                return -1;
            }
        });
        try {
            assertEquals(new TransferOutcome.ExportUnchecked(2), exportTo(DOCUMENT));

            assertEquals(new TransferOutcome.Exported(2), exportTo(documentToWrite()));
        } finally {
            never.countDown();
        }
    }

    // Written, as far as anyone can tell. The user is told that it was not checked.
    @Test
    public void anExportThatCannotBeReadBackSaysSo() {
        save(NINE_AM, FIVE_PM);
        shadowOf(context.getContentResolver()).registerOutputStream(DOCUMENT, new ByteArrayOutputStream());

        DocumentsContentResolver.readsNothing = true;
        assertEquals(new TransferOutcome.ExportUnchecked(2), exportTo(DOCUMENT));

        DocumentsContentResolver.readsNothing = false;
        DocumentsContentResolver.readFailure = new SecurityException("the document is write-only");
        assertEquals(new TransferOutcome.ExportUnchecked(2), exportTo(DOCUMENT));

        DocumentsContentResolver.readFailure = new FileNotFoundException("the upload is not there yet");
        assertEquals(new TransferOutcome.ExportUnchecked(2), exportTo(DOCUMENT));

        DocumentsContentResolver.readFailure = null;
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(DOCUMENT, () -> new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("the connection was lost");
            }
        });
        assertEquals(new TransferOutcome.ExportUnchecked(2), exportTo(DOCUMENT));
    }

    @Test
    public void exportReportsADocumentThatCannotBeOpened() {
        save(NINE_AM);

        DocumentsContentResolver.failure = new FileNotFoundException("the document was deleted");
        assertEquals(TransferOutcome.ExportNotOpened.INSTANCE, exportTo(DOCUMENT));

        // What another app's documents provider throws comes through as it is
        DocumentsContentResolver.failure = new SecurityException("access was withdrawn");
        assertEquals(TransferOutcome.ExportNotOpened.INSTANCE, exportTo(DOCUMENT));

        DocumentsContentResolver.failure = new IllegalStateException("the provider has a bug");
        assertEquals(TransferOutcome.ExportNotOpened.INSTANCE, exportTo(DOCUMENT));
    }

    @Test
    public void exportReportsADocumentThatDoesNotOpen() {
        DocumentsContentResolver.opensNothing = true;

        assertEquals(TransferOutcome.ExportNotOpened.INSTANCE, exportTo(DOCUMENT));
    }

    // The document may be an older export that the user chose to replace. Opening it empties
    // it, so the check-ins are read first.
    @Test
    public void anExportThatCannotReadTheCheckInsLeavesTheDocumentAlone() {
        save(NINE_AM);
        final Uri document = documentToWrite();
        Databases.loseTheCheckIns(context);

        assertEquals(TransferOutcome.ExportNotStarted.INSTANCE, exportTo(document));

        assertNull("the document was opened", DocumentsContentResolver.outputMode);
        assertEquals(TransferOutcome.ExportNotStarted.INSTANCE, await(continuation -> transfer.exportTo(
                document,
                () -> {
                    throw new AssertionError("said that it was about to open the document");
                },
                continuation)));
        assertEquals(0, DocumentsContentResolver.written.size());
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

        assertEquals(TransferOutcome.ExportFailed.INSTANCE, exportTo(DOCUMENT));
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

        assertEquals(TransferOutcome.ExportFailed.INSTANCE, exportTo(DOCUMENT));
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
        final List<CheckIn> exported = CheckIns.allOf(provider);
        assertEquals(8, exported.size());

        assertEquals(new TransferOutcome.Exported(8), exportTo(documentToWrite()));
        final String file = text(DocumentsContentResolver.written);
        startWithAnEmptyDatabase();

        assertEquals(new TransferOutcome.Imported(8, 0), importing(file));
        assertEquals(exported, CheckIns.allOf(provider));
        // And what it exports is the same file again
        exportTo(documentToWrite());
        assertEquals(file, text(DocumentsContentResolver.written));
    }

    // Where the clocks change. 01:30 on 2 November 2025 comes twice in New York, an hour apart.
    @Test
    public void theRoundTripIsExactWhereTheClocksChange() {
        save(
                // 9 March 2025: 02:00 to 03:00 does not exist
                LocalDateTime.of(2025, 3, 9, 1, 59),
                LocalDateTime.of(2025, 3, 9, 3, 0),
                // 2 November 2025: 01:00 to 02:00 happens twice
                LocalDateTime.of(2025, 11, 2, 0, 59),
                LocalDateTime.of(2025, 11, 2, 2, 0));
        final Instant firstHalfPastOne = Instant.parse("2025-11-02T05:30:00Z");
        final Instant secondHalfPastOne = Instant.parse("2025-11-02T06:30:00Z");
        assertEquals(2, provider.saveCheckIns(withoutZone(Arrays.asList(firstHalfPastOne, secondHalfPastOne))));
        final List<CheckIn> exported = CheckIns.allOf(provider);

        exportTo(documentToWrite());
        final String file = text(DocumentsContentResolver.written);
        assertTrue(file, file.contains("2025-11-02T01:30-04:00,,,\r\n2025-11-02T01:30-05:00,,,\r\n"));
        startWithAnEmptyDatabase();

        assertEquals(new TransferOutcome.Imported(6, 0), importing(file));
        assertEquals(exported, CheckIns.allOf(provider));
    }

    // A new phone in another country: the check-ins are the same moments there
    @Test
    public void theRoundTripIsExactIntoAnotherTimeZone() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM, LocalDateTime.of(2026, 7, 6, 9, 0));
        final List<CheckIn> exported = CheckIns.allOf(provider);
        exportTo(documentToWrite());
        final String file = text(DocumentsContentResolver.written);
        startWithAnEmptyDatabase();

        timeZone.moveTo("Asia/Kolkata");

        assertEquals(new TransferOutcome.Imported(4, 0), importing(file));
        assertEquals(exported, CheckIns.allOf(provider));
        // Shown as the old phone would show them there: 09:00 in New York is 19:30 in Kolkata
        assertEquals(LocalDateTime.of(2026, 1, 5, 19, 30), provider.getAll().get(3));
    }

    // The user travels, then imports the export made at home, into the same database. Every
    // check-in in it is saved already, whatever time it shows as here.
    @Test
    public void importingAnExportAfterTheTimeZoneChangedAddsNothing() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM);
        final List<CheckIn> before = CheckIns.allOf(provider);
        exportTo(documentToWrite());
        final String file = text(DocumentsContentResolver.written);

        timeZone.moveTo("America/Los_Angeles");

        assertEquals(new TransferOutcome.Imported(0, 3), importing(file));
        assertEquals(before, CheckIns.allOf(provider));
    }

    // Before the app had its duplicate rule, a second tap in the same minute was saved. A
    // database that old has such pairs, and a backup that dropped one would change that day.
    @Test
    public void twoCheckInsInOneMinuteBothComeBack() {
        assertEquals(5, provider.saveCheckIns(withoutZone(Arrays.asList(
                // As the app saved a double tap from 2024 on: twice the same moment
                moment(NINE_AM), moment(NINE_AM),
                // And as it did before, with the seconds
                moment(NOON.withSecond(10)), moment(NOON.withSecond(40)),
                moment(FIVE_PM)))));
        final List<CheckIn> exported = CheckIns.allOf(provider);
        assertEquals(5, exported.size());
        exportTo(documentToWrite());
        final String file = text(DocumentsContentResolver.written);
        startWithAnEmptyDatabase();

        assertEquals(new TransferOutcome.Imported(5, 0), importing(file));
        assertEquals(exported, CheckIns.allOf(provider));
        // And they are there now, so the same file again adds nothing
        assertEquals(new TransferOutcome.Imported(0, 5), importing(file));
        assertEquals(exported, CheckIns.allOf(provider));
    }

    @Test
    public void importingTheSameFileAgainAddsNothing() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM);
        exportTo(documentToWrite());
        final String file = text(DocumentsContentResolver.written);
        startWithAnEmptyDatabase();
        assertEquals(new TransferOutcome.Imported(3, 0), importing(file));
        final List<CheckIn> afterTheFirstImport = CheckIns.allOf(provider);

        assertEquals(new TransferOutcome.Imported(0, 3), importing(file));
        assertEquals(afterTheFirstImport, CheckIns.allOf(provider));
    }

    @Test
    public void importingIntoTheDatabaseTheFileCameFromAddsNothing() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM);
        final List<CheckIn> before = CheckIns.allOf(provider);
        exportTo(documentToWrite());

        assertEquals(new TransferOutcome.Imported(0, 3), importing(text(DocumentsContentResolver.written)));
        assertEquals(before, CheckIns.allOf(provider));
    }

    // The new phone is somewhere else than each of the check-ins was. One is from before the app saved
    // the zone, and a phone in the zone the clocks change in is not needed to tell the two 01:30s apart.
    @Test
    public void everyZoneComesBackWhereverTheFileIsImported() {
        final List<CheckIn> checkIns = Arrays.asList(
                new CheckIn(Instant.parse("2025-03-09T06:59:00Z"), "America/New_York"),
                new CheckIn(Instant.parse("2025-03-09T07:00:00Z"), "America/New_York"),
                new CheckIn(Instant.parse("2025-11-02T05:30:00Z"), "America/New_York"),
                new CheckIn(Instant.parse("2025-11-02T06:30:00Z"), "America/New_York"),
                new CheckIn(Instant.parse("2026-01-05T14:00:30Z"), null),
                new CheckIn(Instant.parse("2026-01-05T22:00:00Z"), "Europe/London"),
                new CheckIn(Instant.parse("2026-01-06T08:00:00Z"), "Mars/Olympus_Mons"));
        assertEquals(7, provider.saveCheckIns(checkIns));
        final List<CheckIn> exported = CheckIns.allOf(provider);
        assertEquals(new TransferOutcome.Exported(7), exportTo(documentToWrite()));
        final String file = text(DocumentsContentResolver.written);
        assertTrue(file, file.contains("\r\n2025-03-09T01:59-05:00,America/New_York,,\r\n2025-03-09T03:00-04:00,America/New_York,,\r\n"));
        assertTrue(file, file.contains("\r\n2026-01-05T09:00:30-05:00,,,\r\n2026-01-05T22:00Z,Europe/London,,\r\n"));

        for (String zone : Arrays.asList("Asia/Kolkata", "Pacific/Auckland", "America/New_York")) {
            startWithAnEmptyDatabase();
            timeZone.moveTo(zone);
            assertEquals(new TransferOutcome.Imported(7, 0), importing(file));
            assertEquals(exported, CheckIns.allOf(provider));
            // And from there once more
            assertEquals(new TransferOutcome.Exported(7), exportTo(documentToWrite()));
            final String again = text(DocumentsContentResolver.written);
            startWithAnEmptyDatabase();
            assertEquals(new TransferOutcome.Imported(7, 0), importing(again));
            assertEquals(exported, CheckIns.allOf(provider));
        }
        // Back in New York, it is the same file
        exportTo(documentToWrite());
        assertEquals(file, text(DocumentsContentResolver.written));
    }

    // A night shift is one on the new phone too, and a day from before the app had them stays two
    @Test
    public void theDaysOfShiftsComeBack() {
        final LocalDate day = LocalDate.of(2026, 1, 5);
        final List<CheckIn> checkIns = List.of(
                new CheckIn(Instant.parse("2026-01-06T11:00:00Z"), "America/New_York", day),
                new CheckIn(Instant.parse("2026-01-06T03:00:00Z"), null, day),
                new CheckIn(Instant.parse("2026-01-03T11:00:00Z"), null),
                new CheckIn(Instant.parse("2026-01-03T03:00:00Z"), null));
        assertEquals(4, provider.saveCheckIns(checkIns));
        final List<CheckIn> exported = CheckIns.allOf(provider);
        assertEquals(checkIns, exported);
        assertEquals(new TransferOutcome.Exported(4), exportTo(documentToWrite()));
        final String file = text(DocumentsContentResolver.written);

        startWithAnEmptyDatabase();

        assertEquals(new TransferOutcome.Imported(4, 0), importing(file));
        assertEquals(exported, CheckIns.allOf(provider));
    }

    // The same minute in each of two lists, a name that a CSV file needs quotes for, and a list that is empty
    @Test
    public void eachListComesBackWithItsOwnCheckIns() {
        final long second = provider.addList("Guitar, \"loud\"", "Work");
        provider.addList("Empty", null);
        final List<CheckIn> work = List.of(
                new CheckIn(Instant.parse("2026-01-05T14:00:00Z"), "America/New_York"),
                new CheckIn(Instant.parse("2026-01-05T22:00:00Z"), "America/New_York"));
        final List<CheckIn> guitar = List.of(
                new CheckIn(Instant.parse("2026-01-05T14:00:00Z"), "America/New_York"),
                new CheckIn(Instant.parse("2026-01-05T15:00:00Z"), "Europe/London"));
        provider.saveCheckIns(work, TimeList.FIRST);
        provider.saveCheckIns(guitar, second);
        assertEquals(new TransferOutcome.Exported(4), exportTo(documentToWrite()));
        final String file = text(DocumentsContentResolver.written);
        assertTrue(file, file.contains("\r\n2026-01-05T17:00-05:00,America/New_York,,Work\r\n"));
        assertTrue(file, file.contains("\r\n2026-01-05T15:00Z,Europe/London,,\"Guitar, \"\"loud\"\"\"\r\n"));

        for (String zone : List.of("Asia/Kolkata", "America/New_York")) {
            startWithAnEmptyDatabase();
            timeZone.moveTo(zone);
            final TransferOutcome.Imported imported = (TransferOutcome.Imported) importing(file);
            assertEquals(4, imported.getAdded());
            assertEquals(List.of("Work", "Guitar, \"loud\""), provider.getLists().stream().map(TimeList::getName).toList());
            assertEquals(new TransferOutcome.Exported(4), exportTo(documentToWrite()));
            assertEquals(file, text(DocumentsContentResolver.written));
            // Into itself, it adds nothing
            assertEquals(0, ((TransferOutcome.Imported) importing(file)).getAdded());
        }
    }

    // Two names can be the same once the letters that tell them apart are lost
    @Test
    public void aNameThatAnotherEncodingHasDamagedIsRefused() {
        final String file = HEADER_V2 + "2026-01-05T09:00-05:00,America/New_York,,B\u00e4r\r\nmytime-check-ins-end-1,,,\r\n";
        shadowOf(context.getContentResolver())
                .registerInputStream(DOCUMENT, new ByteArrayInputStream(file.getBytes(StandardCharsets.ISO_8859_1)));
        assertEquals(new TransferOutcome.ImportRejected(new CsvProblem.NotAListName(2)), importFrom(DOCUMENT));
        assertEquals(1, provider.getLists().size());
    }

    // The database is new, and the preferences are not
    @Test
    public void aListThatAnImportMakesHasNoTarget() {
        final Preferences preferences = new Preferences(context);
        preferences.setTarget(2, Duration.ofMinutes(45));
        preferences.setTarget(TimeList.FIRST, Duration.ofHours(7));
        importing(HEADER_V2 + "2026-01-05T09:00-05:00,,,Work\r\n2026-01-05T09:00-05:00,,,Reading\r\nmytime-check-ins-end-2,,,\r\n");
        assertEquals("Reading", provider.getLists().get(1).getName());
        assertNull(preferences.targetOf(provider.getLists().get(1).getId()));
        assertEquals(Duration.ofHours(7), preferences.targetOf(TimeList.FIRST));
    }

    // ---- Import ----

    // An offset is not a zone: -05:00 is New York in winter, and Chicago in summer
    @Test
    public void aFileOfAnOlderVersionGivesCheckInsWithoutAZone() {
        assertEquals(
                new TransferOutcome.Imported(2, 0),
                importing(export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00")));

        assertEquals(
                CheckIns.withoutZone(Arrays.asList(moment(FIVE_PM), moment(NINE_AM))), CheckIns.allOf(provider));
    }

    // An import never changes a check-in: not to add a zone to it either, nor to take it away
    @Test
    public void aSavedCheckInKeepsTheZoneItHasOrHasNot() {
        assertEquals(1, provider.saveCheckIns(CheckIns.withoutZone(Arrays.asList(moment(NINE_AM)))));
        save(FIVE_PM);
        final List<CheckIn> before = CheckIns.allOf(provider);

        assertEquals(
                new TransferOutcome.Imported(0, 2),
                importing(written("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00")));
        assertEquals(before, CheckIns.allOf(provider));
        assertEquals(
                new TransferOutcome.Imported(0, 2),
                importing(export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00")));
        assertEquals(before, CheckIns.allOf(provider));
    }

    @Test
    public void anOverlappingFileAddsOnlyTheNewCheckIns() {
        save(NINE_AM, NOON, FIVE_PM);

        assertEquals(
                new TransferOutcome.Imported(2, 3),
                importing(export(
                        "2026-01-04T17:00-05:00",
                        "2026-01-05T09:00-05:00",
                        "2026-01-05T12:00-05:00",
                        "2026-01-05T17:00-05:00",
                        "2026-01-06T09:00-05:00")));

        assertEquals(
                Arrays.asList(NINE_AM.plusDays(1), FIVE_PM, NOON, NINE_AM, FIVE_PM.minusDays(1)),
                provider.getAll());
    }

    @Test
    public void importKeepsTheCheckInsThatAreNotInTheFile() {
        save(NINE_AM, NOON.withSecond(30), FIVE_PM);

        assertEquals(new TransferOutcome.Imported(1, 0), importing(export("2026-01-06T09:00")));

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
                importing(export("2026-01-05T08:59", "2026-01-05T09:00", "2026-01-05T09:01")));

        assertEquals(
                Arrays.asList(NINE_AM.plusMinutes(1), NINE_AM.withSecond(30), NINE_AM.minusMinutes(1)),
                provider.getAll());
    }

    // What the file holds is what goes in, also the same moment twice: that is what a double
    // tap left in the database before the app had its duplicate rule
    @Test
    public void aMomentThatIsInTheFileTwiceIsImportedTwice() {
        assertEquals(
                new TransferOutcome.Imported(4, 0),
                importing(export(
                        "2026-01-05T09:00-05:00",
                        "2026-01-05T09:01-05:00",
                        "2026-01-05T09:00-05:00",
                        // The same moment as the line before it, written as a phone in Kolkata would
                        "2026-01-05T19:30+05:30")));

        assertEquals(Arrays.asList(NINE_AM.plusMinutes(1), NINE_AM, NINE_AM, NINE_AM), provider.getAll());
    }

    // A file written by hand, or changed in a spreadsheet: times without an offset are local
    // times where the phone is
    @Test
    public void timesWithoutAnOffsetAreImportedAsLocalTimes() {
        save(NOON);

        assertEquals(
                new TransferOutcome.Imported(2, 1),
                importing(export("2026-01-05T09:00", "2026-01-05T12:00", "2026-07-06T09:00")));

        assertEquals(Arrays.asList(LocalDateTime.of(2026, 7, 6, 9, 0), NOON, NINE_AM), provider.getAll());
        assertEquals(Instant.parse("2026-07-06T13:00:00Z"), provider.getAllInstants().get(0));
    }

    // The database is not touched for a file that is not going in, and for one that is, only
    // on its own thread and all at once. The document is read on the caller's thread.
    @Test
    public void importGoesToTheDatabaseThreadOnlyToSaveAFileThatIsGood() {
        final Set<Thread> readers = new HashSet<>();
        final String file = export("2026-01-05T09:00-05:00", "2026-01-05T17:00-05:00");
        shadowOf(context.getContentResolver()).registerInputStream(
                DOCUMENT,
                new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8)) {
                    @Override
                    public synchronized int read(byte[] bytes, int offset, int length) {
                        readers.add(Thread.currentThread());
                        return super.read(bytes, offset, length);
                    }
                });

        assertEquals(new TransferOutcome.Imported(2, 0), importFrom(DOCUMENT));

        assertEquals(1, databaseThread.jobs());
        assertEquals(Collections.singleton(Thread.currentThread()), readers);

        assertRejected(new CsvProblem.NotACheckIn(3, "lunch"), HEADER + "2026-01-06T09:00-05:00\r\nlunch\r\n");
        DocumentsContentResolver.opensNothing = true;
        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, importFrom(DOCUMENT));
        assertEquals(1, databaseThread.jobs());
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
                        + "\"mytime-check-ins-end-3\"\r\n"
                        + "\r\n"));

        assertEquals(Arrays.asList(FIVE_PM, NOON, NINE_AM), provider.getAll());
    }

    @Test
    public void aFileWithOnlyTheHeaderImportsNothing() {
        save(NINE_AM);

        assertEquals(new TransferOutcome.Imported(0, 0), importing(export()));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    @Test
    public void importClosesTheDocument() {
        final AtomicBoolean closed = new AtomicBoolean();
        shadowOf(context.getContentResolver()).registerInputStream(
                DOCUMENT,
                new ByteArrayInputStream((export("2026-01-05T09:00")).getBytes(StandardCharsets.UTF_8)) {
                    @Override
                    public void close() {
                        closed.set(true);
                    }
                });

        assertEquals(new TransferOutcome.Imported(1, 0), importFrom(DOCUMENT));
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
        assertRejected(new CsvProblem.NewerFormat("3"), "mytime-check-ins-v3\r\n" + newCheckIns);
        final String withAList = written("2026-01-06T09:00-05:00", "2026-01-06T17:00-05:00")
                .replace("17:00-05:00,America/New_York,,", "17:00-05:00,America/New_York,," + "g".repeat(41));
        assertRejected(new CsvProblem.NotAListName(3), withAList);
        assertRejected(
                new CsvProblem.NotACheckIn(2, "2026-02-30T09:00"), HEADER + "2026-02-30T09:00\r\n" + newCheckIns);
        assertRejected(new CsvProblem.NotACheckIn(4, "17:00"), HEADER + newCheckIns + "17:00\r\n");
        assertRejected(new CsvProblem.NotACheckIn(4, "2026-01-07T09:0"), HEADER + newCheckIns + "2026-01-07T09:0\r\n");
        assertRejected(
                new CsvProblem.LineTooLong(4),
                HEADER + newCheckIns + "9".repeat(CheckInCsv.MAX_LINE_LENGTH + 1) + "\r\n");
        assertRejected(new CsvProblem.NotAnExport(1), "{\"checkIns\": [\"2026-01-06T09:00\"]}");
        // More on one day than the list can show
        final StringBuilder longDay = new StringBuilder(HEADER);
        for (int i = 0; i <= CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY; i++) {
            longDay.append(Instant.parse("2026-01-06T15:00:00Z").plusSeconds(i)).append("\r\n");
        }
        assertRejected(
                new CsvProblem.TooManyOnOneDay(CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY + 2, LocalDate.of(2026, 1, 6)),
                longDay + "mytime-check-ins-end-" + (CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY + 1) + "\r\n");
        // Cut short, or put together from two
        assertRejected(new CsvProblem.CutShort(3), HEADER + newCheckIns);
        assertRejected(new CsvProblem.CutShort(1), HEADER);
        assertRejected(new CsvProblem.CutShort(3), HEADER + newCheckIns + "2026-01-07T09:0");
        assertRejected(new CsvProblem.WrongCount(4, 3, 2), HEADER + newCheckIns + "mytime-check-ins-end-3\r\n");
        assertRejected(
                new CsvProblem.AfterTheEnd(5),
                HEADER + newCheckIns + "mytime-check-ins-end-2\r\n" + "2026-01-07T09:00\r\n");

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
        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, importFrom(DOCUMENT));

        DocumentsContentResolver.failure = new SecurityException("access was withdrawn");
        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, importFrom(DOCUMENT));

        DocumentsContentResolver.failure = new IllegalArgumentException("the provider does not know it");
        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, importFrom(DOCUMENT));

        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    @Test
    public void importReportsADocumentThatDoesNotOpen() {
        DocumentsContentResolver.opensNothing = true;

        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, importFrom(DOCUMENT));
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

        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, importFrom(DOCUMENT));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // One transaction: the database refuses the third check-in of the file, after it took two
    @Test
    public void anImportTheDatabaseDoesNotTakeInFullChangesNothing() {
        save(NINE_AM);
        Databases.refuseToSave(context, moment(FIVE_PM.plusDays(1)));

        assertEquals(
                TransferOutcome.ImportNotSaved.INSTANCE,
                importing(export("2026-01-06T09:00", "2026-01-06T12:00", "2026-01-06T17:00", "2026-01-07T09:00")));

        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
        // Without that check-in, the same file goes in
        assertEquals(
                new TransferOutcome.Imported(2, 0),
                importing(export("2026-01-06T09:00", "2026-01-06T12:00")));
        assertEquals(Arrays.asList(NOON.plusDays(1), NINE_AM.plusDays(1), NINE_AM), provider.getAll());
    }

    // ---- A very large file ----

    @Test(timeout = 120_000)
    public void importsAndExportsAsManyCheckInsAsAFileMayHold() {
        final List<Instant> checkIns = new ArrayList<>(CheckInCsv.MAX_CHECK_INS);
        final StringBuilder file = new StringBuilder(HEADER);
        // Four a day, for sixty-eight years
        final int[] hours = {8, 12, 13, 17};
        for (int i = 0; i < CheckInCsv.MAX_CHECK_INS; i++) {
            final ZonedDateTime checkIn = LocalDateTime.of(1958, 1, 1, hours[i % 4], 0).plusDays(i / 4)
                    .atZone(ZoneId.systemDefault());
            checkIns.add(checkIn.toInstant());
            file.append(checkIn.toOffsetDateTime()).append("\r\n");
        }
        file.append("mytime-check-ins-end-").append(CheckInCsv.MAX_CHECK_INS).append("\r\n");

        assertEquals(new TransferOutcome.Imported(CheckInCsv.MAX_CHECK_INS, 0), importing(file.toString()));

        Collections.reverse(checkIns);
        assertEquals(checkIns, provider.getAllInstants());
        assertEquals(new TransferOutcome.Imported(0, CheckInCsv.MAX_CHECK_INS), importing(file.toString()));
        assertEquals(new TransferOutcome.Exported(CheckInCsv.MAX_CHECK_INS), exportTo(documentToWrite()));
        assertEquals(
                // In the format of now, without a zone for any of them
                file.toString().replace("\r\n", ",,,\r\n").replace("mytime-check-ins-v1,,,\r\n", HEADER_V2),
                text(DocumentsContentResolver.written));
    }

    // What the app exports, it can import: so it does not take in more, over several files,
    // than one file may hold
    @Test(timeout = 120_000)
    public void anImportDoesNotTakeTheDatabasePastWhatAFileMayHold() {
        save(NINE_AM, FIVE_PM);
        final String[] lines = new String[CheckInCsv.MAX_CHECK_INS - 1];
        final Instant first = Instant.parse("2000-01-01T00:00:00Z");
        for (int i = 0; i < lines.length; i++) {
            lines[i] = first.plusSeconds(60L * i).toString();
        }

        assertEquals(TransferOutcome.ImportTooManyInAll.INSTANCE, importing(export(lines)));
        assertEquals(Arrays.asList(FIVE_PM, NINE_AM), provider.getAll());

        // One line fewer fits, and what is exported then goes back in
        assertEquals(
                new TransferOutcome.Imported(CheckInCsv.MAX_CHECK_INS - 2, 0),
                importing(export(Arrays.copyOf(lines, lines.length - 1))));
        assertEquals(new TransferOutcome.Exported(CheckInCsv.MAX_CHECK_INS), exportTo(documentToWrite()));
        assertEquals(
                new TransferOutcome.Imported(0, CheckInCsv.MAX_CHECK_INS),
                importing(text(DocumentsContentResolver.written)));
        // A file of nothing new is never too much
        assertEquals(new TransferOutcome.Imported(0, 2), importing(export(lines[0], lines[1])));
        assertEquals(TransferOutcome.ImportTooManyInAll.INSTANCE, importing(export(lines[lines.length - 1])));
    }

    // The limit for a day is on what the day would hold. Ten check-ins saved for a day, and
    // a file that is itself just under the most for a day, in other minutes of that day:
    // together too many, and an export of them would be refused as a file.
    @Test
    public void anImportDoesNotLeaveADayWithMoreThanAFileMayHoldForADay() {
        final Instant morning = Instant.parse("2026-01-06T13:00:00Z");
        final List<Instant> tenSaved = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tenSaved.add(morning.minusSeconds(60L * (i + 1)));
        }
        assertEquals(10, provider.saveCheckIns(withoutZone(tenSaved)));
        final String[] fiveShortOfTheMost = new String[CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY - 5];
        for (int i = 0; i < fiveShortOfTheMost.length; i++) {
            fiveShortOfTheMost[i] = morning.plusSeconds(i).toString();
        }

        assertEquals(
                new TransferOutcome.ImportTooManyOnOneDay(LocalDate.of(2026, 1, 6)),
                importing(export(fiveShortOfTheMost)));
        assertEquals(10, provider.getAll().size());

        // Ten fewer fit: the day is full, and what is exported then goes back in
        assertEquals(
                new TransferOutcome.Imported(CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY - 10, 0),
                importing(export(Arrays.copyOf(fiveShortOfTheMost, CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY - 10))));
        final List<Instant> fullDay = provider.getAllInstants();
        assertEquals(CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY, fullDay.size());
        exportTo(documentToWrite());
        final String file = text(DocumentsContentResolver.written);
        startWithAnEmptyDatabase();
        assertEquals(new TransferOutcome.Imported(CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY, 0), importing(file));
        assertEquals(fullDay, provider.getAllInstants());
    }

    // Two files, each well under the most for a day, for the same day
    @Test
    public void twoImportsForOneDayDoNotLeaveItWithMoreThanAFileMayHoldForADay() {
        final String[] first = new String[3_000];
        final String[] second = new String[3_000];
        for (int i = 0; i < 3_000; i++) {
            first[i] = Instant.parse("2026-01-06T13:00:00Z").plusSeconds(i).toString();
            // From the minute after the first file's last
            second[i] = Instant.parse("2026-01-06T14:00:00Z").plusSeconds(i).toString();
        }
        assertEquals(new TransferOutcome.Imported(3_000, 0), importing(export(first)));
        final List<Instant> afterTheFirst = provider.getAllInstants();

        assertEquals(new TransferOutcome.ImportTooManyOnOneDay(LocalDate.of(2026, 1, 6)), importing(export(second)));

        assertEquals(afterTheFirst, provider.getAllInstants());
        // The same file for the day after goes in
        for (int i = 0; i < 3_000; i++) {
            second[i] = Instant.parse("2026-01-07T14:00:00Z").plusSeconds(i).toString();
        }
        assertEquals(new TransferOutcome.Imported(3_000, 0), importing(export(second)));
    }

    // ---- Addresses that are not a document ----

    // The address comes from whichever app answered the request for a file. The content
    // resolver opens "file:" addresses too, and this app's own files are among them.
    @Test
    public void exportDoesNotWriteToAnAddressThatIsNotADocument() throws IOException {
        save(NINE_AM);
        final File file = new File(context.getFilesDir(), "not-a-document.csv");
        Files.write(file.toPath(), "as it was".getBytes(StandardCharsets.UTF_8));
        final Uri address = Uri.fromFile(file);
        // Even if it would open
        shadowOf(context.getContentResolver()).registerOutputStream(address, new FileOutputStream(file));
        Files.write(file.toPath(), "as it was".getBytes(StandardCharsets.UTF_8));

        assertEquals(TransferOutcome.ExportNotOpened.INSTANCE, exportTo(address));

        assertEquals("as it was", new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        assertNull(DocumentsContentResolver.outputMode);
    }

    @Test
    public void importDoesNotReadAnAddressThatIsNotADocument() throws IOException {
        final File file = new File(context.getFilesDir(), "not-a-document.csv");
        Files.write(file.toPath(), (export("2026-01-05T09:00-05:00")).getBytes(StandardCharsets.UTF_8));
        final Uri address = Uri.fromFile(file);
        shadowOf(context.getContentResolver()).registerInputStream(address, new FileInputStream(file));

        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, importFrom(address));
        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, importFrom(Uri.parse("https://example.com/a.csv")));
        assertEquals(TransferOutcome.ImportUnreadable.INSTANCE, importFrom(Uri.parse("a.csv")));

        assertEquals(Collections.emptyList(), provider.getAll());
        assertEquals(0, databaseThread.jobs());
        // The log says what kind of address it was, not which: it may name the user's files
        final List<String> logged = new ArrayList<>();
        for (ShadowLog.LogItem item : ShadowLog.getLogsForTag(CheckInTransfer.TAG)) {
            logged.add(item.msg);
        }
        assertEquals(
                Arrays.asList(
                        "Not a document: scheme file",
                        "Not a document: scheme https",
                        "Not a document: scheme null"),
                logged);
    }

    private void save(LocalDateTime... checkIns) {
        for (LocalDateTime checkIn : checkIns) {
            assertTrue(CheckIns.save(provider, checkIn));
        }
    }

    /** As on a new phone: no database, and a process that has not opened one. */
    private void startWithAnEmptyDatabase() {
        ResetCheckInContentProviderRule.reset();
        assertTrue(context.deleteDatabase(DatabaseHelper.DATABASE_NAME));
        provider = CheckInContentProvider.getInstance(context);
        transfer = new CheckInTransfer(context, provider, databaseThread);
        assertEquals(Collections.emptyList(), provider.getAll());
    }

    /** What is exported for check-ins at these times, which were made in New York. */
    private static String written(String... checkIns) {
        final StringBuilder file = new StringBuilder(HEADER_V2);
        for (String checkIn : checkIns) {
            file.append(checkIn).append(",America/New_York,,\r\n");
        }
        return file.append("mytime-check-ins-end-").append(checkIns.length).append(",,,\r\n").toString();
    }

    /** A whole export of an older version, with these lines between its first line and its last. */
    private static String export(String... checkIns) {
        final StringBuilder file = new StringBuilder(HEADER);
        for (String checkIn : checkIns) {
            file.append(checkIn).append("\r\n");
        }
        return file.append("mytime-check-ins-end-").append(checkIns.length).append("\r\n").toString();
    }

    private TransferOutcome importing(String file) {
        shadowOf(context.getContentResolver())
                .registerInputStream(DOCUMENT, new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8)));
        return importFrom(DOCUMENT);
    }

    private TransferOutcome exportTo(Uri document) {
        return await(continuation -> transfer.exportTo(document, () -> Unit.INSTANCE, continuation));
    }

    private TransferOutcome importFrom(Uri document) {
        return await(continuation -> transfer.importFrom(document, TimeList.FIRST, continuation));
    }

    /** Calls a Kotlin suspending function, and waits on this thread for what it returns. */
    private static TransferOutcome await(Function<Continuation<? super TransferOutcome>, Object> call) {
        try {
            return BuildersKt.runBlocking(
                    EmptyCoroutineContext.INSTANCE, (scope, continuation) -> call.apply(continuation));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    /** The moment the phone's clock shows {@code localTime}, where the phone is now. */
    private static Instant moment(LocalDateTime localTime) {
        return localTime.atZone(ZoneId.systemDefault()).toInstant();
    }

    private void assertRejected(CsvProblem problem, String file) {
        assertEquals(file, new TransferOutcome.ImportRejected(problem), importing(file));
    }

    /** A document that takes what is written to it into {@link DocumentsContentResolver#written}. */
    private Uri documentToWrite() {
        DocumentsContentResolver.written = Documents.writable(context, DOCUMENT);
        return DOCUMENT;
    }

    private static void awaiting(CountDownLatch latch) {
        try {
            assertTrue(latch.await(30, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static InputStream reading(File file) {
        try {
            return new FileInputStream(file);
        } catch (FileNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    private static String text(ByteArrayOutputStream document) {
        return new String(document.toByteArray(), StandardCharsets.UTF_8);
    }

    /** A database thread like the app's, which counts what it is given to do. */
    private static final class DatabaseThread extends CoroutineDispatcher {

        private final ExecutorService thread = Executors.newSingleThreadExecutor();
        private final AtomicInteger jobs = new AtomicInteger();

        @Override
        public void dispatch(CoroutineContext context, Runnable block) {
            jobs.incrementAndGet();
            thread.execute(block);
        }

        int jobs() {
            return jobs.get();
        }

        void stop() {
            thread.shutdown();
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
        /** As {@link #failure} and {@link #opensNothing}, for opening a document to read only. */
        static Exception readFailure;
        static boolean readsNothing;
        /** The modes that are refused, as a provider that does not know them refuses them. */
        static final Set<String> unsupportedModes = new HashSet<>();
        /** Every mode a document was asked to be opened for writing in, and the last of them. */
        static final List<String> outputModes = new ArrayList<>();
        static String outputMode;
        static ByteArrayOutputStream written;

        static void forget() {
            failure = null;
            opensNothing = false;
            readFailure = null;
            readsNothing = false;
            unsupportedModes.clear();
            outputModes.clear();
            outputMode = null;
            written = null;
        }

        @Implementation
        @Override
        protected InputStream openInputStream(Uri uri) throws FileNotFoundException {
            failIfAsked();
            if (readFailure instanceof FileNotFoundException) {
                throw (FileNotFoundException) readFailure;
            }
            if (readFailure != null) {
                throw (RuntimeException) readFailure;
            }
            return opensNothing || readsNothing ? null : super.openInputStream(uri);
        }

        @Implementation
        @Override
        protected OutputStream openOutputStream(Uri uri, String mode) throws FileNotFoundException {
            failIfAsked();
            outputMode = mode;
            outputModes.add(mode);
            if (unsupportedModes.contains(mode)) {
                throw new IllegalArgumentException("Unsupported mode: " + mode);
            }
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
