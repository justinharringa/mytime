package com.harringa.mytime.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.testing.ResetCheckInContentProviderRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class CheckInContentProviderTest {

    private static final LocalDateTime NINE_AM = LocalDateTime.of(2026, 1, 5, 9, 0);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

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
        assertTrue(provider.saveCheckIn(NINE_AM));
        assertTrue(provider.saveCheckIn(NINE_AM.withHour(17)));
        assertTrue(provider.saveCheckIn(NINE_AM.withHour(12)));

        assertEquals(
                Arrays.asList(NINE_AM.withHour(17), NINE_AM.withHour(12), NINE_AM),
                provider.getAll());
    }

    @Test
    public void checkInAtTheSameTimeIsSkippedAsDuplicate() {
        assertTrue(provider.saveCheckIn(NINE_AM));

        assertFalse(provider.saveCheckIn(NINE_AM));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // Check-ins are shown and totalled by the minute, so the next minute is a real check-in
    // (e.g. in at 09:00, out at 09:01), not a duplicate
    @Test
    public void checkInOneMinuteLaterIsNotADuplicate() {
        assertTrue(provider.saveCheckIn(NINE_AM));

        assertTrue(provider.saveCheckIn(NINE_AM.plusMinutes(1)));
        assertEquals(Arrays.asList(NINE_AM.plusMinutes(1), NINE_AM), provider.getAll());
    }

    @Test
    public void checkInOneMinuteEarlierIsNotADuplicate() {
        assertTrue(provider.saveCheckIn(NINE_AM));

        assertTrue(provider.saveCheckIn(NINE_AM.minusMinutes(1)));
        assertEquals(Arrays.asList(NINE_AM, NINE_AM.minusMinutes(1)), provider.getAll());
    }

    // Older versions of the app saved seconds too; a row at 09:00:30 is still "09:00"
    @Test
    public void checkInIsADuplicateOfARowWithSecondsInTheSameMinute() {
        final LocalDateTime withSeconds = NINE_AM.withSecond(30);
        assertTrue(provider.saveCheckIn(withSeconds));

        assertFalse(provider.saveCheckIn(NINE_AM));
        assertTrue(provider.saveCheckIn(NINE_AM.plusMinutes(1)));
        assertEquals(Arrays.asList(NINE_AM.plusMinutes(1), withSeconds), provider.getAll());
    }

    // The other way round: the new check-in has the seconds, the saved row does not
    @Test
    public void checkInWithSecondsIsADuplicateOfARowInTheSameMinute() {
        assertTrue(provider.saveCheckIn(NINE_AM));

        assertFalse(provider.saveCheckIn(NINE_AM.withSecond(30)));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    // ---- Saving several at once (an import) ----

    @Test
    public void savesEveryCheckInOfAListAndCountsThem() {
        assertEquals(3, provider.saveCheckIns(Arrays.asList(NINE_AM, NINE_AM.withHour(17), NINE_AM.withHour(12))));

        assertEquals(
                Arrays.asList(NINE_AM.withHour(17), NINE_AM.withHour(12), NINE_AM),
                provider.getAll());
    }

    @Test
    public void savingAnEmptyListSavesNothing() {
        assertTrue(provider.saveCheckIn(NINE_AM));

        assertEquals(0, provider.saveCheckIns(Collections.emptyList()));
        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
    }

    @Test
    public void aListKeepsItsSecondsAndMilliseconds() {
        final LocalDateTime withSeconds = NINE_AM.withSecond(30);
        final LocalDateTime withMilliseconds = NINE_AM.plusMinutes(1).withSecond(59).withNano(999_000_000);

        assertEquals(2, provider.saveCheckIns(Arrays.asList(withSeconds, withMilliseconds)));

        assertEquals(Arrays.asList(withMilliseconds, withSeconds), provider.getAll());
    }

    @Test
    public void aListSkipsTheCheckInsThatAreAlreadySaved() {
        assertTrue(provider.saveCheckIn(NINE_AM));
        assertTrue(provider.saveCheckIn(NINE_AM.withHour(17)));

        assertEquals(1, provider.saveCheckIns(Arrays.asList(NINE_AM, NINE_AM.withHour(12), NINE_AM.withHour(17))));

        assertEquals(
                Arrays.asList(NINE_AM.withHour(17), NINE_AM.withHour(12), NINE_AM),
                provider.getAll());
    }

    @Test
    public void savingTheSameListAgainSavesNothing() {
        final List<LocalDateTime> checkIns = Arrays.asList(NINE_AM, NINE_AM.plusMinutes(1), NINE_AM.withHour(17));
        assertEquals(3, provider.saveCheckIns(checkIns));

        assertEquals(0, provider.saveCheckIns(checkIns));
        assertEquals(Arrays.asList(NINE_AM.withHour(17), NINE_AM.plusMinutes(1), NINE_AM), provider.getAll());
    }

    // The same rule as for one check-in: the whole minute, whichever of the two has the seconds
    @Test
    public void aListSkipsACheckInInTheSameMinuteAsASavedOne() {
        assertTrue(provider.saveCheckIn(NINE_AM.withSecond(30)));
        assertTrue(provider.saveCheckIn(NINE_AM.withHour(17)));

        assertEquals(0, provider.saveCheckIns(Arrays.asList(
                NINE_AM, NINE_AM.withSecond(29), NINE_AM.withSecond(59).withNano(999_000_000),
                NINE_AM.withHour(17).withSecond(1))));

        assertEquals(Arrays.asList(NINE_AM.withHour(17), NINE_AM.withSecond(30)), provider.getAll());
    }

    @Test
    public void aListSavesTheMinutesNextToASavedOne() {
        assertTrue(provider.saveCheckIn(NINE_AM.withSecond(30)));

        assertEquals(2, provider.saveCheckIns(Arrays.asList(
                NINE_AM.minusMinutes(1).withSecond(59).withNano(999_000_000), NINE_AM.plusMinutes(1))));

        assertEquals(
                Arrays.asList(
                        NINE_AM.plusMinutes(1),
                        NINE_AM.withSecond(30),
                        NINE_AM.minusMinutes(1).withSecond(59).withNano(999_000_000)),
                provider.getAll());
    }

    // Within the list too: the first check-in of a minute is the one saved
    @Test
    public void aListSkipsItsOwnDuplicates() {
        assertEquals(2, provider.saveCheckIns(Arrays.asList(
                NINE_AM.withSecond(30), NINE_AM, NINE_AM.withSecond(45), NINE_AM.plusMinutes(1), NINE_AM.withSecond(30))));

        assertEquals(Arrays.asList(NINE_AM.plusMinutes(1), NINE_AM.withSecond(30)), provider.getAll());
    }

    @Test
    public void aCheckInAfterAListIsADuplicateOfWhatTheListSaved() {
        assertEquals(1, provider.saveCheckIns(Collections.singletonList(NINE_AM.withSecond(30))));

        assertFalse(provider.saveCheckIn(NINE_AM));
        assertEquals(Collections.singletonList(NINE_AM.withSecond(30)), provider.getAll());
    }

    // All or nothing: the year a billion cannot be stored, and is only found after the first
    // check-in of the list went in
    @Test
    public void aListThatCannotBeSavedInFullIsNotSavedAtAll() {
        assertTrue(provider.saveCheckIn(NINE_AM));

        assertThrows(ArithmeticException.class, () -> provider.saveCheckIns(Arrays.asList(
                NINE_AM.withHour(12), NINE_AM.withHour(17), LocalDateTime.MAX)));

        assertEquals(Collections.singletonList(NINE_AM), provider.getAll());
        // And the database still works
        assertTrue(provider.saveCheckIn(NINE_AM.withHour(12)));
        assertEquals(Arrays.asList(NINE_AM.withHour(12), NINE_AM), provider.getAll());
    }

    // An import of years of check-ins must not take a table scan per check-in
    @Test(timeout = 60_000)
    public void savesAVeryLongListOnTopOfAVeryLongList() {
        final int count = 50_000;
        final List<LocalDateTime> saved = new ArrayList<>(count);
        final List<LocalDateTime> overlapping = new ArrayList<>(count);
        // From 09:00 to 19:00 each day, hours no time zone skips when its clocks change
        for (int i = 0; i < count; i++) {
            // Every other minute
            saved.add(NINE_AM.plusDays(i / 300).plusMinutes(2 * (i % 300)));
            // Every minute, so every other one is in a minute that is already saved
            overlapping.add(NINE_AM.plusDays(i / 600).plusMinutes(i % 600).withSecond(30));
        }
        assertEquals(count, provider.saveCheckIns(saved));

        assertEquals(count / 2, provider.saveCheckIns(overlapping));

        final List<LocalDateTime> all = provider.getAll();
        assertEquals(count + count / 2, all.size());
        assertEquals(NINE_AM, all.get(all.size() - 1));
        assertEquals(NINE_AM.plusMinutes(1).withSecond(30), all.get(all.size() - 2));
        assertEquals(NINE_AM.plusMinutes(2), all.get(all.size() - 3));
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

        assertTrue(fromCaller.saveCheckIn(NINE_AM));
    }

    @Test
    public void getInstanceReturnsTheSameProvider() {
        assertSame(provider, CheckInContentProvider.getInstance(context));
    }

    @Test
    public void checkInsPersistAcrossProviderInstances() {
        assertTrue(provider.saveCheckIn(NINE_AM));

        ResetCheckInContentProviderRule.reset();
        CheckInContentProvider reopened = CheckInContentProvider.getInstance(context);

        assertEquals(Collections.singletonList(NINE_AM), reopened.getAll());
    }
}
