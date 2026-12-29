package com.harringa.mytime.reminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.CheckInDaysKt;
import com.harringa.mytime.MyTimeMainActivity;
import com.harringa.mytime.Preferences;
import com.harringa.mytime.Reminder;
import com.harringa.mytime.repository.ChangedCheckIns;
import com.harringa.mytime.repository.CheckIn;
import com.harringa.mytime.repository.CheckInChanges;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.NewCheckIn;
import com.harringa.mytime.repository.SavedCheckIn;
import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.Phone;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.ui.CheckInList;
import com.harringa.mytime.ui.DayWithOneMore;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import kotlin.Unit;
import kotlin.jvm.functions.Function0;

/** When the reminder comes, what it says, and when there is none. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class RemindersTest {

    private static final long WORK = TimeList.FIRST;
    private static final String AT_FIVE = "You reach 8 hours at 5:00 PM";

    @Rule
    public final TimeZoneRule zone = new TimeZoneRule("America/New_York");

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Phone phone = new Phone();

    private final Application application = ApplicationProvider.getApplicationContext();
    private final Preferences preferences = new Preferences(application);
    private CheckInContentProvider provider;
    private Notification shownNow;
    private long shownAt;

    @Before
    public void openTheDatabase() {
        phone.setClock("2026-01-05T08:00");
        provider = CheckInContentProvider.getInstance(application);
        shadowOf(phone.notificationManager()).setNotificationsEnabled(true);
    }

    // ---- When it comes, and how late ----

    @Test
    public void itComesAQuarterOfAnHourBeforeTheTargetAndSaysWhenThatIs() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");

        phone.waitUntil("2026-01-05T16:44");
        assertShown();
        phone.waitUntil("2026-01-05T16:45");
        assertShown(AT_FIVE);
        final Notification reminder = phone.notification();
        assertEquals("At 5:00 PM, if you stay checked in. This is your daily target.",
                text(reminder));
        assertEquals(phone.now().toInstant().toEpochMilli(), reminder.when);

        phone.waitUntil("2026-01-05T16:59");
        assertShown(AT_FIVE);
        phone.waitUntil("2026-01-05T17:00");
        assertShown("You reached 8 hours at 5:00 PM");
        final Notification reached = phone.notification();
        assertEquals("At 5:00 PM, and you are still checked in. This is your daily target.",
                text(reached));
        // The same one, without another sound
        assertEquals(reminder.when, reached.when);
        assertTrue((reached.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0);
        // It goes at midnight, when the app no longer has them as checked in. Android's own timeout does not find one
        // that is to come back later.
        assertNotNull(phone.alarm());
        phone.waitUntil("2026-01-06T01:00");
        assertShown();
        assertNull(phone.alarm());
    }

    // Android can be late with each of its alarms
    @Test
    public void itIsAQuarterOfAnHourLateAtMost() {
        phone.isAsLateAsItMayBe();
        remind(WORK, 30);
        for (int minutes = 0; minutes < 60; minutes += 7) {
            final LocalDateTime in = LocalDate.of(2026, 1, 5).plusDays(minutes).atTime(9, minutes);
            tapAt(in);
            final ZonedDateTime due = in.plusHours(7).plusMinutes(30).atZone(ZoneId.systemDefault());
            phone.waitUntil(due.minusMinutes(1));
            assertShown();
            phone.waitUntil(due.plusMinutes(14));
            assertEquals(1, phone.shown().size());
            assertTrue(phone.shown().get(0), phone.shown().get(0).startsWith("You reach 8 hours at "));
            phone.waitUntil(due.plusMinutes(45));
            assertTrue(phone.shown().get(0), phone.shown().get(0).startsWith("You reached 8 hours at "));
            tapAt(due.plusMinutes(50).toLocalDateTime());
        }
        // A handful in a day, not one every few minutes
        assertTrue("" + phone.alarmsSoFar(), phone.alarmsSoFar() <= 9 * 8);
    }

    @Test
    public void theNextLookIsNeverAfterItsMomentHoweverLateItIs() {
        final Instant now = Instant.parse("2026-01-05T14:00:00Z");
        for (int seconds = 1; seconds < 24 * 60 * 60; seconds += 61) {
            final Instant by = now.plusSeconds(seconds);
            final Instant next = Reminders.Companion.nextLook(now, by);
            assertTrue(next.isAfter(now));
            assertFalse(next.isAfter(by));
            final Duration ahead = Duration.between(now, next);
            final Instant atTheLatest = next.plus(ahead.multipliedBy(3).dividedBy(4));
            if (next.equals(by)) {
                assertTrue(seconds <= 17 * 60 + 30);
            } else {
                assertFalse("" + seconds, atTheLatest.isAfter(by));
                // In its sleep, a phone may only let it have one in 9 minutes
                assertTrue("" + seconds, ahead.toMinutes() >= 9);
            }
        }
    }

    @Test
    public void onceADay() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T16:45");
        phone.swipeAway();
        phone.waitUntil("2026-01-05T17:30");
        assertShown();

        // Nor by switching it off and on again, or after a break
        remind(WORK, Reminder.OFF);
        remind(WORK, 15);
        tapAt("2026-01-05T17:31");
        tapAt("2026-01-05T18:00");
        preferences.setTarget(WORK, Duration.ofHours(10));
        phone.waitUntil("2026-01-05T23:00");
        assertShown();
        tapAt("2026-01-05T23:01");
        preferences.setTarget(WORK, Duration.ofHours(8));

        // The next day has its own
        tapAt("2026-01-06T09:00");
        phone.waitUntil("2026-01-06T16:50");
        assertShown(AT_FIVE);
    }

    @Test
    public void noneForWhoChecksInWithLessThanThatToGo() {
        remind(WORK, 30);
        tapAt("2026-01-05T09:00");
        tapAt("2026-01-05T16:20");
        preferences.setTarget(WORK, Duration.ofMinutes(7 * 60 + 50));
        tapAt("2026-01-05T16:40");
        phone.waitUntil("2026-01-05T18:00");
        assertShown();
        assertNull(phone.alarm());
        // Nor past the target
        tapAt("2026-01-05T18:01");
        tapAt("2026-01-05T18:30");
        phone.waitUntil("2026-01-05T20:00");
        assertShown();
    }

    // The phone was off, or did not let the app run
    @Test
    public void aLateOneStillComesAndIsRightByThen() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.restartsAt("2026-01-05T16:55");
        assertShown(AT_FIVE);
    }

    @Test
    public void oneThatIsAfterTheTargetSaysSo() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.restartsAt("2026-01-05T17:20");
        assertShown("You reached 8 hours at 5:00 PM");
    }

    @Test
    public void aRestartBeforehandSetsTheAlarmAgain() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.restartsAt("2026-01-05T12:00");
        assertNotNull(phone.alarm());
        phone.waitUntil("2026-01-05T16:45");
        assertShown(AT_FIVE);
    }

    // ---- Every change that moves it ----

    // It was planned, and they are looking at the total when they bring it back
    @Test
    public void aChangeAndBackBringsNoLateOne() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T14:00");
        preferences.setTarget(WORK, Duration.ofHours(5));
        phone.waitUntil("2026-01-05T19:30");
        preferences.setTarget(WORK, Duration.ofHours(8));
        phone.waitUntil("2026-01-05T20:00");
        assertShown();

        // Nor with a check-out that is deleted later
        tapAt("2026-01-05T21:00");
        tapAt("2026-01-06T09:00");
        final NewCheckIn out = tapAt("2026-01-06T16:00");
        phone.waitUntil("2026-01-06T19:30");
        assertTrue(provider.deleteCheckIn(out.getCheckIn().getId(), out.getGotADay()));
        phone.waitUntil("2026-01-06T20:00");
        assertShown();
    }

    @Test
    public void switchedOffAndOnAgainBringsNoLateOne() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T12:00");
        remind(WORK, Reminder.OFF);
        phone.waitUntil("2026-01-05T16:50");
        remind(WORK, 15);
        assertShown();
    }

    @Test
    public void neverWhileCheckedOut() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        tapAt("2026-01-05T12:00");
        assertNull(phone.alarm());
        phone.waitUntil("2026-01-05T16:50");
        assertShown();

        // The break is on top of it
        tapAt("2026-01-05T17:00");
        phone.waitUntil("2026-01-05T21:44");
        assertShown();
        phone.waitUntil("2026-01-05T21:45");
        assertShown("You reach 8 hours at 10:00 PM");
        tapAt("2026-01-05T21:50");
        assertShown();
        assertNull(phone.alarm());
    }

    @Test
    public void theUndoOfACheckOutPutsItBackUnlessItHasBeen() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        NewCheckIn out = tapAt("2026-01-05T16:40");
        assertNull(phone.alarm());
        phone.waitUntil("2026-01-05T16:42");
        assertTrue(provider.deleteCheckIn(out.getCheckIn().getId(), out.getGotADay()));
        phone.waitUntil("2026-01-05T16:45");
        assertShown(AT_FIVE);

        out = tapAt("2026-01-05T16:50");
        assertShown();
        assertTrue(provider.deleteCheckIn(out.getCheckIn().getId(), out.getGotADay()));
        phone.waitUntil("2026-01-05T17:30");
        assertShown();
    }

    @Test
    public void aBreakAddedInTheSheetMovesItAndUndoMovesItBack() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.setClock("2026-01-05T13:00");
        final ChangedCheckIns changed = addABreak("2026-01-05T12:00", "2026-01-05T12:30");
        phone.waitUntil("2026-01-05T17:14");
        assertShown();
        phone.waitUntil("2026-01-05T17:15");
        assertShown("You reach 8 hours at 5:30 PM");

        // Its text goes with the check-ins, without another sound
        assertTrue(provider.undo(changed));
        phone.letTheAppFinish();
        assertShown("You reached 8 hours at 5:00 PM");
    }

    @Test
    public void aBreakAddedOnceItIsThereChangesWhatItSays() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T16:50");
        addABreak("2026-01-05T12:00", "2026-01-05T13:00");
        phone.letTheAppFinish();
        assertShown("You reach 8 hours at 6:00 PM");
        phone.waitUntil("2026-01-05T17:59");
        assertShown("You reach 8 hours at 6:00 PM");
        phone.waitUntil("2026-01-05T18:00");
        assertShown("You reached 8 hours at 6:00 PM");
    }

    @Test
    public void anotherTargetAndAnotherTimeBefore() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        preferences.setTarget(WORK, Duration.ofMinutes(7 * 60 + 30));
        remind(WORK, 60);
        phone.waitUntil("2026-01-05T15:29");
        assertShown();
        phone.waitUntil("2026-01-05T15:30");
        assertShown("You reach 7 hours 30 minutes at 4:30 PM");
        // One change while it is there
        preferences.setTarget(WORK, Duration.ofHours(7));
        phone.letTheAppFinish();
        assertShown("You reach 7 hours at 4:00 PM");
    }

    // They are looking at the day's total
    @Test
    public void aChangeThatPutsItInThePastBringsNone() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T14:00");
        preferences.setTarget(WORK, Duration.ofHours(5));
        phone.waitUntil("2026-01-05T17:00");
        assertShown();

        // And one that puts it ahead again does
        preferences.setTarget(WORK, Duration.ofHours(9));
        phone.waitUntil("2026-01-05T17:45");
        assertShown("You reach 9 hours at 6:00 PM");
    }

    @Test
    public void withoutATargetThereIsNone() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        preferences.setTarget(WORK, null);
        phone.letTheAppFinish();
        assertNothingIsLeft();
        preferences.setTarget(WORK, Duration.ofHours(8));
        phone.waitUntil("2026-01-05T16:45");
        assertShown(AT_FIVE);
        preferences.setTarget(WORK, null);
        phone.letTheAppFinish();
        assertNothingIsLeft();
    }

    // Two lists of check-ins on one phone have to be as good as one
    @Test
    public void anImportMovesIt() {
        remind(WORK, 15);
        tapAt("2026-01-05T12:00");
        phone.setClock("2026-01-05T12:30");
        provider.saveCheckIns(List.of(at("2026-01-05T08:00"), at("2026-01-05T11:00")));
        phone.waitUntil("2026-01-05T16:44");
        assertShown();
        phone.waitUntil("2026-01-05T16:45");
        assertShown(AT_FIVE);
    }

    @Test
    public void aCheckInForLaterCounts() {
        remind(WORK, 15);
        phone.setClock("2026-01-05T08:00");
        assertNotNull(provider.saveNew(WORK, zoned("2026-01-05T09:00"), phone.now()));
        phone.waitUntil("2026-01-05T16:45");
        assertShown(AT_FIVE);
    }

    @Test
    public void aCheckInForLaterWithLessToGoBringsNone() {
        preferences.setTarget(WORK, Duration.ofMinutes(20));
        remind(WORK, 30);
        assertNotNull(provider.saveNew(WORK, zoned("2026-01-05T09:00"), phone.now()));
        phone.waitUntil("2026-01-05T10:00");
        assertShown();
    }

    // Also one for tomorrow, whatever today has
    @Test
    public void checkInsForLaterEachHaveTheirOwn() {
        phone.isAsLateAsItMayBe();
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T17:30");
        // Forgotten to check out
        assertNotNull(provider.saveNew(WORK, zoned("2026-01-06T09:00"), phone.now()));
        phone.waitUntil("2026-01-06T16:44");
        assertShown();
        phone.waitUntil("2026-01-06T16:59");
        assertShown(AT_FIVE);

        tapAt("2026-01-06T18:00");
        tapAt("2026-01-07T08:00");
        tapAt("2026-01-07T10:00");
        assertNotNull(provider.saveNew(WORK, zoned("2026-01-08T09:00"), phone.now()));
        phone.waitUntil("2026-01-07T11:00");
        assertNotNull(provider.saveNew(WORK, zoned("2026-01-07T12:00"), phone.now()));
        phone.waitUntil("2026-01-07T17:59");
        assertShown("You reach 8 hours at 6:00 PM");
    }

    @Test
    public void oneForLaterStillComesIfThePhoneIsOffMeanwhile() {
        remind(WORK, 15);
        phone.setClock("2026-01-05T08:55");
        assertNotNull(provider.saveNew(WORK, zoned("2026-01-05T09:00"), phone.now()));
        phone.letTheAppFinish();
        phone.restartsAt("2026-01-05T16:50");
        assertShown(AT_FIVE);

        // Or if the alarm for that check-in comes after it was due
        tapAt("2026-01-05T17:00");
        phone.isAsLateAsItMayBe();
        preferences.setTarget(WORK, Duration.ofMinutes(40));
        remind(WORK, 30);
        phone.waitUntil("2026-01-06T08:43");
        assertNotNull(provider.saveNew(WORK, zoned("2026-01-06T09:00"), phone.now()));
        phone.waitUntil("2026-01-06T09:35");
        assertShown("You reach 40 minutes at 9:40 AM");
    }

    // One is in the shade or swiped away, and the next check-in is there already
    @Test
    public void theNextDayComesAlsoAfterOneThatWasSwipedAway() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        assertNotNull(provider.saveNew(WORK, zoned("2026-01-06T09:00"), phone.now()));
        phone.waitUntil("2026-01-05T16:46");
        assertShown(AT_FIVE);
        phone.swipeAway();
        phone.waitUntil("2026-01-06T16:46");
        assertShown(AT_FIVE);
    }

    // ---- Midnight, clocks and time zones ----

    @Test
    public void pastMidnightItIsForTheDayTheShiftBeganOn() {
        remind(WORK, 15);
        tapAt("2026-01-05T22:00");
        phone.waitUntil("2026-01-06T05:45");
        assertShown("You reach 8 hours at 6:00 AM");
        checkOutOfTheNightAt("2026-01-06T06:00");
        assertShown();
        // The new day has one of its own
        tapAt("2026-01-06T12:00");
        phone.waitUntil("2026-01-06T19:45");
        assertShown("You reach 8 hours at 8:00 PM");
    }

    // The day before has no check-out then, and is not what they are checked in on
    @Test
    public void checkInInsteadTakesAwayThatOfTheDayBefore() {
        remind(WORK, 15);
        tapAt("2026-01-05T22:00");
        phone.waitUntil("2026-01-06T05:50");
        assertShown("You reach 8 hours at 6:00 AM");
        checkInInstead();
        assertShown();
        phone.waitUntil("2026-01-06T13:35");
        assertShown("You reach 8 hours at 1:50 PM");
        // Also once that says that it is reached
        tapAt("2026-01-06T14:00");
        tapAt("2026-01-07T19:00");
        phone.waitUntil("2026-01-08T04:00");
        assertShown("You reached 8 hours at 3:00 AM");
        checkInInstead();
        assertShown();
    }

    // It would be reached after the app has them as checked out
    @Test
    public void noneForATargetThatTheShiftDoesNotGetTo() {
        remind(WORK, 15);
        preferences.setTarget(WORK, Duration.ofMinutes(14 * 60 + 5));
        tapAt("2026-01-05T13:00");
        phone.waitUntil("2026-01-06T03:10");
        assertShown();
        assertEquals(0, phone.alarmsSoFar());
    }

    // After 14 hours, the app takes it that they have forgotten to check out
    @Test
    public void noneOnceTheAppHasThemAsCheckedOut() {
        remind(WORK, 15);
        preferences.setTarget(WORK, Duration.ofHours(15));
        tapAt("2026-01-05T13:00");
        phone.waitUntil("2026-01-06T13:00");
        assertShown();
        assertNull(phone.alarm());
    }

    @Test
    public void itGoesWhenTheAppHasThemAsCheckedOut() {
        remind(WORK, 15);
        tapAt("2026-01-05T13:00");
        phone.waitUntil("2026-01-05T20:45");
        // Android takes it away by itself: 14 hours are over at 3 AM, and until then Check Out is what the button says
        final long timeout = phone.notification().getTimeoutAfter();
        final ZonedDateTime goes = phone.now().plus(Duration.ofMillis(timeout));
        assertEquals("" + goes, zoned("2026-01-06T03:01"), goes);
        phone.setClock("2026-01-06T03:01");
        phone.broadcast(Intent.ACTION_TIME_CHANGED);
        assertShown();
    }

    @Test
    public void theClocksChangeAtNight() {
        remind(WORK, 15);
        // An hour that is not there on the one, and one that is there twice on the other
        tapAt("2026-03-07T22:00");
        phone.waitUntil("2026-03-08T06:45");
        assertShown("You reach 8 hours at 7:00 AM");
        checkOutOfTheNightAt("2026-03-08T07:00");
        tapAt("2026-10-31T22:00");
        phone.waitUntil("2026-11-01T04:45");
        assertShown("You reach 8 hours at 5:00 AM");
    }

    @Test
    public void inAnotherTimeZoneItSaysWhatThePhoneShows() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T16:50");
        zone.moveTo("America/Chicago");
        phone.setClock(phone.now().withZoneSameInstant(ZoneId.systemDefault()));
        phone.broadcast(Intent.ACTION_TIMEZONE_CHANGED);
        assertShown("You reach 8 hours at 4:00 PM");
    }

    @Test
    public void whenTheClockIsSetItGoesByThat() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.setClock("2026-01-05T17:10");
        phone.broadcast(Intent.ACTION_TIME_CHANGED);
        assertShown("You reached 8 hours at 5:00 PM");
        phone.setClock("2026-01-05T16:50");
        phone.broadcast(Intent.ACTION_TIME_CHANGED);
        assertShown(AT_FIVE);
        // Before they checked in, they are not
        phone.setClock("2026-01-05T08:50");
        phone.broadcast(Intent.ACTION_TIME_CHANGED);
        assertShown();
    }

    // As with a battery that was empty: it is wrong until the network sets it
    @Test
    public void aWrongClockAfterARestartLosesNothing() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.restartsAt("2026-01-01T00:00");
        assertShown();
        phone.setClock("2026-01-05T16:50");
        phone.broadcast(Intent.ACTION_TIME_CHANGED);
        assertShown(AT_FIVE);
    }

    // Some have "5:00 p.m." with a full stop of its own
    @Test
    @Config(sdk = 36, qualifiers = "en-rCA")
    public void noSentenceEndsWithTheTime() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T16:45");
        assertFalse(text(phone.notification()), text(phone.notification()).contains(".."));
        phone.waitUntil("2026-01-05T17:00");
        assertEquals("At 5:00 p.m., and you are still checked in. This is your daily target.", text(phone.notification()));
    }

    // ---- More than one list ----

    @Test
    public void eachListHasItsOwn() {
        final long guitar = provider.addList("Guitar", "Work");
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        preferences.setTarget(guitar, Duration.ofHours(1));
        remind(guitar, 5);
        phone.waitUntil("2026-01-05T16:00");
        assertNotNull(provider.saveNew(guitar, phone.now(), phone.now()));
        phone.waitUntil("2026-01-05T16:44");
        assertShown();
        phone.waitUntil("2026-01-05T16:55");
        assertShown("Guitar: you reach 1 hour at 5:00 PM", "Work: you reach 8 hours at 5:00 PM");

        // Out of one is not out of the other
        assertNotNull(provider.saveNew(guitar, phone.now(), phone.now()));
        phone.waitUntil("2026-01-05T17:00");
        assertShown("Work: you reached 8 hours at 5:00 PM");
    }

    @Test
    public void aListWithoutOneIsLeftAlone() {
        final long guitar = provider.addList("Guitar", "Work");
        preferences.setTarget(guitar, Duration.ofHours(8));
        remind(WORK, 15);
        phone.setClock("2026-01-05T09:00");
        assertNotNull(provider.saveNew(guitar, phone.now(), phone.now()));
        phone.waitUntil("2026-01-05T18:00");
        assertShown();
        assertEquals(0, phone.alarmsSoFar());
    }

    @Test
    public void theNamesAreThoseOfNow() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T16:45");
        assertShown(AT_FIVE);
        final long guitar = provider.addList("Guitar", "Work");
        phone.letTheAppFinish();
        assertShown("Work: you reach 8 hours at 5:00 PM");
        assertTrue(provider.renameList(WORK, "Office"));
        phone.letTheAppFinish();
        assertShown("Office: you reach 8 hours at 5:00 PM");
        assertTrue(provider.deleteList(guitar, 0));
        phone.letTheAppFinish();
        assertShown(AT_FIVE);
    }

    @Test
    public void aDeletedListTakesItsOwnAlong() {
        final long guitar = provider.addList("Guitar", "Work");
        preferences.setTarget(guitar, Duration.ofHours(1));
        remind(guitar, 15);
        phone.setClock("2026-01-05T09:00");
        assertNotNull(provider.saveNew(guitar, phone.now(), phone.now()));
        phone.waitUntil("2026-01-05T09:50");
        assertShown("Guitar: you reach 1 hour at 10:00 AM");
        assertTrue(provider.deleteList(guitar, 1));
        phone.letTheAppFinish();
        assertShown();
        preferences.forget(guitar);
        phone.letTheAppFinish();
        assertNothingIsLeft();
    }

    // Android waits for it with every broadcast
    @Test
    public void whoAsksForALookHearsWhenItIsDone() {
        final AtomicInteger done = new AtomicInteger();
        final Function0<Unit> then = () -> {
            done.incrementAndGet();
            return Unit.INSTANCE;
        };
        Reminders.Companion.lookSoon(application, then);
        assertEquals(1, done.get());
        remind(WORK, 15);
        Reminders.Companion.lookSoon(application, then);
        phone.letTheAppFinish();
        assertEquals(2, done.get());
        Databases.loseTheCheckIns(application);
        Reminders.Companion.lookSoon(application, then);
        phone.letTheAppFinish();
        assertEquals(3, done.get());
    }

    // Android 10 and older open a second main screen for an intent that is not the launcher's
    @Test
    @Config(sdk = {28, 36})
    public void aTapIsAsTheLaunchers() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T16:45");
        final Intent tap = shadowOf(phone.notification().contentIntent).getSavedIntent();
        assertTrue("" + tap, tap.filterEquals(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClass(application, MyTimeMainActivity.class)));
    }

    // ---- Off, and not allowed ----

    @Test
    public void whileItIsOffTheAppAsksAndStartsNothing() {
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T18:00");
        assertNothingIsLeft();

        remind(WORK, 15);
        assertTrue(phone.isListening());
        assertNotNull(channel());
        tapAt("2026-01-05T18:01");
        tapAt("2026-01-06T09:00");
        assertNotNull(phone.alarm());
        phone.waitUntil("2026-01-06T16:45");
        assertShown(AT_FIVE);

        remind(WORK, Reminder.OFF);
        assertNothingIsLeft();
    }

    @Test
    public void whatTheUserDoesNotAllowIsNotTriedAndIsThereOnceTheyDo() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        phone.waitUntil("2026-01-05T16:45");
        shadowOf(phone.notificationManager()).setNotificationsEnabled(false);
        phone.swipeAway();
        Reminders.Companion.lookSoon(application, () -> Unit.INSTANCE);
        phone.letTheAppFinish();
        assertShown();
        assertNull(phone.alarm());
        assertFalse(phone.isListening());

        shadowOf(phone.notificationManager()).setNotificationsEnabled(true);
        tapAt("2026-01-05T17:00");
        tapAt("2026-01-06T09:00");
        phone.waitUntil("2026-01-06T16:45");
        assertShown(AT_FIVE);

        // The one kind of them, not the app
        final NotificationChannel blocked = channel();
        blocked.setImportance(NotificationManager.IMPORTANCE_NONE);
        shadowOf(phone.notificationManager());
        phone.notificationManager().createNotificationChannel(blocked);
        assertFalse(new ReminderNotifications(application).areAllowed());
        Reminders.Companion.lookSoon(application, () -> Unit.INSTANCE);
        phone.letTheAppFinish();
        assertNull(phone.alarm());
        assertFalse(phone.isListening());
    }

    @Test
    public void checkInsThatCannotBeReadAreNoCrash() {
        remind(WORK, 15);
        tapAt("2026-01-05T09:00");
        Databases.loseTheCheckIns(application);
        phone.waitUntil("2026-01-05T17:00");
        assertShown();
    }

    // ---- Anything at all ----

    // Taps, "instead", forgotten times, deletions, targets, restarts and other clocks in any order, by day and by night. After
    // each, and in between, what the shade says is what the check-ins say, worked out here in another way.
    @Test
    public void whateverHappensItIsNeverWrong() {
        int reminders = 0;
        for (int seed = 0; seed < 40; seed++) {
            final Random random = new Random(seed);
            if (seed == 20) {
                phone.isAsLateAsItMayBe();
            }
            // Far from those of the seed before
            phone.setClock(LocalDate.of(2026, 2, 1).plusDays(7L * seed).atTime(random.nextInt(24), 0).atZone(ZoneId.systemDefault()));
            int target = 60 + random.nextInt(8 * 60);
            preferences.setTarget(WORK, Duration.ofMinutes(target));
            remind(WORK, 1 + random.nextInt(60));
            final Map<LocalDate, Set<Long>> sounds = new HashMap<>();
            final StringBuilder what = new StringBuilder("seed " + seed);
            for (int step = 0; step < 25; step++) {
                final ZonedDateTime now = phone.now();
                what.append("\n").append(now.toLocalDateTime()).append(' ');
                switch (random.nextInt(9)) {
                    case 0, 1, 2 -> {
                        what.append("the button");
                        save(checkIns().dayWith(now, null));
                    }
                    case 3 -> {
                        final LocalDate instead = checkIns().dayWith(now, null).getInstead();
                        if (instead != null) {
                            what.append("instead, for ").append(instead);
                            save(checkIns().dayWith(now, instead));
                        }
                    }
                    case 4 -> {
                        final List<SavedCheckIn> all = provider.getAllSaved();
                        if (!all.isEmpty()) {
                            what.append("deletes one");
                            provider.deleteCheckIn(all.get(random.nextInt(Math.min(4, all.size()))).getId());
                        }
                    }
                    case 5 -> {
                        target = 60 + random.nextInt(8 * 60);
                        what.append("target ").append(target);
                        preferences.setTarget(WORK, Duration.ofMinutes(target));
                    }
                    case 6 -> {
                        final ZonedDateTime forgotten = now.minusMinutes(random.nextInt(300));
                        what.append("one at ").append(forgotten.toLocalTime());
                        final DayWithOneMore day = checkIns().dayWith(forgotten, null);
                        provider.saveNew(WORK, forgotten, now, day.getToSave(), day.getWithThese());
                    }
                    case 7 -> {
                        what.append("a restart");
                        phone.restartsAt(now.toLocalDateTime().plusMinutes(1 + random.nextInt(90)).toString());
                        provider = CheckInContentProvider.getInstance(application);
                    }
                    default -> {
                        zone.moveTo(random.nextBoolean() ? "America/New_York" : "America/Los_Angeles");
                        what.append("in ").append(ZoneId.systemDefault());
                        phone.setClock(now.withZoneSameInstant(ZoneId.systemDefault()));
                        phone.broadcast(Intent.ACTION_TIMEZONE_CHANGED);
                    }
                }
                phone.letTheAppFinish();
                assertIsRight(what.toString(), target, sounds);
                for (int parts = random.nextInt(6); parts > 0; parts--) {
                    phone.waitUntil(phone.now().plusMinutes(random.nextInt(60)));
                    assertIsRight(what.toString(), target, sounds);
                }
            }
            for (Map.Entry<LocalDate, Set<Long>> day : sounds.entrySet()) {
                assertEquals(what + "\n" + day.getKey(), 1, day.getValue().size());
            }
            reminders += sounds.size();
        }
        assertTrue("" + reminders, reminders >= 40);
    }

    private void save(DayWithOneMore day) {
        provider.saveNew(WORK, phone.now(), phone.now(), day.getToSave(), day.getWithThese());
    }

    private CheckInList checkIns() {
        return new CheckInList(CheckInDaysKt.daysOfEachList(provider, ZoneId.systemDefault()).get(0).getDays());
    }

    private void assertIsRight(String what, int target, Map<LocalDate, Set<Long>> sounds) {
        final List<String> shown = phone.shown();
        if (shown.isEmpty()) {
            return;
        }
        // The timeout, which is Android's to keep
        if (phone.now().toInstant().toEpochMilli() >= shownAt + phone.notification().getTimeoutAfter()
                && shownNow == phone.notification()) {
            phone.swipeAway();
            return;
        }
        if (shownNow != phone.notification()) {
            shownNow = phone.notification();
            shownAt = phone.now().toInstant().toEpochMilli();
        }
        final String title = shown.get(0);
        final String all = what + "\n" + phone.now().toLocalDateTime() + " " + title;
        final LocalDate day = checkIns().openDay(phone.now());
        assertNotNull(all, day);
        final List<Instant> times = new ArrayList<>();
        checkIns().ofDay(day).forEach(it -> times.add(it.getMoment().toInstant()));
        assertEquals(all, 1, times.size() % 2);
        long left = target;
        for (int i = 0; i + 1 < times.size(); i += 2) {
            left -= Duration.between(times.get(i), times.get(i + 1)).toMinutes();
        }
        final ZonedDateTime at = times.get(times.size() - 1).plus(Duration.ofMinutes(left)).atZone(ZoneId.systemDefault());
        assertTrue(all + " and not " + at, title.endsWith(" at " + at.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))));
        if (title.startsWith("You reached")) {
            assertFalse(all, at.isAfter(phone.now()));
        } else {
            assertTrue(all, at.plusMinutes(14).isAfter(phone.now()));
        }
        sounds.computeIfAbsent(day, it -> new HashSet<>()).add(phone.notification().when);
    }

    // ---- The user ----

    private void remind(long list, int minutesBefore) {
        remind(list, new Reminder(true, Duration.ofMinutes(minutesBefore)));
    }

    private void remind(long list, Reminder reminder) {
        preferences.setReminder(list, reminder);
        phone.letTheAppFinish();
    }

    // The big button, when the clock gets there
    private NewCheckIn tapAt(String time) {
        return tapAt(LocalDateTime.parse(time));
    }

    private NewCheckIn tapAt(LocalDateTime time) {
        phone.waitUntil(time.atZone(ZoneId.systemDefault()));
        final NewCheckIn checkIn = provider.saveNew(WORK, phone.now(), phone.now());
        assertNotNull(checkIn);
        phone.letTheAppFinish();
        return checkIn;
    }

    // Which the button has for the day before
    private void checkOutOfTheNightAt(String time) {
        phone.waitUntil(time);
        final SavedCheckIn in = provider.getAllSaved().get(0);
        assertNotNull(provider.saveNew(WORK, phone.now(), phone.now(),
                in.getMoment().atZone(ZoneId.systemDefault()).toLocalDate(), List.of(in.getId())));
        phone.letTheAppFinish();
    }

    // Which is for today
    private void checkInInstead() {
        assertNotNull(provider.saveNew(WORK, phone.now(), phone.now(), phone.now().toLocalDate(), List.of()));
        phone.letTheAppFinish();
    }

    private ChangedCheckIns addABreak(String from, String to) {
        final ChangedCheckIns changed = provider.change(new CheckInChanges(WORK, Map.of(), Map.of(), Set.of(),
                List.of(new CheckInChanges.Added(zoned(from)), new CheckInChanges.Added(zoned(to)))), phone.now());
        assertNotNull(changed);
        return changed;
    }

    private static CheckIn at(String time) {
        return new CheckIn(zoned(time).toInstant(), ZoneId.systemDefault().getId());
    }

    private static ZonedDateTime zoned(String time) {
        return LocalDateTime.parse(time).atZone(ZoneId.systemDefault());
    }

    private NotificationChannel channel() {
        final List<NotificationChannel> channels = phone.notificationManager().getNotificationChannels();
        return channels.isEmpty() ? null : channels.get(0);
    }

    private static String text(Notification notification) {
        return Phone.plain(notification.extras.getCharSequence(Notification.EXTRA_TEXT));
    }

    private void assertShown(String... titles) {
        assertEquals(List.of(titles), phone.shown());
    }

    private void assertNothingIsLeft() {
        assertShown();
        assertNull(phone.alarm());
        assertNull(channel());
        assertFalse(phone.isListening());
    }
}
