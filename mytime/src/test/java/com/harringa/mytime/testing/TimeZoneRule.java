package com.harringa.mytime.testing;

import static org.junit.Assert.assertEquals;

import org.junit.rules.ExternalResource;
import org.robolectric.util.ReflectionHelpers;

import androidx.test.core.app.ApplicationProvider;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.Date;
import java.util.List;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

/**
 * Runs each test with the phone in one time zone, whatever the zone of the machine the tests
 * run on, and puts that machine's zone back afterwards. A test may move the phone to another
 * zone itself, with {@link #moveTo}.
 */
public class TimeZoneRule extends ExternalResource {

    private static final int AN_HOUR = 60 * 60;
    private static final int HALF_A_DAY = 12 * AN_HOUR;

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

    /**
     * Sets the clock forward from {@link #moveToWhereItIs}, over midnight if it comes to that. What
     * is already saved goes forward with it, unless {@link Databases#makeOlder} puts it back. The user
     * has not travelled, so it is no longer known to be from another time zone.
     * By 6 hours at most: no zone is more than 18 ahead, and that one can be 12 already.
     */
    public void letPassOnTheClock(Duration time) {
        Databases.forgetTheZones(ApplicationProvider.getApplicationContext());
        setOffset(Math.toIntExact(TimeZone.getDefault().getRawOffset() / 1_000 + time.getSeconds()));
    }

    /**
     * Sets the clock to {@code time}, as {@link #moveToWhereItIs}, on a day that the clocks go
     * back or forward by an hour at 02:00.
     *
     * @param forward whether they go to 03:00 then, and not back to 01:00
     * @param changed whether that has been, for a time that the clock shows twice
     */
    public void moveToWhereTheClocksChange(LocalTime time, boolean forward, boolean changed) {
        moveToWhereItIs(time);
        final LocalDate today = LocalDate.now();
        final int now = OffsetDateTime.now().getOffset().getTotalSeconds();
        final int change = forward ? AN_HOUR : -AN_HOUR;
        final ZoneOffset before = ZoneOffset.ofTotalSeconds(changed ? now - change : now);
        final ZoneOffset after = ZoneOffset.ofTotalSeconds(before.getTotalSeconds() + change);
        TimeZone.setDefault(new ZoneWithAChange(ZoneRules.of(before, before, List.of(),
                List.of(ZoneOffsetTransition.of(today.atTime(2, 0), before, after)), List.of())));
        assertEquals(ZoneOffset.ofTotalSeconds(now), OffsetDateTime.now().getOffset());
        assertEquals(time, LocalTime.now().truncatedTo(ChronoUnit.MINUTES));
    }

    /** Java makes a zone only from the ones it knows, unless it is asked behind its back. */
    private static final class ZoneWithAChange extends TimeZone {

        private final transient ZoneRules rules;
        private final transient ZoneId zoneId;

        ZoneWithAChange(ZoneRules rules) {
            this.rules = rules;
            setID("Test/ClocksChangeToday");
            zoneId = (ZoneId) ReflectionHelpers.callConstructor(
                    (Class<?>) ZoneId.of("Europe/Amsterdam").getClass(),
                    ReflectionHelpers.ClassParameter.from(String.class, getID()),
                    ReflectionHelpers.ClassParameter.from(ZoneRules.class, rules));
        }

        @Override
        public ZoneId toZoneId() {
            return zoneId;
        }

        @Override
        public int getOffset(long date) {
            return rules.getOffset(Instant.ofEpochMilli(date)).getTotalSeconds() * 1_000;
        }

        @Override
        public int getOffset(int era, int year, int month, int day, int dayOfWeek, int milliseconds) {
            return rules.getOffset(LocalDate.of(year, month + 1, day).atStartOfDay()
                    .plusNanos(milliseconds * 1_000_000L)).getTotalSeconds() * 1_000;
        }

        @Override
        public int getRawOffset() {
            return rules.getStandardOffset(Instant.EPOCH).getTotalSeconds() * 1_000;
        }

        @Override
        public void setRawOffset(int offsetMillis) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean useDaylightTime() {
            return true;
        }

        @Override
        public boolean inDaylightTime(Date date) {
            return getOffset(date.getTime()) != getRawOffset();
        }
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
