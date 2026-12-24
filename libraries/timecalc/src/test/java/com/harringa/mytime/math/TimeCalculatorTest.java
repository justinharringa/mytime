package com.harringa.mytime.math;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;

import org.junit.BeforeClass;
import org.junit.Test;

import static org.hamcrest.core.Is.is;
import static org.hamcrest.core.IsEqual.equalTo;
import static org.hamcrest.MatcherAssert.assertThat;

public class TimeCalculatorTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2024-01-15T12:00:00Z"), ZoneId.systemDefault());
    private static final ZonedDateTime NOW = ZonedDateTime.now(FIXED_CLOCK);
    public static final Duration FIVE_MINUTES = Duration.ofMinutes(5);

    private static final ZonedDateTime FIVE_MINUTES_AGO = NOW.minus(FIVE_MINUTES);
    private static final ZonedDateTime THREE_MINUTES_AGO = NOW.minus(Duration.ofMinutes(3));
    private static final ZonedDateTime TWO_MINUTES_AGO = NOW.minus(Duration.ofMinutes(2));
    private static final ZonedDateTime ONE_MINUTE_AGO = NOW.minus(Duration.ofMinutes(1));
    public static final ZonedDateTime FOUR_HOURS_AGO = NOW.minus(Duration.ofHours(4));
    public static final ZonedDateTime THREE_HOURS_ONE_MINUTE_AGO = NOW.minus(Duration.ofHours(3))
            .minus(Duration.ofMinutes(1));
    public static final ZonedDateTime TWO_HOURS_AGO = NOW.minus(Duration.ofHours(2));
    public static final ZonedDateTime ONE_HOUR_ONE_MINUTE_AGO = NOW.minus(Duration.ofHours(1))
            .minus(Duration.ofMinutes(1));

    @BeforeClass
    public static void setUp() throws Exception {
        TimeCalculator.setClock(FIXED_CLOCK);
    }

    @Test
    public void whenTwoInstances5And3MinutesAgoThen2Minutes() throws Exception {
        final List<ZonedDateTime> dateTimes = Arrays.asList(FIVE_MINUTES_AGO, THREE_MINUTES_AGO);
        assertThat(TimeCalculator.totalTime(dateTimes).toMinutes(),
                is(equalTo(2L)));

    }

    @Test
    public void when5And3And2And1MinutesAgoThen3Minutes() throws Exception {
        final List<ZonedDateTime> dateTimes = Arrays.asList(FIVE_MINUTES_AGO, THREE_MINUTES_AGO, TWO_MINUTES_AGO, ONE_MINUTE_AGO);
        assertThat(TimeCalculator.totalTime(dateTimes).toMinutes(),
                is(3L));

    }

    @Test
    public void whenOnlyOneInstantFrom5MinutesAgoSentThenYield5Minutes() {
        final List<ZonedDateTime> dateTimes = Arrays.asList(FIVE_MINUTES_AGO);
        assertThat(TimeCalculator.totalTime(dateTimes).toMinutes(),
                is(equalTo(5L)));

    }

    @Test
    public void whenOnlyOneInstantThenItCountsFromTheStartOfItsMinute() {
        final List<ZonedDateTime> dateTimes = Arrays.asList(FIVE_MINUTES_AGO.minusSeconds(30));
        assertThat(TimeCalculator.totalTime(dateTimes),
                is(equalTo(Duration.ofMinutes(6))));
    }

    @Test
    public void whenOnlyOneInstantFor5MinutesFromNowThenYield0Minutes() {
        final List<ZonedDateTime> dateTimes = Arrays.asList(NOW.plus(FIVE_MINUTES));
        assertThat(TimeCalculator.totalTime(dateTimes).toMinutes(),
                is(equalTo(0L)));
    }

    @Test
    public void whenOnlyOneInstantFrom2DaysAgoThenYield0Minutes() {
        final List<ZonedDateTime> dateTimes = Arrays.asList(NOW.minus(Duration.ofDays(2)));
        assertThat(TimeCalculator.totalTime(dateTimes).toMinutes(),
                is(equalTo(0L)));
    }

    @Test
    public void testPeriodWith2IntervalsOf59MinutesShouldReturn58Minutes() throws Exception {
        final List<ZonedDateTime> dateTimes =
                Arrays.asList(FOUR_HOURS_AGO,
                        THREE_HOURS_ONE_MINUTE_AGO,
                        TWO_HOURS_AGO,
                        ONE_HOUR_ONE_MINUTE_AGO);
        final Duration totalTime = TimeCalculator.totalTime(dateTimes);
        final long totalMinutes = totalTime.toMinutes();
        final long minutesPart = totalMinutes % 60;
        assertThat(minutesPart, is(equalTo(58L)));
    }

    @Test
    public void testPeriodWith2IntervalsOf59MinutesShouldReturn1Hour() throws Exception {
        final List<ZonedDateTime> dateTimes =
                Arrays.asList(FOUR_HOURS_AGO,
                        THREE_HOURS_ONE_MINUTE_AGO,
                        TWO_HOURS_AGO,
                        ONE_HOUR_ONE_MINUTE_AGO);
        assertThat(TimeCalculator.totalTime(dateTimes).toHours(), is(equalTo(1L)));
    }

    @Test
    public void testRoundFloorMillisOfReturnsProperMinute() throws Exception {
        final ZonedDateTime almost2Minutes = ZonedDateTime.of(2020, 1, 1, 0, 1, 59, 999999999, ZoneOffset.UTC);
        final ZonedDateTime oneMinuteMillis = ZonedDateTime.of(2020, 1, 1, 0, 1, 0, 0, ZoneOffset.UTC);
        assertThat(TimeCalculator.roundFloorOfMinute(almost2Minutes),
                is(equalTo(oneMinuteMillis)));

    }

    // From 01:59 back to 01:00 at one, and from 01:59 on to 03:00 at the other
    @Test
    public void onADayThatTheClocksChangeTheTotalIsTheTimeThatPassed() {
        final ZoneId newYork = ZoneId.of("America/New_York");
        final ZonedDateTime autumn = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, newYork);
        assertThat(TimeCalculator.totalTime(Arrays.asList(autumn, autumn.withHour(9))),
                is(equalTo(Duration.ofHours(10))));
        final ZonedDateTime spring = ZonedDateTime.of(2026, 3, 8, 0, 30, 0, 0, newYork);
        assertThat(TimeCalculator.totalTime(Arrays.asList(spring, spring.withHour(9))),
                is(equalTo(Duration.ofHours(8))));
    }

    // The clock was made in one place, and the phone is in another since
    @Test
    public void whatIsTodayGoesByTheZoneOfTheCheckIn() {
        final ZonedDateTime tomorrowThere = FIXED_CLOCK.instant().minus(FIVE_MINUTES).atZone(ZoneId.of("Pacific/Kiritimati"));
        assertThat(TimeCalculator.totalTime(Arrays.asList(tomorrowThere)), is(equalTo(FIVE_MINUTES)));
    }
}
