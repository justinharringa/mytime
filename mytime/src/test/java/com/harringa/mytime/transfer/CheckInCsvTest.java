package com.harringa.mytime.transfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class CheckInCsvTest {

    private static final String HEADER = "mytime-check-ins-v1";

    private static final LocalDateTime NINE_AM = LocalDateTime.of(2026, 1, 5, 9, 0);
    private static final LocalDateTime FIVE_PM = LocalDateTime.of(2026, 1, 5, 17, 0);

    // ---- Writing ----

    @Test
    public void writesTheHeaderThenOneLinePerCheckInInTheOrderGiven() throws IOException {
        assertEquals(
                HEADER + "\r\n2026-01-05T17:00\r\n2026-01-05T09:00\r\n",
                written(Arrays.asList(FIVE_PM, NINE_AM)));
    }

    // Older versions of the app saved seconds, and milliseconds with them
    @Test
    public void writesSecondsAndMillisecondsOnlyWhereACheckInHasThem() throws IOException {
        assertEquals(
                HEADER + "\r\n2026-01-05T09:00\r\n2026-01-05T09:00:30\r\n2026-01-05T09:00:30.123\r\n",
                written(Arrays.asList(
                        NINE_AM, NINE_AM.withSecond(30), NINE_AM.withSecond(30).withNano(123_000_000))));
    }

    @Test
    public void writesOnlyTheHeaderWhenThereAreNoCheckIns() throws IOException {
        assertEquals(HEADER + "\r\n", written(Collections.emptyList()));
    }

    @Test
    public void theHeaderNamesTheFormatAndItsVersion() {
        assertEquals(HEADER, CheckInCsv.HEADER);
    }

    // ---- Reading what was written ----

    @Test
    public void readsBackExactlyWhatWasWritten() throws IOException {
        final List<LocalDateTime> checkIns = Arrays.asList(
                NINE_AM,
                NINE_AM.withSecond(30),
                NINE_AM.withSecond(59).withNano(999_000_000),
                NINE_AM.plusMinutes(1),
                FIVE_PM,
                LocalDateTime.of(2024, 2, 29, 23, 59),
                LocalDateTime.of(2013, 12, 31, 0, 0));

        assertEquals(checkIns(checkIns), read(written(checkIns)));
    }

    @Test
    public void aFileWithOnlyTheHeaderHasNoCheckIns() throws IOException {
        assertEquals(checkIns(), read(HEADER + "\r\n"));
        assertEquals(checkIns(), read(HEADER));
    }

    // The same minute twice is for the database's duplicate rule to deal with, not the reader
    @Test
    public void readsEveryLineEvenWhenTwoAreTheSame() throws IOException {
        assertEquals(checkIns(NINE_AM, NINE_AM), read(HEADER + "\n2026-01-05T09:00\n2026-01-05T09:00\n"));
    }

    // ---- What other programs do to a text file ----

    // Windows Notepad and Excel's "CSV UTF-8" put a byte order mark first
    @Test
    public void acceptsAUtf8ByteOrderMark() throws IOException {
        assertEquals(checkIns(NINE_AM), read("\uFEFF" + HEADER + "\r\n2026-01-05T09:00\r\n"));
    }

    @Test
    public void acceptsWindowsLineEndings() throws IOException {
        assertEquals(checkIns(NINE_AM, FIVE_PM), read(HEADER + "\r\n2026-01-05T09:00\r\n2026-01-05T17:00\r\n"));
    }

    @Test
    public void acceptsUnixLineEndings() throws IOException {
        assertEquals(checkIns(NINE_AM, FIVE_PM), read(HEADER + "\n2026-01-05T09:00\n2026-01-05T17:00\n"));
    }

    @Test
    public void acceptsOldMacLineEndings() throws IOException {
        assertEquals(checkIns(NINE_AM, FIVE_PM), read(HEADER + "\r2026-01-05T09:00\r2026-01-05T17:00\r"));
    }

    @Test
    public void acceptsAFileWithoutAFinalLineEnding() throws IOException {
        assertEquals(checkIns(NINE_AM, FIVE_PM), read(HEADER + "\n2026-01-05T09:00\n2026-01-05T17:00"));
    }

    @Test
    public void acceptsTrailingBlankLines() throws IOException {
        assertEquals(checkIns(NINE_AM), read(HEADER + "\r\n2026-01-05T09:00\r\n\r\n"));
        assertEquals(checkIns(NINE_AM), read(HEADER + "\n2026-01-05T09:00\n\n  \n\t\n"));
    }

    @Test
    public void skipsBlankLinesAnywhere() throws IOException {
        assertEquals(
                checkIns(NINE_AM, FIVE_PM),
                read("\n\n" + HEADER + "\n\n2026-01-05T09:00\n   \n2026-01-05T17:00\n"));
    }

    @Test
    public void acceptsSpacesAroundAValue() throws IOException {
        assertEquals(checkIns(NINE_AM), read("  " + HEADER + " \n\t2026-01-05T09:00  \n"));
    }

    // A spreadsheet may quote every text cell when it saves
    @Test
    public void acceptsValuesInDoubleQuotes() throws IOException {
        assertEquals(checkIns(NINE_AM), read("\"" + HEADER + "\"\n\"2026-01-05T09:00\"\n"));
    }

    // A spreadsheet that took the column for dates may write the seconds out
    @Test
    public void acceptsSecondsThatAreZero() throws IOException {
        assertEquals(checkIns(NINE_AM), read(HEADER + "\n2026-01-05T09:00:00\n"));
    }

    // ---- Files that are not an export ----

    @Test
    public void anEmptyFileIsReportedAsEmpty() throws IOException {
        assertEquals(CsvProblem.Empty.INSTANCE, read(""));
    }

    @Test
    public void aFileOfBlankLinesIsReportedAsEmpty() throws IOException {
        assertEquals(CsvProblem.Empty.INSTANCE, read("\n"));
        assertEquals(CsvProblem.Empty.INSTANCE, read("\r\n  \r\n\t\r\n"));
        assertEquals(CsvProblem.Empty.INSTANCE, read("\uFEFF"));
        assertEquals(CsvProblem.Empty.INSTANCE, read("\uFEFF\r\n"));
    }

    @Test
    public void aFileWithoutTheHeaderIsNotAnExport() throws IOException {
        assertEquals(new CsvProblem.NotAnExport(1), read("2026-01-05T09:00\n2026-01-05T17:00\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read("check-in\n2026-01-05T09:00\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read("mytime-check-ins\n2026-01-05T09:00\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read("MYTIME-CHECK-INS-V1\n2026-01-05T09:00\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read(HEADER + "x\n2026-01-05T09:00\n"));
    }

    // Version 1 has one column
    @Test
    public void theHeaderWithAnotherColumnIsNotAnExport() throws IOException {
        assertEquals(new CsvProblem.NotAnExport(1), read(HEADER + ",note\n2026-01-05T09:00,lunch\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read(HEADER + ",\n2026-01-05T09:00,\n"));
    }

    // The line numbers are those a text editor shows
    @Test
    public void aWrongHeaderIsReportedByTheLineItIsOn() throws IOException {
        assertEquals(new CsvProblem.NotAnExport(3), read("\r\n\r\ncheck-in\r\n2026-01-05T09:00\r\n"));
    }

    @Test
    public void filesOfOtherKindsAreNotAnExport() throws IOException {
        assertEquals(new CsvProblem.NotAnExport(1), read("{\"checkIns\": [\"2026-01-05T09:00\"]}"));
        assertEquals(new CsvProblem.NotAnExport(1), read("Date,Hours\n2026-01-05,8\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read("<html><body>" + HEADER + "</body></html>"));
        // The first bytes of a PNG image, a PDF and a zip (which is what an .xlsx is)
        assertEquals(new CsvProblem.NotAnExport(1), read(new byte[] {
                (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'}));
        assertEquals(new CsvProblem.NotAnExport(1), read("%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n1 0 obj\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read(new byte[] {'P', 'K', 3, 4, 20, 0, 6, 0, 8, 0, 0, 0}));
    }

    // "Unicode text" from a spreadsheet: every other byte is zero
    @Test
    public void anExportSavedAsUtf16IsNotAnExport() throws IOException {
        final String export = HEADER + "\r\n2026-01-05T09:00\r\n";
        assertEquals(new CsvProblem.NotAnExport(1), read(("\uFEFF" + export).getBytes(StandardCharsets.UTF_16LE)));
        assertEquals(new CsvProblem.NotAnExport(1), read(export.getBytes(StandardCharsets.UTF_16BE)));
    }

    @Test
    public void aLaterFormatVersionIsReportedWithItsNumber() throws IOException {
        assertEquals(new CsvProblem.NewerFormat("2"), read("mytime-check-ins-v2\n2026-01-05T09:00\n"));
        assertEquals(new CsvProblem.NewerFormat("12"), read("\uFEFF\"mytime-check-ins-v12\"\r\n"));
    }

    // A later version may well add columns
    @Test
    public void aLaterFormatVersionIsRecognisedWithMoreColumns() throws IOException {
        assertEquals(new CsvProblem.NewerFormat("2"), read("mytime-check-ins-v2,note\n2026-01-05T09:00,lunch\n"));
        assertEquals(new CsvProblem.NewerFormat("3"), read("\"mytime-check-ins-v3\" , \"note\"\n"));
    }

    @Test
    public void aVersionThatIsNotANumberFromTwoUpIsNotAnExport() throws IOException {
        assertEquals(new CsvProblem.NotAnExport(1), read("mytime-check-ins-v0\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read("mytime-check-ins-v01\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read("mytime-check-ins-v\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read("mytime-check-ins-v2b\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read("mytime-check-ins-v-2\n"));
        assertEquals(new CsvProblem.NotAnExport(1), read("mytime-check-ins-v1234567890\n"));
    }

    // ---- Lines that are not a check-in ----

    @Test
    public void aLineThatIsNotACheckInIsReportedByItsNumberAndText() throws IOException {
        assertEquals(
                new CsvProblem.NotACheckIn(3, "yesterday morning"),
                read(HEADER + "\n2026-01-05T09:00\nyesterday morning\n2026-01-05T17:00\n"));
    }

    @Test
    public void theLineNumberCountsWindowsLineEndingsOnce() throws IOException {
        assertEquals(
                new CsvProblem.NotACheckIn(3, "x"),
                read(HEADER + "\r\n2026-01-05T09:00\r\nx\r\n"));
    }

    @Test
    public void theLineNumberCountsBlankLines() throws IOException {
        assertEquals(
                new CsvProblem.NotACheckIn(6, "x"),
                read("\n" + HEADER + "\n\n2026-01-05T09:00\n\nx\n"));
    }

    @Test
    public void theLastLineIsCheckedEvenWithoutALineEnding() throws IOException {
        assertEquals(new CsvProblem.NotACheckIn(3, "x"), read(HEADER + "\n2026-01-05T09:00\nx"));
    }

    @Test
    public void theFirstBadLineIsTheOneReported() throws IOException {
        assertEquals(new CsvProblem.NotACheckIn(2, "first"), read(HEADER + "\nfirst\nsecond\n"));
    }

    @Test
    public void theTextReportedIsTheLineWithoutTheSpaceAroundIt() throws IOException {
        assertEquals(
                new CsvProblem.NotACheckIn(2, "\"9 o'clock\""),
                read(HEADER + "\n  \"9 o'clock\" \r\n"));
    }

    @Test
    public void timesThatAreNotIso8601LocalDateTimesAreNotCheckIns() throws IOException {
        for (String notACheckIn : Arrays.asList(
                // No such day or time
                "2026-02-30T09:00",
                "2025-02-29T09:00",
                "2026-13-01T09:00",
                "2026-01-05T24:00",
                "2026-01-05T09:60",
                // Only part of one
                "2026-01-05",
                "09:00",
                "2026-01-05T09",
                "2026-01-05T",
                // Other ways to write one
                "2026-01-05 09:00",
                "2026-1-5T9:00",
                "20260105T0900",
                "01/05/2026 09:00",
                "1767603600000",
                // Local times only: the app does not store a zone
                "2026-01-05T09:00Z",
                "2026-01-05T09:00+01:00",
                "2026-01-05T09:00[Europe/Paris]",
                // More than the one column
                "2026-01-05T09:00,",
                "2026-01-05T09:00,2026-01-05T17:00",
                "2026-01-05T09:00;",
                ",2026-01-05T09:00",
                // Quotes that do not go around the whole value
                "\"2026-01-05T09:00",
                "2026-01-05T09:00\"",
                // One quote, and a time between the first and the last character
                "\"2026-01-05T09:000",
                "02026-01-05T09:00\"",
                "\"\"2026-01-05T09:00\"\"",
                "\"",
                "\"\"",
                "'2026-01-05T09:00'")) {
            assertEquals(
                    notACheckIn,
                    new CsvProblem.NotACheckIn(2, notACheckIn),
                    read(HEADER + "\n" + notACheckIn + "\n"));
        }
    }

    // Four-digit years: what the app can show, and what a spreadsheet can open
    @Test
    public void yearsOutsideOneToNineThousandNineHundredNinetyNineAreNotCheckIns() throws IOException {
        assertEquals(
                checkIns(LocalDateTime.of(1, 1, 1, 0, 0), LocalDateTime.of(9999, 12, 31, 23, 59)),
                read(HEADER + "\n0001-01-01T00:00\n9999-12-31T23:59\n"));
        for (String notACheckIn : Arrays.asList(
                "0000-12-31T23:59", "-0001-01-01T00:00", "+10000-01-01T00:00", "+999999999-12-31T23:59")) {
            assertEquals(
                    notACheckIn,
                    new CsvProblem.NotACheckIn(2, notACheckIn),
                    read(HEADER + "\n" + notACheckIn + "\n"));
        }
    }

    // Bytes that are not UTF-8 text read as the replacement character
    @Test
    public void aLineOfBytesThatAreNotTextIsNotACheckIn() throws IOException {
        final ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.write((HEADER + "\n").getBytes(StandardCharsets.UTF_8));
        file.write(new byte[] {(byte) 0xff, (byte) 0xfe, '\n'});

        assertEquals(new CsvProblem.NotACheckIn(2, "\uFFFD\uFFFD"), read(file.toByteArray()));
    }

    // ---- Very large files ----

    @Test
    public void readsAsManyCheckInsAsTheLimitAllows() throws IOException {
        final List<LocalDateTime> checkIns = minutesFrom(NINE_AM, CheckInCsv.MAX_CHECK_INS);

        assertEquals(checkIns(checkIns), read(written(checkIns)));
    }

    @Test
    public void oneCheckInMoreThanTheLimitIsTooMany() throws IOException {
        assertEquals(
                CsvProblem.TooManyCheckIns.INSTANCE,
                read(written(minutesFrom(NINE_AM, CheckInCsv.MAX_CHECK_INS + 1))));
    }

    // Blank lines are not check-ins
    @Test
    public void blankLinesDoNotCountTowardsTheLimit() throws IOException {
        final List<LocalDateTime> checkIns = minutesFrom(NINE_AM, CheckInCsv.MAX_CHECK_INS);

        assertEquals(checkIns(checkIns), read("\n\n" + written(checkIns) + "\n\n\n"));
    }

    @Test
    public void theLimitIsGenerous() {
        // Twenty check-ins every day for ten years
        assertTrue(CheckInCsv.MAX_CHECK_INS >= 20 * 366 * 10);
    }

    // A file of any size is turned away without being read to its end
    @Test
    public void stopsReadingOnceThereAreTooManyCheckIns() throws IOException {
        final EndlessFile endless = new EndlessFile(HEADER + "\n", "2026-01-05T09:00\n");

        assertEquals(CsvProblem.TooManyCheckIns.INSTANCE, CheckInCsv.read(endless));
        assertTrue(
                "read " + endless.bytesRead + " bytes",
                endless.bytesRead < (CheckInCsv.MAX_CHECK_INS + 2L) * "2026-01-05T09:00\n".length() + 100_000);
    }

    @Test
    public void aLineLongerThanTheLimitIsReportedByItsNumber() throws IOException {
        final String tooLong = "2".repeat(CheckInCsv.MAX_LINE_LENGTH + 1);

        assertEquals(
                new CsvProblem.LineTooLong(3),
                read(HEADER + "\n2026-01-05T09:00\n" + tooLong + "\n2026-01-05T17:00\n"));
    }

    @Test
    public void aLineAsLongAsTheLimitIsReadInFull() throws IOException {
        final String longest = "2".repeat(CheckInCsv.MAX_LINE_LENGTH);

        assertEquals(new CsvProblem.NotACheckIn(2, longest), read(HEADER + "\n" + longest + "\n"));
    }

    // The limit leaves room for a later version's columns, and for spaces at the end of a line
    @Test
    public void theLongestLineIsFarLongerThanACheckIn() {
        assertTrue(CheckInCsv.MAX_LINE_LENGTH >= 10 * "\"2026-01-05T09:00:00.123456789\"".length());
    }

    // A video, or any file with no line ends in it: memory use must not follow its size
    @Test
    public void stopsReadingALineThatHasNoEnd() throws IOException {
        final EndlessFile endless = new EndlessFile(HEADER + "\n2026-01-05T09:00\n", "\u0000");

        assertEquals(new CsvProblem.LineTooLong(3), CheckInCsv.read(endless));
        assertTrue("read " + endless.bytesRead + " bytes", endless.bytesRead < 100_000);
    }

    @Test
    public void aFirstLineWithNoEndIsNotAnExport() throws IOException {
        final EndlessFile endless = new EndlessFile("", "x");

        assertEquals(new CsvProblem.NotAnExport(1), CheckInCsv.read(endless));
        assertTrue("read " + endless.bytesRead + " bytes", endless.bytesRead < 100_000);
    }

    // ---- Failures to read ----

    @Test
    public void aFailureToReadTheFileIsNotHidden() {
        final InputStream failing = new InputStream() {
            private final InputStream start =
                    new ByteArrayInputStream((HEADER + "\n2026-01-05T09:00\n").getBytes(StandardCharsets.UTF_8));

            @Override
            public int read() throws IOException {
                final int next = start.read();
                if (next == -1) {
                    throw new IOException("the connection was lost");
                }
                return next;
            }
        };

        final IOException thrown = assertThrows(IOException.class, () -> CheckInCsv.read(failing));
        assertEquals("the connection was lost", thrown.getMessage());
    }

    private static String written(List<LocalDateTime> checkIns) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        CheckInCsv.write(checkIns, out);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static CsvContents read(String file) throws IOException {
        return read(file.getBytes(StandardCharsets.UTF_8));
    }

    private static CsvContents read(byte[] file) throws IOException {
        return CheckInCsv.read(new ByteArrayInputStream(file));
    }

    private static CsvContents checkIns(LocalDateTime... checkIns) {
        return checkIns(Arrays.asList(checkIns));
    }

    private static CsvContents checkIns(List<LocalDateTime> checkIns) {
        return new CsvContents.CheckIns(checkIns);
    }

    private static List<LocalDateTime> minutesFrom(LocalDateTime first, int count) {
        final List<LocalDateTime> checkIns = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            checkIns.add(first.plusMinutes(i));
        }
        return checkIns;
    }

    /** A file that starts with one text and then repeats another for ever. */
    private static final class EndlessFile extends InputStream {

        private final byte[] start;
        private final byte[] repeated;
        long bytesRead;

        EndlessFile(String start, String repeated) {
            this.start = start.getBytes(StandardCharsets.UTF_8);
            this.repeated = repeated.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public int read() {
            if (bytesRead > 50_000_000) {
                throw new AssertionError("the reader does not stop");
            }
            final long position = bytesRead++;
            if (position < start.length) {
                return start[(int) position];
            }
            return repeated[(int) ((position - start.length) % repeated.length)];
        }
    }
}
