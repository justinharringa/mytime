package com.harringa.mytime.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.harringa.mytime.ui.NextCheckIn.Action;
import com.harringa.mytime.ui.NextCheckIn.Line;
import com.harringa.mytime.view.CheckInsByDayKt;
import com.harringa.mytime.view.ListedCheckIn;

import org.junit.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/** The same as {@link NextCheckInTest}, for someone whose phone has been in another time zone since. */
public class NextCheckInAfterAFlightTest {

    private static final ZoneId LOS_ANGELES = ZoneId.of("America/Los_Angeles");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");
    private static final CheckInTime NOW = CheckInTime.Now.INSTANCE;

    private final List<ListedCheckIn> saved = new ArrayList<>();

    @Test
    public void whoFliesEastChecksOutWhereTheyLand() {
        final ZonedDateTime in = save("2026-01-06T08:00", LOS_ANGELES);

        final NextCheckIn next = now("2026-01-06T18:30", NEW_YORK);
        assertEquals(Action.CHECK_OUT, next.getAction());
        assertEquals(new Line.CheckedInSince(in), next.getLine());

        final ZonedDateTime out = save("2026-01-06T18:30", NEW_YORK);
        assertEquals(Action.CHECK_IN, now("2026-01-06T19:00", NEW_YORK).getAction());
        assertEquals(new Line.CheckedOutAt(out), now("2026-01-06T19:00", NEW_YORK).getLine());
    }

    // It is before the check-in by the clock there
    @Test
    public void whoFliesWestChecksOutAtAnEarlierTimeThanTheyCheckedIn() {
        final ZonedDateTime in = save("2026-01-06T10:00", NEW_YORK);

        final NextCheckIn next = now("2026-01-06T09:30", LOS_ANGELES);
        assertEquals(Action.CHECK_OUT, next.getAction());
        assertEquals(new Line.CheckedInSince(in), next.getLine());
    }

    // It is another day there, on either side of the date line, and there is no midnight to ask about
    @Test
    public void whoFliesIntoAnotherDayIsStillCheckedIn() {
        final ZonedDateTime in = save("2026-01-06T11:00", LOS_ANGELES);
        final NextCheckIn east = now("2026-01-07T16:00", TOKYO);
        assertEquals(Action.CHECK_OUT, east.getAction());
        assertEquals(new Line.CheckedInSince(in), east.getLine());
        assertNull(east.getStillOpen());
        assertEquals(LocalDate.of(2026, 1, 6), list().openDay(at("2026-01-07T16:00", TOKYO)));

        final ZonedDateTime out = save("2026-01-07T16:00", TOKYO);
        final NextCheckIn then = now("2026-01-07T17:00", TOKYO);
        assertEquals(Action.CHECK_IN, then.getAction());
        // That was today, though the day that it is for is yesterday
        assertEquals(new Line.CheckedOutAt(out), then.getLine());
        assertNull(list().openDay(at("2026-01-07T17:00", TOKYO)));
        assertEquals(Line.NotCheckedInToday.INSTANCE, now("2026-01-08T08:00", TOKYO).getLine());

        saved.clear();
        final ZonedDateTime late = save("2026-01-06T00:30", TOKYO);
        final NextCheckIn west = now("2026-01-05T18:00", LOS_ANGELES);
        assertEquals(Action.CHECK_OUT, west.getAction());
        assertEquals(new Line.CheckedInSince(late), west.getLine());
    }

    @Test
    public void aCheckInLongBeforeTheFlightWasForgotten() {
        save("2026-01-06T17:00", NEW_YORK);
        final ZonedDateTime tooLate = at("2026-01-07T09:01", NEW_YORK).withZoneSameInstant(TOKYO);
        final NextCheckIn next = NextCheckIn.of(NOW, tooLate, list(), null);
        assertEquals(Action.CHECK_IN, next.getAction());
        assertEquals(Line.NotCheckedInToday.INSTANCE, next.getLine());
    }

    @Test
    public void aMinuteThatWasSavedElsewhereIsTaken() {
        save("2026-01-07T00:30", TOKYO);
        final NextCheckIn next = now("2026-01-06T10:30", NEW_YORK);
        assertEquals(Action.NONE_AS_IT_IS_SAVED, next.getAction());
        assertFalse(next.getCanBeSaved());
        assertEquals(at("2026-01-06T10:31", NEW_YORK), next.getFreeFrom());
    }

    // The day is not over: what counts is that they are still checked in on it
    @Test
    public void aTimeForTheDayOfTheFlightCountsForThatDay() {
        save("2026-01-06T11:00", LOS_ANGELES);
        final ZonedDateTime now = at("2026-01-07T16:00", TOKYO);
        final CheckInTime anHourAgo = new CheckInTime.Custom(LocalDateTime.parse("2026-01-07T15:00"));

        final NextCheckIn next = NextCheckIn.of(anHourAgo, now, list(), null);

        assertEquals(Action.CHECK_OUT, next.getAction());
        final Line.WouldBe day = (Line.WouldBe) next.getLine();
        assertEquals(LocalDate.of(2026, 1, 6), day.getDay());
        assertEquals(Duration.ofHours(11), day.getTotal());
        assertFalse(day.isOver());
        assertFalse(day.isMissingATime());
    }

    // The real check-out was earlier than the one that is saved, which then checks in on its own day
    @Test
    public void aTimeBeforeTheCheckOutAfterAFlightWarnsThatThatOneWouldCheckIn() {
        save("2026-01-06T11:00", LOS_ANGELES);
        final ZonedDateTime out = save("2026-01-07T16:00", TOKYO);
        final Line.WouldBe line = set("2026-01-07T15:30", TOKYO, "2026-01-07T17:00", TOKYO);
        assertEquals(LocalDate.of(2026, 1, 6), line.getDay());
        assertEquals(new Line.CheckedInSince(out), line.getLeaves());
        assertTrue(line.getNeedsALook());

        // Long after, that day is missing a time
        final Line.WouldBe later = set("2026-01-07T15:30", TOKYO, "2026-01-12T17:00", TOKYO);
        assertEquals(LocalDate.of(2026, 1, 7), later.getDay());
        assertTrue(later.isMissingATime());
        assertNull(later.getTotalNow());
        assertNull(later.getLeaves());
        assertTrue(later.getNeedsALook());
    }

    // The first check-in after the flight becomes the check-out of the day before it
    @Test
    public void aTimeThatTakesACheckInFromTheNextDaySaysSo() {
        save("2026-01-06T08:00", LOS_ANGELES);
        save("2026-01-06T10:00", LOS_ANGELES);
        final ZonedDateTime in = save("2026-01-07T16:00", TOKYO);
        final Line.WouldBe open = set("2026-01-06T09:30", LOS_ANGELES, "2026-01-07T17:00", TOKYO);
        assertEquals(new Line.CheckedOutAt(in), open.getLeaves());
        assertTrue(open.isOver() || open.getNeedsALook());

        save("2026-01-07T18:00", TOKYO);
        final Line.WouldBe line = set("2026-01-06T09:30", LOS_ANGELES, "2026-01-12T17:00", TOKYO);
        assertEquals(LocalDate.of(2026, 1, 7), line.getDay());
        assertTrue(line.isMissingATime());
        assertEquals(Duration.ofHours(2), line.getTotalNow());
        assertTrue(line.getNeedsALook());
    }

    @Test
    public void aLaterTimeOfTheDayOfTheFlightIsTold() {
        save("2026-01-06T11:00", LOS_ANGELES);
        final ZonedDateTime later = save("2026-01-07T17:00", TOKYO);
        assertEquals(new Line.LaterToday(later), now("2026-01-07T16:00", TOKYO).getLine());
    }

    // Back home, for a day in Tokyo
    @Test
    public void aTimeForADayElsewhereIsOneOfThere() {
        save("2026-01-06T09:00", TOKYO);
        final CheckInTime half = new CheckInTime.Custom(LocalDateTime.parse("2026-01-06T17:30"), false, true, TOKYO);

        final NextCheckIn next = NextCheckIn.of(half, at("2026-01-12T12:00", NEW_YORK), list(), null);

        assertEquals(at("2026-01-06T17:30", TOKYO), next.getMoment());
        assertEquals(Action.CHECK_OUT, next.getAction());
        final Line.WouldBe day = (Line.WouldBe) next.getLine();
        assertEquals(LocalDate.of(2026, 1, 6), day.getDay());
        assertEquals(Duration.ofMinutes(8 * 60 + 30), day.getTotal());
        assertTrue(day.isOver());
    }

    @Test
    public void theZoneOfADayIsThatOfItsLastCheckInUnlessThePhoneShowsTheSame() {
        save("2026-01-06T08:00", LOS_ANGELES);
        save("2026-01-06T18:30", NEW_YORK);
        save("2026-01-07T09:00", ZoneId.of("America/Toronto"));
        final CheckInList list = list();
        assertNull(list.zoneOf(LocalDate.of(2026, 1, 6), NEW_YORK));
        assertEquals(NEW_YORK, list.zoneOf(LocalDate.of(2026, 1, 6), LOS_ANGELES));
        assertNull(list.zoneOf(LocalDate.of(2026, 1, 7), NEW_YORK));
        assertNull(list.zoneOf(LocalDate.of(2026, 1, 8), NEW_YORK));

        // Lunch on the day of a flight over the date line was where that day was
        saved.clear();
        save("2026-01-06T11:00", LOS_ANGELES);
        save("2026-01-07T16:00", TOKYO);
        assertEquals(LOS_ANGELES, list().zoneOf(LocalDate.of(2026, 1, 6), TOKYO));
        assertNull(list().zoneOf(LocalDate.of(2026, 1, 6), LOS_ANGELES));
    }

    private ZonedDateTime save(String dateTime, ZoneId zone) {
        final ZonedDateTime moment = at(dateTime, zone);
        saved.add(new ListedCheckIn(saved.size() + 1, moment));
        return moment;
    }

    /** What is said of a time that is set, without a check-in for it. */
    private Line.WouldBe set(String dateTime, ZoneId zone, String now, ZoneId phone) {
        final CheckInTime time = new CheckInTime.Custom(LocalDateTime.parse(dateTime), false, true, zone);
        return (Line.WouldBe) NextCheckIn.of(time, at(now, phone), list(), null).getLine();
    }

    private CheckInList list() {
        return new CheckInList(CheckInsByDayKt.byDay(saved));
    }

    private NextCheckIn now(String dateTime, ZoneId zone) {
        return NextCheckIn.of(NOW, at(dateTime, zone).plusSeconds(40), list(), null);
    }

    private static ZonedDateTime at(String dateTime, ZoneId zone) {
        return LocalDateTime.parse(dateTime).atZone(zone);
    }
}
