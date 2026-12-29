package com.harringa.mytime.transfer;

import static org.junit.Assert.assertEquals;

import android.content.res.Resources;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.R;
import com.harringa.mytime.repository.SaveResult;
import com.harringa.mytime.testing.TimeZoneRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.ZoneId;

/** What the user is told, word for word: TalkBack reads these out. */
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class TransferMessagesTest {

    private static final String NOTHING_IMPORTED = " Nothing was imported, and your check-ins are unchanged.";

    // The example of a check-in time in a message is written as an export on this phone would
    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    private final Resources resources = ApplicationProvider.getApplicationContext().getResources();

    @Test
    public void anExportSaysHowManyCheckInsItWrote() {
        assertEquals("Exported 42 check-ins", describe(new TransferOutcome.Exported(42)));
        assertEquals("Exported 1 check-in", describe(new TransferOutcome.Exported(1)));
        assertEquals("Exported 0 check-ins", describe(new TransferOutcome.Exported(0)));
    }

    @Test
    public void anImportSaysHowManyCheckInsItAddedAndSkipped() {
        assertEquals(
                "Imported 42 check-ins and skipped 3 that were saved already",
                describe(new TransferOutcome.Imported(42, 3)));
        assertEquals(
                "Imported 1 check-in and skipped 1 that was saved already",
                describe(new TransferOutcome.Imported(1, 1)));
        // Nothing skipped is not worth a word
        assertEquals("Imported 7 check-ins", describe(new TransferOutcome.Imported(7, 0)));
        assertEquals("Imported 1 check-in", describe(new TransferOutcome.Imported(1, 0)));
    }

    // Importing the same export twice, for example: not "Imported 0 check-ins, skipped 5"
    @Test
    public void anImportThatAddsNothingBecauseAllIsSavedAlreadySaysSo() {
        assertEquals(
                "All 5 check-ins in the file are saved already, so nothing was added.",
                describe(new TransferOutcome.Imported(0, 5)));
        assertEquals(
                "The file's only check-in is saved already, so nothing was added.",
                describe(new TransferOutcome.Imported(0, 1)));
        assertEquals(
                "All 12,345 check-ins in the file are saved already, so nothing was added.",
                describe(new TransferOutcome.Imported(0, 12_345)));
    }

    @Test
    public void anImportIntoOneOfSeveralListsNamesThem() {
        assertEquals("Imported 7 check-ins. List: Guitar.",
                describe(new TransferOutcome.Imported(7, 0, new SaveResult.Lists(List.of("Guitar"), List.of()))));
        assertEquals("All 5 check-ins in the file are saved already, so nothing was added. Lists: Work, Guitar.",
                describe(new TransferOutcome.Imported(0, 5, new SaveResult.Lists(List.of("Work", "Guitar"), List.of()))));
        assertEquals(
                "Imported 7 check-ins. Lists: Work, Guitar (new). The check-ins that you had are in the list \u201cMy list\u201d now. "
                        + "Daily targets are not in the file. "
                        + "To change the name or the target of a list, open it and tap Edit list in the menu.",
                describe(new TransferOutcome.Imported(7, 0,
                        new SaveResult.Lists(List.of("Work", "Guitar"), List.of("Guitar"), "My list"))));
        assertEquals("With this file, My Time would have more than 50 lists, which is more than it can keep. "
                        + "Nothing was imported, and your check-ins are unchanged.",
                describe(TransferOutcome.ImportTooManyLists.INSTANCE));
    }

    // As the limits in the other messages are: 100,000, not 100000
    @Test
    public void aLargeCountIsWrittenWithItsDigitsGrouped() {
        assertEquals("Exported 100,000 check-ins", describe(new TransferOutcome.Exported(100_000)));
        assertEquals(
                "Imported 100,000 check-ins", describe(new TransferOutcome.Imported(100_000, 0)));
        assertEquals(
                "Imported 1 check-in and skipped 12,345 that were saved already", describe(new TransferOutcome.Imported(1, 12_345)));
        assertEquals(
                "Exported 1,000 check-ins, but the file could not be read back to check that it can be imported"
                        + " again.",
                describe(new TransferOutcome.ExportUnchecked(1000)));
        assertEquals(
                "Exported 1,000 check-ins, but read back just now, the file did not hold them all yet. If the file is"
                        + " on a cloud drive, it may still be uploading. If it is not, do not rely on it.",
                describe(new TransferOutcome.ExportNotThereYet(1000)));
        // A line number is not a count: it is written as a text editor shows it, to find the line by
        assertEquals(
                "Line 100002 says the file holds 100,000 check-ins, but it holds 99,999. The file is not as it was"
                        + " exported." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.WrongCount(100_002, 100_000, 99_999))));
    }

    // The digits are grouped as the phone's language groups them, as the limits already are
    @Test
    @Config(qualifiers = "de")
    public void aLargeCountIsGroupedAsThePhonesLanguageGroupsIt() {
        assertEquals("Exported 100.000 check-ins", describe(new TransferOutcome.Exported(100_000)));
        assertEquals(
                "Imported 100.000 check-ins", describe(new TransferOutcome.Imported(100_000, 0)));
        assertEquals(
                "The file has more than 100.000 check-ins." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(CsvProblem.TooManyCheckIns.INSTANCE)));
    }

    @Test
    public void anImportOfAFileWithoutCheckInsSaysSo() {
        assertEquals(
                "The file has no check-ins in it, so there was nothing to import.",
                describe(new TransferOutcome.Imported(0, 0)));
    }

    // The export read its file back, and it is not one that an import takes
    @Test
    public void anExportThatCouldNotBeImportedAgainSaysNotToRelyOnItAndWhy() {
        assertEquals(
                "The check-ins were written to the file, but My Time could not import that file again, so do not"
                        + " rely on it. Line 4 comes after the last line of the export. A file can hold one export"
                        + " only.",
                describe(new TransferOutcome.ExportNotImportable(new CsvProblem.AfterTheEnd(4))));
        assertEquals(
                "The check-ins were written to the file, but My Time could not import that file again, so do not"
                        + " rely on it. The file has more than 100,000 check-ins.",
                describe(new TransferOutcome.ExportNotImportable(CsvProblem.TooManyCheckIns.INSTANCE)));
        assertEquals(
                "Export check-ins",
                title(new TransferOutcome.ExportNotImportable(CsvProblem.TooManyCheckIns.INSTANCE)));
    }

    @Test
    public void anExportThatCouldNotBeReadBackSaysThatItWasNotChecked() {
        assertEquals(
                "Exported 42 check-ins, but the file could not be read back to check that it can be imported again.",
                describe(new TransferOutcome.ExportUnchecked(42)));
        assertEquals(
                "Exported 1 check-in, but the file could not be read back to check that it can be imported again.",
                describe(new TransferOutcome.ExportUnchecked(1)));
        assertEquals("Export check-ins", title(new TransferOutcome.ExportUnchecked(42)));
    }

    // A cloud drive may still be uploading it. Or it never got there.
    @Test
    public void anExportThatWasNotThereYetWhenReadBackSaysWhatThatMayMean() {
        assertEquals(
                "Exported 42 check-ins, but read back just now, the file did not hold them all yet. If the file is"
                        + " on a cloud drive, it may still be uploading. If it is not, do not rely on it.",
                describe(new TransferOutcome.ExportNotThereYet(42)));
        assertEquals(
                "Exported 1 check-in, but read back just now, the file did not hold it yet. If the file is on a"
                        + " cloud drive, it may still be uploading. If it is not, do not rely on it.",
                describe(new TransferOutcome.ExportNotThereYet(1)));
        assertEquals("Export check-ins", title(new TransferOutcome.ExportNotThereYet(42)));
    }

    @Test
    public void anExportThatWasInterruptedSaysNotToRelyOnTheFile() {
        assertEquals(
                "Your last export may not have worked: My Time was stopped before you had closed its message. The"
                        + " file may be empty or incomplete, so do not rely on it. Export again.",
                describe(TransferOutcome.ExportInterrupted.INSTANCE));
        assertEquals("Export check-ins", title(TransferOutcome.ExportInterrupted.INSTANCE));
    }

    @Test
    public void aCheckInThatWasNotSavedIsNamedByItsTime() {
        assertEquals(
                "The check-in at 7:30 AM could not be saved.",
                describe(new TransferOutcome.CheckInNotSaved(LocalDate.now().atTime(7, 30).atZone(ZoneId.systemDefault()))));
        assertEquals("Not saved", title(new TransferOutcome.CheckInNotSaved(LocalDate.now().atTime(7, 30).atZone(ZoneId.systemDefault()))));
    }

    // The user makes it again, and must not take it for one of today
    @Test
    public void aCheckInOfAnotherDayThatWasNotSavedIsNamedByItsDayToo() {
        assertEquals(
                "The check-in at 5:00 PM on Monday, January 5, 2026 could not be saved.",
                describe(new TransferOutcome.CheckInNotSaved(LocalDateTime.of(2026, 1, 5, 17, 0).atZone(ZoneId.systemDefault()))));
    }

    // By its day as well: that can be any
    @Test
    public void aCheckInThatWasNotDeletedIsNamedByItsTimeAndDay() {
        final TransferOutcome notDeleted = new TransferOutcome.CheckInNotDeleted(LocalDateTime.of(2026, 1, 5, 9, 0).atZone(ZoneId.systemDefault()));

        assertEquals(
                "The 9:00 AM check-in on Monday, January 5, 2026 could not be undone. It is still saved.",
                describe(notDeleted));
        assertEquals("Not undone", title(notDeleted));
    }

    @Test
    public void whatWasNotSavedOrUndoneOfADayIsNamedByTheDay() {
        final LocalDate day = LocalDate.of(2026, 1, 5);
        final TransferOutcome notSaved = new TransferOutcome.ChangesNotSaved(day, false);
        assertEquals("Not saved", title(notSaved));
        assertEquals(
                "The changes to Monday, January 5, 2026 could not be saved. The day is as it was.", describe(notSaved));
        assertEquals(
                "The changes to Monday, January 5, 2026 were not saved, because its times have changed since."
                        + " Look at the day again before you save.",
                describe(new TransferOutcome.ChangesNotSaved(day, true)));
        final TransferOutcome notUndone = new TransferOutcome.ChangesNotUndone(day);
        assertEquals("Not undone", title(notUndone));
        assertEquals(
                "The changes to Monday, January 5, 2026 could not be undone. They are still saved.", describe(notUndone));
    }

    @Test
    public void aCheckInOfAnotherTimeZoneIsNamedWithIt() {
        final ZonedDateTime inTokyo = LocalDateTime.of(2026, 1, 5, 17, 30).atZone(ZoneId.of("Asia/Tokyo"));
        assertEquals(
                "The 5:30 PM Japan Time check-in on Monday, January 5, 2026 could not be undone. It is still saved.",
                describe(new TransferOutcome.CheckInNotDeleted(inTokyo)));
        assertEquals(
                "The check-in at 5:30 PM Japan Time on Monday, January 5, 2026 could not be saved.",
                describe(new TransferOutcome.CheckInNotSaved(inTokyo)));
    }

    // As the list shows it, without the seconds an old version of the app saved
    @Test
    public void aCheckInThatWasNotDeletedIsNamedByItsMinute() {
        assertEquals(
                "The 5:30 PM check-in on Tuesday, January 6, 2026 could not be undone. It is still saved.",
                describe(new TransferOutcome.CheckInNotDeleted(LocalDateTime.of(2026, 1, 6, 17, 30, 59).atZone(ZoneId.systemDefault()))));
    }

    // The file may be the user's only good backup: they must not be told to distrust it
    @Test
    public void anExportThatDidNotStartSaysThatTheFileIsUnchanged() {
        assertEquals(
                "The check-ins could not be exported, and nothing was written to the file. If you chose a file that"
                        + " was there before, it is unchanged.",
                describe(TransferOutcome.ExportNotStarted.INSTANCE));
        assertEquals("Export check-ins", title(TransferOutcome.ExportNotStarted.INSTANCE));
    }

    // It may have been emptied before the opening failed. Nobody can tell, so neither do we.
    @Test
    public void anExportWhoseFileDidNotOpenSaysToCheckTheFile() {
        assertEquals(
                "The check-ins could not be exported, because the file could not be opened for writing. If you chose"
                        + " a file that was there before, check it before you rely on it.",
                describe(TransferOutcome.ExportNotOpened.INSTANCE));
        assertEquals("Export check-ins", title(TransferOutcome.ExportNotOpened.INSTANCE));
    }

    @Test
    public void aTransferThatTakesLongIsSaidToBeStillRunning() {
        assertEquals(
                "The export is still running. Do not rely on the file until My Time tells you that it is done.",
                describe(new TransferOutcome.StillRunning(true)));
        assertEquals("Export check-ins", title(new TransferOutcome.StillRunning(true)));
        assertEquals(
                "The import is still running. Do not rely on it until My Time tells you that it is done.",
                describe(new TransferOutcome.StillRunning(false)));
        assertEquals("Import check-ins", title(new TransferOutcome.StillRunning(false)));
    }

    @Test
    public void aFailedExportWarnsAgainstRelyingOnTheFile() {
        assertEquals(
                "The check-ins could not be written to the file. The file may be empty or incomplete, so do not"
                        + " rely on it. Export again.",
                describe(TransferOutcome.ExportFailed.INSTANCE));
    }

    @Test
    public void aRejectedImportNamesTheLineAndSaysNothingChanged() {
        assertEquals(
                "The file is empty." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(CsvProblem.Empty.INSTANCE)));
        assertEquals(
                "This is not a file exported from My Time. Line 3 should read mytime-check-ins-v2,zone,day,list." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.NotAnExport(3))));
        assertEquals(
                "This file was exported in a newer format (version 3) than this version of My Time can read."
                        + " Update My Time, then import the file again." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.NewerFormat("3"))));
        assertEquals(
                "Line 1234 is not a check-in time: 2026-02-30T09:00. A check-in time looks like 2026-01-05T09:00-05:00."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.NotACheckIn(1234, "2026-02-30T09:00"))));
        // The whole line, where a file has a zone on each
        assertEquals(
                "Line 3 is not a check-in time: 2026-01-05T09:00-05:00,New York,,. A check-in time looks like"
                        + " 2026-01-05T09:00-05:00,America/New_York." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(
                        new CsvProblem.NotACheckIn(3, "2026-01-05T09:00-05:00,New York,,", true))));
        assertEquals(
                "Line 7 has a name for its list that My Time cannot use. A name can have up to 40 characters,"
                        + " and a program that has changed the file must save it as UTF-8."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.NotAListName(7))));
        assertEquals(
                "Line 5 is too long to be a check-in time." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.LineTooLong(5))));
        assertEquals(
                "The file has more than 100,000 check-ins." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(CsvProblem.TooManyCheckIns.INSTANCE)));
        assertEquals(
                "With line 5002, the file has more than 5,000 check-ins on one day (2026-01-05), which is more than"
                        + " My Time can show." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(
                        new CsvProblem.TooManyOnOneDay(5002, LocalDate.of(2026, 1, 5)))));
        assertEquals(
                "The file stops after line 41, before the last line of an export, so part of it is missing."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.CutShort(41))));
        assertEquals(
                "Line 44 says the file holds 42 check-ins, but it holds 40. The file is not as it was exported."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.WrongCount(44, 42, 40))));
        assertEquals(
                "Line 3 says the file holds 1 check-in, but it holds 0. The file is not as it was exported."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.WrongCount(3, 1, 0))));
        assertEquals(
                "Line 45 comes after the last line of the export. A file can hold one export only."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.AfterTheEnd(45))));
    }

    // The line can be anything, and as long as a line may be
    @Test
    public void aLineThatIsNotACheckInIsQuotedShortAndOnOneLine() {
        assertEquals(
                "Line 2 is not a check-in time: " + "0123456789".repeat(10) + "…."
                        + " A check-in time looks like 2026-01-05T09:00-05:00." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(
                        new CsvProblem.NotACheckIn(2, "0123456789".repeat(11)))));
        assertEquals(
                "Line 2 is not a check-in time: " + "0123456789".repeat(10) + "."
                        + " A check-in time looks like 2026-01-05T09:00-05:00." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(
                        new CsvProblem.NotACheckIn(2, "0123456789".repeat(10)))));
        assertEquals(
                "Line 2 is not a check-in time: a b c d. A check-in time looks like 2026-01-05T09:00-05:00."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(
                        new CsvProblem.NotACheckIn(2, "a\tb\u0000c\u0007d"))));
    }

    @Test
    public void anImportThatWouldBeTooMuchInAllSaysWhyThatMatters() {
        assertEquals(
                "With this file, My Time would hold more than 100,000 check-ins, which is more than it can export"
                        + " and import again." + NOTHING_IMPORTED,
                describe(TransferOutcome.ImportTooManyInAll.INSTANCE));
        assertEquals("Import check-ins", title(TransferOutcome.ImportTooManyInAll.INSTANCE));
        assertEquals(
                "With this file, My Time would hold more than 5,000 check-ins on one day (2026-01-05), which is more"
                        + " than it can show." + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportTooManyOnOneDay(LocalDate.of(2026, 1, 5))));
        assertEquals(
                "Import check-ins", title(new TransferOutcome.ImportTooManyOnOneDay(LocalDate.of(2026, 1, 5))));
    }

    @Test
    public void theExampleOfACheckInTimeHasThePhonesOffset() {
        timeZone.moveTo("Asia/Kolkata");
        assertEquals(
                "Line 2 is not a check-in time: x. A check-in time looks like 2026-01-05T09:00+05:30."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.NotACheckIn(2, "x"))));

        timeZone.moveTo("UTC");
        assertEquals(
                "Line 2 is not a check-in time: x. A check-in time looks like 2026-01-05T09:00Z."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.NotACheckIn(2, "x"))));
    }

    // A right-to-left override in the line would show the rest of the message backwards, and
    // the isolates and marks beside it move words about as well
    @Test
    public void charactersThatTurnTheTextAroundAreNotQuoted() {
        assertEquals(
                "Line 2 is not a check-in time: a b c d e f g h i. A check-in time looks like 2026-01-05T09:00-05:00."
                        + NOTHING_IMPORTED,
                describe(new TransferOutcome.ImportRejected(new CsvProblem.NotACheckIn(
                        2, "a\u202Eb\u2066c\u2069d\u200Fe\u200Bf\u2028g\uFEFFh\u2029i"))));
    }

    @Test
    public void anImportThatCouldNotBeReadOrSavedSaysNothingChanged() {
        assertEquals(
                "The file could not be read." + NOTHING_IMPORTED,
                describe(TransferOutcome.ImportUnreadable.INSTANCE));
        assertEquals(
                "The check-ins could not be saved." + NOTHING_IMPORTED,
                describe(TransferOutcome.ImportNotSaved.INSTANCE));
    }

    @Test
    public void aDeviceWithoutAFilePickerIsNamedAsTheReason() {
        assertEquals(
                "This device has no app for choosing a file.",
                describe(new TransferOutcome.NoFilePicker(true)));
        assertEquals(
                "This device has no app for choosing a file.",
                describe(new TransferOutcome.NoFilePicker(false)));
    }

    // The title is the menu entry the user chose
    @Test
    public void everyOutcomeIsTitledWithItsMenuEntry() {
        assertEquals("Export check-ins", title(new TransferOutcome.Exported(1)));
        assertEquals("Export check-ins", title(TransferOutcome.ExportFailed.INSTANCE));
        assertEquals("Export check-ins", title(new TransferOutcome.NoFilePicker(true)));
        assertEquals("Import check-ins", title(new TransferOutcome.Imported(1, 0)));
        assertEquals("Import check-ins", title(new TransferOutcome.ImportRejected(CsvProblem.Empty.INSTANCE)));
        assertEquals("Import check-ins", title(TransferOutcome.ImportUnreadable.INSTANCE));
        assertEquals("Import check-ins", title(TransferOutcome.ImportNotSaved.INSTANCE));
        assertEquals("Import check-ins", title(new TransferOutcome.NoFilePicker(false)));
        assertEquals("Export check-ins", resources.getString(R.string.exportTitle));
    }

    private String describe(TransferOutcome outcome) {
        return TransferMessagesKt.describe(outcome, ApplicationProvider.getApplicationContext());
    }

    private String title(TransferOutcome outcome) {
        return resources.getString(TransferMessagesKt.getTitle(outcome));
    }
}
