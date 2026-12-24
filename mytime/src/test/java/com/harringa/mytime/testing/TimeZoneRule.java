package com.harringa.mytime.testing;

import static org.junit.Assert.assertEquals;

import org.junit.rules.ExternalResource;

import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

/**
 * Runs each test with the phone in one time zone, whatever the zone of the machine the tests
 * run on, and puts that machine's zone back afterwards. A test may move the phone to another
 * zone itself, with {@link #moveTo}.
 */
public class TimeZoneRule extends ExternalResource {

    private static final int HALF_A_DAY = 12 * 60 * 60;

    private final String zone;
    private TimeZone original;

    public TimeZoneRule(String zone) {
        this.zone = zone;
    }

    @Override
    protected void before() {
        original = TimeZone.getDefault();
        moveTo(zone);
    }

    @Override
    protected void after() {
        TimeZone.setDefault(original);
    }

    /**
     * Sets the clock of the phone to {@code time}, a few seconds past it, in a zone where it is
     * that time now. The tests cannot set the clock itself.
     */
    public void moveToWhereItIs(LocalTime time) {
        final int ahead = time.toSecondOfDay() + 5 - LocalTime.now(ZoneOffset.UTC).toSecondOfDay();
        setOffset(Math.floorMod(ahead + HALF_A_DAY, 2 * HALF_A_DAY) - HALF_A_DAY);
    }

    /** Sets the clock forward from {@link #moveToWhereItIs}, over midnight if it comes to that. */
    public void letPassOnTheClock(Duration time) {
        setOffset(Math.toIntExact(TimeZone.getDefault().getRawOffset() / 1_000 + time.getSeconds()));
    }

    private static void setOffset(int seconds) {
        // TimeZone.getTimeZone() knows no offsets with seconds
        TimeZone.setDefault(new SimpleTimeZone(
                seconds * 1_000, ZoneId.ofOffset("GMT", ZoneOffset.ofTotalSeconds(seconds)).getId()));
        assertEquals(ZoneOffset.ofTotalSeconds(seconds), OffsetDateTime.now().getOffset());
    }

    /** As when the user travels, or sets the phone's time zone by hand. */
    public void moveTo(String zone) {
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(zone)));
    }
}
