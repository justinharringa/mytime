package com.harringa.mytime;

import static com.harringa.mytime.testing.CheckIns.withoutZone;
import static com.harringa.mytime.CheckInDaysKt.dayTotal;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckIn;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;
import com.harringa.mytime.view.ListedCheckIn;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.CoroutineScopeKt;
import kotlinx.coroutines.Dispatchers;
import kotlinx.coroutines.ExecutorCoroutineDispatcher;
import kotlinx.coroutines.ExecutorsKt;
import kotlinx.coroutines.Job;

/**
 * The check-ins of the list and the delete of one of them, with no screen: what
 * {@link MyTimeMainActivityUndoTest} tests through the screen, here asked for directly.
 */
@RunWith(RobolectricTestRunner.class)
public class CheckInDaysTest {

    // A Monday, long past
    private static final LocalDate DAY = LocalDate.of(2026, 1, 5);
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    private final Context context = ApplicationProvider.getApplicationContext();
    private final ExecutorService databaseThread = Executors.newSingleThreadExecutor();
    private final ExecutorCoroutineDispatcher databaseDispatcher = ExecutorsKt.from(databaseThread);
    private final ExecutorService otherThread = Executors.newSingleThreadExecutor();
    private CheckInContentProvider provider;
    private TransferOutcomes outcomes;
    private CheckInDays days;

    @Before
    public void setUp() {
        provider = CheckInContentProvider.getInstance(context);
        outcomes = TransferOutcomes.of((Application) context);
        // A scope with threads of its own: the database thread is the one that CheckInDays is
        // given as such, whatever the scope would run on
        days = new CheckInDays(
                provider, outcomes, CoroutineScopeKt.CoroutineScope(Dispatchers.getDefault()), databaseDispatcher);
    }

    @After
    public void tearDown() {
        databaseThread.shutdownNow();
        otherThread.shutdownNow();
    }

    // ---- Deleting ----

    @Test
    public void deleteDeletesTheCheckInOfThatRowAndNoOther() throws Exception {
        save(DAY.atTime(9, 0), DAY.atTime(12, 0), DAY.atTime(17, 30));
        final List<ListedCheckIn> day = load().get(DAY);

        join(days.delete(day.get(1)));

        assertEquals(List.of(day.get(0), day.get(2)), load().get(DAY));
    }

    // By its row, not its time: an old version of the app could save two at the same moment
    @Test
    public void ofTwoCheckInsAtTheSameMomentDeleteTakesOnlyTheOneItIsGiven() throws Exception {
        save(DAY.atTime(9, 0), DAY.atTime(9, 0));
        final List<ListedCheckIn> day = load().get(DAY);
        assertEquals(2, day.size());

        join(days.delete(day.get(1)));

        assertEquals(List.of(day.get(0)), load().get(DAY));
    }

    // Behind whatever the database thread is doing, an import say, and never in the middle of
    // it. And a list that is asked for after a delete is read after it, without anyone waiting
    // for the delete first: that is what shows the day's new total right away.
    @Test
    public void aDeleteWaitsForItsTurnOnTheDatabaseThreadAndALoadAfterItFollowsIt() throws Exception {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        final ListedCheckIn nine = load().get(DAY).get(0);
        final CountDownLatch otherWork = occupyTheDatabaseThread();
        final Future<Map<LocalDate, List<ListedCheckIn>>> loaded;
        try {
            final Job delete = days.delete(nine);
            loaded = otherThread.submit((Callable<Map<LocalDate, List<ListedCheckIn>>>) this::load);

            Thread.sleep(300);
            assertTrue(delete.isActive());
            assertFalse(loaded.isDone());
            // Read on this thread, which waits for nothing
            assertEquals(List.of(DAY.atTime(17, 30), DAY.atTime(9, 0)), provider.getAll());
        } finally {
            otherWork.countDown();
        }

        assertEquals(List.of(DAY.atTime(17, 30)), times(loaded.get(10, TimeUnit.SECONDS).get(DAY)));
    }

    // One of another phone's, from an import, and one from before the app saved it
    @Test
    public void aCheckInWithoutAZoneThatIsKnownIsOnThePhonesClock() throws Exception {
        final Instant nine = DAY.atTime(9, 0).atZone(NEW_YORK).toInstant();
        provider.saveCheckIns(List.of(
                new CheckIn(nine, "Mars/Olympus_Mons"), new CheckIn(nine.plusSeconds(3600), null),
                new CheckIn(nine.plusSeconds(7200), "America/Los_Angeles")));

        assertEquals(List.of(DAY.atTime(9, 0), DAY.atTime(10, 0), DAY.atTime(8, 0)), times(load(NEW_YORK).get(DAY)));
        assertEquals(
                List.of(DAY.atTime(8, 0), DAY.atTime(9, 0), DAY.atTime(8, 0)),
                times(load(ZoneId.of("America/Chicago")).get(DAY)));
    }

    // A full disk, say. The user has been told it is deleted by its going from the list, so
    // they must be told that it is not.
    @Test
    public void aDeleteTheDatabaseRefusesIsReportedAndTheCheckInStays() throws Exception {
        save(DAY.atTime(9, 0));
        Databases.refuseToDelete(context);
        final ListedCheckIn nine = load().get(DAY).get(0);

        join(days.delete(nine));

        final List<TransferOutcome> reported = new ArrayList<>();
        for (TransferOutcomes.Unseen unseen : outcomes.getUnseen().getValue()) {
            reported.add(unseen.getOutcome());
        }
        assertEquals(List.of(new TransferOutcome.CheckInNotDeleted(DAY.atTime(9, 0).atZone(NEW_YORK))), reported);
        assertEquals(List.of(nine), load().get(DAY));
    }

    @Test
    public void aDeleteThatWorksReportsNothing() throws Exception {
        save(DAY.atTime(9, 0));

        join(days.delete(load().get(DAY).get(0)));

        assertTrue(outcomes.getUnseen().getValue().isEmpty());
        assertTrue(load().isEmpty());
    }

    // The question about it was still on screen, or it was asked twice
    @Test
    public void deletingACheckInThatIsGoneAlreadyDeletesNothingAndReportsNothing() throws Exception {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        final List<ListedCheckIn> day = load().get(DAY);
        join(days.delete(day.get(0)));

        join(days.delete(day.get(0)));

        assertEquals(List.of(day.get(1)), load().get(DAY));
        assertTrue(outcomes.getUnseen().getValue().isEmpty());
    }

    // ---- The days ----

    @Test
    public void theDaysComeNewestFirstAndEachDaysCheckInsEarliestFirst() throws Exception {
        save(DAY.atTime(17, 30), DAY.plusDays(1).atTime(10, 0), DAY.atTime(9, 0), DAY.plusDays(1).atTime(8, 0));

        final Map<LocalDate, List<ListedCheckIn>> loaded = load();

        assertEquals(List.of(DAY.plusDays(1), DAY), new ArrayList<>(loaded.keySet()));
        assertEquals(List.of(DAY.plusDays(1).atTime(8, 0), DAY.plusDays(1).atTime(10, 0)), times(loaded.get(DAY.plusDays(1))));
        assertEquals(List.of(DAY.atTime(9, 0), DAY.atTime(17, 30)), times(loaded.get(DAY)));
    }

    // In the same places every time the list is loaded, so that the one the user picks from
    // the list is the one that was shown there
    @Test
    public void checkInsAtTheSameTimeComeInTheOrderTheyWereSaved() throws Exception {
        save(DAY.atTime(9, 0), DAY.atTime(9, 0), DAY.atTime(9, 0));

        final List<ListedCheckIn> day = load().get(DAY);

        assertEquals(3, day.size());
        assertTrue(day.get(0).getId() < day.get(1).getId());
        assertTrue(day.get(1).getId() < day.get(2).getId());
        assertEquals(day, load().get(DAY));
    }

    // A check-in belongs to the day it is on the clock of the place asked for
    @Test
    public void aDayIsADayOnTheClockOfTheZoneAskedFor() throws Exception {
        save(DAY.atTime(22, 0));

        final Map<LocalDate, List<ListedCheckIn>> inNewYork = load();
        final Map<LocalDate, List<ListedCheckIn>> inParis = load(ZoneId.of("Europe/Paris"));

        assertEquals(List.of(DAY.atTime(22, 0)), times(inNewYork.get(DAY)));
        assertEquals(List.of(DAY.plusDays(1).atTime(4, 0)), times(inParis.get(DAY.plusDays(1))));
    }

    // ---- A day's total ----

    @Test
    public void aDaysTotalIsTheTimeBetweenItsCheckInsTwoByTwo() {
        assertEquals(
                Duration.ofHours(7).plusMinutes(30),
                total(
                        List.of(DAY.atTime(9, 0), DAY.atTime(12, 0), DAY.atTime(13, 0), DAY.atTime(17, 30)),
                        DAY.plusDays(3)));
    }

    // Nobody is still at work on a day that is over: a check-in without its pair is a missing one
    @Test
    public void aDayThatIsOverHasNoTotalWhileACheckInIsMissing() {
        assertNull(total(List.of(DAY.atTime(9, 0), DAY.atTime(12, 0), DAY.atTime(17, 30)), DAY.plusDays(1)));
        assertNull(total(List.of(DAY.atTime(9, 0)), DAY.plusDays(1)));
        assertNull(total(List.of(DAY.atTime(0, 0)), DAY.plusDays(1)));
    }

    // Just before midnight a check-in can be for the first minutes of tomorrow. Nothing is
    // missing on a day that has yet to come.
    @Test
    public void aDayThatIsYetToComeIsNotMissingACheckIn() {
        for (LocalDateTime first : List.of(DAY.atTime(0, 0), DAY.atTime(0, 5))) {
            assertEquals(Duration.ZERO, total(List.of(first), DAY.minusDays(1)));
        }
    }

    // The last check-in of today may be the one that is still open
    @Test
    public void todayHasATotalAlsoWithACheckInThatHasNoPairYet() {
        assertEquals(
                Duration.ofHours(3),
                total(List.of(DAY.atTime(9, 0), DAY.atTime(12, 0), DAY.atTime(13, 0)), DAY));
    }

    // What the list does after a delete, without the list: the day is loaded again and its
    // total is that of the check-ins that are left
    @Test
    public void afterADeleteTheDayThatIsLoadedHasTheTotalOfWhatIsLeft() throws Exception {
        save(DAY.atTime(9, 0), DAY.atTime(12, 0), DAY.atTime(17, 30));
        final List<ListedCheckIn> before = load().get(DAY);
        assertNull(total(times(before), DAY.plusDays(1)));

        days.delete(before.get(2));

        assertEquals(Duration.ofHours(3), total(times(load().get(DAY)), DAY.plusDays(1)));
    }

    // The clock has 01:30 twice that night, and it is an hour between the two
    @Test
    public void onTheDayTheClocksGoBackTheDayIsInTheOrderAndHasTheTotalOfTheTimeThatPassed() throws Exception {
        final LocalDate sunday = LocalDate.of(2026, 11, 1);
        final Instant first = sunday.atTime(1, 30).atZone(NEW_YORK).toInstant();
        provider.saveCheckIns(withoutZone(List.of(
                first.plusSeconds(60 * 60), first, first.plusSeconds(70 * 60), first.plusSeconds(20 * 60))));

        final List<ListedCheckIn> day = load().get(sunday);

        assertEquals(List.of(sunday.atTime(1, 30), sunday.atTime(1, 50), sunday.atTime(1, 30), sunday.atTime(1, 40)),
                times(day));
        assertEquals(Duration.ofMinutes(30), dayTotal(
                day.stream().map(ListedCheckIn::getMoment).collect(Collectors.toList()), sunday.plusDays(1)));
    }

    // ---- Helpers ----

    private static Duration total(List<LocalDateTime> day, LocalDate today) {
        return dayTotal(day.stream().map(time -> time.atZone(NEW_YORK)).collect(Collectors.toList()), today);
    }

    private void save(LocalDateTime... checkIns) {
        final List<Instant> moments = new ArrayList<>();
        for (LocalDateTime checkIn : checkIns) {
            moments.add(checkIn.atZone(NEW_YORK).toInstant());
        }
        assertEquals(checkIns.length, provider.saveCheckIns(withoutZone(moments)));
    }

    private Map<LocalDate, List<ListedCheckIn>> load() throws InterruptedException {
        return load(NEW_YORK);
    }

    /** Waits for the days, as a screen's coroutine does. In the order they were loaded in. */
    private Map<LocalDate, List<ListedCheckIn>> load(ZoneId zone) throws InterruptedException {
        final List<DaysOfAList> loaded = BuildersKt.runBlocking(
                EmptyCoroutineContext.INSTANCE, (scope, continuation) -> days.load(zone, continuation));
        assertEquals(1, loaded.size());
        return new LinkedHashMap<>(loaded.get(0).getDays());
    }

    private static void join(Job job) throws InterruptedException {
        BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE, (scope, continuation) -> job.join(continuation));
    }

    private static List<LocalDateTime> times(List<ListedCheckIn> day) {
        if (day == null) {
            return Collections.emptyList();
        }
        final List<LocalDateTime> times = new ArrayList<>();
        for (ListedCheckIn checkIn : day) {
            times.add(checkIn.getDateTime());
        }
        return times;
    }

    private CountDownLatch occupyTheDatabaseThread() throws InterruptedException {
        final CountDownLatch occupied = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        databaseThread.execute(() -> {
            occupied.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        occupied.await();
        return release;
    }
}
