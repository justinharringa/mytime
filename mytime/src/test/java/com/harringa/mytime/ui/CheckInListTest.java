package com.harringa.mytime.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.harringa.mytime.view.ListedCheckIn;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Which rows the list has. */
public class CheckInListTest {

    private static final LocalDate DAY = LocalDate.of(2026, 1, 5);

    @Test
    public void hasOneRowPerDate() {
        final ListedCheckIn in = listed(1, DAY.atTime(9, 0));
        final ListedCheckIn out = listed(2, DAY.atTime(17, 0));
        final ListedCheckIn nextIn = listed(3, DAY.plusDays(1).atTime(9, 0));
        final ListedCheckIn nextOut = listed(4, DAY.plusDays(1).atTime(17, 0));
        Map<LocalDate, List<ListedCheckIn>> byDate = new LinkedHashMap<>();
        byDate.put(DAY, Arrays.asList(in, out));
        byDate.put(DAY.plusDays(1), Arrays.asList(nextIn, nextOut));

        final CheckInList list = new CheckInList(byDate);

        assertEquals(List.of(List.of(in, out), List.of(nextIn, nextOut)), list.getDays());
        assertEquals(List.of(DAY, DAY.plusDays(1)), list.getDates());
    }

    @Test
    public void rowsFollowTheOrderOfTheMap() {
        final ListedCheckIn later = listed(1, DAY.plusDays(1).atTime(9, 0));
        final ListedCheckIn earlier = listed(2, DAY.atTime(9, 0));
        Map<LocalDate, List<ListedCheckIn>> byDate = new LinkedHashMap<>();
        byDate.put(DAY.plusDays(1), Collections.singletonList(later));
        byDate.put(DAY, Collections.singletonList(earlier));

        final CheckInList list = new CheckInList(byDate);

        assertEquals(List.of(List.of(later), List.of(earlier)), list.getDays());
        assertEquals(List.of(DAY.plusDays(1), DAY), list.getDates());
    }

    @Test
    public void dayWithoutCheckInsGetsNoRow() {
        final ListedCheckIn only = listed(1, DAY.plusDays(1).atTime(9, 0));
        Map<LocalDate, List<ListedCheckIn>> byDate = new LinkedHashMap<>();
        byDate.put(DAY, Collections.emptyList());
        byDate.put(DAY.plusDays(1), Collections.singletonList(only));

        final CheckInList list = new CheckInList(byDate);

        assertEquals(List.of(List.of(only)), list.getDays());
        // Each row's day is the day of its check-ins
        assertEquals(List.of(DAY.plusDays(1)), list.getDates());
    }

    // The database gives the newest first. Each is still the row of the database it was.
    @Test
    public void eachRowHasItsCheckInsEarliestFirst() {
        final ListedCheckIn evening = listed(1, DAY.atTime(17, 30));
        final ListedCheckIn morning = listed(2, DAY.atTime(9, 0));
        final ListedCheckIn noon = listed(3, DAY.atTime(12, 0));
        Map<LocalDate, List<ListedCheckIn>> byDate = new LinkedHashMap<>();
        byDate.put(DAY, Arrays.asList(evening, morning, noon));

        assertEquals(List.of(List.of(morning, noon, evening)), new CheckInList(byDate).getDays());
    }

    // Two saved at the same moment are told apart by their rows alone: they keep one order,
    // the order they were saved in, or "the second 09:00" would not be the same one twice
    @Test
    public void checkInsAtTheSameTimeAreListedInTheOrderTheyWereSaved() {
        final ListedCheckIn first = listed(3, DAY.atTime(9, 0));
        final ListedCheckIn second = listed(7, DAY.atTime(9, 0));
        final ListedCheckIn earlier = listed(9, DAY.atTime(8, 0));
        Map<LocalDate, List<ListedCheckIn>> byDate = new LinkedHashMap<>();
        byDate.put(DAY, Arrays.asList(second, earlier, first));

        assertEquals(List.of(List.of(earlier, first, second)), new CheckInList(byDate).getDays());
    }

    // Only the list that is read after a delete says so
    @Test
    public void aListGoesToItsStartUnlessItIsToldToKeepItsPlace() {
        Map<LocalDate, List<ListedCheckIn>> byDate = new LinkedHashMap<>();
        byDate.put(DAY, Collections.singletonList(listed(1, DAY.atTime(9, 0))));

        assertFalse(new CheckInList(byDate).getKeepsItsPlace());
        assertTrue(new CheckInList(byDate, true).getKeepsItsPlace());
        assertNull(new CheckInList(byDate).getShowing());
    }

    private static ListedCheckIn listed(long id, LocalDateTime time) {
        return new ListedCheckIn(id, time.atZone(ZoneOffset.UTC));
    }
}
