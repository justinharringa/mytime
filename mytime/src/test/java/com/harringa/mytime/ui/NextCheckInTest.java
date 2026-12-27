package com.harringa.mytime.ui;

import com.harringa.mytime.view.DurationsKt;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.harringa.mytime.JustSaved;
import com.harringa.mytime.ui.NextCheckIn.Action;
import com.harringa.mytime.ui.NextCheckIn.Line;
import com.harringa.mytime.view.ListedCheckIn;

import org.junit.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the button does, and what is said above it, for what is in the list. */
public class NextCheckInTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);
    private static final LocalDate YESTERDAY = TODAY.minusDays(1);
    private static final CheckInTime NOW = CheckInTime.Now.INSTANCE;

    private final Map<LocalDate, List<ListedCheckIn>> saved = new HashMap<>();
    private long lastId;

    // ---- For now ----

    // The first of a day is in, the second out, and so on
    @Test
    public void theButtonIsInAndOutInTurn() {
        assertNow("17:22", Action.CHECK_IN, "NotCheckedInToday");
        save(TODAY, "08:58");
        assertNow("17:22", Action.CHECK_OUT, "CheckedInSince 08:58");
        save(TODAY, "12:04");
        assertNow("17:22", Action.CHECK_IN, "CheckedOutAt 12:04");
        save(TODAY, "12:41");
        assertNow("17:22", Action.CHECK_OUT, "CheckedInSince 12:41");
    }

    // Yesterday's does not turn today's
    @Test
    public void eachDayBeginsWithIn() {
        save(YESTERDAY, "08:00", "12:00", "13:00");
        assertNow("17:22", Action.CHECK_IN, "NotCheckedInToday");
    }

    @Test
    public void nothingIsSaidBeforeTheListIsRead() {
        final NextCheckIn next = NextCheckIn.of(NOW, at(TODAY, "17:22"), null, null);
        assertNull(next.getAction());
        assertNull(next.getLine());
        assertFalse(next.getCanBeSaved());
        assertEquals(at(TODAY, "17:22"), next.getMoment());
    }

    // A second check-in of the same minute is not saved, and says when the next one can be
    @Test
    public void aMinuteThatHasOneIsTakenUntilItIsOver() {
        save(TODAY, "17:22");
        final NextCheckIn next = now("17:22");
        assertEquals(Action.NONE_AS_IT_IS_SAVED, next.getAction());
        assertFalse(next.getCanBeSaved());
        assertEquals(at(TODAY, "17:23"), next.getFreeFrom());
        assertNow("17:23", Action.CHECK_OUT, "CheckedInSince 17:22");
        assertNull(now("17:23").getFreeFrom());
    }

    // After "+1 min" and Check In: one for now would come before it, and turn it into the opposite
    @Test
    public void theMinuteBeforeOneIsTakenToo() {
        save(TODAY, "09:00", "17:23");
        final NextCheckIn next = now("17:22");
        assertEquals(Action.NONE_AS_IT_IS_SAVED, next.getAction());
        assertEquals(at(TODAY, "17:24"), next.getFreeFrom());
        assertEquals("CheckedInSince 09:00", say(next.getLine()));

        // Unless it is another day's, which begins with in all the same
        save(TODAY.plusDays(1), "00:00");
        assertNow("23:59", Action.CHECK_IN, "CheckedOutAt 17:23");
    }

    // The one that is there would become another by one for now
    @Test
    public void aCheckInThatIsYetToComeIsTold() {
        save(TODAY, "18:00");
        assertNow("17:22", Action.CHECK_IN, "LaterToday 18:00");
        save(TODAY, "09:00");
        assertNow("17:22", Action.CHECK_OUT, "LaterToday 18:00");
    }

    // ---- After midnight ----

    @Test
    public void whoWasCheckedInAtMidnightIsAskedIfTheyStillAre() {
        save(YESTERDAY, "20:00");
        final Line.OpenSinceYesterday line = (Line.OpenSinceYesterday) now("00:40").getLine();
        assertEquals(at(YESTERDAY, "20:00"), line.getMoment());
        assertEquals(List.of(at(YESTERDAY, "23:59"), at(TODAY, "00:00")), line.getAroundMidnight());
        assertEquals(Action.CHECK_IN, now("00:40").getAction());

        // As long as a long shift is, and no longer
        assertNow("12:00", Action.CHECK_IN, "OpenSinceYesterday 20:00");
        assertNow("12:01", Action.CHECK_IN, "NotCheckedInToday");

        // With another time picked it is about that one
        save(TODAY.minusDays(3), "09:00");
        assertEquals("AlreadySaved 09:00", say(set(TODAY.minusDays(3), "00:40", "09:00").getLine()));
    }

    @Test
    public void whoWasNotIsNotAsked() {
        save(YESTERDAY, "20:00", "22:00");
        assertNow("00:40", Action.CHECK_IN, "NotCheckedInToday");
        save(YESTERDAY, "23:59");
        assertNow("00:40", Action.CHECK_IN, "NotCheckedInToday");
    }

    @Test
    public void whoHasCheckedInSinceMidnightIsNotAsked() {
        save(YESTERDAY, "20:00");
        save(TODAY, "00:10");
        assertNow("00:40", Action.CHECK_OUT, "CheckedInSince 00:10");
    }

    // The two that it saves make the night whole: each day is added up by itself
    @Test
    public void whatItSavesIsOneShiftOverMidnight() {
        save(YESTERDAY, "20:00");
        for (ZonedDateTime moment : ((Line.OpenSinceYesterday) now("00:40").getLine()).getAroundMidnight()) {
            add(moment);
        }
        assertNow("00:40", Action.CHECK_OUT, "CheckedInSince 00:00");
    }

    // ---- For another time ----

    @Test
    public void aTimeThatIsSetSaysWhatTheDayWouldBe() {
        save(TODAY, "08:58", "12:04", "12:41");
        assertSet("17:22", TODAY, "17:00", Action.CHECK_OUT, "WouldBe 7h 25m");
        save(YESTERDAY, "09:00");
        assertSet("17:22", YESTERDAY, "17:30", Action.CHECK_OUT, "WouldBe 8h 30m");
        // An evening on a day that has none yet
        assertSet("17:22", TODAY.minusDays(3), "17:30", Action.CHECK_IN, "WouldBe missing");
    }

    // The times after it swap: lunch would be work, and the other way round
    @Test
    public void aTimeBeforeOthersOfTodayThatTakesFromItsTotalSaysSo() {
        save(TODAY, "08:58", "12:04", "12:41");
        assertSet("17:22", TODAY, "10:30", Action.CHECK_OUT, "WouldBe 2h 09m from 7h 47m look out 12:41");
        // Also the way back from a missing one
        assertSet("17:22", TODAY, "08:00", Action.CHECK_IN, "WouldBe 1h 35m from 7h 47m look out 12:41");
    }

    // The way back from lunch, set after checking out for the day: the later time was in, and is out
    @Test
    public void aTimeBeforeOthersThatMendsTodaySaysHowItLeavesTheUser() {
        save(TODAY, "08:58", "12:04", "17:21");
        assertSet("17:22", TODAY, "12:41", Action.CHECK_IN, "WouldBe 7h 46m from 3h 07m look out 17:21");
    }

    // Began earlier than they checked in. The total goes up, as they want it to, and they are checked
    // out all the same.
    @Test
    public void aTimeThatWouldCheckTheUserOutSaysSoAlsoWhereTheTotalGoesUp() {
        save(TODAY, "09:00");
        assertSet("09:10", TODAY, "08:30", Action.CHECK_IN, "WouldBe 0h 30m from 0h 10m look out 09:00");
        save(TODAY, "12:00", "13:00");
        assertSet("13:05", TODAY, "12:30", Action.CHECK_IN, "WouldBe 3h 30m from 3h 05m look out 13:00");
        // Those that are yet to come do not say how things are
        save(TODAY, "18:00");
        assertSet("13:05", TODAY, "12:30", Action.CHECK_IN, "WouldBe 3h 30m from 8h 00m look out 13:00");
        assertSet("13:05", TODAY, "13:04", Action.CHECK_OUT, "WouldBe 3h 04m from 8h 00m look");
    }

    // Meant to be in the place of the last one. The total goes up, as it goes on to now.
    @Test
    public void aTimeThatWouldCheckTheUserInAgainSaysSo() {
        save(TODAY, "08:58", "12:04", "12:41", "17:22");
        assertSet("17:40", TODAY, "17:16", Action.CHECK_OUT, "WouldBe 7h 59m from 7h 47m look in 17:22");
        // One that comes last is only the next check-in
        assertSet("17:40", TODAY, "17:30", Action.CHECK_IN, "WouldBe 7h 57m");
    }

    // On a day that is over, one that was missing puts right what comes after it, and one too many
    // does not
    @Test
    public void aTimeBeforeOthersOfADayThatIsOverTakesFromItOnlyWhereItLeavesOneWithoutAPair() {
        save(YESTERDAY, "09:00", "13:00", "17:00");
        assertSet("17:22", YESTERDAY, "12:00", Action.CHECK_OUT, "WouldBe 7h 00m");
        save(YESTERDAY, "12:00");
        assertSet("17:22", YESTERDAY, "10:00", Action.CHECK_OUT, "WouldBe missing from 7h 00m look");
        // Also after all the others: a day that was whole has no total any more
        assertSet("17:22", YESTERDAY, "18:00", Action.CHECK_IN, "WouldBe missing from 7h 00m look");
    }

    // Now is not the minute that it is for, and so nothing of now is in the way
    @Test
    public void aTimeThatIsSetIsOnlyTakenByOneInThatMinute() {
        save(TODAY, "17:00", "17:21");
        final NextCheckIn next = set(TODAY, "17:22", "17:00");
        assertEquals(Action.NONE_AS_IT_IS_SAVED, next.getAction());
        assertNull(next.getFreeFrom());
        // Not how things are: that is what it says after a check-in
        assertEquals("AlreadySaved 17:00", say(next.getLine()));
        assertEquals(Action.CHECK_OUT, set(TODAY, "17:22", "17:20").getAction());
    }

    @Test
    public void aTimeOfTomorrowIsNotMissingAnother() {
        assertSet("23:58", TODAY.plusDays(1), "00:05", Action.CHECK_IN, "WouldBe -");
    }

    // The day that the clocks go back shows 01:30 twice, an hour apart
    @Test
    public void theHourThatComesTwiceIsTwoTimes() {
        final ZonedDateTime first = ZonedDateTime.of(LocalDateTime.parse("2026-11-01T01:30"), NEW_YORK);
        add(first);
        final NextCheckIn next = NextCheckIn.of(NOW, first.plusHours(1), list(), null);
        assertEquals(Action.CHECK_OUT, next.getAction());
        assertEquals(first, ((Line.CheckedInSince) next.getLine()).getMoment());
        assertEquals(Action.NONE_AS_IT_IS_SAVED, NextCheckIn.of(NOW, first, list(), null).getAction());
    }

    // ---- What was saved ----

    @Test
    public void whatWasSavedIsSaidWithWhatItWas() {
        final ListedCheckIn in = save(TODAY, "09:00");
        assertEquals("CHECK_IN 09:00", said(NOW, "17:22", in));
        final ListedCheckIn out = save(TODAY, "17:22");
        assertEquals("CHECK_OUT 17:22", said(NOW, "17:22", out));
        // Not the last one of today, and so it says little of how things are now
        assertEquals("null 09:00", said(NOW, "17:22", in));
        assertEquals("null 09:00", said(NOW, "17:22", save(YESTERDAY, "09:00")));
    }

    @Test
    public void aTimeThatIsStillToComeIsSavedAndNobodyHasCheckedInThen() {
        final ListedCheckIn soon = save(TODAY, "17:23");
        assertEquals("CHECK_IN 17:23", said(NOW, "17:22", soon));
        assertEquals("null 17:23", said(NOW, "17:21", soon));
    }

    // One that was added to yesterday can be what makes the app ask
    @Test
    public void whatWasSavedIsSaidNextToTheQuestionAfterMidnight() {
        final ListedCheckIn evening = save(YESTERDAY, "23:50");
        assertEquals("null 23:50", said(NOW, "00:05", evening));
        assertNow("00:05", Action.CHECK_IN, "OpenSinceYesterday 23:50");
    }

    // They set the time at which they left. With that saved, today would have begun then.
    @Test
    public void whetherTheUserIsStillCheckedInIsAskedAlsoWithATimeOfTodaySet() {
        save(YESTERDAY, "22:00");
        assertEquals("OpenSinceYesterday 22:00", say(set(TODAY, "06:20", "06:00").getStillOpen()));
        assertEquals("OpenSinceYesterday 22:00", say(now("06:20").getStillOpen()));
        assertNull(set(YESTERDAY, "06:20", "23:00").getStillOpen());
        assertNull(set(TODAY, "14:01", "06:00").getStillOpen());
        save(TODAY, "05:00");
        assertNull(set(TODAY, "06:20", "06:00").getStillOpen());
    }

    // Began earlier than they checked in, and midnight is between. On the morning after it is what the
    // day was missing, so it is said and is no warning.
    @Test
    public void aTimeThatWouldEndAShiftThatIsStillOpenAfterMidnightSaysSo() {
        save(YESTERDAY, "22:00");
        assertSet("00:30", YESTERDAY, "21:30", Action.CHECK_IN, "WouldBe 0h 30m out 22:00");
        // Not one that ends it by itself
        assertSet("00:30", YESTERDAY, "23:00", Action.CHECK_OUT, "WouldBe 1h 00m");
        // Too long ago for a shift
        assertSet("14:01", YESTERDAY, "21:30", Action.CHECK_IN, "WouldBe 0h 30m");
        // They have checked in since
        save(TODAY, "00:10");
        assertSet("00:30", YESTERDAY, "21:30", Action.CHECK_IN, "WouldBe 0h 30m");
    }

    // The phone is in another time zone than when it was saved: as the list has it
    @Test
    public void whatWasSavedIsSaidInTheTimeZoneOfTheList() {
        final ListedCheckIn saved = save(TODAY, "09:00");
        final ListedCheckIn before = new ListedCheckIn(
                saved.getId(), saved.getMoment().withZoneSameInstant(ZoneId.of("Asia/Tokyo")));
        assertEquals("CHECK_IN 09:00", said(NOW, "17:22", before));
    }

    // It would be next to a time that is not saved. And one that is not in the list is not there.
    @Test
    public void whatWasSavedIsNotSaidWithAnotherTimeOrWithoutIt() {
        final ListedCheckIn in = save(TODAY, "09:00");
        assertEquals("nothing", said(custom(TODAY, "12:00"), "17:22", in));
        assertEquals("nothing", said(NOW, "17:22", new ListedCheckIn(99, at(TODAY, "10:00"))));
    }

    // ---- What a tap makes of the day ----

    // The rule that the button must not break, for every day of up to four check-ins around now:
    // one tap for now changes in to out or out to in, and says which.
    @Test
    public void aTapForNowNeverTurnsAnythingElse() {
        final String[] times = {"17:20", "17:21", "17:22", "17:23", "17:24"};
        for (int which = 0; which < 1 << times.length; which++) {
            saved.clear();
            for (int i = 0; i < times.length; i++) {
                if ((which & 1 << i) != 0) {
                    save(TODAY, times[i]);
                }
            }
            final String day = Integer.toBinaryString(which);
            final NextCheckIn next = now("17:22");
            final long before = countUpTo("17:22");
            if (!next.getCanBeSaved()) {
                assertTrue(day, has("17:22") || has("17:23"));
                // The time that it gives is one that works, and the first
                assertTrue(day, now(next.getFreeFrom().toLocalTime().toString()).getCanBeSaved());
                assertFalse(day, now(next.getFreeFrom().minusMinutes(1).toLocalTime().toString()).getCanBeSaved());
                continue;
            }
            assertEquals(day, before % 2 == 0 ? Action.CHECK_IN : Action.CHECK_OUT, next.getAction());
            if (has("17:24")) {
                assertEquals(day, "LaterToday 17:24", say(next.getLine()));
            }
        }
    }

    // ---- Helpers ----

    private long countUpTo(String time) {
        return saved.getOrDefault(TODAY, List.of()).stream()
                .filter(checkIn -> !checkIn.getMoment().isAfter(at(TODAY, time))).count();
    }

    private boolean has(String time) {
        return saved.getOrDefault(TODAY, List.of()).stream()
                .anyMatch(checkIn -> checkIn.getMoment().equals(at(TODAY, time)));
    }

    /** Saves these, and returns the last one. */
    private ListedCheckIn save(LocalDate day, String... times) {
        return Arrays.stream(times).map(time -> add(at(day, time))).reduce((first, second) -> second).orElseThrow();
    }

    // In no order, as the list sorts them
    private ListedCheckIn add(ZonedDateTime moment) {
        final ListedCheckIn checkIn = new ListedCheckIn(++lastId, moment);
        saved.computeIfAbsent(moment.toLocalDate(), day -> new ArrayList<>()).add(0, checkIn);
        return checkIn;
    }

    private CheckInList list() {
        return new CheckInList(saved);
    }

    // In the middle of the minute, which is when it is tapped
    private NextCheckIn now(String now) {
        return NextCheckIn.of(NOW, at(TODAY, now).plusSeconds(40), list(), null);
    }

    private NextCheckIn set(LocalDate day, String now, String time) {
        return NextCheckIn.of(custom(day, time), at(TODAY, now).plusSeconds(40), list(), null);
    }

    private void assertNow(String now, Action action, String line) {
        assertEquals(now, action, now(now).getAction());
        assertEquals(now, line, say(now(now).getLine()));
    }

    private void assertSet(String now, LocalDate day, String time, Action action, String line) {
        final NextCheckIn next = set(day, now, time);
        assertEquals(at(day, time), next.getMoment());
        assertEquals(time, action, next.getAction());
        assertEquals(time, line, say(next.getLine()));
    }

    private String said(CheckInTime pick, String now, ListedCheckIn checkIn) {
        final NextCheckIn.Saved said = NextCheckIn.of(
                pick, at(TODAY, now), list(), new JustSaved(List.of(checkIn), NOW)).getSaved();
        return said == null ? "nothing" : said.getWhat() + " " + said.getMoment().toLocalTime();
    }

    private static String say(Line line) {
        final String name = line.getClass().getSimpleName();
        if (line instanceof Line.CheckedInSince since) {
            return name + " " + since.getMoment().toLocalTime();
        } else if (line instanceof Line.CheckedOutAt at) {
            return name + " " + at.getMoment().toLocalTime();
        } else if (line instanceof Line.AlreadySaved already) {
            return name + " " + already.getMoment().toLocalTime();
        } else if (line instanceof Line.LaterToday later) {
            return name + " " + later.getMoment().toLocalTime();
        } else if (line instanceof Line.OpenSinceYesterday open) {
            return name + " " + open.getMoment().toLocalTime();
        } else if (line instanceof Line.WouldBe day) {
            final Duration total = day.getTotal();
            return name + " " + (day.isMissingATime() ? "missing"
                    : total == null ? "-" : String.format("%dh %02dm", total.toHours(), total.toMinutes() % 60))
                    + (day.getTotalNow() == null ? "" : " from " + DurationsKt.inShort(day.getTotalNow()))
                    + (day.getNeedsALook() ? " look" : "")
                    + (day.getLeaves() == null ? "" : " " + say(day.getLeaves()).replace("CheckedInSince", "in").replace("CheckedOutAt", "out"));
        }
        return name;
    }

    private static CheckInTime custom(LocalDate day, String time) {
        return new CheckInTime.Custom(day.atTime(LocalTime.parse(time)), false, false);
    }

    private static ZonedDateTime at(LocalDate day, String time) {
        return day.atTime(LocalTime.parse(time)).atZone(NEW_YORK);
    }
}
