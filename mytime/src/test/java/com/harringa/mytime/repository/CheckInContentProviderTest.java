package com.harringa.mytime.repository;

import static com.harringa.mytime.testing.CheckIns.withoutZone;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.database.sqlite.SQLiteException;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.TimeZoneRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class CheckInContentProviderTest {

    private static final LocalDateTime NINE_AM = LocalDateTime.of(2026, 1, 5, 9, 0);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("Europe/Amsterdam");

    private final Context context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;

    @Before
    public void setUp() {
        provider = CheckInContentProvider.getInstance(context);
    }

    @Test
    public void getAllIsEmptyBeforeAnyCheckIn() {
        assertEquals(Collections.emptyList(), provider.getAll());
    }

    @Test
    public void getAllReturnsCheckInsNewestFirst() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(17)));
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(12)));

        assertEquals(
                Arrays.asList(NINE_AM.withHour(17), NINE_AM.withHour(12), NINE_AM),
                provider.getAll());
    }

    // One of the two without the other would turn in into out for the rest of the day
    @Test
    public void checkInsThatBelongTogetherAreAllSavedOrNone() {
        final ZoneId zone = ZoneId.systemDefault();
        final ZonedDateTime beforeMidnight = NINE_AM.toLocalDate().atTime(23, 59).atZone(zone);
        final ZonedDateTime midnight = beforeMidnight.plusSeconds(60);
        assertTrue(CheckIns.save(provider, midnight.plusSeconds(20).toLocalDateTime()));

        assertNull(provider.saveAllNew(List.of(beforeMidnight, midnight), ZonedDateTime.now()));
        assertEquals(List.of(midnight.plusSeconds(20).toInstant()), provider.getAllInstants());

        assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));
        assertEquals(2, provider.saveAllNew(List.of(beforeMidnight, midnight), ZonedDateTime.now()).size());
        assertEquals(List.of(midnight.toInstant(), beforeMidnight.toInstant()), provider.getAllInstants());
    }

    @Test
    public void deletesTheCheckInsOfTheseRowsAndNoOther() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        final List<SavedCheckIn> two = provider.saveAllNew(List.of(
                NINE_AM.withHour(12).atZone(ZoneId.systemDefault()),
                NINE_AM.withHour(13).atZone(ZoneId.systemDefault())), ZonedDateTime.now());

        provider.deleteCheckIns(List.of(two.get(0).getId(), two.get(1).getId()));

        assertEquals(List.of(NINE_AM), provider.getAll());
    }

    @Test
    public void checkInAtTheSameTimeIsSkippedAsDuplicate() {
        assertTrue(CheckIns.save(provider, NINE_AM));

        assertFalse(CheckIns.save(provider, NINE_AM));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // Check-ins are shown and totalled by the minute, so the next minute is a real check-in
    // (e.g. in at 09:00, out at 09:01), not a duplicate
    @Test
    public void checkInOneMinuteLaterIsNotADuplicate() {
        assertTrue(CheckIns.save(provider, NINE_AM));

        assertTrue(CheckIns.save(provider, NINE_AM.plusMinutes(1)));
        assertEquals(Arrays.asList(NINE_AM.plusMinutes(1), NINE_AM), provider.getAll());
    }

    @Test
    public void checkInOneMinuteEarlierIsNotADuplicate() {
        assertTrue(CheckIns.save(provider, NINE_AM));

        assertTrue(CheckIns.save(provider, NINE_AM.minusMinutes(1)));
        assertEquals(Arrays.asList(NINE_AM, NINE_AM.minusMinutes(1)), provider.getAll());
    }

    // Older versions of the app saved seconds too; a row at 09:00:30 is still "09:00"
    @Test
    public void checkInIsADuplicateOfARowWithSecondsInTheSameMinute() {
        final LocalDateTime withSeconds = NINE_AM.withSecond(30);
        assertTrue(CheckIns.save(provider, withSeconds));

        assertFalse(CheckIns.save(provider, NINE_AM));
        assertTrue(CheckIns.save(provider, NINE_AM.plusMinutes(1)));
        assertEquals(Arrays.asList(NINE_AM.plusMinutes(1), withSeconds), provider.getAll());
    }

    // The other way round: the new check-in has the seconds, the saved row does not
    @Test
    public void checkInWithSecondsIsADuplicateOfARowInTheSameMinute() {
        assertTrue(CheckIns.save(provider, NINE_AM));

        assertFalse(CheckIns.save(provider, NINE_AM.withSecond(30)));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // ---- Saving several at once (an import) ----

    @Test
    public void savesEveryCheckInOfAListAndCountsThem() {
        assertEquals(3, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withHour(17), NINE_AM.withHour(12)))));

        assertEquals(
                Arrays.asList(NINE_AM.withHour(17), NINE_AM.withHour(12), NINE_AM),
                provider.getAll());
    }

    @Test
    public void savingAnEmptyListSavesNothing() {
        assertTrue(CheckIns.save(provider, NINE_AM));

        assertEquals(0, provider.saveCheckIns(withoutZone(Collections.emptyList())));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    @Test
    public void aListKeepsItsSecondsAndMilliseconds() {
        final LocalDateTime withSeconds = NINE_AM.withSecond(30);
        final LocalDateTime withMilliseconds = NINE_AM.plusMinutes(1).withSecond(59).withNano(999_000_000);

        assertEquals(2, provider.saveCheckIns(withoutZone(moments(withSeconds, withMilliseconds))));

        assertEquals(Arrays.asList(withMilliseconds, withSeconds), provider.getAll());
    }

    @Test
    public void aListSkipsTheCheckInsThatAreAlreadySaved() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(17)));

        assertEquals(1, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withHour(12), NINE_AM.withHour(17)))));

        assertEquals(
                Arrays.asList(NINE_AM.withHour(17), NINE_AM.withHour(12), NINE_AM),
                provider.getAll());
    }

    @Test
    public void savingTheSameListAgainSavesNothing() {
        final List<Instant> checkIns = moments(NINE_AM, NINE_AM.plusMinutes(1), NINE_AM.withHour(17));
        assertEquals(3, provider.saveCheckIns(withoutZone(checkIns)));

        assertEquals(0, provider.saveCheckIns(withoutZone(checkIns)));
        assertEquals(Arrays.asList(NINE_AM.withHour(17), NINE_AM.plusMinutes(1), NINE_AM), provider.getAll());
    }

    // The same rule as for one check-in: the whole minute, whichever of the two has the seconds
    @Test
    public void aListSkipsACheckInInTheSameMinuteAsASavedOne() {
        assertTrue(CheckIns.save(provider, NINE_AM.withSecond(30)));
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(17)));

        assertEquals(0, provider.saveCheckIns(withoutZone(moments(
                NINE_AM, NINE_AM.withSecond(29), NINE_AM.withSecond(59).withNano(999_000_000),
                NINE_AM.withHour(17).withSecond(1)))));

        assertEquals(Arrays.asList(NINE_AM.withHour(17), NINE_AM.withSecond(30)), provider.getAll());
    }

    @Test
    public void aListSavesTheMinutesNextToASavedOne() {
        assertTrue(CheckIns.save(provider, NINE_AM.withSecond(30)));

        assertEquals(2, provider.saveCheckIns(withoutZone(moments(
                NINE_AM.minusMinutes(1).withSecond(59).withNano(999_000_000), NINE_AM.plusMinutes(1)))));

        assertEquals(
                Arrays.asList(
                        NINE_AM.plusMinutes(1),
                        NINE_AM.withSecond(30),
                        NINE_AM.minusMinutes(1).withSecond(59).withNano(999_000_000)),
                provider.getAll());
    }

    // A list is an exported file, and what was in the database it came from is to come back.
    // Before the app had the duplicate rule, a second tap in the same minute was saved too: as
    // the very same moment since 2024, with seconds of its own before that.
    @Test
    public void aListIsNotHeldAgainstItself() {
        final List<Instant> list = moments(
                NINE_AM, NINE_AM, NINE_AM.withHour(12).withSecond(10), NINE_AM.withHour(12).withSecond(40),
                NINE_AM.plusMinutes(1));

        assertEquals(5, provider.saveCheckIns(withoutZone(list)));

        assertEquals(
                Arrays.asList(
                        NINE_AM.withHour(12).withSecond(40), NINE_AM.withHour(12).withSecond(10),
                        NINE_AM.plusMinutes(1), NINE_AM, NINE_AM),
                provider.getAll());
        // And once they are saved, the same list is all duplicates
        assertEquals(0, provider.saveCheckIns(withoutZone(list)));
        assertEquals(5, provider.getAll().size());
    }

    @Test
    public void aCheckInAfterAListIsADuplicateOfWhatTheListSaved() {
        assertEquals(1, provider.saveCheckIns(withoutZone(moments(NINE_AM.withSecond(30)))));

        assertFalse(CheckIns.save(provider, NINE_AM));
        assertEquals(Collections.singletonList(NINE_AM.withSecond(30)), provider.getAll());
    }

    // All or nothing: the last check-in is too far off to be stored
    @Test
    public void aListThatCannotBeSavedInFullIsNotSavedAtAll() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        final List<Instant> checkIns = new ArrayList<>(moments(NINE_AM.withHour(12), NINE_AM.withHour(17)));
        checkIns.add(Instant.MAX);

        assertThrows(ArithmeticException.class, () -> provider.saveCheckIns(withoutZone(checkIns)));

        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
        // And the database still works
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(12)));
        assertEquals(Arrays.asList(NINE_AM.withHour(12), NINE_AM), provider.getAll());
    }

    // The same, when it is the database that refuses one, after it took the one before it
    @Test
    public void aListTheDatabaseRefusesPartOfIsNotSavedAtAll() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        Databases.refuseToSave(context, moment(NINE_AM.withHour(17)));

        assertThrows(SQLiteException.class, () -> provider.saveCheckIns(withoutZone(moments(
                NINE_AM.withHour(12), NINE_AM.withHour(17), NINE_AM.withHour(18)))));

        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // ---- No more than the limits of an import ----

    @Test
    public void aListThatFitsUnderTheMostInAllIsSaved() {
        assertTrue(CheckIns.save(provider, NINE_AM));

        assertEquals(
                new SaveResult.Saved(2),
                provider.saveCheckIns(withoutZone(moments(NINE_AM.withHour(12), NINE_AM.withHour(17))), inAll(3)));

        assertEquals(3, provider.getAll().size());
    }

    @Test
    public void aListThatWouldLeaveMoreThanTheMostInAllIsNotSavedAtAll() {
        assertTrue(CheckIns.save(provider, NINE_AM));

        assertEquals(
                SaveResult.TooManyInAll.INSTANCE,
                provider.saveCheckIns(
                        withoutZone(moments(NINE_AM.withHour(12), NINE_AM.withHour(17), NINE_AM.withHour(18))), inAll(3)));

        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
        assertEquals(
                SaveResult.TooManyInAll.INSTANCE, provider.saveCheckIns(withoutZone(moments(NINE_AM.withHour(12))), inAll(0)));
        assertEquals(
                SaveResult.TooManyInAll.INSTANCE, provider.saveCheckIns(withoutZone(moments(NINE_AM.withHour(12))), inAll(1)));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // What counts is what would be saved, not how long the list is
    @Test
    public void duplicatesDoNotCountTowardsTheLimits() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(12)));

        assertEquals(
                new SaveResult.Saved(1),
                provider.saveCheckIns(
                        withoutZone(moments(NINE_AM, NINE_AM.withHour(12), NINE_AM.withHour(17))), new CheckInLimits(3, 3)));
        // Nothing to add is never too many, also when the database is over a limit already
        assertEquals(
                new SaveResult.Saved(0),
                provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withHour(12))), new CheckInLimits(1, 1)));
        assertEquals(
                new SaveResult.Saved(0), provider.saveCheckIns(withoutZone(Collections.emptyList()), new CheckInLimits(0, 0)));

        assertEquals(3, provider.getAll().size());
    }

    // Two check-ins saved at the same moment, as a double tap once was, are two towards a limit
    @Test
    public void theLimitsCountCheckInsNotMoments() {
        assertEquals(3, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM, NINE_AM))));

        assertEquals(
                SaveResult.TooManyInAll.INSTANCE, provider.saveCheckIns(withoutZone(moments(NINE_AM.withHour(12))), inAll(3)));
        assertEquals(
                new SaveResult.TooManyOnOneDay(NINE_AM.toLocalDate()),
                provider.saveCheckIns(withoutZone(moments(NINE_AM.withHour(12))), onOneDay(3)));
        assertEquals(
                new SaveResult.Saved(1), provider.saveCheckIns(withoutZone(moments(NINE_AM.withHour(12))), new CheckInLimits(4, 4)));
        assertEquals(4, provider.getAll().size());
    }

    // The limit for a day is on what the day would hold, with what is saved for it already:
    // the list shows that, whichever file it came in
    @Test
    public void aListThatWouldLeaveADayWithMoreThanTheMostIsNotSavedAtAll() {
        assertEquals(2, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withHour(17)))));
        final List<Instant> twoMoreThatDayAndOneTheNext =
                moments(NINE_AM.plusDays(1), NINE_AM.withHour(12), NINE_AM.withHour(13));

        assertEquals(
                new SaveResult.TooManyOnOneDay(NINE_AM.toLocalDate()),
                provider.saveCheckIns(withoutZone(twoMoreThatDayAndOneTheNext), onOneDay(3)));

        assertEquals(Arrays.asList(NINE_AM.withHour(17), NINE_AM), provider.getAll());
        assertEquals(new SaveResult.Saved(3), provider.saveCheckIns(withoutZone(twoMoreThatDayAndOneTheNext), onOneDay(4)));
        assertEquals(5, provider.getAll().size());
    }

    @Test
    public void aListAloneCanBeTooMuchForADay() {
        assertEquals(
                new SaveResult.TooManyOnOneDay(NINE_AM.toLocalDate()),
                provider.saveCheckIns(
                        withoutZone(moments(NINE_AM, NINE_AM.plusMinutes(1), NINE_AM.plusMinutes(2), NINE_AM.plusDays(1))),
                        onOneDay(2)));

        assertEquals(Collections.emptyList(), provider.getAll());
    }

    // Check-ins on other days do not count, however many there are: also on a day that has
    // more than the most already, and gets none
    @Test
    public void theMostOnOneDayIsForEachDayOnItsOwn() {
        assertEquals(5, provider.saveCheckIns(withoutZone(moments(
                NINE_AM.minusDays(1), NINE_AM.minusDays(1).withHour(12), NINE_AM.minusDays(1).withHour(17),
                NINE_AM.plusDays(1), NINE_AM))));

        assertEquals(
                new SaveResult.Saved(3),
                provider.saveCheckIns(
                        withoutZone(moments(NINE_AM.withHour(12), NINE_AM.plusDays(1).withHour(12), NINE_AM.plusDays(2))),
                        onOneDay(2)));
        assertEquals(8, provider.getAll().size());
    }

    @Test
    public void theFirstDayThatWouldBeTooFullIsTheOneNamed() {
        assertEquals(
                new SaveResult.TooManyOnOneDay(NINE_AM.minusDays(3).toLocalDate()),
                provider.saveCheckIns(
                        withoutZone(moments(
                                NINE_AM, NINE_AM.plusMinutes(1),
                                NINE_AM.minusDays(3), NINE_AM.minusDays(3).plusMinutes(1),
                                NINE_AM.plusDays(2), NINE_AM.plusDays(2).plusMinutes(1))),
                        onOneDay(1)));
    }

    // The days are the phone's days, which are the list's rows
    @Test
    public void theMostOnOneDayGoesByThePhonesTimeZone() {
        timeZone.moveTo("America/New_York");
        // 23:30 and 00:30 in New York, which are 04:30 and 05:30 the same day on UTC
        final List<Instant> eitherSideOfMidnight =
                Arrays.asList(Instant.parse("2026-01-06T04:30:00Z"), Instant.parse("2026-01-06T05:30:00Z"));

        assertEquals(new SaveResult.Saved(2), provider.saveCheckIns(withoutZone(eitherSideOfMidnight), onOneDay(1)));

        timeZone.moveTo("UTC");
        assertEquals(
                new SaveResult.TooManyOnOneDay(LocalDate.of(2026, 1, 6)),
                provider.saveCheckIns(
                        withoutZone(Collections.singletonList(Instant.parse("2026-01-06T12:00:00Z"))), onOneDay(2)));
    }

    // An import of years of check-ins must not take a table scan per check-in
    @Test(timeout = 60_000)
    public void savesAVeryLongListOnTopOfAVeryLongList() {
        final int count = 50_000;
        final List<Instant> saved = new ArrayList<>(count);
        final List<Instant> overlapping = new ArrayList<>(count);
        final Instant first = moment(NINE_AM);
        for (int i = 0; i < count; i++) {
            // Every other minute
            saved.add(first.plusSeconds(120L * i));
            // Every minute, so every other one is in a minute that is already saved
            overlapping.add(first.plusSeconds(60L * i + 30));
        }
        assertEquals(count, provider.saveCheckIns(withoutZone(saved)));

        assertEquals(count / 2, provider.saveCheckIns(withoutZone(overlapping)));

        final List<Instant> all = provider.getAllInstants();
        assertEquals(count + count / 2, all.size());
        assertEquals(first, all.get(all.size() - 1));
        assertEquals(first.plusSeconds(90), all.get(all.size() - 2));
        assertEquals(first.plusSeconds(120), all.get(all.size() - 3));
    }

    // ---- Deleting one ----

    @Test
    public void everySavedCheckInHasARowOfItsOwn() {
        assertEquals(2, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withHour(17)))));

        final List<SavedCheckIn> saved = provider.getAllSaved();

        // Newest first, as getAll()
        assertEquals(moments(NINE_AM.withHour(17), NINE_AM), momentsOf(saved));
        assertTrue("rows " + saved, saved.get(0).getId() != saved.get(1).getId());
    }

    @Test
    public void deletesTheCheckInOfThatRowAndNoOther() {
        assertEquals(3, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withHour(12), NINE_AM.withHour(17)))));
        final List<SavedCheckIn> before = provider.getAllSaved();
        final SavedCheckIn noon = before.get(1);
        assertEquals(moment(NINE_AM.withHour(12)), noon.getMoment());

        assertTrue(provider.deleteCheckIn(noon.getId()));

        // The other two, each still in the row it had
        assertEquals(Arrays.asList(before.get(0), before.get(2)), provider.getAllSaved());
    }

    // An app version before the same-minute rule saved a second tap as the very same moment,
    // and an import brings such pairs back. Deleting by the time would take both.
    @Test
    public void ofTwoCheckInsAtTheSameMomentOnlyTheOneDeletedGoes() {
        assertEquals(3, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM, NINE_AM.withHour(17)))));
        final List<SavedCheckIn> before = provider.getAllSaved();
        assertEquals(moments(NINE_AM.withHour(17), NINE_AM, NINE_AM), momentsOf(before));

        assertTrue(provider.deleteCheckIn(before.get(1).getId()));

        assertEquals(Arrays.asList(before.get(0), before.get(2)), provider.getAllSaved());
    }

    // Whichever of the two it is
    @Test
    public void ofTwoCheckInsAtTheSameMomentTheOtherOneCanBeDeletedInstead() {
        assertEquals(3, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM, NINE_AM.withHour(17)))));
        final List<SavedCheckIn> before = provider.getAllSaved();

        assertTrue(provider.deleteCheckIn(before.get(2).getId()));

        assertEquals(Arrays.asList(before.get(0), before.get(1)), provider.getAllSaved());
    }

    // Two at the same moment come in the order they were saved, the later one first, every
    // time they are read: the list must not show them the other way round after a reload
    @Test
    public void checkInsAtTheSameMomentComeLatestSavedFirst() {
        assertEquals(3, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM, NINE_AM))));

        final List<SavedCheckIn> saved = provider.getAllSaved();

        assertTrue("rows " + saved, saved.get(0).getId() > saved.get(1).getId());
        assertTrue("rows " + saved, saved.get(1).getId() > saved.get(2).getId());
    }

    @Test
    public void deletingARowThatIsNotThereDeletesNothing() {
        assertEquals(2, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withHour(17)))));
        final List<SavedCheckIn> before = provider.getAllSaved();

        assertFalse(provider.deleteCheckIn(before.get(0).getId() + 1));
        assertFalse(provider.deleteCheckIn(0));
        assertFalse(provider.deleteCheckIn(-1));
        // A time is not a row: nothing is ever deleted by its time
        assertFalse(provider.deleteCheckIn(before.get(0).getMoment().toEpochMilli()));

        assertEquals(before, provider.getAllSaved());
    }

    @Test
    public void aCheckInIsOnlyDeletedOnce() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(17)));
        final List<SavedCheckIn> before = provider.getAllSaved();

        assertTrue(provider.deleteCheckIn(before.get(1).getId()));
        assertFalse(provider.deleteCheckIn(before.get(1).getId()));

        assertEquals(Collections.singletonList(before.get(0)), provider.getAllSaved());
    }

    // A confirmation dialog may still name a check-in that is gone by the time the user answers
    // it. Its row must not have become another check-in's in the meantime: the table's
    // AUTOINCREMENT is what keeps the row of the newest check-in from being handed out again.
    @Test
    public void theRowOfADeletedCheckInIsNeverGivenToALaterOne() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(17)));
        final long newest = provider.getAllSaved().get(0).getId();
        assertTrue(provider.deleteCheckIn(newest));

        assertTrue(CheckIns.save(provider, NINE_AM.withHour(18)));
        final SavedCheckIn later = provider.getAllSaved().get(0);

        assertEquals(moment(NINE_AM.withHour(18)), later.getMoment());
        assertTrue("row " + later.getId() + " after " + newest, later.getId() > newest);
        assertFalse(provider.deleteCheckIn(newest));
        assertEquals(Arrays.asList(NINE_AM.withHour(18), NINE_AM), provider.getAll());
    }

    // Also after the app was restarted in between
    @Test
    public void theRowOfADeletedCheckInIsNotGivenOutAgainAfterARestart() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        final long deleted = provider.getAllSaved().get(0).getId();
        assertTrue(provider.deleteCheckIn(deleted));
        assertEquals(Collections.emptyList(), provider.getAllSaved());

        ResetCheckInContentProviderRule.reset();
        final CheckInContentProvider restarted = CheckInContentProvider.getInstance(context);
        assertTrue(CheckIns.save(restarted, NINE_AM));

        assertTrue(restarted.getAllSaved().get(0).getId() > deleted);
    }

    // The duplicate rule is about what is saved, and a deleted check-in is not
    @Test
    public void aMinuteIsFreeAgainOnceItsCheckInIsDeleted() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        assertFalse(CheckIns.save(provider, NINE_AM));

        assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));

        assertTrue(CheckIns.save(provider, NINE_AM));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    @Test
    public void aMinuteWithTwoCheckInsIsStillTakenWhenOneOfThemIsDeleted() {
        assertEquals(2, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withSecond(30)))));

        assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));

        assertFalse(CheckIns.save(provider, NINE_AM));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // What importing an older export does after a delete: the file still has the check-in
    @Test
    public void aListBringsBackADeletedCheckInThatItHolds() {
        final List<Instant> exported = moments(NINE_AM, NINE_AM.withHour(17));
        assertEquals(2, provider.saveCheckIns(withoutZone(exported)));
        assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(1).getId()));

        assertEquals(1, provider.saveCheckIns(withoutZone(exported)));

        assertEquals(Arrays.asList(NINE_AM.withHour(17), NINE_AM), provider.getAll());
    }

    // But not one of two in the same minute: the one that is left makes both lines duplicates
    @Test
    public void aListDoesNotBringBackOneOfTwoCheckInsInAMinuteWhileTheOtherIsSaved() {
        final List<Instant> exported = moments(NINE_AM, NINE_AM);
        assertEquals(2, provider.saveCheckIns(withoutZone(exported)));
        assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));

        assertEquals(0, provider.saveCheckIns(withoutZone(exported)));

        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // The limits of an import are on what is saved, so a delete makes room under them
    @Test
    public void aDeleteMakesRoomUnderTheLimits() {
        assertEquals(2, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withHour(17)))));
        final List<Instant> oneMore = moments(NINE_AM.withHour(12));
        assertEquals(SaveResult.TooManyInAll.INSTANCE, provider.saveCheckIns(withoutZone(oneMore), inAll(2)));
        assertEquals(
                new SaveResult.TooManyOnOneDay(NINE_AM.toLocalDate()), provider.saveCheckIns(withoutZone(oneMore), onOneDay(2)));

        assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));

        assertEquals(new SaveResult.Saved(1), provider.saveCheckIns(withoutZone(oneMore), inAll(2)));
        assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));
        assertEquals(new SaveResult.Saved(1), provider.saveCheckIns(withoutZone(oneMore), onOneDay(2)));
    }

    // A full disk, say: the caller must hear of it, and nothing is half done
    @Test
    public void aDeleteTheDatabaseRefusesThrowsAndDeletesNothing() {
        assertEquals(2, provider.saveCheckIns(withoutZone(moments(NINE_AM, NINE_AM.withHour(17)))));
        final List<SavedCheckIn> before = provider.getAllSaved();
        Databases.refuseToDelete(context);

        assertThrows(SQLiteException.class, () -> provider.deleteCheckIn(before.get(0).getId()));

        assertEquals(before, provider.getAllSaved());
    }

    // ---- The time zone ----

    @Test
    public void aCheckInHasTheZoneThatThePhoneIsIn() {
        final LocalDate today = LocalDate.now();
        assertTrue(CheckIns.save(provider, today.atTime(9, 0)));

        // By plane, and saved there on the same day: that is where this one was made
        timeZone.moveTo("America/New_York");
        assertTrue(CheckIns.save(provider, LocalDate.now().atTime(23, 58)));
        // Tomorrow's, which there can be just before midnight
        assertTrue(CheckIns.save(provider, LocalDate.now().plusDays(1).atTime(0, 1)));

        final List<SavedCheckIn> inTheOrderTheyWereSaved = new ArrayList<>(provider.getAllSaved());
        inTheOrderTheyWereSaved.sort(Comparator.comparing(SavedCheckIn::getId));
        assertEquals(
                Arrays.asList("Europe/Amsterdam", "America/New_York", "America/New_York"),
                zonesOf(inTheOrderTheyWereSaved));
    }

    // At home again, the user adds what is missing on a day abroad
    @Test
    public void aTimeAddedToAnEarlierDayHasTheZoneOfTheOneItBelongsWith() {
        // Not in the order they were made in, as after an import
        assertEquals(3, provider.saveCheckIns(List.of(
                new CheckIn(moment(NINE_AM.withHour(17)), "Europe/London"),
                new CheckIn(moment(NINE_AM), "Europe/Athens"),
                new CheckIn(moment(NINE_AM.withHour(12)), "Europe/Paris"))));

        // Out
        assertEquals("Europe/Athens", zoneOfOneAddedAt(NINE_AM.withHour(11)));
        assertEquals("Europe/London", zoneOfOneAddedAt(NINE_AM.withHour(23).withMinute(59)));
        assertEquals("Europe/London", zoneOfOneAddedAt(NINE_AM.plusDays(1).withHour(1).withMinute(0)));
        // In
        assertEquals("Europe/London", zoneOfOneAddedAt(NINE_AM.withHour(16)));
        assertEquals("Europe/Athens", zoneOfOneAddedAt(NINE_AM.withHour(0).withMinute(0)));
        // In again, with nothing after it
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(18)));
        assertEquals("Europe/London", zoneOfOneAddedAt(NINE_AM.withHour(19)));
        // Of the days next to it, nothing
        assertEquals("Europe/Amsterdam", zoneOfOneAddedAt(NINE_AM.minusDays(1).withHour(22).withMinute(59)));
        assertEquals("Europe/Amsterdam", zoneOfOneAddedAt(NINE_AM.plusDays(1).withHour(1).withMinute(0)));
    }

    // A late shift in Tokyo, from six to half past two: one day on the clock here, and two there
    @Test
    public void aCheckOutAfterMidnightHasTheZoneOfItsCheckIn() {
        final ZonedDateTime in = NINE_AM.withHour(18).atZone(ZoneId.of("Asia/Tokyo"));
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(in.toInstant(), "Asia/Tokyo"))));

        assertEquals("Asia/Tokyo", zoneOfOneAdded(in.plusMinutes(510).withZoneSameInstant(ZoneId.systemDefault()), ZonedDateTime.now()));
        assertEquals("Asia/Tokyo", zoneOfOneAdded(in.plusHours(16).withZoneSameInstant(ZoneId.systemDefault()), ZonedDateTime.now()));
        // Too long for one shift
        assertEquals("Europe/Amsterdam", zoneOfOneAdded(in.plusHours(17).withZoneSameInstant(ZoneId.systemDefault()), ZonedDateTime.now()));
    }

    // Eight to ten here, then by plane, and from two to half past five there. The check-in there is the
    // one that was forgotten.
    @Test
    public void aCheckInAfterAFlightOnTheSameDayHasTheZoneOfItsCheckOut() {
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(8)));
        assertTrue(CheckIns.save(provider, NINE_AM.withHour(10)));
        timeZone.moveTo("America/New_York");
        final ZonedDateTime in = NINE_AM.withHour(14).atZone(ZoneId.systemDefault());

        // On the same day, which is over in Amsterdam by then
        assertEquals("America/New_York", zoneOfOneAdded(in, in.withHour(19)));

        // The check-out was not forgotten
        final ZonedDateTime out = in.plusMinutes(210);
        assertEquals("America/New_York", provider.saveAllNew(List.of(out), out).get(0).getZone());
        assertEquals("America/New_York", zoneOfOneAdded(in, in.plusDays(1)));
    }

    // Nine to six in Tokyo, looked at from New York: from the evening before to the early morning
    @Test
    public void aTimeAddedToADayFarAwayHasTheZoneOfThatDayAlsoWhereThatIsTwoDays() {
        final ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        final Instant in = NINE_AM.atZone(tokyo).toInstant();
        final Instant out = NINE_AM.withHour(18).atZone(tokyo).toInstant();
        timeZone.moveTo("America/New_York");
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(in, "Asia/Tokyo"))));

        final LocalDateTime outHere = LocalDateTime.ofInstant(out, ZoneId.systemDefault());
        assertEquals(NINE_AM.toLocalDate().minusDays(1), LocalDate.ofInstant(in, ZoneId.systemDefault()));
        assertEquals(NINE_AM.toLocalDate(), outHere.toLocalDate());
        assertEquals("Asia/Tokyo", zoneOfOneAddedAt(outHere));
        // The next morning there
        assertEquals("America/New_York", zoneOfOneAddedAt(outHere.plusHours(15)));

        // And the check-in to a check-out
        provider.deleteCheckIn(provider.getAllSaved().get(0).getId());
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(out, "Asia/Tokyo"))));
        assertEquals("Asia/Tokyo", zoneOfOneAddedAt(LocalDateTime.ofInstant(in, ZoneId.systemDefault())));
    }

    // That evening's flight leaves New York at half past midnight, by the clock here. The day after it is
    // one of here, with no time of its own yet.
    @Test
    public void aDayAfterAFlightIsOneOfHere() {
        final LocalDateTime outThere = NINE_AM.withHour(0).withMinute(30);
        assertEquals(2, provider.saveCheckIns(List.of(
                new CheckIn(moment(outThere.minusHours(9)), "America/New_York"),
                new CheckIn(moment(outThere), "America/New_York"))));

        assertEquals("Europe/Amsterdam", zoneOfOneAddedAt(NINE_AM));
    }

    // The user forgot to check out, and adds that where they have just landed
    @Test
    public void aTimeAddedRightAfterAFlightHasTheZoneOfItsDayIfThatIsOver() {
        final ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        final ZoneId losAngeles = ZoneId.of("America/Los_Angeles");
        final ZonedDateTime inTokyo = NINE_AM.atZone(tokyo);
        final ZonedDateTime inLosAngeles = NINE_AM.plusDays(9).atZone(losAngeles);
        assertEquals(2, provider.saveCheckIns(List.of(
                new CheckIn(inTokyo.toInstant(), "Asia/Tokyo"),
                new CheckIn(inLosAngeles.toInstant(), "America/Los_Angeles"))));

        // East: 6 PM in Tokyo is 1 AM in Los Angeles, on the day that it still is there at 6 PM
        final ZonedDateTime outOfTokyo = inTokyo.withHour(18).withZoneSameInstant(losAngeles);
        final ZonedDateTime landed = outOfTokyo.withHour(18);
        assertEquals(NINE_AM.toLocalDate(), landed.toLocalDate());
        assertEquals("Asia/Tokyo", zoneOfOneAdded(outOfTokyo, landed));
        // Now, and a few minutes ago
        assertEquals("America/Los_Angeles", zoneOfOneAdded(landed, landed));
        assertEquals("America/Los_Angeles", zoneOfOneAdded(landed.minusMinutes(5), landed));

        // West: at 2 PM in Tokyo it is still the evening before in Los Angeles. A time of today is more
        // likely one of here, until the day there is over as well.
        final ZonedDateTime outOfLosAngeles = inLosAngeles.withHour(17).withZoneSameInstant(tokyo);
        assertEquals("Asia/Tokyo", zoneOfOneAdded(outOfLosAngeles, outOfLosAngeles.withHour(14)));
        assertEquals("America/Los_Angeles", zoneOfOneAdded(outOfLosAngeles, outOfLosAngeles.withHour(18)));
    }

    // One of another phone's, from an import. Its day is then taken by the clock here.
    @Test
    public void aZoneThatThePhoneDoesNotKnowIsKeptForItsDay() {
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(moment(NINE_AM), "Mars/Olympus_Mons"))));

        assertEquals("Mars/Olympus_Mons", zoneOfOneAddedAt(NINE_AM.withHour(17)));
    }

    // Nobody knows where that day was, and the two of a pair must not end up in two places
    @Test
    public void aTimeAddedToADayWithoutZonesHasNone() {
        assertEquals(1, provider.saveCheckIns(withoutZone(moments(NINE_AM))));

        assertNull(zoneOfOneAddedAt(NINE_AM.withHour(17)));
        assertNull(zoneOfOneAddedAt(NINE_AM.withHour(8)));
    }

    // The day is over for the clock, but not for the user, who tapped the button before midnight
    @Test
    public void whichDayItIsForTheUserCountsAndNotTheClock() {
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(moment(NINE_AM), "Asia/Tokyo"))));
        final ZonedDateTime evening = NINE_AM.withHour(23).withMinute(59).atZone(ZoneId.systemDefault());

        final List<SavedCheckIn> saved = provider.saveAllNew(List.of(evening), evening);

        assertEquals("Europe/Amsterdam", saved.get(0).getZone());
    }

    // "Still checked in": the last minute of yesterday belongs to yesterday, the first of today is here
    @Test
    public void ofTheTwoAroundMidnightEachHasTheZoneOfItsDay() {
        final LocalDate today = NINE_AM.toLocalDate().plusDays(1);
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(moment(NINE_AM.withHour(22)), "Europe/London"))));
        final ZonedDateTime midnight = today.atStartOfDay(ZoneId.systemDefault());

        final List<SavedCheckIn> two = provider.saveAllNew(List.of(midnight.minusMinutes(1), midnight), midnight);

        assertEquals(Arrays.asList("Europe/London", "Europe/Amsterdam"), zonesOf(two));
        assertEquals(two.get(1), provider.getAllSaved().get(0));
    }

    // One zone all year, also where the clock shows a time twice or not at all
    @Test
    public void bothNightsThatTheClocksChangeAreInOneZone() {
        final ZoneId amsterdam = ZoneId.systemDefault();
        final ZonedDateTime first = LocalDateTime.of(2025, 10, 26, 2, 30).atZone(amsterdam);
        final ZonedDateTime second = first.withLaterOffsetAtOverlap();
        final ZonedDateTime skipped = LocalDateTime.of(2025, 3, 30, 2, 30).atZone(amsterdam);
        for (ZonedDateTime moment : List.of(first, second, skipped)) {
            assertEquals("Europe/Amsterdam",
                    provider.saveAllNew(List.of(moment), moment).get(0).getZone());
        }

        assertEquals(
                Arrays.asList(
                        Instant.parse("2025-10-26T01:30:00Z"), Instant.parse("2025-10-26T00:30:00Z"),
                        Instant.parse("2025-03-30T01:30:00Z")),
                provider.getAllInstants());
    }

    @Test
    public void aListIsSavedWithTheZonesItHas() {
        final List<CheckIn> list = List.of(
                new CheckIn(moment(NINE_AM.withHour(17)), null),
                new CheckIn(moment(NINE_AM.withHour(12)), "Mars/Olympus_Mons"),
                new CheckIn(moment(NINE_AM), "Asia/Tokyo"));

        assertEquals(3, provider.saveCheckIns(list));

        assertEquals(list, CheckIns.allOf(provider));
    }

    private String zoneOfOneAddedAt(LocalDateTime time) {
        return zoneOfOneAdded(time.atZone(ZoneId.systemDefault()), ZonedDateTime.now());
    }

    private String zoneOfOneAdded(ZonedDateTime moment, ZonedDateTime now) {
        final SavedCheckIn added = provider.saveAllNew(List.of(moment), now).get(0);
        assertTrue(provider.deleteCheckIn(added.getId()));
        return added.getZone();
    }

    private static List<String> zonesOf(List<SavedCheckIn> saved) {
        final List<String> zones = new ArrayList<>();
        for (SavedCheckIn checkIn : saved) {
            zones.add(checkIn.getZone());
        }
        return zones;
    }

    // ---- Moments, not local times ----

    @Test
    public void getAllInstantsReturnsTheMomentsNewestFirst() {
        assertTrue(CheckIns.save(provider, NINE_AM));
        assertEquals(2, provider.saveCheckIns(withoutZone(Arrays.asList(
                Instant.parse("2031-05-06T07:08:09.123Z"), Instant.parse("1999-12-31T23:59:59Z")))));

        assertEquals(
                Arrays.asList(
                        Instant.parse("2031-05-06T07:08:09.123Z"), moment(NINE_AM), Instant.parse("1999-12-31T23:59:59Z")),
                provider.getAllInstants());
    }

    // The night the clocks go back in New York, 01:30 comes twice, an hour apart. They are two
    // check-ins, though the list shows both as 01:30.
    @Test
    public void theTwoHalfPastOnesOfTheNightTheClocksGoBackAreBothSaved() {
        timeZone.moveTo("America/New_York");
        final Instant first = Instant.parse("2025-11-02T05:30:00Z");
        final Instant second = Instant.parse("2025-11-02T06:30:00Z");

        assertEquals(1, provider.saveCheckIns(withoutZone(Collections.singletonList(first))));
        assertEquals(1, provider.saveCheckIns(withoutZone(Collections.singletonList(second))));

        assertEquals(Arrays.asList(second, first), provider.getAllInstants());
        final LocalDateTime halfPastOne = LocalDateTime.of(2025, 11, 2, 1, 30);
        assertEquals(Arrays.asList(halfPastOne, halfPastOne), provider.getAll());
        // A check-in made in the app at 01:30 that night is the first of the two
        assertFalse(CheckIns.save(provider, halfPastOne));
    }

    // Moments before 1970 are negative numbers in the database, and a minute still starts at
    // its first second
    @Test
    public void theDuplicateRuleHoldsBefore1970() {
        assertEquals(1, provider.saveCheckIns(withoutZone(Collections.singletonList(Instant.parse("1969-12-31T23:59:30Z")))));

        assertEquals(0, provider.saveCheckIns(withoutZone(Arrays.asList(
                Instant.parse("1969-12-31T23:59:00Z"), Instant.parse("1969-12-31T23:59:59.999Z")))));
        assertEquals(2, provider.saveCheckIns(withoutZone(Arrays.asList(
                Instant.parse("1969-12-31T23:58:59.999Z"), Instant.parse("1970-01-01T00:00:00Z")))));
    }

    // The same moments, read as local times where the phone is now
    @Test
    public void getAllFollowsThePhonesTimeZone() {
        timeZone.moveTo("America/New_York");
        assertTrue(CheckIns.save(provider, NINE_AM));

        timeZone.moveTo("America/Los_Angeles");

        assertEquals(Collections.singletonList(NINE_AM.withHour(6)), provider.getAll());
        assertEquals(Collections.singletonList(Instant.parse("2026-01-05T14:00:00Z")), provider.getAllInstants());
        // 09:00 in Los Angeles is another minute
        assertTrue(CheckIns.save(provider, NINE_AM));
    }

    // The provider outlives the activity that first asks for it, so it must not keep that
    // activity's context
    @Test
    public void providerUsesTheApplicationContextNotTheCallers() {
        final Context callersContext = new ContextWrapper(context) {
            @Override
            public File getDatabasePath(String name) {
                throw new AssertionError("the database was opened through the caller's context");
            }
        };
        ResetCheckInContentProviderRule.reset();

        CheckInContentProvider fromCaller = CheckInContentProvider.getInstance(callersContext);

        assertTrue(CheckIns.save(fromCaller, NINE_AM));
    }

    @Test
    public void getInstanceReturnsTheSameProvider() {
        assertSame(provider, CheckInContentProvider.getInstance(context));
    }

    @Test
    public void checkInsPersistAcrossProviderInstances() {
        assertTrue(CheckIns.save(provider, NINE_AM));

        ResetCheckInContentProviderRule.reset();
        CheckInContentProvider reopened = CheckInContentProvider.getInstance(context);

        assertEquals(Collections.singletonList(NINE_AM), reopened.getAll());
    }

    private static CheckInLimits inAll(int most) {
        return new CheckInLimits(most, Integer.MAX_VALUE);
    }

    private static CheckInLimits onOneDay(int most) {
        return new CheckInLimits(Integer.MAX_VALUE, most);
    }

    /** The moment the phone's clock shows {@code localTime}, where the phone is now. */
    private static Instant moment(LocalDateTime localTime) {
        return localTime.atZone(ZoneId.systemDefault()).toInstant();
    }

    private static List<Instant> momentsOf(List<SavedCheckIn> saved) {
        final List<Instant> moments = new ArrayList<>();
        for (SavedCheckIn checkIn : saved) {
            moments.add(checkIn.getMoment());
        }
        return moments;
    }

    private static List<Instant> moments(LocalDateTime... localTimes) {
        final List<Instant> moments = new ArrayList<>(localTimes.length);
        for (LocalDateTime localTime : localTimes) {
            moments.add(moment(localTime));
        }
        return moments;
    }
}
