package com.harringa.mytime.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;

import com.harringa.mytime.repository.CheckInChanges;
import com.harringa.mytime.ui.DaySheet.Why;
import com.harringa.mytime.ui.NextCheckIn.Line;
import com.harringa.mytime.view.ListedCheckIn;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** What the user changes about a day in its sheet, before any of it is saved, and what that would make of the day. */
@RunWith(RobolectricTestRunner.class)
public class DaySheetTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);
    private static final LocalDate DAY = TODAY.minusDays(2);

    private final Map<LocalDate, List<ListedCheckIn>> saved = new TreeMap<>();
    private long lastId;
    private ZonedDateTime now = TODAY.atTime(17, 22, 40).atZone(NEW_YORK);
    private DaySheet sheet = new DaySheet(DAY);

    // ---- The rows ----

    @Test
    public void aRowForEachTimeSaysWhatIsChangedAboutIt() {
        save(DAY, "08:58", "10:30", "10:45", "17:45");
        assertRows("In 08:58", "Out 10:30", "In 10:45", "Out 17:45");
        assertTrue(sheet.getCanClose());

        add("12:00");
        change("17:45", "17:15");
        delete("08:58");

        // In and out follow from the order of those that stay
        assertRows("08:58 deleted", "In 10:30", "Out 10:45", "In 12:00 new", "Out 17:15 was 17:45");
        assertFalse(sheet.getCanClose());
    }

    @Test
    public void eachChangeIsTakenBackByItself() {
        save(DAY, "09:00", "17:00");
        add("12:00");
        change("17:00", "17:15");
        delete("09:00");

        takeBack("09:00");
        assertRows("In 09:00", "Out 12:00 new", "In 17:15 was 17:00");
        takeBack("17:15");
        assertRows("In 09:00", "Out 12:00 new", "In 17:00");
        takeBack("12:00");
        assertRows("In 09:00", "Out 17:00");
        assertTrue(sheet.getCanClose());
    }

    @Test
    public void aTimeThatIsSetBackIsNotChanged() {
        save(DAY, "09:00", "17:00");
        change("17:00", "17:15");
        change("17:15", "17:00");
        assertTrue(sheet.getCanClose());

        change("17:00", "17:00");
        assertTrue(sheet.getCanClose());
    }

    // Older versions saved the seconds as well, and the picker sets none
    @Test
    public void aTimeWithSecondsThatIsSetToItsMinuteIsNotChanged() {
        save(DAY.atTime(9, 0, 41).atZone(NEW_YORK));
        change("09:00", "09:00");
        assertTrue(sheet.getCanClose());
    }

    @Test
    public void aTimeThatIsNewCanBeAnotherOneAndIsStillNew() {
        save(DAY, "09:00");
        add("17:00");
        change("17:00", "17:30");
        assertRows("In 09:00", "Out 17:30 new");
    }

    @Test
    public void aDayWithoutTimesCanGetThem() {
        assertRows();
        add("09:00");
        add("17:00");
        assertRows("In 09:00 new", "Out 17:00 new");
    }

    // ---- One time for each minute ----

    @Test
    public void aMinuteThatHasATimeTakesNoOther() {
        save(DAY, "09:00", "17:00");
        add("17:00");
        assertRefused(Why.IS_SAVED, "17:00", "17:00");
        change("09:00", "17:00");
        assertRefused(Why.IS_SAVED, "17:00", "17:00");
        assertTrue(sheet.getCanClose());

        add("12:00");
        assertNull(sheet.getRefused());
        add("12:00");
        assertRefused(Why.IS_THERE, "12:00", "12:00");
        assertRows("In 09:00", "Out 12:00 new", "In 17:00");
    }

    @Test
    public void theMinuteOfOneThatGoesOrMovesIsFree() {
        save(DAY, "09:00", "12:00", "17:00");
        delete("12:00");
        add("12:00");
        assertRows("In 09:00", "12:00 deleted", "Out 12:00 new", "In 17:00");
        change("17:00", "17:30");
        add("17:00");
        assertRows("In 09:00", "12:00 deleted", "Out 12:00 new", "In 17:00 new", "Out 17:30 was 17:00");
    }

    // Each is fine by itself, and the two of them could never be saved
    @Test
    public void oneThatIsTakenBackDoesNotGetIntoTheMinuteOfAnother() {
        save(DAY, "09:00", "12:00", "17:00");
        delete("12:00");
        add("12:00");
        takeBackDeleted("12:00");
        assertRefused(Why.IS_THERE, "12:00", "12:00");
        assertRows("In 09:00", "12:00 deleted", "Out 12:00 new", "In 17:00");

        takeBack("12:00");
        takeBackDeleted("12:00");
        assertRows("In 09:00", "Out 12:00", "In 17:00");
        change("12:00", "12:30");
        change("17:00", "12:00");
        takeBack("12:30");
        assertRefused(Why.IS_THERE, "12:00", "12:00");
        assertRows("In 09:00", "Out 12:00 was 17:00", "In 12:30 was 12:00");
    }

    // ---- A break ----

    @Test
    public void aBreakIsBothItsTimesOrNeither() {
        save(DAY, "09:00", "17:00");
        openABreak();
        assertEquals(LocalTime.NOON, shownInThePicker());
        pick("12:10");
        assertTrue("only one of the two is there", sheet.getCanClose());
        assertEquals(DaySheet.What.BREAK_END, sheet.getPicking().getWhat());
        assertEquals(LocalTime.of(12, 40), shownInThePicker());
        pick("12:50");
        assertRows("In 09:00", "Out 12:10 new", "In 12:50 new", "Out 17:00");

        // Also when one of the two is another time by then
        change("12:10", "12:00");
        takeBack("12:50");
        assertRows("In 09:00", "Out 17:00");
        assertTrue(sheet.getCanClose());
    }

    @Test
    public void aBreakIsWithinATimeThatTheUserWasCheckedIn() {
        save(DAY, "09:00", "12:00", "13:00", "17:00");
        openABreak();
        pick("12:30");
        assertRefused(Why.NOT_CHECKED_IN, "12:30", "12:30");
        assertNull(sheet.getPicking());

        openABreak();
        pick("08:00");
        assertRefused(Why.NOT_CHECKED_IN, "08:00", "08:00");
        openABreak();
        pick("17:30");
        assertRefused(Why.NOT_CHECKED_IN, "17:30", "17:30");
        openABreak();
        pick("13:00");
        assertRefused(Why.IS_SAVED, "13:00", "13:00");

        addABreak("11:30", "13:30");
        assertRefused(Why.NOT_A_BREAK, "11:30", "13:30");
        addABreak("11:30", "17:30");
        assertRefused(Why.NOT_A_BREAK, "11:30", "17:30");
        addABreak("11:30", "12:00");
        assertRefused(Why.IS_SAVED, "12:00", "12:00");
        addABreak("11:30", "11:15");
        assertRefused(Why.ENDS_TOO_EARLY, "11:30", "11:30");
        addABreak("11:30", "11:30");
        assertRefused(Why.ENDS_TOO_EARLY, "11:30", "11:30");
        assertTrue(sheet.getCanClose());
    }

    // Whoever forgot to check out the day before is not checked in for good
    @Test
    public void aDayBeforeThatIsMissingATimeMakesNoRoomForABreak() {
        save(DAY.minusDays(1), "09:00");
        save(DAY, "09:00", "12:00", "13:00", "17:00");
        for (String from : List.of("12:20", "18:00")) {
            openABreak();
            pick(from);
            assertRefused(Why.NOT_CHECKED_IN, from, from);
        }
        addABreak("11:30", "13:30");
        assertRefused(Why.NOT_A_BREAK, "11:30", "13:30");
        assertTrue(sheet.getCanClose());
        addABreak("10:00", "10:15");
        assertRows("In 09:00", "Out 10:00 new", "In 10:15 new", "Out 12:00", "In 13:00", "Out 17:00");
    }

    // The clock shows 1:10 AM twice, and the user was only there the first time
    @Test
    public void aBreakStartsAtTheOneOfTwoTimesThatTheUserWasCheckedInAt() {
        final LocalDate back = LocalDate.of(2026, 11, 1);
        sheet = new DaySheet(back);
        final ZonedDateTime end = back.atTime(1, 45).atZone(NEW_YORK).withEarlierOffsetAtOverlap();
        save(at(back, "00:00"), end);
        addABreak("01:10", "01:20");
        assertNull(sheet.getRefused());
        assertEquals(Duration.ofMinutes(10), lengthOfTheBreak());
        assertTrue(sheet.getChanges().getAdded().get(1).getMoment().isBefore(end));
    }

    // It goes by what the day would be, not by what it is
    @Test
    public void aBreakCanGoWhereAnotherOneIsToBeDeleted() {
        save(DAY, "09:00", "12:00", "13:00", "17:00");
        delete("12:00");
        delete("13:00");
        addABreak("12:30", "13:30");
        assertRows("In 09:00", "12:00 deleted", "Out 12:30 new", "13:00 deleted", "In 13:30 new", "Out 17:00");
        openABreak();
        pick("12:45");
        assertRefused(Why.NOT_CHECKED_IN, "12:45", "12:45");
    }

    @Test
    public void aBreakOfTodayStartsNoLaterThanNow() {
        sheet = new DaySheet(TODAY);
        save(TODAY, "08:00");
        now = TODAY.atTime(10, 5, 40).atZone(NEW_YORK);
        openABreak();
        assertEquals(LocalTime.of(10, 5), shownInThePicker());
        pick("09:00");
        pick("09:20");
        assertRows("In 08:00", "Out 09:00 new", "In 09:20 new");
    }

    // A day that is missing a time has no end
    @Test
    public void aDayThatIsMissingATimeCanGetABreakAfterIt() {
        save(DAY, "09:00");
        addABreak("12:00", "12:30");
        assertRows("In 09:00", "Out 12:00 new", "In 12:30 new");
    }

    // ---- The nights that the clocks change ----

    // They go back from 2:00 to 1:00: 1:30 is there twice
    @Test
    public void inTheHourThatIsThereTwiceATimeStaysTheOneOfTheTwo() {
        final LocalDate day = LocalDate.of(2026, 11, 1);
        sheet = new DaySheet(day);
        final ZonedDateTime first = day.atTime(1, 30).atZone(NEW_YORK);
        save(day.atTime(0, 0).atZone(NEW_YORK), first, first.withLaterOffsetAtOverlap());
        assertEquals(3, rows().size());

        for (int row : new int[] {1, 2}) {
            final ZonedDateTime was = saved.get(day).get(row).getMoment();
            sheet = sheet.changing(saved.get(day).get(row).getId(), was, now, true);
            pick("01:40");
            assertEquals(was.plusMinutes(10), sheet.getChanges().getMoved().get(saved.get(day).get(row).getId()));
        }
    }

    @Test
    public void aBreakEndsTheFirstTimeThatTheClockShowsItsEnd() {
        final LocalDate day = LocalDate.of(2026, 11, 1);
        sheet = new DaySheet(day);
        save(day, "00:10", "06:00");

        addABreak("00:45", "01:15");
        assertEquals(Duration.ofMinutes(30), lengthOfTheBreak());

        // The start is nearest to now, so that is the second one, and there is no later 1:15
        sheet = new DaySheet(day);
        addABreak("01:30", "01:45");
        assertEquals(Duration.ofMinutes(15), lengthOfTheBreak());
        sheet = new DaySheet(day);
        addABreak("01:30", "01:15");
        assertRefused(Why.ENDS_TOO_EARLY, "01:30", "01:30");
    }

    // ---- Once it is saved, or something else is ----

    @Test
    public void whatHasBeenSavedIsNoChangeAnyMore() {
        save(DAY, "09:00", "12:00", "17:00");
        change("17:00", "17:30");
        delete("12:00");
        addABreak("10:00", "10:15");
        final DayChanges changes = sheet.getChanges();
        assertSame(changes, changes.notYetIn(list()));

        saved.clear();
        lastId = 0;
        save(DAY, "09:00");
        lastId = 2;
        save(DAY, "17:30", "10:00", "10:15");

        assertTrue(changes.notYetIn(list()).isEmpty());
    }

    // With an import, say. The other one alone would turn in into out.
    @Test
    public void ofABreakThatIsHalfThereBothStay() {
        save(DAY, "09:00", "17:00");
        addABreak("12:00", "12:30");
        save(DAY, "12:00");

        final DayChanges left = sheet.getChanges().notYetIn(list());

        assertEquals(2, left.getAdded().size());
        assertEquals(1, left.getBreaks().size());
    }

    @Test
    public void aRowThatHasGoneIsNotToBeChanged() {
        save(DAY, "09:00", "12:00", "17:00");
        change("17:00", "17:30");
        delete("12:00");
        saved.get(DAY).removeIf(checkIn -> checkIn.getId() > 1);

        assertTrue(sheet.getChanges().notYetIn(list()).isEmpty());
    }

    @Test
    public void theDatabaseIsToldWhatTheUserSaw() {
        save(DAY, "09:00", "12:00", "17:00");
        change("17:00", "17:30");
        delete("12:00");
        add("10:00");

        final CheckInChanges changes = sheet.getChanges().toSave(list(), DAY);

        assertEquals(Map.of(1L, at(DAY, "09:00").toInstant(), 2L, at(DAY, "12:00").toInstant(),
                3L, at(DAY, "17:00").toInstant()), changes.getSeen());
        assertEquals(Map.of(3L, at(DAY, "17:30").toInstant()), changes.getMoved());
        assertEquals(List.of(2L), List.copyOf(changes.getDeleted()));
        assertEquals(List.of(new CheckInChanges.Added(at(DAY, "10:00"))), changes.getAdded());
    }

    // The check-in that comes after a flight counts for this day once this one has no check-out
    @Test
    public void aTimeThatAChangeBringsFromTheNextDayCanBeTakenBackToo() {
        final ZoneId losAngeles = ZoneId.of("America/Los_Angeles");
        final ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        final LocalDate next = DAY.plusDays(1);
        save(DAY.atTime(8, 0).atZone(losAngeles), DAY.atTime(10, 0).atZone(losAngeles),
                next.atTime(16, 0).atZone(tokyo), next.atTime(18, 0).atZone(tokyo));
        delete("10:00");
        assertRows("In 08:00", "10:00 deleted", "Out 16:00");

        change("16:00", "15:00");
        assertRows("In 08:00", "10:00 deleted", "Out 15:00 was 16:00");
        takeBack("15:00");
        delete("16:00");
        assertTrue(rows().toString(), rows().contains("16:00 deleted"));
        takeBackDeleted("16:00");
        assertRows("In 08:00", "10:00 deleted", "Out 16:00");
    }

    @Test
    public void theDatabaseIsToldOfAllThatTheUserSawAroundTheDay() {
        save(DAY.minusDays(9), "09:00");
        save(DAY, "09:00", "17:00");
        save(TODAY, "08:00");
        addABreak("12:00", "12:30");

        final CheckInChanges changes = sheet.getChanges().toSave(list(), DAY);

        assertEquals(Set.of(2L, 3L, 4L), changes.getSeen().keySet());
        for (LocalDate date : List.of(DAY.minusDays(1), DAY, DAY.plusDays(1))) {
            assertTrue(changes.getSpan().contains(at(date, "00:00").toInstant()));
            assertTrue(changes.getSpan().contains(at(date, "23:59").toInstant()));
        }
    }

    // ---- A shift through midnight ----

    @Test
    public void aCheckOutThatIsSetToTheMorningIsOfTheNextDate() {
        save(DAY, "22:00");
        add("06:00");

        assertRows("In 22:00", "Out 06:00 next new");
        assertWouldBe("8h0");
        final CheckInChanges changes = sheet.getChanges().toSave(list(), DAY);
        assertEquals(List.of(new CheckInChanges.Added(at(DAY.plusDays(1), "06:00"), DAY, List.of(1L))), changes.getAdded());
        // The check-in too now says which day it is of
        assertEquals(Map.of(1L, DAY), changes.getDays());
    }

    // 5 PM is a check-out that has no check-in, and 8 AM the shorter day of the two that it can make
    @Test
    public void whereATimeCanBeOfTwoDatesTheUserCanTakeTheOtherOne() {
        save(DAY, "17:00");
        add("08:00");
        assertRows("In 08:00 new", "Out 17:00");
        assertNull(sheet.getChanges().toSave(list(), DAY).getAdded().get(0).getDay());

        switchDate("08:00");
        assertRows("In 17:00", "Out 08:00 next new");
        assertWouldBe("15h0");
        // What they have said counts, whichever minute it is
        change("08:00", "07:30");
        assertRows("In 17:00", "Out 07:30 next new");

        switchDate("07:30");
        assertRows("In 07:30 new", "Out 17:00");
        assertWouldBe("9h30");
        assertEquals(Map.of(), sheet.getChanges().toSave(list(), DAY).getDays());
    }

    @Test
    public void aTimeThatCanOnlyBeOfOneDateHasNoOther() {
        save(DAY, "08:00", "17:00");
        add("12:00");
        change("17:00", "17:30");
        assertTrue(allRows().stream().allMatch(row -> row.getOnTheOtherDate() == null));
        // The next date has a shift of its own by then, or it is yet to come
        save(DAY.plusDays(1), "04:00", "09:00");
        sheet = new DaySheet(DAY.plusDays(1));
        now = at(TODAY, "03:00");
        add("03:30");
        assertRows("In 03:30 new", "Out 04:00", "In 09:00");
        assertNull(row("03:30", false).getOnTheOtherDate());
    }

    // From seven to seven, night after night. The first of the two is as far from seven in the evening as the other.
    @Test
    public void aNightOfTwelveHoursEndsInTheMorningAfterIt() {
        save(DAY, "19:00");
        add("07:00");
        assertRows("In 19:00", "Out 07:00 next new");

        // Also where the night before has ended at the same time, or later
        saved.clear();
        saveFor(DAY.minusDays(1), at(DAY.minusDays(1), "19:00"), at(DAY, "07:15"));
        save(DAY, "19:00");
        for (String end : List.of("07:15", "07:00")) {
            sheet = new DaySheet(DAY);
            add(end);
            assertRows("In 19:00", "Out " + end + " next new");
            assertEquals(2, list().with(sheet.getChanges(), DAY).ofDay(DAY.minusDays(1)).size());
        }
    }

    // It is the evening that has no end, whatever else the day has
    @Test
    public void aTimeAfterMidnightEndsTheEveningOfADayWithAnotherShift() {
        save(DAY, "09:00", "17:00", "20:00");
        add("01:00");
        assertRows("In 09:00", "Out 17:00", "In 20:00", "Out 01:00 next new");
        assertWouldBe("13h0");
        // And a morning that has no start
        saved.clear();
        save(DAY, "12:00", "13:00", "17:00");
        sheet = new DaySheet(DAY);
        add("08:00");
        assertRows("In 08:00 new", "Out 12:00", "In 13:00", "Out 17:00");
    }

    // At 5:35 they know that they will leave at 5:45
    @Test
    public void aTimeOfTheMorningStaysOneWhenItIsSetForLater() {
        now = at(DAY.plusDays(1), "05:35");
        saveFor(DAY, at(DAY, "22:00"), at(DAY.plusDays(1), "05:30"));
        change("05:30", "05:45");
        assertRows("In 22:00", "Out 05:45 next was 05:30");
        change("05:45", "07:00");
        assertRows("In 22:00", "Out 07:00 next was 05:30");

        saved.clear();
        sheet = new DaySheet(DAY);
        save(DAY, "22:00");
        add("06:00");
        assertRows("In 22:00", "Out 06:00 next new");
        // Not for hours ahead
        sheet = new DaySheet(DAY);
        add("08:00");
        assertRows("In 08:00 new", "Out 22:00");
    }

    // They have said so with "Check out instead"
    @Test
    public void theEndOfAVeryLongShiftStaysOnItsDate() {
        saveFor(DAY, at(DAY, "13:00"), at(DAY.plusDays(1), "06:00"));
        change("06:00", "06:10");
        assertRows("In 13:00", "Out 06:10 next was 06:00");
        change("06:10", "05:00");
        assertRows("In 13:00", "Out 05:00 next was 06:00");
    }

    @Test
    public void theDateThatWasTakenCanBeTakenBack() {
        save(DAY, "14:00", "23:00");
        add("00:30");
        assertRows("In 14:00", "Out 23:00", "In 00:30 next new");
        switchDate("00:30");
        assertRows("In 00:30 new", "Out 14:00", "In 23:00");
        switchDate("00:30");
        assertRows("In 14:00", "Out 23:00", "In 00:30 next new");
        // In the middle of a night there is nothing to ask
        saved.clear();
        sheet = new DaySheet(DAY);
        saveFor(DAY, at(DAY, "22:00"), at(DAY.plusDays(1), "06:00"));
        add("02:00");
        assertRows("In 22:00", "Out 02:00 next new", "In 06:00 next");
        assertTrue(allRows().stream().allMatch(row -> row.getOnTheOtherDate() == null));
    }

    // From 1.6, where nobody has tapped "Still checked in". Or they had forgotten to check in that night, and the button
    // was a check-in when they left. It is there, on the next day.
    @Test
    public void aTimeThatTheNextDayHasIsSavedAlready() {
        save(DAY, "22:00");
        save(DAY.plusDays(1), "06:00");
        add("06:00");
        assertRefused(Why.IS_SAVED, "06:00", "06:00");
        assertEquals(DAY.plusDays(1), sheet.getRefused().isOf());
        // Also after a rotation
        assertEquals(sheet.getRefused(), DaySheet.Companion.fromSaved(sheet.toSaved()).getRefused());
    }

    // Seven to seven by day, and the start of this one was forgotten. The next one began at the same time.
    @Test
    public void theStartOfALongDayIsNotTakenForThatOfTheNextOne() {
        save(DAY, "19:00");
        save(DAY.plusDays(1), "07:00", "19:00");
        add("07:00");
        assertRows("In 07:00 new", "Out 19:00");
    }

    // The clock shows the time of the break twice in the sheet of Tuesday: the first is of Monday's shift
    @Test
    public void aBreakInOneOfManyNightsIsOfThatNight() {
        for (int night = -1; night <= 1; night++) {
            saveFor(DAY.plusDays(night), at(DAY.plusDays(night), "17:00"), at(DAY.plusDays(night + 1), night == 0 ? "01:30" : "01:00"));
        }
        for (String[] pause : new String[][] {{"00:20", "00:50"}, {"00:30", "01:10"}, {"23:45", "00:15"}, {"17:30", "18:00"}}) {
            sheet = new DaySheet(DAY);
            addABreak(pause[0], pause[1]);
            assertNull(sheet.getRefused());
            final CheckInList then = list().with(sheet.getChanges(), DAY);
            assertEquals(pause[0], 4, then.ofDay(DAY).size());
            assertEquals(2, then.ofDay(DAY.minusDays(1)).size());
            assertEquals(2, then.ofDay(DAY.plusDays(1)).size());
        }
    }

    // They came in half an hour earlier, when the night before was not over for them yet
    @Test
    public void aStartThatIsMovedToTheEndOfTheNightBeforeDoesNotBecomeAnEnd() {
        saveFor(DAY.minusDays(1), at(DAY.minusDays(1), "22:00"), at(DAY, "06:00"));
        save(DAY, "06:30", "14:30");
        change("06:30", "06:00");
        assertRefused(Why.IS_SAVED, "06:00", "06:00");
        assertRows("In 06:30", "Out 14:30");
        // And one that was forgotten is of the day that it is closer to
        saved.get(DAY).remove(0);
        add("06:00");
        assertRefused(Why.IS_SAVED, "06:00", "06:00");
    }

    // They go home at one every night, and one check-out was too early
    @Test
    public void anEndCanMoveToTheHourThatTheNightBeforeEndedAt() {
        saveFor(DAY.minusDays(1), at(DAY.minusDays(1), "17:00"), at(DAY, "01:00"));
        save(DAY, "17:00", "23:30");
        change("23:30", "01:00");
        assertNull(sheet.getRefused());
        assertRows("In 17:00", "Out 01:00 next was 23:30");
    }

    // They tapped twice in the evening, as they had forgotten to check in. That is no shift through the night.
    @Test
    public void aCheckOutThatIsMovedToTheMorningIsWhenTheyCame() {
        save(DAY, "17:30", "17:31");
        change("17:31", "08:30");
        assertRows("In 08:30 was 17:31", "Out 17:30");
        // And from there to a time that is a bit later, past midnight, it is still when they went
        saved.clear();
        sheet = new DaySheet(DAY);
        save(DAY, "10:00", "23:50");
        change("23:50", "00:00");
        assertRows("In 10:00", "Out 00:00 next was 23:50");
    }

    // The picker opens in the afternoon, and the first try is 12 hours off
    @Test
    public void aSlipBetweenAmAndPmIsPutRightInTheSheet() {
        save(DAY, "17:00");
        add("20:00");
        change("20:00", "08:00");
        assertRows("In 08:00 new", "Out 17:00");

        // Also with the same hours on the day after
        for (boolean isEachDay : new boolean[] {false, true}) {
            saved.clear();
            sheet = new DaySheet(DAY);
            save(DAY, "09:00", "17:00");
            if (isEachDay) {
                save(DAY.plusDays(1), "09:00", "17:00");
            }
            change("09:00", "21:00");
            assertRows("In 17:00", "Out 21:00 was 09:00");
            change("21:00", "09:00");
            assertRows("In 09:00", "Out 17:00");
        }

        // It was saved so, and is put right in one go
        saved.clear();
        sheet = new DaySheet(DAY);
        save(DAY, "17:00", "20:00");
        change("20:00", "08:00");
        assertRows("In 08:00 was 20:00", "Out 17:00");
    }

    @Test
    public void aSlipBetweenAmAndPmIsPutRightInANightToo() {
        for (int night = -1; night <= 1; night++) {
            saveFor(DAY.plusDays(night), at(DAY.plusDays(night), "22:00"), at(DAY.plusDays(night + 1), "06:00"));
        }
        change("06:00", "18:00");
        change("18:00", "06:00");
        assertNull(sheet.getRefused());
        assertRows("In 22:00", "Out 06:00 next");
        assertTrue(sheet.getCanClose());
    }

    // On the date that the user has picked, whatever the time is set to after that
    @Test
    public void theDateThatIsPickedStays() {
        save(DAY, "17:00");
        add("08:00");
        switchDate("08:00");
        change("08:00", "08:10");
        assertRows("In 17:00", "Out 08:10 next new");
    }

    // Nobody has picked the date: it was a guess, while the shift was not too long for it
    @Test
    public void aSlipIsPutRightAlsoAfterAnotherChange() {
        save(DAY, "13:45", "18:15");
        change("18:15", "05:30");
        change("13:45", "13:00");
        change("05:30", "17:30");
        assertRows("In 13:00 was 13:45", "Out 17:30 was 18:15");
    }

    // They came at five past, and are still at work, or have forgotten to check out
    @Test
    public void aTimeCanMoveABitOverMidnightInADayThatIsMissingOne() {
        final LocalDate next = DAY.plusDays(1);
        saveFor(DAY, at(DAY, "23:55"), at(next, "03:00"), at(next, "03:30"));
        for (String time : List.of("23:55", "00:05")) {
            final String to = time.equals("23:55") ? "00:05" : "23:55";
            change(time, to);
            assertRows(to.equals("23:55") ? "In 23:55" : "In 00:05 next was 23:55", "Out 03:00 next", "In 03:30 next");
        }
        delete("23:55");
        add("00:10");
        assertRows("23:55 deleted", "In 00:10 next new", "Out 03:00 next", "In 03:30 next");

        // Back from a break
        saved.clear();
        sheet = new DaySheet(DAY);
        saveFor(DAY, at(DAY, "18:00"), at(DAY, "23:20"), at(DAY, "23:50"));
        change("23:50", "00:05");
        assertRows("In 18:00", "Out 23:20", "In 00:05 next was 23:50");
        saved.clear();
        sheet = new DaySheet(DAY);
        saveFor(DAY, at(DAY, "18:00"), at(DAY, "23:20"), at(next, "00:05"));
        change("00:05", "23:50");
        assertRows("In 18:00", "Out 23:20", "In 23:50 was 00:05");
    }

    // They began after midnight, and have forgotten to check out. The night before ended at the same time.
    @Test
    public void theEndOfANightThatBeganAfterMidnightIsOnTheNextDate() {
        final LocalDate next = DAY.plusDays(1);
        saveFor(DAY.minusDays(1), at(DAY.minusDays(1), "22:00"), at(DAY, "06:00"));
        save(DAY, "22:00");
        change("22:00", "00:30");
        add("06:00");
        assertRows("In 00:30 next was 22:00", "Out 06:00 next new");

        // It was saved so before
        for (String[] shift : new String[][] {{"00:30", "06:00"}, {"00:05", "08:00"}, {"01:00", "10:00"}}) {
            saved.remove(DAY);
            sheet = new DaySheet(DAY);
            saveFor(DAY, at(next, shift[0]));
            add(shift[1]);
            assertRows("In " + shift[0] + " next", "Out " + shift[1] + " next new");
        }
        // And this one is the end, whose start they have forgotten
        for (String[] shift : new String[][] {{"19:00", "07:00"}, {"18:15", "06:15"}, {"17:00", "01:00"}, {"16:00", "05:00"}}) {
            saved.remove(DAY);
            sheet = new DaySheet(DAY);
            saveFor(DAY, at(next, shift[1]));
            add(shift[0]);
            assertRows("In " + shift[0] + " new", "Out " + shift[1] + " next");
        }
    }

    // An early shift and a night one on the same day. The second ends at the minute that the first began.
    @Test
    public void theEndOfANightCanBeAtTheMinuteThatItsDayBegan() {
        save(DAY, "07:00", "15:00", "23:00");
        add("07:00");
        assertNull(sheet.getRefused());
        assertRows("In 07:00", "Out 15:00", "In 23:00", "Out 07:00 next new");

        // Not with nothing to end
        saved.clear();
        sheet = new DaySheet(DAY);
        save(DAY, "07:00", "15:00");
        add("07:00");
        assertRefused(Why.IS_SAVED, "07:00", "07:00");
    }

    // 2:30 is not there on the Sunday that the clocks go forward, and is on the Monday that the shift ends on
    @Test
    public void aTimeThatTheSheetsDateSkipsIsThereOnTheNextOne() {
        final LocalDate sunday = LocalDate.of(2026, 3, 8);
        now = at(sunday.plusDays(2), "12:00");
        sheet = new DaySheet(sunday);
        save(sunday, "18:00");
        add("02:30");
        assertRows("In 18:00", "Out 02:30 next new");

        saved.clear();
        sheet = new DaySheet(sunday);
        save(sunday, "18:00", "23:50");
        change("23:50", "02:20");
        assertRows("In 18:00", "Out 02:20 next was 23:50");

        saved.clear();
        saveFor(sunday, at(sunday, "22:00"), at(sunday.plusDays(1), "06:00"));
        for (String[] pause : new String[][] {{"02:15", "02:45"}, {"23:50", "02:10"}}) {
            sheet = new DaySheet(sunday);
            addABreak(pause[0], pause[1]);
            assertNull(sheet.getRefused());
            assertEquals(pause[1], shown(sheet.getChanges().getAdded().get(1).getMoment()));
        }
    }

    // They came at five past, and are still at work. It is the shift of the day before all the same.
    @Test
    public void theStartOfANightCanMoveOverMidnightByItself() {
        final LocalDate next = DAY.plusDays(1);
        now = at(next, "02:00");
        saveFor(DAY.minusDays(1), at(DAY.minusDays(1), "23:55"), at(DAY, "08:00"));
        save(DAY, "23:55");
        change("23:55", "00:05");
        assertRows("In 00:05 next was 23:55");
        assertEquals(1, list().with(sheet.getChanges(), DAY).ofDay(DAY).size());
        assertWouldBe("1h55 instead of 2h5");
        change("00:05", "23:50");
        assertRows("In 23:50 was 23:55");

        // It is saved so, and was right before
        saved.clear();
        sheet = new DaySheet(DAY);
        saveFor(DAY, at(next, "00:05"));
        assertRows("In 00:05 next");
        change("00:05", "23:55");
        assertRows("In 23:55 was 00:05");
        change("23:55", "00:10");
        assertRows("In 00:10 next was 00:05");

        // Not over the start of the next day
        saved.clear();
        sheet = new DaySheet(DAY);
        now = at(next, "17:00");
        save(DAY, "22:00");
        save(next, "00:30", "08:00");
        change("22:00", "01:00");
        assertRows("In 01:00 was 22:00");
    }

    // The break was from half past twelve to one, in one of many nights, or in one that goes on
    @Test
    public void aBreakCanMoveOverMidnightOneEndAtATime() {
        final LocalDate next = DAY.plusDays(1);
        saveFor(DAY.minusDays(1), at(DAY.minusDays(1), "22:00"), at(DAY, "06:00"));
        saveFor(DAY, at(DAY, "22:00"), at(DAY, "23:00"), at(DAY, "23:30"), at(next, "06:00"));
        change("23:00", "00:30");
        change("23:30", "01:00");
        assertRows("In 22:00", "Out 00:30 next was 23:00", "In 01:00 next was 23:30", "Out 06:00 next");

        saved.clear();
        sheet = new DaySheet(DAY);
        now = at(next, "02:00");
        save(DAY, "18:00", "21:30", "22:00");
        change("21:30", "00:30");
        change("22:00", "01:00");
        assertRows("In 18:00", "Out 00:30 next was 21:30", "In 01:00 next was 22:00");
    }

    // The next time that is added is not the one whose date they picked
    @Test
    public void aDateThatIsPickedIsForgottenOnceItIsSaved() {
        save(DAY, "17:00");
        add("08:00");
        switchDate("08:00");
        saveFor(DAY, at(DAY.plusDays(1), "08:00"));
        sheet = sheet.with(sheet.getChanges().notYetIn(list()), null);
        assertRows("In 17:00", "Out 08:00 next");
        add("23:40");
        change("23:40", "00:10");
        assertRows("In 17:00", "Out 00:10 next new", "In 08:00 next");
    }

    @Test
    public void theFirstTimeAfterMidnightCanMoveToBeforeIt() {
        saveFor(DAY, at(DAY.plusDays(1), "00:05"), at(DAY.plusDays(1), "08:00"));
        save(DAY.plusDays(1), "20:00", "23:00");
        change("00:05", "23:50");
        assertRows("In 23:50 was 00:05", "Out 08:00 next");
    }

    @Test
    public void sevenToSevenIsTheSameInTheNightThatTheClocksGoBack() {
        final LocalDate night = LocalDate.of(2026, 10, 31);
        sheet = new DaySheet(night);
        save(night, "19:00");
        add("07:00");
        assertRows("In 19:00", "Out 07:00 next new");
    }

    // What is left is the end, so it is the start that is missing
    @Test
    public void theStartOfANightCanBeDeletedAndAddedAgain() {
        saveFor(DAY, at(DAY, "19:00"), at(DAY.plusDays(1), "07:00"));
        delete("19:00");
        add("18:45");
        assertRows("In 18:45 new", "19:00 deleted", "Out 07:00 next");
    }

    // The end that the picker opens with is ten minutes ahead, which is fine by day as well
    @Test
    public void aBreakCanEndInAFewMinutesPastMidnight() {
        now = at(DAY.plusDays(1), "00:05");
        save(DAY, "16:00");
        openABreak();
        pick("23:45");
        assertEquals(LocalTime.of(0, 15), shownInThePicker());
        pick("00:15");
        assertNull(sheet.getRefused());
        assertRows("In 16:00", "Out 23:45 new", "In 00:15 next new");
    }

    @Test
    public void aBreakDoesNotOpenAtATimeThatIsThere() {
        save(TODAY, "12:00");
        sheet = new DaySheet(TODAY);
        openABreak();
        assertEquals(LocalTime.of(17, 22), shownInThePicker());
    }

    // Two in the morning instead of the afternoon. It is in the middle of the night before, and that would go on.
    @Test
    public void aNightThatWouldGoOnAgainIsAWarning() {
        saveFor(DAY.minusDays(1), at(DAY.minusDays(1), "22:00"), at(DAY, "06:00"));
        save(DAY, "13:00");
        now = at(DAY, "14:30");
        change("13:00", "02:00");
        assertWouldBe("12h30, checked in since 06:00!");
        assertEquals(DAY.minusDays(1), NextCheckIn.ofChanges(
                DAY, sheet.getChanges(), now, list(), list().with(sheet.getChanges(), DAY)).getDay());
    }

    @Test
    public void aDayOfMoreThanADayIsAWarning() {
        saveFor(DAY, at(DAY, "22:00"), at(DAY.plusDays(1), "06:00"));
        change("06:00", "14:00");
        assertWouldBe("16h0 instead of 8h0");
        change("22:00", "06:00");
        assertWouldBe("32h0 instead of 8h0!");
    }

    @Test
    public void aTimeInTheNextShiftIsNotOfThisOne() {
        save(DAY, "22:00");
        save(DAY.plusDays(1), "05:00", "13:00");
        add("06:00");
        assertRows("In 06:00 new", "Out 22:00");
    }

    @Test
    public void theTimesOfAShiftChangeOnTheDatesThatTheyAreOn() {
        saveFor(DAY, at(DAY, "22:00"), at(DAY.plusDays(1), "06:00"));
        change("06:00", "05:30");
        assertRows("In 22:00", "Out 05:30 next was 06:00");
        assertWouldBe("7h30 instead of 8h0");
        change("05:30", "23:30");
        assertRows("In 22:00", "Out 23:30 was 06:00");
        change("23:30", "05:45");
        assertRows("In 22:00", "Out 05:45 next was 06:00");
        change("22:00", "21:00");
        assertRows("In 21:00 was 22:00", "Out 05:45 next was 06:00");
        // The day stays with both, or the night would come apart
        assertEquals(Map.of(), sheet.getChanges().toSave(list(), DAY).getDays());
        change("21:00", "00:30");
        assertRows("In 00:30 next was 22:00", "Out 05:45 next was 06:00");
    }

    @Test
    public void aBreakCanBeOnEitherSideOfMidnightAndThroughIt() {
        saveFor(DAY, at(DAY, "22:00"), at(DAY.plusDays(1), "06:00"));
        openABreak();
        assertEquals(LocalTime.of(2, 0), shownInThePicker());
        pick("02:00");
        pick("02:30");
        assertRows("In 22:00", "Out 02:00 next new", "In 02:30 next new", "Out 06:00 next");
        assertWouldBe("7h30 instead of 8h0");

        addABreak("22:30", "22:45");
        addABreak("23:45", "00:15");
        assertRows("In 22:00", "Out 22:30 new", "In 22:45 new", "Out 23:45 new", "In 00:15 next new",
                "Out 02:00 next new", "In 02:30 next new", "Out 06:00 next");
        assertWouldBe("6h45 instead of 8h0");
        final CheckInChanges changes = sheet.getChanges().toSave(list(), DAY);
        assertEquals(6, changes.getAdded().size());
        assertTrue(changes.getAdded().stream().allMatch(added -> DAY.equals(added.getDay())));

        openABreak();
        pick("07:00");
        assertRefused(Why.NOT_CHECKED_IN, "07:00", "07:00");
    }

    // The day that they have seen stays, also once nothing of it is on its own date
    @Test
    public void whatIsLeftOfAShiftStaysOnItsDay() {
        saveFor(DAY, at(DAY, "22:00"), at(DAY.plusDays(1), "02:00"), at(DAY.plusDays(1), "02:30"), at(DAY.plusDays(1), "06:00"));
        delete("22:00");
        delete("02:00");
        assertRows("22:00 deleted", "02:00 next deleted", "In 02:30 next", "Out 06:00 next");
        assertEquals(Map.of(), sheet.getChanges().toSave(list(), DAY).getDays());
        takeBackDeleted("22:00");
        assertRows("In 22:00", "02:00 next deleted", "Out 02:30 next", "In 06:00 next");
    }

    // From before the app knew the day of a shift, with "Still checked in". The totals that they have seen stay.
    @Test
    public void aDayWithACheckInAtMidnightKeepsWhatItHas() {
        final LocalDate next = DAY.plusDays(1);
        save(DAY, "22:00", "23:59");
        save(next, "00:00", "06:00");
        assertRows("In 22:00", "Out 23:59");
        change("22:00", "21:00");
        assertWouldBe("2h59 instead of 1h59");
        assertEquals(Map.of(), sheet.getChanges().toSave(list(), DAY).getDays());
        assertEquals(2, list().with(sheet.getChanges(), DAY).ofDay(next).size());
        // The times of the next date are not of this sheet
        add("03:00");
        assertRows("In 03:00 new", "Out 21:00 was 22:00", "In 23:59");
    }

    @Test
    public void theHoursOfAShiftAreThoseThatPassedInTheNightsThatTheClocksChange() {
        now = at(LocalDate.of(2026, 12, 1), "12:00");
        for (String day : List.of("2026-03-07 7h0", "2026-10-31 9h0")) {
            saved.clear();
            final LocalDate date = LocalDate.parse(day.substring(0, 10));
            sheet = new DaySheet(date);
            save(date, "22:00");
            add("06:00");
            assertRows("In 22:00", "Out 06:00 next new");
            assertWouldBe(day.substring(11));
        }
        // 1:30 AM is there twice, and each is one of the shift
        openABreak();
        pick("01:15");
        pick("01:45");
        assertEquals(Duration.ofMinutes(30), Duration.between(
                sheet.getChanges().getAdded().get(1).getMoment(), sheet.getChanges().getAdded().get(2).getMoment()));
    }

    // ---- What the day would be ----

    // The check-in before it is gone, and then the break is all that is counted
    @Test
    public void aBreakThatWouldBeTimeWorkedIsAWarning() {
        save(DAY, "10:37");
        addABreak("14:43", "14:49");
        delete("10:37");
        assertWouldBe("0h6!");
    }

    // Another change makes it a check-in, and that is not what the user has set
    @Test
    public void aTimeThatIsAlsoMovedIsStillToldOfWhenItTurnsAround() {
        sheet = new DaySheet(TODAY);
        now = TODAY.atTime(18, 0).atZone(NEW_YORK);
        save(TODAY, "09:00", "12:00", "13:00", "17:00");
        change("17:00", "17:01");
        assertWouldBe("7h1 instead of 7h0");
        delete("13:00");
        assertWouldBe("3h59 instead of 7h0, checked in since 17:01!");
    }

    // The last one is gone, and the one before it is put right as well
    @Test
    public void whoWouldBeCheckedInAgainIsToldAlsoIfThatTimeIsMoved() {
        sheet = new DaySheet(TODAY);
        now = TODAY.atTime(17, 10).atZone(NEW_YORK);
        save(TODAY, "09:00", "17:00");
        delete("17:00");
        assertWouldBe("8h10 instead of 8h0, checked in since 09:00!");
        change("09:00", "09:20");
        assertWouldBe("7h50 instead of 8h0, checked in since 09:20!");
    }

    // They have added 1 PM as a check-in, and a time that they add after that makes it a check-out
    @Test
    public void anAddedTimeThatTurnsAroundLaterIsToldOf() {
        sheet = new DaySheet(TODAY);
        save(TODAY, "09:00");
        add("12:00");
        add("13:00");
        assertWouldBe("7h22 instead of 8h22");
        add("10:00");
        assertRows("In 09:00", "Out 10:00 new", "In 12:00 new", "Out 13:00 new");
        assertWouldBe("2h0 instead of 8h22, checked out at 13:00!");
        sheet = DaySheet.Companion.fromSaved(sheet.toSaved());
        assertWouldBe("2h0 instead of 8h22, checked out at 13:00!");
        takeBack("10:00");
        assertWouldBe("7h22 instead of 8h22");
    }

    // By what the rows say after the first of the two: In 13:00 is to be 13:45, and Out 12:30 to be 13:00
    @Test
    public void aLunchThatIsMovedLaterIsNoWarningInWhicheverOrder() {
        save(DAY, "09:00", "12:00", "12:30", "17:00");
        change("12:00", "13:00");
        change("13:00", "13:45");
        change("12:30", "13:00");
        assertRows("In 09:00", "Out 13:00 was 12:30", "In 13:45 was 12:00", "Out 17:00");
        assertWouldBe("7h15 instead of 7h30");
    }

    @Test
    public void workInABreakIsNoWarning() {
        save(DAY, "09:00", "17:00");
        addABreak("12:00", "13:00");
        add("12:20");
        assertWouldBe("missing a time instead of 8h0!");
        add("12:40");
        assertWouldBe("7h20 instead of 8h0");
    }

    @Test
    public void aTimeInTheMiddleOfANewBreakIsAWarning() {
        sheet = new DaySheet(TODAY);
        now = TODAY.atTime(18, 0).atZone(NEW_YORK);
        save(TODAY, "09:00");
        addABreak("12:00", "12:30");
        assertWouldBe("8h30 instead of 9h0");
        add("12:15");
        assertWouldBe("3h15 instead of 9h0, checked out at 12:30!");
    }

    // The 4 PM in Tokyo is a check-in of the next day then
    @Test
    public void aCheckOutThatGoesToTheNextDayIsAWarning() {
        final ZoneId losAngeles = ZoneId.of("America/Los_Angeles");
        final ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        save(DAY.atTime(8, 0).atZone(losAngeles));
        final ListedCheckIn out = new ListedCheckIn(++lastId, DAY.plusDays(1).atTime(16, 0).atZone(tokyo));
        saved.get(DAY).add(out);
        save(DAY.plusDays(1).atTime(18, 0).atZone(tokyo));
        sheet = sheet.addingATime(losAngeles, now, true);
        pick("12:00");
        assertWouldBe("4h0 instead of 15h0!");
    }

    // An import has brought it while the sheet was open
    @Test
    public void aTimeThatHasBeenSavedByNowIsSaid() {
        save(DAY, "09:00", "17:00");
        addABreak("15:00", "15:20");
        assertNull(sheet.upToDateWith(list()).getRefused());
        save(DAY, "15:20");
        sheet = sheet.upToDateWith(list());
        assertRefused(Why.IS_SAVED, "15:20", "15:20");
        assertEquals("both or neither", 2, sheet.getChanges().getAdded().size());
    }

    // Nobody is checked out by yesterday's check-in
    @Test
    public void whatTheUserWouldBeIsNotSaidByATimeOfAnotherDay() {
        sheet = new DaySheet(TODAY);
        now = TODAY.atTime(12, 6).atZone(NEW_YORK);
        save(TODAY.minusDays(1), "16:48");
        save(TODAY, "11:00");
        change("11:00", "22:57");
        assertWouldBe("nothing instead of 1h6!");
    }

    @Test
    public void aBreakTakesTimeOffAndThatIsNoWarning() {
        save(DAY, "09:00", "17:00");
        addABreak("12:00", "12:30");
        assertWouldBe("7h30 instead of 8h0");
        takeBack("12:00");
        change("17:00", "16:00");
        assertWouldBe("7h0 instead of 8h0");
    }

    @Test
    public void aDayThatWasMissingATimeHasATotal() {
        save(DAY, "09:00");
        add("17:00");
        assertWouldBe("8h0");
    }

    @Test
    public void aTimeTooFewIsAWarning() {
        save(DAY, "09:00", "17:00");
        delete("17:00");
        assertWouldBe("missing a time instead of 8h0!");
        delete("09:00");
        assertWouldBe("no times instead of 8h0!");
    }

    // The user has added one, and by that a break that they had is a time they worked
    @Test
    public void inAndOutThatChangePlacesAreAWarning() {
        save(DAY, "09:00", "12:00", "13:00", "17:00");
        add("08:00");
        add("17:30");
        assertWouldBe("2h30 instead of 7h0!");
    }

    @Test
    public void todayGoesOnWithTheClock() {
        sheet = new DaySheet(TODAY);
        save(TODAY, "09:22");
        addABreak("12:00", "12:30");
        assertWouldBe("7h30 instead of 8h0");
    }

    // They would be checked out by a time that they have not touched
    @Test
    public void whetherTheUserIsCheckedInNowIsSaidIfItChanges() {
        sheet = new DaySheet(TODAY);
        save(TODAY, "09:00", "12:00", "13:00");
        delete("12:00");
        assertWouldBe("4h0 instead of 7h22, checked out at 13:00!");
        takeBackDeleted("12:00");
        // And one that they add says so itself
        add("17:00");
        assertWouldBe("7h0 instead of 7h22");
    }

    // ---- Kept through a rotation, or while the app is away ----

    @Test
    public void allOfItIsKept() {
        save(DAY, "09:00", "12:00", "17:00");
        change("17:00", "17:30");
        delete("12:00");
        add("10:00");
        addABreak("09:30", "09:45");
        add("10:00");
        final DaySheet again = DaySheet.Companion.fromSaved(sheet.toSaved());

        final List<String> rows = rows();
        assertEquals(sheet.getId(), again.getId());
        assertEquals(sheet.getRefused(), again.getRefused());
        assertNotEquals(null, again.getRefused());
        assertEquals(sheet.getChanges().getBreaks(), again.getChanges().getBreaks());
        sheet = again;
        assertEquals(rows, rows());
    }

    // ---- Helpers ----

    private void save(LocalDate day, String... times) {
        for (String time : times) {
            save(at(day, time));
        }
    }

    private void save(ZonedDateTime... moments) {
        for (ZonedDateTime moment : moments) {
            saved.computeIfAbsent(moment.toLocalDate(), day -> new ArrayList<>()).add(new ListedCheckIn(++lastId, moment));
        }
    }

    private void saveFor(LocalDate day, ZonedDateTime... moments) {
        for (ZonedDateTime moment : moments) {
            saved.computeIfAbsent(day, it -> new ArrayList<>()).add(new ListedCheckIn(++lastId, moment, day));
        }
    }

    private CheckInList list() {
        return new CheckInList(saved);
    }

    private void add(String time) {
        sheet = sheet.addingATime(null, now, true);
        pick(time);
    }

    private void change(String time, String to) {
        final DaySheet.Row row = row(time, false);
        sheet = sheet.changing(row.getId(), row.getMoment(), now, true);
        pick(to);
    }

    private void switchDate(String time) {
        final DaySheet.Row row = row(time, false);
        assertNotEquals(null, row.getOnTheOtherDate());
        sheet = sheet.onTheOtherDate(row.getId(), row.getOnTheOtherDate(), list());
    }

    private void delete(String time) {
        sheet = sheet.with(sheet.getChanges().deleting(row(time, false).getId()), null);
    }

    private void takeBack(String time) {
        final DaySheet.Row row = allRows().stream()
                .filter(one -> shown(one.getMoment()).equals(time) && one.isChanged() && !(one.isDeleted() && isNew(time)))
                .findFirst().orElseThrow();
        sheet = sheet.takingBack(row.getId(), list());
    }

    private boolean isNew(String time) {
        return allRows().stream().anyMatch(row -> row.isNew() && shown(row.getMoment()).equals(time));
    }

    private void takeBackDeleted(String time) {
        sheet = sheet.takingBack(row(time, true).getId(), list());
    }

    private void openABreak() {
        sheet = sheet.addingABreak(list().with(sheet.getChanges(), sheet.getDay()), null, now, true);
    }

    private void addABreak(String from, String to) {
        openABreak();
        pick(from);
        pick(to);
    }

    /** Sets the time in the picker, by way of what is kept of it, and confirms it. */
    private void pick(String time) {
        final LocalTime at = LocalTime.parse(time);
        final Bundle kept = sheet.toSaved();
        final Bundle picker = kept.getBundle("picker");
        picker.putInt("hour", at.getHour());
        picker.putInt("minute", at.getMinute());
        picker.putInt("hourInput", at.getHour());
        picker.putInt("minuteInput", at.getMinute());
        sheet = DaySheet.Companion.fromSaved(kept).picked(list(), now, true);
    }

    private LocalTime shownInThePicker() {
        final Bundle picker = sheet.toSaved().getBundle("picker");
        return LocalTime.of(picker.getInt("hour"), picker.getInt("minute"));
    }

    private List<DaySheet.Row> allRows() {
        return sheet.rows(list(), list().with(sheet.getChanges(), sheet.getDay()), now);
    }

    private DaySheet.Row row(String time, boolean isDeleted) {
        return allRows().stream()
                .filter(row -> shown(row.getMoment()).equals(time) && row.isDeleted() == isDeleted)
                .findFirst().orElseThrow();
    }

    private List<String> rows() {
        final List<String> rows = new ArrayList<>();
        for (DaySheet.Row row : allRows()) {
            final String time = shown(row.getMoment()) + (sheet.getDay().plusDays(1).equals(row.getDate())
                    && isOnOneClock() ? " next" : "");
            if (row.isDeleted()) {
                rows.add(time + " deleted");
            } else {
                rows.add((row.isCheckOut() ? "Out " : "In ") + time + (row.isNew() ? " new" : "")
                        + (row.getWas() == null ? "" : " was " + shown(row.getWas())));
            }
        }
        return rows;
    }

    // Not in the tests of flights, which have other days than the sheet's as a matter of course
    private boolean isOnOneClock() {
        return allRows().stream().map(row -> row.getMoment().getZone()).distinct().count() <= 1;
    }

    private void assertRows(String... rows) {
        assertEquals(List.of(rows), rows());
    }

    private void assertRefused(Why why, String from, String to) {
        final DaySheet.Refused refused = sheet.getRefused();
        assertEquals(why + " " + from + " " + to,
                refused == null ? null : refused.getWhy() + " " + shown(refused.getFrom()) + " " + shown(refused.getTo()));
    }

    private Duration lengthOfTheBreak() {
        final List<ListedCheckIn> added = sheet.getChanges().getAdded();
        assertEquals(2, added.size());
        return Duration.between(added.get(0).getMoment(), added.get(1).getMoment());
    }

    private void assertWouldBe(String expected) {
        final Line.WouldBe line = NextCheckIn.ofChanges(
                sheet.getDay(), sheet.getChanges(), now, list(), list().with(sheet.getChanges(), sheet.getDay()));
        final String would = line.getHasNoTimes() ? "no times"
                : line.isMissingATime() ? "missing a time" : inHours(line.getTotal());
        final String leaves = line.getLeaves() == null ? "" : line.getLeaves() instanceof Line.CheckedOutAt out
                ? ", checked out at " + shown(out.getMoment())
                : ", checked in since " + shown(((Line.CheckedInSince) line.getLeaves()).getMoment());
        assertEquals(expected, would + (line.getTotalNow() == null ? "" : " instead of " + inHours(line.getTotalNow()))
                + leaves + (line.getNeedsALook() ? "!" : ""));
    }

    private static String inHours(Duration total) {
        return total == null ? "nothing" : total.toHours() + "h" + total.toMinutesPart();
    }

    private static String shown(ZonedDateTime moment) {
        return moment.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US));
    }

    private static ZonedDateTime at(LocalDate day, String time) {
        return day.atTime(LocalTime.parse(time)).atZone(NEW_YORK);
    }
}
