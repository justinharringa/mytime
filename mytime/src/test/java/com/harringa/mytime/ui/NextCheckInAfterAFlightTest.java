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
import java.util.Random;
import java.util.stream.IntStream;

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

    // It is another day there, on either side of the date line, and they may have a new one there
    @Test
    public void whoFliesIntoAnotherDayIsStillCheckedIn() {
        final ZonedDateTime in = save("2026-01-06T11:00", LOS_ANGELES);
        final NextCheckIn east = now("2026-01-07T16:00", TOKYO);
        assertEquals(Action.CHECK_OUT, east.getAction());
        assertEquals(new Line.CheckedInSince(in), east.getLine());
        assertEquals(LocalDate.of(2026, 1, 6), east.getDay());
        assertEquals(new NextCheckIn.Other(new Line.CheckedInSince(in), Action.CHECK_IN, LocalDate.of(2026, 1, 7), List.of()),
                east.getOther());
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
        assertEquals(LocalDate.of(2026, 1, 5), west.getOther().getDay());
    }

    @Test
    public void aCheckInLongBeforeTheFlightWasForgotten() {
        save("2026-01-06T17:00", NEW_YORK);
        final ZonedDateTime tooLate = at("2026-01-07T09:01", NEW_YORK).withZoneSameInstant(TOKYO);
        final NextCheckIn next = NextCheckIn.of(NOW, tooLate, list(), null);
        assertEquals(Action.CHECK_IN, next.getAction());
        assertEquals(new Line.OpenSince(at("2026-01-06T17:00", NEW_YORK)), next.getLine());
        assertEquals(LocalDate.of(2026, 1, 6), next.getOther().getDay());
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
        assertFalse(open.isOver());
        assertTrue(open.getNeedsALook());

        save("2026-01-07T18:00", TOKYO);
        final Line.WouldBe line = set("2026-01-06T09:30", LOS_ANGELES, "2026-01-12T17:00", TOKYO);
        assertEquals(LocalDate.of(2026, 1, 7), line.getDay());
        assertTrue(line.isMissingATime());
        assertEquals(Duration.ofHours(2), line.getTotalNow());
        assertTrue(line.getNeedsALook());
    }

    // Checked in today, and it is about Monday
    @Test
    public void aTimeForADayBeforeSaysNothingOfToday() {
        save("2026-01-05T09:00", NEW_YORK);
        for (String time : List.of("2026-01-06T09:00", "2026-01-06T17:00", "2026-01-07T09:00", "2026-01-07T17:00", "2026-01-08T09:00")) {
            save(time, NEW_YORK);
        }
        final Line.WouldBe line = set("2026-01-05T17:00", NEW_YORK, "2026-01-08T10:00", NEW_YORK);
        assertEquals(LocalDate.of(2026, 1, 5), line.getDay());
        assertEquals(Duration.ofHours(8), line.getTotal());
        assertNull(line.getLeaves());
        assertFalse(line.getNeedsALook());
    }

    // The check-out after the flight is then the check-in of the next day, and that one's check-out
    @Test
    public void anEarlierCheckOutOfTheDayOfTheFlightHasBothTotals() {
        final ZoneId london = ZoneId.of("Europe/London");
        save("2026-01-06T09:00", LOS_ANGELES);
        save("2026-01-07T08:00", london);
        save("2026-01-07T13:00", london);
        final Line.WouldBe line = set("2026-01-07T06:00", london, "2026-01-08T12:00", london);
        assertEquals(LocalDate.of(2026, 1, 6), line.getDay());
        assertEquals(Duration.ofHours(13), line.getTotal());
        assertEquals(Duration.ofHours(15), line.getTotalNow());
        assertTrue(line.getNeedsALook());
    }

    @Test
    public void aTimeThatTakesTheNextDaysOnlyCheckInHasASignButNotOneThatWasMissing() {
        final ZoneId london = ZoneId.of("Europe/London");
        save("2026-01-06T09:00", LOS_ANGELES);
        save("2026-01-06T17:00", LOS_ANGELES);
        save("2026-01-07T08:00", london);
        final Line.WouldBe lunch = set("2026-01-06T12:00", LOS_ANGELES, "2026-01-08T12:00", london);
        assertEquals(Duration.ofHours(10), lunch.getTotal());
        assertTrue(lunch.getNeedsALook());

        // In at the airport, for the check-out after the flight
        final Line.WouldBe airport = set("2026-01-06T18:00", LOS_ANGELES, "2026-01-08T12:00", london);
        assertEquals(Duration.ofHours(8 + 6), airport.getTotal());
        assertFalse(airport.getNeedsALook());
    }

    // The user forgot to check in again before the flight, and is checked in on that day by it
    @Test
    public void aTimeThatTheDayOfTheFlightIsOpenWithIsNotMissingOne() {
        save("2026-01-06T08:00", LOS_ANGELES);
        save("2026-01-06T10:00", LOS_ANGELES);
        final Line.WouldBe line = set("2026-01-06T10:30", LOS_ANGELES, "2026-01-07T16:00", TOKYO);
        assertFalse(line.isMissingATime());
        assertEquals(Duration.ofMinutes(2 * 60 + 12 * 60 + 30), line.getTotal());
        assertFalse(line.getNeedsALook());
    }

    // What is said of a time must be what the list shows once it is saved. Any few days of someone who
    // travels, or who does not. As an older version of the app has saved them, or as this one does.
    @Test
    public void whatIsSaidOfATimeIsWhatComesOfIt() {
        final Random random = new Random(113);
        final List<ZoneId> anywhere = List.of(LOS_ANGELES, NEW_YORK, TOKYO, ZoneId.of("Europe/London"));
        for (int story = 0; story < 20_000; story++) {
            final List<ZoneId> zones = story % 4 == 0 ? List.of(NEW_YORK) : anywhere;
            saved.clear();
            final ZonedDateTime start = at("2026-03-06T00:00", NEW_YORK);
            for (int checkIn = random.nextInt(8); checkIn >= 0; checkIn--) {
                final ZonedDateTime one = start.plusMinutes(random.nextInt(5 * 24 * 60)).withZoneSameInstant(zones.get(random.nextInt(zones.size())));
                if (story % 3 == 0) {
                    add(one);
                } else {
                    saveAsTheButtonDoes(NextCheckIn.of(
                            new CheckInTime.Custom(one.toLocalDateTime(), false, true, one.getZone()), one, list(), null), random.nextBoolean());
                }
            }
            final ZonedDateTime now = start.plusMinutes(5 * 24 * 60).withZoneSameInstant(zones.get(random.nextInt(zones.size())));
            final ZonedDateTime moment = start.plusMinutes(random.nextInt(5 * 24 * 60))
                    .withZoneSameInstant(zones.get(random.nextInt(zones.size())));
            final CheckInTime time = new CheckInTime.Custom(moment.toLocalDateTime(), false, true, moment.getZone());
            final CheckInList before = list();
            final NextCheckIn next = NextCheckIn.of(time, now, before, null);
            if (!(next.getLine() instanceof Line.WouldBe line)) {
                continue;
            }
            final String told = saved + " and " + moment + " at " + now + ": " + line;

            final ListedCheckIn added = saveAsTheButtonDoes(next, false);

            final CheckInList after = list();
            final int row = IntStream.range(0, after.getDays().size()).filter(day -> after.getDays().get(day).contains(added)).findFirst().orElseThrow();
            final List<ListedCheckIn> day = after.getDays().get(row);
            assertEquals(told, day.indexOf(added) % 2 == 1, next.getAction() == Action.CHECK_OUT);
            final LocalDate open = after.openDay(now);
            final LocalDate said = line.getDay();
            assertEquals(told, line.isAnotherDay(), !said.equals(after.getDates().get(row)));
            final int size = after.ofDay(said).size();
            assertEquals(told, line.isMissingATime(), size % 2 == 1 && said.isBefore(now.toLocalDate()) && !said.equals(open));
            // Today can have an open one that is not the last, before a flight into the day before: it has no end
            if (!line.isMissingATime() && line.getTotal() != null && (size % 2 == 0 || said.equals(open))) {
                final List<ZonedDateTime> times = new ArrayList<>();
                after.ofDay(said).forEach(checkIn -> times.add(checkIn.getMoment()));
                if (times.size() % 2 == 1) {
                    times.add(now);
                }
                Duration total = Duration.ZERO;
                for (int i = 0; i < times.size(); i += 2) {
                    total = total.plus(Duration.between(times.get(i), times.get(i + 1)));
                }
                assertEquals(told, total, line.getTotal());
            }
            // No day that is over has less by it, or is gone with others after the time, without a sign
            for (LocalDate over : before.getDates()) {
                if (over.isBefore(now.toLocalDate()) && !over.equals(open) && before.ofDay(over).size() % 2 == 0
                        && (after.ofDay(over).size() % 2 == 1 || total(after.ofDay(over)).compareTo(total(before.ofDay(over))) < 0)) {
                    assertTrue(over + " of " + told, line.getNeedsALook());
                }
            }
            // A later check-in turns around whether the user is checked in
            final boolean isLast = saved.stream().allMatch(checkIn -> !checkIn.getMoment().isAfter(moment));
            if (!isLast && (before.openDay(now) == null) != (open == null)) {
                assertEquals(told, open == null, line.getLeaves() instanceof Line.CheckedOutAt);
                assertEquals(told, open != null, line.getLeaves() instanceof Line.CheckedInSince);
                assertTrue(told, line.getNeedsALook());
            } else {
                assertNull(told, line.getLeaves());
            }
        }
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
        // And one on the day of landing is where that was, though the list has it with the day before
        assertEquals(TOKYO, list().zoneOf(LocalDate.of(2026, 1, 7), LOS_ANGELES));

        // But not one that landed on a date that has its own, before the flight
        saved.clear();
        save("2026-01-06T09:00", TOKYO);
        save("2026-01-07T00:30", TOKYO);
        save("2026-01-06T18:00", LOS_ANGELES);
        assertEquals(TOKYO, list().zoneOf(LocalDate.of(2026, 1, 6), LOS_ANGELES));
    }

    @Test
    public void aDayWithoutCheckInsIsWhereTheOnesAroundItWereIfThatIsOnePlace() {
        save("2026-01-05T09:00", LOS_ANGELES);
        save("2026-01-05T17:00", LOS_ANGELES);
        save("2026-01-07T09:00", TOKYO);
        save("2026-01-07T18:00", TOKYO);
        save("2026-01-09T09:00", ZoneId.of("Asia/Seoul"));
        save("2026-01-09T18:00", TOKYO);
        final CheckInList list = list();
        assertEquals(TOKYO, list.zoneOf(LocalDate.of(2026, 1, 8), LOS_ANGELES));
        assertNull(list.zoneOf(LocalDate.of(2026, 1, 8), TOKYO));
        // It can have been on either side of the flight, or of the trip
        assertNull(list.zoneOf(LocalDate.of(2026, 1, 6), NEW_YORK));
        assertNull(list.zoneOf(LocalDate.of(2026, 1, 4), NEW_YORK));
        assertNull(list.zoneOf(LocalDate.of(2026, 1, 10), NEW_YORK));
    }

    private static Duration total(List<ListedCheckIn> day) {
        Duration total = Duration.ZERO;
        for (int i = 0; i < day.size(); i += 2) {
            total = total.plus(Duration.between(day.get(i).getMoment(), day.get(i + 1).getMoment()));
        }
        return total;
    }

    private ZonedDateTime save(String dateTime, ZoneId zone) {
        final ZonedDateTime moment = at(dateTime, zone);
        add(moment);
        return moment;
    }

    private ListedCheckIn saveAsTheButtonDoes(NextCheckIn next, boolean instead) {
        if (!next.getCanBeSaved()) {
            return null;
        }
        final LocalDate day = instead && next.getOther() != null ? next.getOther().getDay() : next.getDay();
        if (day != null) {
            final List<Long> withThese = instead && next.getOther() != null ? next.getOther().getWithThese() : next.getWithThese();
            saved.replaceAll(one -> withThese.contains(one.getId()) && one.getDay() == null
                    ? new ListedCheckIn(one.getId(), one.getMoment(), day) : one);
        }
        final ListedCheckIn checkIn = new ListedCheckIn(saved.size() + 1, next.getMoment(), day);
        saved.add(checkIn);
        return checkIn;
    }

    private ListedCheckIn add(ZonedDateTime moment) {
        final ListedCheckIn checkIn = new ListedCheckIn(saved.size() + 1, moment);
        saved.add(checkIn);
        return checkIn;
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
