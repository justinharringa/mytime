package com.harringa.mytime.testing;

import org.junit.rules.ExternalResource;

import java.time.ZoneId;
import java.util.TimeZone;

/**
 * Runs each test with the phone in one time zone, whatever the zone of the machine the tests
 * run on, and puts that machine's zone back afterwards. A test may move the phone to another
 * zone itself, with {@link #moveTo}.
 */
public class TimeZoneRule extends ExternalResource {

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

    /** As when the user travels, or sets the phone's time zone by hand. */
    public void moveTo(String zone) {
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(zone)));
    }
}
