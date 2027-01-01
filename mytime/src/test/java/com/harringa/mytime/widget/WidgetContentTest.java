package com.harringa.mytime.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.harringa.mytime.CheckInDaysKt;
import com.harringa.mytime.math.TimeCalculator;
import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.ui.CheckInList;
import com.harringa.mytime.ui.DayWithOneMore;
import com.harringa.mytime.ui.NextCheckIn;
import com.harringa.mytime.view.CheckInsByDayKt;
import com.harringa.mytime.view.ListedCheckIn;

import org.junit.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** What the widget is to show, and that it is looked at again before that is another thing. */
public class WidgetContentTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");

    // Three days with any check-ins, by the minute: also nights in which the clocks change, flights, times that are set for later,
    // and two in minutes that follow each other. Whatever is shown stays right until the next look.
    @Test
    public void nothingChangesBeforeTheNextLook() {
        for (int seed = 0; seed < 60; seed++) {
            final Random random = new Random(seed);
            final LocalDate day = random.nextInt(4) == 0 ? LocalDate.of(2026, 3, 7)
                    : random.nextInt(4) == 0 ? LocalDate.of(2026, 10, 31) : LocalDate.of(2026, 1, 5);
            final ZonedDateTime start = day.atStartOfDay(NEW_YORK);
            final CheckInList checkIns = someCheckIns(random, start);
            final ZonedDateTime end = start.plusDays(3);
            WidgetLook look = null;
            for (ZonedDateTime now = start; now.isBefore(end); now = now.plusMinutes(1)) {
                final WidgetLook then = WidgetContentKt.lookAt(1, null, List.of(), checkIns, null, now);
                if (look == null || !now.toInstant().isBefore(look.getUntil())) {
                    look = then;
                    assertTrue("looks for nothing", look.getUntil().isAfter(now.toInstant()));
                }
                assertEquals("seed " + seed + " at " + now, look.getContent(), then.getContent());
                assertSaysWhatItDoes("seed " + seed + " at " + now, then, checkIns, now);
            }
        }
    }

    // The same as the big button in the app, or nothing
    private static void assertSaysWhatItDoes(String when, WidgetLook look, CheckInList checkIns, ZonedDateTime now) {
        final WidgetContent content = look.getContent();
        final DayWithOneMore with = checkIns.dayWith(now, null);
        switch (content.getButton()) {
            case CHECK_IN:
                assertTrue(when, !with.isCheckOut());
                break;
            case CHECK_OUT:
                assertTrue(when, with.isCheckOut());
                break;
            default:
                return;
        }
        assertEquals(when, now, look.getNext().getMoment());
        final WidgetContent.Total total = content.getTotal();
        if (total instanceof WidgetContent.Total.Running) {
            final WidgetContent.Total.Running running = (WidgetContent.Total.Running) total;
            final List<ZonedDateTime> times = new ArrayList<>();
            for (ListedCheckIn checkIn : checkIns.ofDay(running.getDay())) {
                times.add(checkIn.getMoment());
            }
            assertEquals(when, CheckInDaysKt.totalUntil(now.toInstant(), times), running.at(now.toInstant()));
            assertTrue(when, running.at(now.toInstant()).compareTo(Duration.ofDays(1)) < 0);
        } else if (total != null && !checkIns.ofDay(total.getDay()).isEmpty()) {
            final List<ZonedDateTime> times = new ArrayList<>();
            for (ListedCheckIn checkIn : checkIns.ofDay(total.getDay())) {
                times.add(checkIn.getMoment());
            }
            assertEquals(when, TimeCalculator.totalTime(times), ((WidgetContent.Total.Fixed) total).getWorked());
        }
    }

    private static CheckInList someCheckIns(Random random, ZonedDateTime start) {
        final List<ListedCheckIn> checkIns = new ArrayList<>();
        final int count = random.nextInt(8);
        ZonedDateTime time = start.minusHours(6);
        for (int i = 0; i < count; i++) {
            final int[] steps = {1, 2, 1 + random.nextInt(60), 60 + random.nextInt(8 * 60), 180, 14 * 60, random.nextInt(30 * 60) + 1};
            time = time.plusMinutes(steps[random.nextInt(steps.length)]);
            // Older versions saved seconds as well
            final ZonedDateTime saved = time.plusSeconds(random.nextInt(5) == 0 ? 37 : 0);
            checkIns.add(new ListedCheckIn(i + 1, random.nextInt(8) == 0 ? saved.withZoneSameInstant(TOKYO) : saved));
        }
        return new CheckInList(CheckInsByDayKt.byDay(checkIns));
    }

    @Test
    public void theKeyIsAnotherOneForAnythingThatIsShown() {
        final WidgetContent content = WidgetViewsTest.states().get("in");
        assertEquals(content.getKey(), WidgetViewsTest.states().get("in").getKey());
        final List<String> keys = new ArrayList<>();
        for (WidgetContent state : WidgetViewsTest.states().values()) {
            keys.add(state.getKey());
        }
        assertEquals(keys.size(), keys.stream().distinct().count());
        assertNotEquals(content.getKey(), new WidgetContent(content.getButton(), 2L, null, content.getSays(), content.getTotal(),
                content.getToday(), content.getZone()).getKey());
        // Android logs it
        assertTrue(content.getKey(), content.getKey().matches("[0-9a-f]{24}"));
    }

    @Test
    public void whatItHasDoneIsOnItForAMinute() {
        final ZonedDateTime now = LocalDateTime.parse("2026-01-05T08:30:20").atZone(NEW_YORK);
        final ZonedDateTime minute = now.withSecond(0);
        final CheckInList checkIns = new CheckInList(CheckInsByDayKt.byDay(List.of(new ListedCheckIn(1, minute))));
        final Notice notice = new Notice.Saved(now.toInstant(), "", 1, minute.toInstant(), true, List.of());
        final WidgetLook look = WidgetContentKt.lookAt(TimeList.FIRST, null, List.of(), checkIns, notice, now.plusSeconds(59));
        assertEquals(WidgetContent.Button.UNDO, look.getContent().getButton());
        assertEquals(now.plusMinutes(1).toInstant(), look.getUntil());
        assertEquals(WidgetContent.Button.CHECK_OUT,
                WidgetContentKt.lookAt(TimeList.FIRST, null, List.of(), checkIns, notice, now.plusMinutes(1)).getContent().getButton());
        // Nor if the clock has been set back since
        final Instant before = now.toInstant().minusSeconds(1);
        assertTrue(!notice.isShownAt(before) && !notice.isInTimeAt(before));
        assertEquals(NextCheckIn.Action.CHECK_OUT,
                WidgetContentKt.lookAt(TimeList.FIRST, null, List.of(), checkIns, notice, now.plusMinutes(1)).getNext().getAction());
    }
}
