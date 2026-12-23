package com.harringa.mytime.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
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
        Map<LocalDate, List<LocalDateTime>> byDate = new LinkedHashMap<>();
        byDate.put(DAY, Arrays.asList(DAY.atTime(9, 0), DAY.atTime(17, 0)));
        byDate.put(DAY.plusDays(1), Arrays.asList(DAY.plusDays(1).atTime(9, 0), DAY.plusDays(1).atTime(17, 0)));

        List<List<LocalDateTime>> rows = new CheckInList(byDate).getDays();

        assertEquals(2, rows.size());
        assertEquals(Arrays.asList(DAY.atTime(9, 0), DAY.atTime(17, 0)), rows.get(0));
        assertEquals(Arrays.asList(DAY.plusDays(1).atTime(9, 0), DAY.plusDays(1).atTime(17, 0)), rows.get(1));
    }

    @Test
    public void rowsFollowTheOrderOfTheMap() {
        Map<LocalDate, List<LocalDateTime>> byDate = new LinkedHashMap<>();
        byDate.put(DAY.plusDays(1), Collections.singletonList(DAY.plusDays(1).atTime(9, 0)));
        byDate.put(DAY, Collections.singletonList(DAY.atTime(9, 0)));

        List<List<LocalDateTime>> rows = new CheckInList(byDate).getDays();

        assertEquals(Collections.singletonList(DAY.plusDays(1).atTime(9, 0)), rows.get(0));
        assertEquals(Collections.singletonList(DAY.atTime(9, 0)), rows.get(1));
    }

    @Test
    public void dayWithoutCheckInsGetsNoRow() {
        Map<LocalDate, List<LocalDateTime>> byDate = new LinkedHashMap<>();
        byDate.put(DAY, Collections.emptyList());
        byDate.put(DAY.plusDays(1), Collections.singletonList(DAY.plusDays(1).atTime(9, 0)));

        List<List<LocalDateTime>> rows = new CheckInList(byDate).getDays();

        assertEquals(Collections.singletonList(Collections.singletonList(DAY.plusDays(1).atTime(9, 0))), rows);
    }

    // The database gives the newest first
    @Test
    public void eachRowHasItsCheckInsEarliestFirst() {
        Map<LocalDate, List<LocalDateTime>> byDate = new LinkedHashMap<>();
        byDate.put(DAY, Arrays.asList(DAY.atTime(17, 30), DAY.atTime(9, 0), DAY.atTime(12, 0)));

        List<List<LocalDateTime>> rows = new CheckInList(byDate).getDays();

        assertEquals(Arrays.asList(DAY.atTime(9, 0), DAY.atTime(12, 0), DAY.atTime(17, 30)), rows.get(0));
    }
}
