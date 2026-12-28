package com.harringa.mytime.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Which days of the list have the name of a time zone above them. The phone is in ET. */
public class ZoneHeadingsTest {

    @Test
    public void whoStaysInOneZoneHasNone() {
        assertHeadings("- - -", "here here here");
    }

    @Test
    public void theDaysOfATripHaveOneAndSoDoTheOnesBeforeIt() {
        assertHeadings("- +PT PT +ET ET", "here PT PT here here");
    }

    @Test
    public void afterAMoveOneIsEnoughForAllThatWasBefore() {
        assertHeadings("+PT PT PT", "PT PT PT");
    }

    @Test
    public void eachZoneHasItsOwn() {
        assertHeadings("+PT +JT +PT", "PT JT PT");
    }

    // The day of a flight names the zones itself. The heading of the days above it would be wrong there,
    // so it ends, and the days below have it again.
    @Test
    public void aDayWithSeveralZonesHasNoneAndEndsTheOneAboveIt() {
        assertHeadings("- +PT - +PT", "several PT several PT");
        assertHeadings("+PT - +ET ET", "PT several here here");
        assertHeadings("+PT +ET - - +PT", "PT here several here PT");
        assertHeadings("- - -", "here several here");
    }

    @Test
    public void aRowThatIsNotThereHasNone() {
        assertNull(new ZoneHeadings(List.of(), "ET").of(0));
        assertNull(new ZoneHeadings(List.of(), "ET").above(0));
    }

    /** @param expected for each row the heading it is under, with a + where that stands right above it */
    private static void assertHeadings(String expected, String rows) {
        final List<ZoneOfDay> zones = new ArrayList<>();
        for (String row : rows.split(" ")) {
            zones.add(row.equals("here") ? ZoneOfDay.Here.INSTANCE
                    : row.equals("several") ? ZoneOfDay.Several.INSTANCE : new ZoneOfDay.Elsewhere(row));
        }
        final ZoneHeadings headings = new ZoneHeadings(zones, "ET");
        final List<String> found = new ArrayList<>();
        for (int row = 0; row < zones.size(); row++) {
            final String heading = headings.of(row);
            found.add((headings.above(row) == null ? "" : "+") + (heading == null ? "-" : heading));
        }
        assertEquals(expected, String.join(" ", found));
    }
}
