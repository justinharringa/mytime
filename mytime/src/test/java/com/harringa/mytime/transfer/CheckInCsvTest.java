package com.harringa.mytime.transfer;

import static com.harringa.mytime.testing.CheckIns.withoutZone;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.harringa.mytime.repository.CheckIn;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.TimeZone;

public class CheckInCsvTest {

    // Of version 1, which older versions of the app write
    private static final String HEADER = "mytime-check-ins-v1";

    private static final String HEADER_V2 = "mytime-check-ins-v2,zone,day,list";

    // The last line of a file, up to the number of check-ins in it
    private static final String END = "mytime-check-ins-end-";

    // Where the phone is. Five hours behind UTC in winter, four in summer.
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static final LocalDateTime NINE_AM = LocalDateTime.of(2026, 1, 5, 9, 0);
    private static final LocalDateTime FIVE_PM = LocalDateTime.of(2026, 1, 5, 17, 0);

    // ---- Writing ----

    @Test
    public void writesTheHeaderThenOneLinePerCheckInInTheOrderGiven() throws IOException {
        assertEquals(
                HEADER_V2 + "\r\n2026-01-05T17:00-05:00,,,\r\n2026-01-05T09:00-05:00,,,\r\nmytime-check-ins-end-2,,,\r\n",
                written(Arrays.asList(FIVE_PM, NINE_AM)));
    }

    // The offset is the one the zone had at that moment, not the one it has today
    @Test
    public void writesEachCheckInWithTheOffsetItsLocalTimeHad() throws IOException {
        assertEquals(
                HEADER_V2 + "\r\n2026-01-05T09:00-05:00,,,\r\n2026-07-06T09:00-04:00,,,\r\n" + END + "2,,,\r\n",
                written(Arrays.asList(NINE_AM, LocalDateTime.of(2026, 7, 6, 9, 0))));
    }

    @Test
    public void writesTheLocalTimeOfTheZoneItIsGiven() throws IOException {
        final List<Instant> checkIns = Collections.singletonList(Instant.parse("2026-01-05T14:00:00Z"));

        final String end = END + "1,,,\r\n";
        assertEquals(HEADER_V2 + "\r\n2026-01-05T09:00-05:00,,,\r\n" + end, written(checkIns, NEW_YORK));
        assertEquals(HEADER_V2 + "\r\n2026-01-05T14:00Z,,,\r\n" + end, written(checkIns, ZoneOffset.UTC));
        assertEquals(
                HEADER_V2 + "\r\n2026-01-05T19:30+05:30,,,\r\n" + end, written(checkIns, ZoneId.of("Asia/Kolkata")));
        assertEquals(
                HEADER_V2 + "\r\n2026-01-06T03:00+13:00,,,\r\n" + end,
                written(checkIns, ZoneId.of("Pacific/Auckland")));
    }

    // The night the clocks go back, 01:30 comes twice. Only the offset tells them apart.
    @Test
    public void writesTheTwoHalfPastOnesOfTheNightTheClocksGoBackApart() throws IOException {
        final Instant first = Instant.parse("2025-11-02T05:30:00Z");
        final Instant second = Instant.parse("2025-11-02T06:30:00Z");

        final String file = written(Arrays.asList(first, second), NEW_YORK);

        assertEquals(HEADER_V2 + "\r\n2025-11-02T01:30-04:00,,,\r\n2025-11-02T01:30-05:00,,,\r\n" + END + "2,,,\r\n", file);
        assertEquals(new CsvContents.CheckIns(withoutZone(Arrays.asList(first, second))), read(file));
    }

    // Older versions of the app saved seconds, and milliseconds with them
    @Test
    public void writesSecondsAndMillisecondsOnlyWhereACheckInHasThem() throws IOException {
        assertEquals(
                HEADER_V2
                        + "\r\n2026-01-05T09:00-05:00,,,"
                        + "\r\n2026-01-05T09:00:30-05:00,,,"
                        + "\r\n2026-01-05T09:00:30.123-05:00,,,"
                        + "\r\n" + END + "3,,,\r\n",
                written(Arrays.asList(
                        NINE_AM, NINE_AM.withSecond(30), NINE_AM.withSecond(30).withNano(123_000_000))));
    }

    // Still a whole file, which says that it holds nothing
    @Test
    public void writesTheHeaderAndTheEndWhenThereAreNoCheckIns() throws IOException {
        assertEquals(HEADER_V2 + "\r\n" + END + "0,,,\r\n", written(Collections.emptyList(), NEW_YORK));
    }

    @Test
    public void theLastLineSaysHowManyCheckInsTheFileHolds() throws IOException {
        final String file = written(minutesFrom(1234), NEW_YORK);

        assertTrue(file.endsWith("\r\n" + END + "1234,,,\r\n"));
        assertEquals(END, CheckInCsv.END);
    }

    @Test
    public void theHeaderNamesTheFormatAndItsVersion() {
        assertEquals(HEADER_V2, CheckInCsv.HEADER);
        assertEquals(HEADER, CheckInCsv.HEADER_V1);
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
    public void aFileWithTheHeaderAndTheEndHasNoCheckIns() throws IOException {
        assertEquals(checkIns(), read(HEADER + "\r\n" + END + "0\r\n"));
        assertEquals(checkIns(), read(HEADER + "\n" + END + "0"));
    }

    // The same minute twice is for the database's duplicate rule to deal with, not the reader
    @Test
    public void readsEveryLineEvenWhenTwoAreTheSame() throws IOException {
        assertEquals(checkIns(NINE_AM, NINE_AM), read(HEADER + "\n2026-01-05T09:00\n2026-01-05T09:00\n" + END + "2\n"));
    }

    // ---- With and without an offset ----

    // A line with an offset is one moment, wherever the phone that reads it is
    @Test
    public void aTimeWithAnOffsetIsTheSameMomentInEveryZone() throws IOException {
        final String file = HEADER + "\r\n2026-01-05T09:00-05:00\r\n" + END + "1\r\n";
        final CsvContents nineInNewYork =
                new CsvContents.CheckIns(withoutZone(Collections.singletonList(Instant.parse("2026-01-05T14:00:00Z"))));

        assertEquals(nineInNewYork, read(file, NEW_YORK));
        assertEquals(nineInNewYork, read(file, ZoneId.of("America/Los_Angeles")));
        assertEquals(nineInNewYork, read(file, ZoneId.of("Asia/Kolkata")));
        assertEquals(nineInNewYork, read(file, ZoneOffset.UTC));
    }

    @Test
    public void readsEveryWayToWriteAnOffset() throws IOException {
        final Instant twoPmUtc = Instant.parse("2026-01-05T14:00:00Z");

        assertEquals(
                new CsvContents.CheckIns(withoutZone(Arrays.asList(
                        twoPmUtc, twoPmUtc, twoPmUtc, twoPmUtc, twoPmUtc, twoPmUtc.plusSeconds(30), twoPmUtc))),
                read(HEADER + "\n"
                        + "2026-01-05T14:00Z\n"
                        + "2026-01-05T14:00+00:00\n"
                        + "2026-01-05T09:00-05:00\n"
                        + "2026-01-05T19:30+05:30\n"
                        + "2026-01-06T03:00+13:00\n"
                        + "2026-01-05T09:00:30-05:00\n"
                        // Offsets had seconds once: Amsterdam's, until 1937
                        + "2026-01-05T14:19:32+00:19:32\n"
                        + END + "7\n"));
    }

    // Written by hand, or by a spreadsheet: the time is the reading phone's local time
    @Test
    public void aTimeWithoutAnOffsetIsALocalTimeInTheZoneGiven() throws IOException {
        final String file = HEADER + "\r\n2026-01-05T09:00\r\n2026-07-06T09:00\r\n" + END + "2\r\n";

        assertEquals(
                new CsvContents.CheckIns(withoutZone(Arrays.asList(
                        Instant.parse("2026-01-05T14:00:00Z"), Instant.parse("2026-07-06T13:00:00Z")))),
                read(file, NEW_YORK));
        assertEquals(
                new CsvContents.CheckIns(withoutZone(Arrays.asList(
                        Instant.parse("2026-01-05T09:00:00Z"), Instant.parse("2026-07-06T09:00:00Z")))),
                read(file, ZoneOffset.UTC));
    }

    // 02:30 on the night the clocks go forward does not exist. The app's own check-in at a
    // time like that is moved on by the hour the clocks skip, and so is the file's.
    @Test
    public void aLocalTimeTheClocksSkipIsMovedOnAsACheckInInTheAppIs() throws IOException {
        assertEquals(
                new CsvContents.CheckIns(withoutZone(Collections.singletonList(Instant.parse("2026-03-08T07:30:00Z")))),
                read(HEADER + "\r\n2026-03-08T02:30\r\n" + END + "1\r\n", NEW_YORK));
    }

    // ---- The time zone ----

    @Test
    public void writesTheZoneOfACheckInAndTheTimeItWasThere() throws IOException {
        final String file = writtenWithZones(List.of(
                new CheckIn(Instant.parse("2026-01-05T14:00:00Z"), "America/New_York"),
                new CheckIn(Instant.parse("2026-01-05T22:30:00Z"), "Europe/London"),
                new CheckIn(Instant.parse("2026-01-06T14:00:00Z"), null)), ZoneId.of("Asia/Tokyo"));

        assertEquals(HEADER_V2
                + "\r\n2026-01-05T09:00-05:00,America/New_York,,"
                + "\r\n2026-01-05T22:30Z,Europe/London,,"
                + "\r\n2026-01-06T23:00+09:00,,,"
                + "\r\n" + END + "3,,,\r\n", file);
    }

    // On a phone that has never heard of the zone, the time is the phone's, and the zone stays
    @Test
    public void keepsAZoneThatThePhoneDoesNotKnow() throws IOException {
        final CheckIn onMars = new CheckIn(Instant.parse("2026-01-05T14:00:00Z"), "Mars/Olympus_Mons");

        final String file = writtenWithZones(List.of(onMars), NEW_YORK);

        assertEquals(HEADER_V2 + "\r\n2026-01-05T09:00-05:00,Mars/Olympus_Mons,,\r\n" + END + "1,,,\r\n", file);
        assertEquals(new CsvContents.CheckIns(List.of(onMars)), read(file));
    }

    // Every zone that a phone can be in, one that is no more than an offset too
    @Test
    public void readsBackEveryZone() throws IOException {
        final List<CheckIn> checkIns = new ArrayList<>();
        final List<String> zones = new ArrayList<>(ZoneId.getAvailableZoneIds());
        zones.addAll(List.of("GMT+05:30", "UTC-08:00", "+05:30", "-03:00", "Z", "GMT+00:19:32"));
        for (String zone : zones) {
            checkIns.add(new CheckIn(Instant.parse("2026-01-05T14:00:00Z"), zone));
        }
        for (String zone : TimeZone.getAvailableIDs()) {
            checkIns.add(new CheckIn(Instant.parse("2026-07-05T14:00:00Z"), TimeZone.getTimeZone(zone).toZoneId().getId()));
        }

        assertEquals(new CsvContents.CheckIns(checkIns), read(writtenWithZones(checkIns, NEW_YORK), ZoneOffset.UTC));
    }

    @Test
    public void theTwoHalfPastOnesHaveTheSameZoneAndStayApart() throws IOException {
        final List<CheckIn> checkIns = List.of(
                new CheckIn(Instant.parse("2025-11-02T05:30:00Z"), "America/New_York"),
                new CheckIn(Instant.parse("2025-11-02T06:30:00Z"), "America/New_York"));

        final String file = writtenWithZones(checkIns, ZoneOffset.UTC);

        assertTrue(file, file.contains("\r\n2025-11-02T01:30-04:00,America/New_York,,\r\n2025-11-02T01:30-05:00,America/New_York,,\r\n"));
        assertEquals(new CsvContents.CheckIns(checkIns), read(file));
    }

    // The offset says when it was, whatever zone is named: the rules of a zone change, and not on
    // every phone at once
    @Test
    public void theOffsetCountsWhereItIsNotTheOneOfTheZone() throws IOException {
        assertEquals(
                new CsvContents.CheckIns(List.of(new CheckIn(Instant.parse("2026-01-05T14:00:00Z"), "Europe/London"))),
                read(v2("2026-01-05T09:00-05:00,Europe/London,,")));
    }

    // Written by hand
    @Test
    public void aTimeWithoutAnOffsetIsALocalTimeInTheZoneOnTheLine() throws IOException {
        assertEquals(
                new CsvContents.CheckIns(List.of(
                        new CheckIn(Instant.parse("2026-01-05T09:00:00Z"), "Europe/London"),
                        new CheckIn(Instant.parse("2026-01-05T14:00:00Z"), null))),
                read(v2("2026-01-05T09:00,Europe/London,,", "2026-01-05T09:00,,,")));
        // Which moment that is, nobody can tell here
        assertEquals(
                new CsvProblem.NotACheckIn(2, "2026-01-05T09:00,Mars/Olympus_Mons,,", true),
                read(v2("2026-01-05T09:00,Mars/Olympus_Mons,,")));
    }

    @Test
    public void acceptsWhatASpreadsheetDoesToTheColumns() throws IOException {
        final CsvContents expected = new CsvContents.CheckIns(List.of(
                new CheckIn(Instant.parse("2026-01-05T14:00:00Z"), "America/New_York"),
                new CheckIn(Instant.parse("2026-01-05T22:00:00Z"), null)));

        // Every value in quotes
        assertEquals(expected, read("\uFEFF\"mytime-check-ins-v2\",\"zone\",\"day\",\"list\"\n"
                + "\"2026-01-05T09:00:00-05:00\",\"America/New_York\",\"\",\"\"\n"
                + "\"2026-01-05T17:00-05:00\",\"\",,\n"
                + "\"" + END + "2\",\"\",\"\",\"\"\n"));
        // Every line in quotes, where the comma is not what is between columns
        assertEquals(expected, read("\"" + HEADER_V2 + "\"\n"
                + "\"2026-01-05T09:00-05:00,America/New_York,,\"\n"
                + "\"2026-01-05T17:00-05:00,,,\"\n"
                + "\"" + END + "2,,,\"\n"));
        // Spaces around values, and a blank line
        assertEquals(expected, read(" mytime-check-ins-v2 , zone,day ,\"list\" \n"
                + "2026-01-05T09:00-05:00 , America/New_York , , \n\n"
                + "\t2026-01-05T17:00-05:00,,,\n" + END + "2 , ,,\n"));
        // Empty rows
        assertEquals(expected, read(HEADER_V2 + "\n,,,\n2026-01-05T09:00-05:00,America/New_York,,\n \"\",,,\n"
                + "2026-01-05T17:00-05:00,,,\n,\n" + END + "2,,,\n,,,\n,,,"));
    }

    @Test
    public void aLineWithMoreValuesOrWithAZoneThatIsNoneIsNotACheckIn() throws IOException {
        for (String line : List.of(
                "2026-01-05T09:00-05:00,America/New_York,,,",
                "2026-01-05T09:00-05:00;America/New_York;;",
                "2026-01-05T09:00-05:00,New York,,",
                "2026-01-05T09:00-05:00,=1+1,,",
                // A comma is gone, and what was behind it is where the zone goes
                "2026-01-05T09:00-05:00,2026-01-05,",
                "2026-01-05T09:00-05:00,2026-01-05T17:00-05:00",
                "2026-01-05T09:00-05:00,\"America/New_York,,",
                "2026-01-05T09:00-05:00,America/\"New_York\",,",
                "2026-01-05T09:00-05:00,\"America\"/New_York,,",
                "2026-01-05T09:00-05:00," + "a".repeat(101) + ",,",
                "lunch,America/New_York,,",
                ",America/New_York,,",
                END + "0,,,,",
                END + "0,America/New_York,,")) {
            assertEquals(line, new CsvProblem.NotACheckIn(2, line, true), read(HEADER_V2 + "\n" + line + "\n"));
        }
    }

    // Excel looks at 16 lines at a time, and leaves out the columns at their end that are empty on all of
    // them. The first 16 have the header, which fills every column.
    @Test
    public void theEmptyValuesAtTheEndOfALineMayBeMissing() throws IOException {
        final List<CheckIn> checkIns = new ArrayList<>();
        for (int day = 0; day < 40; day++) {
            checkIns.add(new CheckIn(
                    Instant.parse("2026-01-05T14:00:00Z").plus(Duration.ofDays(day)), day < 20 ? null : "America/New_York"));
        }
        final String[] lines = writtenWithZones(checkIns, NEW_YORK).split("\r\n");
        for (int line = 16; line < lines.length; line++) {
            lines[line] = lines[line].replaceAll(",+$", "");
        }
        assertEquals("2026-01-20T09:00-05:00", lines[16]);
        assertEquals("2026-02-13T09:00-05:00,America/New_York", lines[40]);

        assertEquals(new CsvContents.CheckIns(checkIns), read(String.join("\r\n", lines) + "\r\n"));
    }

    // Without its line end, a line may have lost more than commas
    @Test
    public void theyMayNotBeMissingWhereTheFileStops() throws IOException {
        for (String line : List.of(
                "2026-01-05T09:00-05:00", "2026-01-05T09:00-05:00,America", "2026-01-05T09:00-05:00,America/New_York,",
                END + "0", END + "0,,")) {
            assertEquals(line, new CsvProblem.CutShort(1), read(HEADER_V2 + "\r\n" + line));
        }
    }

    // It is one of 1.5 or before with a line put into it
    @Test
    public void aLineOfVersion2IsNotACheckInInAFileOfVersion1() throws IOException {
        assertEquals(
                new CsvProblem.NotACheckIn(2, "2026-01-05T09:00-05:00,,,"),
                read(HEADER + "\n2026-01-05T09:00-05:00,,,\n" + END + "1\n"));
        // Nor is there more to the quotes than there was
        for (String line : List.of("\"2026-01-05T09:00-05:00\",", ",", "\" 2026-01-05T09:00-05:00\"")) {
            assertEquals(new CsvProblem.NotACheckIn(2, line), read(HEADER + "\n" + line + "\n" + END + "1\n"));
        }
    }

    @Test
    public void theHeaderOfVersion2WithOtherColumnsIsNotAnExport() throws IOException {
        for (String header : List.of(
                "mytime-check-ins-v2", "mytime-check-ins-v2,zone", "mytime-check-ins-v2,zone,list,day",
                "mytime-check-ins-v2,zone,day,list,note", "mytime-check-ins-v2;zone;day;list")) {
            assertEquals(header, new CsvProblem.NotAnExport(1), read(header + "\n" + END + "0,,,\n"));
        }
    }

    // ---- The day of a shift through midnight ----

    @Test
    public void writesTheDayThatACheckInCountsForAndReadsIt() throws IOException {
        final LocalDate day = LocalDate.of(2026, 1, 5);
        final List<CheckIn> shift = List.of(
                new CheckIn(Instant.parse("2026-01-06T03:00:00Z"), "America/New_York", day),
                new CheckIn(Instant.parse("2026-01-06T11:00:00Z"), null, day),
                new CheckIn(Instant.parse("2026-01-07T03:00:00Z"), "America/New_York"));

        final String file = writtenWithZones(shift, NEW_YORK);

        assertEquals(HEADER_V2
                + "\r\n2026-01-05T22:00-05:00,America/New_York,2026-01-05,"
                + "\r\n2026-01-06T06:00-05:00,,2026-01-05,"
                + "\r\n2026-01-06T22:00-05:00,America/New_York,,"
                + "\r\n" + END + "3,,,\r\n", file);
        // Also where it is another date
        for (ZoneId zone : List.of(NEW_YORK, ZoneId.of("Pacific/Kiritimati"), ZoneId.of("Pacific/Pago_Pago"))) {
            assertEquals(new CsvContents.CheckIns(shift), read(file, zone));
            assertEquals(new CsvContents.CheckIns(shift), read(writtenWithZones(shift, zone), NEW_YORK));
        }
    }

    // Nobody works from one week to the next, and the list would have a day that nothing on it is of
    @Test
    public void aDayThatIsNoneOrFarFromTheTimeIsNotRead() throws IOException {
        for (String day : List.of("1/5/2026", "2026-1-5", "2026-02-30", "2026-01-02", "2026-01-10", "2025-01-06", "Monday")) {
            final String line = "2026-01-06T06:00-05:00,America/New_York," + day + ",";
            assertEquals(day, new CsvProblem.NotACheckIn(3, line, true, true), read(v2("2026-01-05T09:00-05:00,,,", line)));
        }
    }

    @Test
    public void aFileThatIsCutInADayWasCutShort() throws IOException {
        final String line = "2026-01-06T06:00-05:00,America/New_York,2026-01-05,";
        for (int length = 1; length < line.length(); length++) {
            assertEquals(line.substring(0, length), new CsvProblem.CutShort(1), read(HEADER_V2 + "\r\n" + line.substring(0, length)));
        }
    }

    @Test
    public void theMostOnOneDayGoesByTheDayThatTheyCountFor() throws IOException {
        final List<CheckIn> checkIns = new ArrayList<>();
        final LocalDate day = LocalDate.of(2026, 1, 5);
        for (int i = 0; i <= CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY; i++) {
            // Half of them before midnight
            checkIns.add(new CheckIn(Instant.parse("2026-01-06T05:00:00Z").plusSeconds(i - 2_500), "America/New_York", day));
        }
        assertEquals(new CsvProblem.TooManyOnOneDay(5_002, day), read(writtenWithZones(checkIns, NEW_YORK)));
    }

    // ---- Separate lists ----

    @Test
    public void eachLineHasTheNameOfItsList() throws IOException {
        final List<CheckIn> checkIns = List.of(
                inList("2026-01-05T14:00:00Z", "Work"),
                inList("2026-01-05T23:00:00Z", "Guitar, \"slow\""),
                inList("2026-01-06T23:00:00Z", "Klavier & Übung; 練習 🎸"),
                inList("2026-01-07T23:00:00Z", null));

        final String file = writtenWithZones(checkIns, NEW_YORK);

        // The mark is for Excel, which would take the letters for others without it
        assertEquals("\uFEFF" + HEADER_V2 + "\r\n"
                + "2026-01-05T09:00-05:00,America/New_York,,Work\r\n"
                + "2026-01-05T18:00-05:00,America/New_York,,\"Guitar, \"\"slow\"\"\"\r\n"
                + "2026-01-06T18:00-05:00,America/New_York,,Klavier & Übung; 練習 🎸\r\n"
                + "2026-01-07T18:00-05:00,America/New_York,,\r\n"
                + END + "4,,,\r\n", file);
        assertEquals(new CsvContents.CheckIns(checkIns), read(file));
    }

    @Test
    public void aNameThatTheAppWouldNotTakeIsRefused() throws IOException {
        final String line = "2026-01-06T06:00-05:00,America/New_York,,";
        assertEquals(new CsvProblem.NotAListName(3), read(v2("2026-01-05T09:00-05:00,,,", line + "g".repeat(41))));
        // A zero width space, and nothing to see
        assertEquals(new CsvProblem.NotAListName(3), read(v2("2026-01-05T09:00-05:00,,,", line + "\u200B")));
        assertEquals(CsvContents.CheckIns.class, read(v2("2026-01-05T09:00-05:00,,,", line + "g".repeat(40))).getClass());
        // What is left of \u97f3\u697d, and of every other name in Japanese, in the encoding of an English computer
        assertEquals(new CsvProblem.NotAListName(3), read(v2("2026-01-05T09:00-05:00,,,", line + "??")));
        assertEquals(CsvContents.CheckIns.class, read(v2("2026-01-05T09:00-05:00,,,", line + "What?")).getClass());
    }

    // By its bytes: a letter can be several
    @Test
    public void aFileThatIsCutInTheMiddleOfALetterIsCutShort() throws IOException {
        final ByteArrayOutputStream whole = new ByteArrayOutputStream();
        CheckInCsv.write(List.of(inList("2026-01-05T14:00:00Z", "\u00dcbung"), inList("2026-01-05T23:00:00Z", "\u97f3\u697d, \ud83c\udfb8")),
                NEW_YORK, whole);
        final byte[] file = whole.toByteArray();
        for (int length = HEADER_V2.length() + 5; length < file.length - ",,,\r\n".length(); length++) {
            assertEquals("" + length, CsvProblem.CutShort.class,
                    CheckInCsv.read(new ByteArrayInputStream(file, 0, length), NEW_YORK).getClass());
        }
    }

    // Wherever a file stops, it is not taken for a whole one, also in the middle of a name
    @Test
    public void aFileWithListsThatIsCutAnywhereIsRefused() throws IOException {
        final String file = writtenWithZones(
                List.of(inList("2026-01-05T14:00:00Z", "Work"), inList("2026-01-05T23:00:00Z", "Guitar, \"slow\""), inList("2026-01-06T23:00:00Z", "? Guitar")), NEW_YORK);
        final int endOfTheCount = file.length() - ",,,\r\n".length();
        for (int length = HEADER_V2.length() + 2; length < endOfTheCount; length++) {
            assertEquals(file.substring(0, length), CsvProblem.CutShort.class, read(file.substring(0, length)).getClass());
        }
    }

    // The days of one list are not those of another: neither has too many
    @Test
    public void theMostOnOneDayIsForEachList() throws IOException {
        final List<CheckIn> checkIns = new ArrayList<>();
        for (int i = 0; i < CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY; i++) {
            checkIns.add(inList(Instant.parse("2026-01-05T14:00:00Z").plusSeconds(i).toString(), "Work"));
            checkIns.add(inList(Instant.parse("2026-01-05T14:00:00Z").plusSeconds(i).toString(), "Guitar"));
        }
        assertEquals(new CsvContents.CheckIns(checkIns), read(writtenWithZones(checkIns, NEW_YORK)));

        // The same name to the app
        checkIns.add(inList("2026-01-05T20:00:00Z", "WORK"));
        assertEquals(new CsvProblem.TooManyOnOneDay(10_002, LocalDate.of(2026, 1, 5)), read(writtenWithZones(checkIns, NEW_YORK)));
    }

    private static CheckIn inList(String moment, String list) {
        return new CheckIn(Instant.parse(moment), "America/New_York", null, list);
    }

    /** A whole file of version 2 with these lines between its first line and its last. */
    private static String v2(String... lines) {
        return HEADER_V2 + "\r\n" + String.join("\r\n", lines) + "\r\n" + END + lines.length + ",,,\r\n";
    }

    private static String writtenWithZones(List<CheckIn> checkIns, ZoneId zone) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        CheckInCsv.write(checkIns, zone, out);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    // ---- What other programs do to a text file ----

    // Windows Notepad and Excel's "CSV UTF-8" put a byte order mark first
    @Test
    public void acceptsAUtf8ByteOrderMark() throws IOException {
        assertEquals(checkIns(NINE_AM), read("\uFEFF" + HEADER + "\r\n2026-01-05T09:00\r\n" + END + "1\r\n"));
    }

    @Test
    public void acceptsWindowsLineEndings() throws IOException {
        assertEquals(
                checkIns(NINE_AM, FIVE_PM),
                read(HEADER + "\r\n2026-01-05T09:00\r\n2026-01-05T17:00\r\n" + END + "2\r\n"));
    }

    @Test
    public void acceptsUnixLineEndings() throws IOException {
        assertEquals(
                checkIns(NINE_AM, FIVE_PM), read(HEADER + "\n2026-01-05T09:00\n2026-01-05T17:00\n" + END + "2\n"));
    }

    @Test
    public void acceptsOldMacLineEndings() throws IOException {
        assertEquals(
                checkIns(NINE_AM, FIVE_PM), read(HEADER + "\r2026-01-05T09:00\r2026-01-05T17:00\r" + END + "2\r"));
    }

    @Test
    public void acceptsAFileWithoutAFinalLineEnding() throws IOException {
        assertEquals(
                checkIns(NINE_AM, FIVE_PM), read(HEADER + "\n2026-01-05T09:00\n2026-01-05T17:00\n" + END + "2"));
    }

    @Test
    public void acceptsTrailingBlankLines() throws IOException {
        assertEquals(checkIns(NINE_AM), read(HEADER + "\r\n2026-01-05T09:00\r\n" + END + "1\r\n\r\n"));
        assertEquals(checkIns(NINE_AM), read(HEADER + "\n2026-01-05T09:00\n" + END + "1\n\n  \n\t\n"));
    }

    @Test
    public void skipsBlankLinesAnywhere() throws IOException {
        assertEquals(
                checkIns(NINE_AM, FIVE_PM),
                read("\n\n" + HEADER + "\n\n2026-01-05T09:00\n   \n2026-01-05T17:00\n\n" + END + "2\n"));
    }

    @Test
    public void acceptsSpacesAroundAValue() throws IOException {
        assertEquals(
                checkIns(NINE_AM), read("  " + HEADER + " \n\t2026-01-05T09:00  \n " + END + "1 \n"));
    }

    // A spreadsheet may quote every text cell when it saves
    @Test
    public void acceptsValuesInDoubleQuotes() throws IOException {
        assertEquals(
                checkIns(NINE_AM),
                read("\"" + HEADER + "\"\n\"2026-01-05T09:00\"\n\"" + END + "1\"\n"));
    }

    // A spreadsheet that took the column for dates may write the seconds out
    @Test
    public void acceptsSecondsThatAreZero() throws IOException {
        assertEquals(checkIns(NINE_AM), read(HEADER + "\n2026-01-05T09:00:00\n" + END + "1\n"));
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
        assertEquals(new CsvProblem.NotAnExport(1), read("\"" + HEADER + "\",note\n2026-01-05T09:00,lunch\n"));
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
        assertEquals(new CsvProblem.NewerFormat("3"), read("mytime-check-ins-v3\n2026-01-05T09:00\n"));
        assertEquals(new CsvProblem.NewerFormat("12"), read("\uFEFF\"mytime-check-ins-v12\"\r\n"));
    }

    // A later version may well add columns
    @Test
    public void aLaterFormatVersionIsRecognisedWithMoreColumns() throws IOException {
        assertEquals(new CsvProblem.NewerFormat("4"), read("mytime-check-ins-v4,note\n2026-01-05T09:00,lunch\n"));
        assertEquals(new CsvProblem.NewerFormat("3"), read("\"mytime-check-ins-v3\" , \"note\"\n"));
        assertEquals(new CsvProblem.NewerFormat("3"), read("\"mytime-check-ins-v3,zone,day,list,note\"\n"));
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

    // A line end after it says the line is all there, as it was written: an export writes
    // none that is not a check-in, so this one is wrong in itself, and not cut
    @Test
    public void aBadLastLineWithALineEndIsReportedByItsNumberAndText() throws IOException {
        assertEquals(new CsvProblem.NotACheckIn(3, "x"), read(HEADER + "\n2026-01-05T09:00\nx\n"));
        assertEquals(new CsvProblem.NotACheckIn(3, "garbage"), read(HEADER + "\r\n2026-01-05T09:00\r\ngarbage\r\n"));
        assertEquals(new CsvProblem.NotACheckIn(3, "x"), read(HEADER + "\r\n2026-01-05T09:00\r\nx\r"));
        assertEquals(new CsvProblem.NotACheckIn(3, "x"), read(HEADER + "\r\n2026-01-05T09:00\r\nx\r\n\r\n"));
    }

    // Without a line end too: what is left of a line that was cut is the start of what an
    // export writes, and this is not, so the user wrote it
    @Test
    public void theLastLineIsCheckedEvenWithoutALineEnding() throws IOException {
        assertEquals(new CsvProblem.NotACheckIn(3, "x"), read(HEADER + "\n2026-01-05T09:00\nx"));
        assertEquals(new CsvProblem.NotACheckIn(3, "lunch"), read(HEADER + "\r\n2026-01-05T09:00\r\nlunch"));
    }

    // Only the start of a check-in as an export writes it is taken for one that was cut
    @Test
    public void aLastLineWithoutALineEndIsCutOnlyIfAnExportCouldHaveWrittenItsStart() throws IOException {
        final String oneLine = HEADER + "\r\n2026-12-21T00:02-08:00\r\n";
        for (String start : Arrays.asList(
                "2", "2026", "2026-1", "2026-12-2", "2026-12-21T", "2026-12-21T14:0",
                "2026-12-21T14:02:3", "2026-12-21T14:02+", "2026-12-21T14:02-08",
                "2026-12-21T14:02+00:19:3", "2026-12-21T14:02:30.123-0")) {
            assertEquals(start, new CsvProblem.CutShort(2), read(oneLine + start));
        }
        // Cut in its fraction, a time still reads as one, on this phone
        assertEquals(new CsvProblem.CutShort(3), read(oneLine + "2026-12-21T14:02:30."));
        assertEquals(new CsvProblem.CutShort(3), read(oneLine + "2026-12-21T14:02:30.1234"));
        for (String notAStart : Arrays.asList(
                "x", "lunch", "2026-13", "2026-12-32", "2026-12-21T25", "2026-12-21 14", "2026/12",
                "\"2026-12-21T14", "'2026-12-21T14", "2026-12-21T14:02-08:00x",
                "2026-12-21T14:02:30.1234567890", "2026-12-21T14:02EST",
                // The whole of one, though not a moment: a typo, not a cut
                "2026-02-30T09:00-05:00", "2026-12-21T14:02+19:00")) {
            assertEquals(notAStart, new CsvProblem.NotACheckIn(3, notAStart), read(oneLine + notAStart));
        }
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
                // An offset, but not a zone by name
                "2026-01-05T09:00[Europe/Paris]",
                "2026-01-05T09:00+01:00[Europe/Paris]",
                "2026-01-05T09:00 Europe/Paris",
                "2026-01-05T09:00EST",
                // Offsets written another way, or that no place has
                "2026-01-05T09:00+0100",
                "2026-01-05T09:00+01",
                "2026-01-05T09:00+1:00",
                "2026-01-05T09:00 +01:00",
                "2026-01-05T09:00+19:00",
                "2026-01-05T09:00+01:60",
                "2026-01-05T09:00UTC",
                "2026-01-05T09:00+",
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

    // Four-digit years, a day in from either end: whatever the offset, up to 18 hours, the
    // year stays one that is read back
    @Test
    public void momentsNoTimeZoneWritesWithAFourDigitYearAreNotCheckIns() throws IOException {
        assertEquals(
                new CsvContents.CheckIns(withoutZone(Arrays.asList(
                        Instant.parse("0001-01-02T00:00:00Z"), Instant.parse("9999-12-30T23:59:59.999Z"),
                        Instant.parse("0001-01-02T00:00:00Z"), Instant.parse("9999-12-30T23:59:00Z")))),
                read(HEADER + "\n"
                        + "0001-01-02T00:00Z\n"
                        + "9999-12-30T23:59:59.999Z\n"
                        // The same two moments, as the zones furthest from UTC write them
                        + "0001-01-01T06:00-18:00\n"
                        + "9999-12-31T17:59+18:00\n"
                        + END + "4\n"));
        for (String notACheckIn : Arrays.asList(
                "0001-01-01T23:59:59.999Z", "9999-12-31T00:00Z",
                "0001-01-01T00:00Z", "9999-12-31T23:59Z",
                "0001-01-01T00:00", "9999-12-31T23:59",
                "0000-12-31T23:59", "-0001-01-01T00:00", "+10000-01-01T00:00", "+999999999-12-31T23:59",
                "0000-12-31T23:59Z", "+10000-01-01T00:00Z", "+999999999-12-31T23:59-18:00",
                "-999999999-01-01T00:00+18:00")) {
            assertEquals(
                    notACheckIn,
                    new CsvProblem.NotACheckIn(2, notACheckIn),
                    read(HEADER + "\n" + notACheckIn + "\n"));
        }
    }

    // What the app exports, it imports: any moment it accepts, written on a phone in any time
    // zone, is read back as the same moment on a phone in any other
    @Test
    public void everyMomentThatIsReadIsWrittenSoThatItIsReadAgain() throws IOException {
        final List<ZoneId> zones = Arrays.asList(
                ZoneOffset.UTC, NEW_YORK, ZoneId.of("Asia/Kolkata"), ZoneId.of("Pacific/Auckland"),
                ZoneId.of("Europe/Amsterdam"), ZoneId.of("Pacific/Kiritimati"), ZoneId.of("Pacific/Niue"),
                ZoneOffset.ofHours(18), ZoneOffset.ofHours(-18), ZoneOffset.ofHoursMinutesSeconds(0, 19, 32));
        final long earliest = Instant.parse("0001-01-02T00:00:00Z").toEpochMilli();
        final long latest = Instant.parse("9999-12-30T23:59:59.999Z").toEpochMilli();
        final Random random = new Random(73);
        final List<Instant> checkIns = new ArrayList<>(Arrays.asList(
                Instant.ofEpochMilli(earliest), Instant.ofEpochMilli(latest), Instant.EPOCH,
                Instant.ofEpochMilli(-1), Instant.parse("2025-11-02T05:30:00Z"), Instant.parse("2025-11-02T06:30:00Z")));
        for (int i = 0; i < 2_000; i++) {
            // Half of them in the years the app has been in use, where the clocks change
            checkIns.add(Instant.ofEpochMilli(i % 2 == 0
                    ? earliest + (long) (random.nextDouble() * (latest - earliest))
                    : Instant.parse("2013-01-01T00:00:00Z").toEpochMilli()
                            + (long) (random.nextDouble() * Duration.ofDays(365 * 20).toMillis())));
        }

        for (ZoneId writtenIn : zones) {
            final String file = written(checkIns, writtenIn);
            for (ZoneId readIn : zones) {
                assertEquals(
                        writtenIn + " to " + readIn, new CsvContents.CheckIns(withoutZone(checkIns)), read(file, readIn));
            }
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

    // As many on each as the first line has: a spreadsheet that saves the file makes them so, and
    // the file would no longer be an export
    @Test
    public void everyLineOfAnExportHasFourValues() throws IOException {
        final String file = written(Arrays.asList(NINE_AM.withSecond(30), FIVE_PM));

        for (String line : file.split("\r\n")) {
            assertEquals(line, 4, line.split(",", -1).length);
            assertFalse(line, line.contains(";"));
            assertFalse(line, line.contains("\t"));
            assertFalse(line, line.contains("\""));
            assertFalse(line, line.contains(" "));
        }
    }

    // ---- Files that were cut short, or put together ----

    // An upload that stopped, a copy that ran out of space: what is there reads as a good
    // file, line by line, and must not be taken for the whole export
    @Test
    public void aFileWithoutItsLastLineWasCutShort() throws IOException {
        assertEquals(new CsvProblem.CutShort(1), read(HEADER));
        assertEquals(new CsvProblem.CutShort(1), read(HEADER + "\r\n"));
        assertEquals(new CsvProblem.CutShort(3), read(HEADER + "\r\n2026-01-05T09:00-05:00\r\n2026-01-05T17:00-05:00\r\n"));
        // The last line with text on it
        assertEquals(new CsvProblem.CutShort(2), read(HEADER + "\n2026-01-05T09:00-05:00\n\n\n"));
    }

    // Cut in the middle of a line, what is left of it can still read as a time: here as 09:00
    // on the phone that reads it, wherever that is
    @Test
    public void aFileCutInTheMiddleOfALineWasCutShort() throws IOException {
        final String whole = HEADER + "\r\n2026-01-05T09:00:30-05:00\r\n2026-01-05T17:00-05:00\r\n" + END + "2\r\n";
        assertEquals(checkIns(NINE_AM.withSecond(30), FIVE_PM), read(whole));

        assertEquals(new CsvProblem.CutShort(2), read(HEADER + "\r\n2026-01-05T09:00"));
        assertEquals(new CsvProblem.CutShort(2), read(HEADER + "\r\n2026-01-05T09:00:30"));
        assertEquals(new CsvProblem.CutShort(3), read(HEADER + "\r\n2026-01-05T09:00:30-05:00\r\n2026-01-05T17:00"));
        // Every other place to cut it after the first line is cut short too: the file says
        // where it stops, not that a line is wrong
        for (int length = 0; length < whole.length() - 2; length++) {
            final CsvContents cut = read(whole.substring(0, length));
            if (length == 0) {
                assertEquals(CsvProblem.Empty.INSTANCE, cut);
            } else if (length < HEADER.length()) {
                // Nothing of an export is there to name: the first line says what it should be
                assertEquals(length + ": " + cut, new CsvProblem.NotAnExport(1), cut);
            } else {
                assertTrue(length + ": " + cut, cut instanceof CsvProblem.CutShort);
            }
        }
    }

    // The export the user saw cut short on the way (CR LF line ends, as an export has them)
    @Test
    public void aFileCutInTheMiddleOfALineNamesTheLastWholeLine() throws IOException {
        final String twoLines = HEADER + "\r\n2026-12-21T00:02-08:00\r\n2026-12-21T12:02-08:00\r\n";

        // In the time
        assertEquals(new CsvProblem.CutShort(3), read(twoLines + "2026-12-21T14"));
        assertEquals(new CsvProblem.CutShort(3), read(twoLines + "2"));
        assertEquals(new CsvProblem.CutShort(3), read(twoLines + "2026-12-21T14:0"));
        // In the offset
        assertEquals(new CsvProblem.CutShort(3), read(twoLines + "2026-12-21T14:02-"));
        assertEquals(new CsvProblem.CutShort(3), read(twoLines + "2026-12-21T14:02-0"));
        assertEquals(new CsvProblem.CutShort(3), read(twoLines + "2026-12-21T14:02-08:"));
        // In the end line
        assertEquals(new CsvProblem.CutShort(3), read(twoLines + "mytime-check-ins-en"));
        assertEquals(new CsvProblem.CutShort(3), read(twoLines + "mytime-check-ins-end-"));
        // Where what is left reads as a time on this phone, that line is a check-in, and the
        // file stops after it
        assertEquals(new CsvProblem.CutShort(4), read(twoLines + "2026-12-21T14:02"));
        // Blank lines before the cut are not named
        assertEquals(new CsvProblem.CutShort(3), read(twoLines + "\r\n\r\n2026-12-21T14"));
        // Whole, the same lines are an export
        assertEquals(
                new CsvContents.CheckIns(withoutZone(Arrays.asList(
                        Instant.parse("2026-12-21T08:02:00Z"), Instant.parse("2026-12-21T20:02:00Z"),
                        Instant.parse("2026-12-21T22:02:00Z")))),
                read(twoLines + "2026-12-21T14:02-08:00\r\n" + END + "3\r\n"));
    }

    // A bad line before the cut is still the first thing wrong with the file
    @Test
    public void aBadLineBeforeTheCutIsTheOneReported() throws IOException {
        assertEquals(
                new CsvProblem.NotACheckIn(2, "lunch"),
                read(HEADER + "\r\nlunch\r\n2026-12-21T12:02-08:00\r\n2026-12-21T14"));
        assertEquals(
                new CsvProblem.NotACheckIn(4, "lunch"),
                read(HEADER + "\r\n2026-12-21T00:02-08:00\r\n2026-12-21T12:02-08:00\r\nlunch\r\n"
                        + "2026-12-21T14:02-08:00\r\n" + END + "3\r\n"));
    }

    // Cut short in the first line, nothing of an export is left, and the file cannot be told
    // from any other: the first line says what it should be
    @Test
    public void aFileCutInItsFirstLineIsNotAnExport() throws IOException {
        assertEquals(new CsvProblem.NotAnExport(1), read("mytime-check-ins-v"));
        assertEquals(new CsvProblem.NotAnExport(1), read("m"));
        assertEquals(new CsvProblem.NotAnExport(1), read("2026-12-21T14"));
        assertEquals(new CsvProblem.CutShort(1), read(HEADER));
    }

    @Test
    public void aCountThatIsNotTheNumberOfCheckInsIsReported() throws IOException {
        final String twoCheckIns = HEADER + "\n2026-01-05T09:00\n2026-01-05T17:00\n";

        assertEquals(new CsvProblem.WrongCount(4, 3, 2), read(twoCheckIns + END + "3\n"));
        assertEquals(new CsvProblem.WrongCount(4, 1, 2), read(twoCheckIns + END + "1\n"));
        assertEquals(new CsvProblem.WrongCount(4, 0, 2), read(twoCheckIns + END + "0\n"));
        // A count that is not the start of the right one, without a line end, is still wrong
        assertEquals(new CsvProblem.WrongCount(4, 20, 2), read(twoCheckIns + END + "20"));
        assertEquals(new CsvProblem.WrongCount(4, 3, 2), read(twoCheckIns + END + "3"));
        assertEquals(new CsvProblem.WrongCount(2, 1, 0), read(HEADER + "\n" + END + "1\n"));
        assertEquals(checkIns(NINE_AM, FIVE_PM), read(twoCheckIns + END + "02\n"));
    }

    // The end line cut in its count: the count that is left is the start of the right one
    @Test
    public void anEndLineCutInItsCountWasCutShort() throws IOException {
        final StringBuilder twelve = new StringBuilder(HEADER + "\r\n");
        final List<LocalDateTime> hours = new ArrayList<>();
        for (int hour = 10; hour < 22; hour++) {
            twelve.append("2026-01-05T").append(hour).append(":00-05:00\r\n");
            hours.add(LocalDateTime.of(2026, 1, 5, hour, 0));
        }

        assertEquals(new CsvProblem.CutShort(13), read(twelve + END + "1"));
        assertEquals(new CsvProblem.CutShort(13), read(twelve + "mytime-check-ins-en"));
        assertEquals(new CsvProblem.CutShort(13), read(twelve + END));
        assertEquals(new CsvProblem.WrongCount(14, 1, 12), read(twelve + END + "1\r\n"));
        assertEquals(new CsvProblem.WrongCount(14, 2, 12), read(twelve + END + "2"));
        assertEquals(new CsvProblem.WrongCount(14, 120, 12), read(twelve + END + "120"));
        assertEquals(new CsvProblem.WrongCount(14, 123456789, 12), read(twelve + END + "123456789"));
        // The digits in the file, not the number they make: 01 is not the start of 12
        assertEquals(new CsvProblem.WrongCount(14, 1, 12), read(twelve + END + "01"));
        assertEquals(new CsvProblem.WrongCount(14, 1, 12), read(twelve + END + "001"));
        // A closing quote says the value is all there
        assertEquals(new CsvProblem.WrongCount(14, 1, 12), read(twelve + "\"" + END + "1\""));
        // Typos in the count are named, line end or not
        for (String end : Arrays.asList(
                END + "x", END + "+1", END + " 1", END + "1234567890", END + "99999999999",
                "\"" + END + "1", "MYTIME-CHECK-INS-END-1")) {
            assertEquals(end, new CsvProblem.NotACheckIn(14, end), read(twelve + end));
        }
        assertEquals(checkIns(hours), read(twelve + END + "12"));
    }

    // Wherever an export is cut after its first line, in whatever zone and with whatever
    // seconds it was written, what is left is cut short
    @Test
    public void everyCutOfAnExportAfterItsFirstLineIsCutShort() throws IOException {
        final List<Instant> checkIns = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            checkIns.add(Instant.parse("2026-12-21T08:02:00Z").plusSeconds(3_600L * i));
        }
        checkIns.set(3, Instant.parse("2026-12-21T11:02:30.123Z"));
        checkIns.set(4, Instant.parse("2026-12-21T12:02:30.123456Z"));
        checkIns.set(5, Instant.parse("2026-12-21T13:02:30.123456789Z"));
        for (ZoneId zone : Arrays.asList(
                ZoneOffset.UTC, ZoneId.of("America/Los_Angeles"), ZoneOffset.ofHoursMinutesSeconds(0, 19, 32))) {
            final String whole = written(checkIns, zone);
            for (int length = HEADER_V2.length(); length < whole.length() - 2; length++) {
                final CsvContents cut = read(whole.substring(0, length));
                assertTrue(zone + " " + length + ": " + cut, cut instanceof CsvProblem.CutShort);
            }
        }
    }

    @Test
    public void everyCutOfAnExportWithZonesIsCutShortAfterTheLastWholeLine() throws IOException {
        final List<CheckIn> checkIns = new ArrayList<>();
        final List<String> zones = List.of("America/New_York", "Asia/Kolkata", "GMT+05:30", "Etc/GMT-14", "UTC", "+01:00");
        for (int i = 0; i < 12; i++) {
            final Instant moment = Instant.parse("2026-12-21T08:02:00Z").plusSeconds(3_600L * i + i % 3 * 30);
            checkIns.add(new CheckIn(moment, i < zones.size() ? zones.get(i) : null));
        }
        final String whole = writtenWithZones(checkIns, NEW_YORK);
        for (int length = HEADER_V2.length(); length < whole.length() - 2; length++) {
            final String start = whole.substring(0, length);
            // A check-in is whole once its last comma is there
            final int lines = (int) start.lines().filter(line -> line.startsWith("mytime-check-ins-v") || line.startsWith("2026") && line.endsWith(",,")
                    && line.split(",", -1).length == 4).count();
            assertEquals(start, new CsvProblem.CutShort(lines), read(start));
        }
    }

    @Test
    public void anEndLineWithoutACountIsNotACheckIn() throws IOException {
        for (String end : Arrays.asList(
                "mytime-check-ins-end",
                "mytime-check-ins-end-",
                "mytime-check-ins-end-two",
                "mytime-check-ins-end--2",
                "mytime-check-ins-end-2.0",
                "mytime-check-ins-end-2,",
                "mytime-check-ins-end-2,2",
                "mytime-check-ins-end,2",
                "mytime-check-ins-end-1234567890",
                "mytime-check-ins-end 2",
                "mytime-check-ins-end- 2",
                "mytime-check-ins-en",
                "MYTIME-CHECK-INS-END-2",
                "mytime-check-ins-ending-2")) {
            assertEquals(
                    end,
                    new CsvProblem.NotACheckIn(4, end),
                    read(HEADER + "\n2026-01-05T09:00\n2026-01-05T17:00\n" + end + "\n"));
        }
    }

    // Two exports pasted into one file are not one export
    @Test
    public void textAfterTheEndLineIsReportedByItsLine() throws IOException {
        final String export = HEADER + "\n2026-01-05T09:00\n" + END + "1\n";

        assertEquals(new CsvProblem.AfterTheEnd(4), read(export + "2026-01-05T17:00\n"));
        assertEquals(new CsvProblem.AfterTheEnd(4), read(export + export));
        assertEquals(new CsvProblem.AfterTheEnd(6), read(export + "\n\n" + END + "1\n"));
        assertEquals(new CsvProblem.AfterTheEnd(4), read(export + "x".repeat(CheckInCsv.MAX_LINE_LENGTH + 1)));
        assertEquals(checkIns(NINE_AM), read(export + "\n  \n\n"));
    }

    @Test
    public void theEndLineBeforeTheHeaderIsNotAnExport() throws IOException {
        assertEquals(new CsvProblem.NotAnExport(1), read(END + "0\n" + HEADER + "\n"));
    }

    // ---- Very large files ----

    @Test
    public void readsAsManyCheckInsAsTheLimitAllows() throws IOException {
        final List<Instant> checkIns = minutesFrom(CheckInCsv.MAX_CHECK_INS);

        assertEquals(new CsvContents.CheckIns(withoutZone(checkIns)), read(written(checkIns, NEW_YORK)));
    }

    @Test
    public void oneCheckInMoreThanTheLimitIsTooMany() throws IOException {
        assertEquals(
                CsvProblem.TooManyCheckIns.INSTANCE,
                read(written(minutesFrom(CheckInCsv.MAX_CHECK_INS + 1), NEW_YORK)));
    }

    // Blank lines are not check-ins
    @Test
    public void blankLinesDoNotCountTowardsTheLimit() throws IOException {
        final List<Instant> checkIns = minutesFrom(CheckInCsv.MAX_CHECK_INS);

        assertEquals(
                new CsvContents.CheckIns(withoutZone(checkIns)), read("\n\n" + written(checkIns, NEW_YORK) + "\n\n\n"));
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

        assertEquals(
                new CsvProblem.TooManyOnOneDay(
                        CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY + 2, LocalDate.of(2026, 1, 5)),
                CheckInCsv.read(endless, NEW_YORK));
        assertTrue(
                "read " + endless.bytesRead + " bytes",
                endless.bytesRead < (CheckInCsv.MAX_CHECK_INS + 2L) * "2026-01-05T09:00\n".length() + 100_000);
    }

    // ---- Too many on one day ----

    // The list shows a day in one row, and check-ins are deleted from that row, one at a
    // time: a day too long to show must not get in. Days are the reading phone's days.
    @Test
    public void aDayHoldsNoMoreCheckInsThanTheListCanShow() throws IOException {
        // One every ten seconds from 10:00 in New York, which is 15:00 UTC: until 23:53 there,
        // and into the next day in UTC
        final List<Instant> onOneDayInNewYork =
                every(Duration.ofSeconds(10), Instant.parse("2026-01-05T15:00:00Z"), CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY);
        final List<Instant> oneMore = new ArrayList<>(onOneDayInNewYork);
        oneMore.add(Instant.parse("2026-01-05T14:00:00Z"));

        assertEquals(new CsvContents.CheckIns(withoutZone(onOneDayInNewYork)), read(written(onOneDayInNewYork, NEW_YORK)));
        assertEquals(
                new CsvProblem.TooManyOnOneDay(CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY + 2, LocalDate.of(2026, 1, 5)),
                read(written(oneMore, NEW_YORK)));
        // The same file on a phone on UTC, where they are spread over two days
        assertEquals(new CsvContents.CheckIns(withoutZone(oneMore)), read(written(oneMore, NEW_YORK), ZoneOffset.UTC));
    }

    @Test
    public void theMostOnOneDayIsMoreThanAnyoneChecksIn() {
        // Three a minute for twenty-four hours
        assertTrue(CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY >= 3 * 24 * 60);
        // Every minute of the longest day there is, twice over (the app once saved a double tap)
        assertTrue(CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY >= 2 * 25 * 60);
    }

    @Test
    public void aLineLongerThanTheLimitIsReportedByItsNumber() throws IOException {
        final String tooLong = "2".repeat(CheckInCsv.MAX_LINE_LENGTH + 1);

        assertEquals(
                new CsvProblem.LineTooLong(3),
                read(HEADER + "\n2026-01-05T09:00\n" + tooLong + "\n2026-01-05T17:00\n"));
    }

    // No export has a line this long, so a cut does not make one: it is too long, line end
    // or not
    @Test
    public void aLastLineTooLongWithoutALineEndIsTooLong() throws IOException {
        assertEquals(
                new CsvProblem.LineTooLong(3),
                read(HEADER + "\r\n2026-01-05T09:00\r\n" + "2".repeat(CheckInCsv.MAX_LINE_LENGTH + 1)));
    }

    @Test
    public void aLineAsLongAsTheLimitIsReadInFull() throws IOException {
        final String longest = "2".repeat(CheckInCsv.MAX_LINE_LENGTH);

        assertEquals(new CsvProblem.NotACheckIn(2, longest), read(HEADER + "\n" + longest + "\n"));
    }

    // The limit leaves room for a later version's columns, and for spaces at the end of a line
    @Test
    public void theLongestLineIsFarLongerThanACheckIn() {
        assertTrue(CheckInCsv.MAX_LINE_LENGTH >= 10 * "\"2026-01-05T09:00:00.123456789+00:19:32\"".length());
    }

    // A video, or any file with no line ends in it: memory use must not follow its size
    @Test
    public void stopsReadingALineThatHasNoEnd() throws IOException {
        final EndlessFile endless = new EndlessFile(HEADER + "\n2026-01-05T09:00\n", "\u0000");

        assertEquals(new CsvProblem.LineTooLong(3), CheckInCsv.read(endless, NEW_YORK));
        assertTrue("read " + endless.bytesRead + " bytes", endless.bytesRead < 100_000);
    }

    @Test
    public void aFirstLineWithNoEndIsNotAnExport() throws IOException {
        final EndlessFile endless = new EndlessFile("", "x");

        assertEquals(new CsvProblem.NotAnExport(1), CheckInCsv.read(endless, NEW_YORK));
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

        final IOException thrown = assertThrows(IOException.class, () -> CheckInCsv.read(failing, NEW_YORK));
        assertEquals("the connection was lost", thrown.getMessage());
    }

    /** The file for check-ins at these local times in New York. */
    private static String written(List<LocalDateTime> checkIns) throws IOException {
        return written(inNewYork(checkIns), NEW_YORK);
    }

    private static String written(List<Instant> checkIns, ZoneId zone) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        CheckInCsv.write(withoutZone(checkIns), zone, out);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /** What a phone in New York reads in a file. */
    private static CsvContents read(String file) throws IOException {
        return read(file, NEW_YORK);
    }

    private static CsvContents read(String file, ZoneId zone) throws IOException {
        return CheckInCsv.read(new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8)), zone);
    }

    private static CsvContents read(byte[] file) throws IOException {
        return CheckInCsv.read(new ByteArrayInputStream(file), NEW_YORK);
    }

    /** Check-ins at these local times in New York. */
    private static CsvContents checkIns(LocalDateTime... checkIns) {
        return checkIns(Arrays.asList(checkIns));
    }

    private static CsvContents checkIns(List<LocalDateTime> checkIns) {
        return new CsvContents.CheckIns(withoutZone(inNewYork(checkIns)));
    }

    private static List<Instant> inNewYork(List<LocalDateTime> localTimes) {
        final List<Instant> checkIns = new ArrayList<>(localTimes.size());
        for (LocalDateTime localTime : localTimes) {
            checkIns.add(localTime.atZone(NEW_YORK).toInstant());
        }
        return checkIns;
    }

    /** One check-in a minute, from nine in the morning on 5 January 2026 in New York. */
    private static List<Instant> minutesFrom(int count) {
        return every(Duration.ofMinutes(1), NINE_AM.atZone(NEW_YORK).toInstant(), count);
    }

    private static List<Instant> every(Duration step, Instant first, int count) {
        final List<Instant> checkIns = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            checkIns.add(first.plus(step.multipliedBy(i)));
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
