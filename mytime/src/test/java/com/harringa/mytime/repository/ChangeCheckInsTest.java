package com.harringa.mytime.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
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

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import kotlin.ranges.RangesKt;

/** All that the user has changed about a day, saved in one go, and taken back in one. */
@RunWith(RobolectricTestRunner.class)
public class ChangeCheckInsTest {

    private static final ZoneId HOME = ZoneId.of("Europe/Amsterdam");
    private static final LocalDate DAY = LocalDate.of(2026, 1, 5);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule(HOME.getId());

    private final Context context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;

    @Before
    public void saveADay() {
        provider = CheckInContentProvider.getInstance(context);
        for (int hour : new int[] {9, 12, 13, 17}) {
            assertTrue(CheckIns.save(provider, DAY.atTime(hour, 0)));
        }
    }

    @Test
    public void allOfItIsSavedAtOnceAndAllOfItIsTakenBack() {
        final List<String> before = everything();

        final ChangedCheckIns changed = change(
                Map.of(at(17, 0), at(18, 30)),
                Set.of(at(12, 0), at(13, 0)),
                at(10, 0), at(10, 15));

        assertNotNull(changed);
        assertDay("09:00", "10:00", "10:15", "18:30");
        assertTrue(provider.undo(changed));
        assertEquals(before, everything());
    }

    // One of the two without the other would turn in into out for the rest of the day
    @Test
    public void nothingIsSavedIfAnyOfItIsRefused() {
        final List<String> before = everything();
        Databases.refuseToSave(context, at(10, 15).toInstant());

        assertThrows(SQLiteException.class, () -> change(
                Map.of(at(17, 0), at(18, 30)), Set.of(at(12, 0)), at(10, 0), at(10, 15)));

        assertEquals(before, everything());
    }

    @Test
    public void nothingIsDeletedIfATimeCannotBeChanged() {
        final List<String> before = everything();
        Databases.refuseToChange(context);

        assertThrows(SQLiteException.class, () -> change(Map.of(at(17, 0), at(18, 30)), Set.of(at(12, 0))));

        assertEquals(before, everything());
    }

    @Test
    public void nothingIsTakenBackIfAnyOfItIsRefused() {
        final ChangedCheckIns changed = change(Map.of(at(17, 0), at(18, 30)), Set.of(at(12, 0)), at(10, 0));
        final List<String> after = everything();
        // The last of what an undo puts back
        Databases.refuseToSave(context, at(17, 0).toInstant());

        assertThrows(SQLiteException.class, () -> provider.undo(changed));

        assertEquals(after, everything());
    }

    @Test
    public void aTimeStaysInItsRowWithItsZone() {
        final Instant moment = at(17, 0).toInstant();
        final long id = idAt(at(17, 0));

        assertNotNull(change(Map.of(at(17, 0), at(18, 30)), Set.of()));

        final SavedCheckIn moved = provider.getAllSaved().get(0);
        assertEquals(id, moved.getId());
        assertEquals(moment.plusSeconds(90 * 60), moved.getMoment());
        assertEquals(HOME.getId(), moved.getZone());
    }

    // Whoever has gone home since adds a time to a day in Tokyo that is one of there
    @Test
    public void aNewTimeHasTheZoneThatTheDayWasIn() {
        final ZonedDateTime inTokyo = DAY.minusDays(3).atTime(9, 0).atZone(ZoneId.of("Asia/Tokyo"));

        assertNotNull(change(Map.of(), Set.of(), inTokyo));

        final List<SavedCheckIn> saved = provider.getAllSaved();
        assertEquals("Asia/Tokyo", saved.get(saved.size() - 1).getZone());
    }

    // Later versions fill these. This one does not know what is in them, and must not lose it.
    @Test
    public void anUndoBringsBackTheColumnsThatThisVersionDoesNotUse() {
        execute("UPDATE " + DatabaseHelper.CHECKIN_TABLE + " SET day = '2026-01-04', list = 7 WHERE "
                + DatabaseHelper.CHECKIN_DATETIME + " IN (" + at(12, 0).toInstant().toEpochMilli() + ", "
                + at(17, 0).toInstant().toEpochMilli() + ")");
        final List<String> before = everything();

        final ChangedCheckIns changed = change(Map.of(at(17, 0), at(18, 30)), Set.of(at(12, 0)));
        assertTrue(everything().toString(), everything().toString().contains("list=7"));
        assertTrue(provider.undo(changed));

        assertEquals(before, everything());
    }

    // ---- Something else has changed them since ----

    @Test
    public void nothingIsSavedIfOneHasGoneSinceTheUserSawIt() {
        final CheckInChanges changes = changes(Map.of(at(17, 0), at(18, 30)), Set.of(at(12, 0)), at(10, 0));
        provider.deleteCheckIn(idAt(at(12, 0)));
        final List<String> before = everything();

        assertNull(provider.change(changes, now()));

        assertEquals(before, everything());
    }

    @Test
    public void nothingIsSavedIfOneIsAnotherTimeThanTheUserSaw() {
        final CheckInChanges changes = changes(Map.of(), Set.of(at(12, 0)), at(10, 0));
        assertNotNull(change(Map.of(at(12, 0), at(12, 5)), Set.of()));
        final List<String> before = everything();

        assertNull(provider.change(changes, now()));

        assertEquals(before, everything());
    }

    @Test
    public void nothingIsSavedIfAMinuteHasOneAlready() {
        final List<String> before = everything();

        assertNull(change(Map.of(), Set.of(at(12, 0)), at(10, 0), at(13, 0).plusSeconds(20)));
        assertNull(change(Map.of(at(12, 0), at(13, 0)), Set.of()));
        // Nor if two of the changes would share one
        assertNull(change(Map.of(at(12, 0), at(10, 0)), Set.of(), at(10, 0)));

        assertEquals(before, everything());
    }

    @Test
    public void oneThatGoesMakesRoomForAnother() {
        final ChangedCheckIns changed =
                change(Map.of(at(12, 0), at(13, 0), at(13, 0), at(12, 0)), Set.of(at(9, 0)), at(9, 0).plusSeconds(1));

        assertNotNull(changed);
        assertDay("09:00", "12:00", "13:00", "17:00");
        assertTrue(provider.undo(changed));
        assertDay("09:00", "12:00", "13:00", "17:00");
    }

    @Test
    public void nothingIsTakenBackOnceAnyOfItHasChanged() {
        final ChangedCheckIns first = change(Map.of(at(17, 0), at(18, 30)), Set.of(at(12, 0)), at(10, 0));
        assertNotNull(change(Map.of(at(18, 30), at(18, 45)), Set.of()));
        final List<String> after = everything();

        assertFalse(provider.undo(first));

        assertEquals(after, everything());
    }

    @Test
    public void nothingIsTakenBackOnceAMinuteHasAnother() {
        final ChangedCheckIns changed = change(Map.of(), Set.of(at(12, 0)), at(10, 0));
        assertTrue(CheckIns.save(provider, DAY.atTime(12, 0)));
        final List<String> after = everything();

        assertFalse(provider.undo(changed));

        assertEquals(after, everything());
    }

    @Test
    public void whatIsSavedElsewhereInTheMeantimeStays() {
        final ChangedCheckIns changed = change(Map.of(), Set.of(at(12, 0), at(13, 0)));
        assertTrue(CheckIns.save(provider, DAY.plusDays(1).atTime(9, 0)));

        assertTrue(provider.undo(changed));

        assertEquals(5, provider.getAll().size());
        assertTrue(provider.getAll().contains(DAY.plusDays(1).atTime(9, 0)));
    }

    // Older versions saved a second one in a minute. The row of the one says nothing of the other.
    @Test
    public void ofTwoInTheSameMinuteOneGoesAndComesBack() {
        final Instant eight = at(8, 0).toInstant();
        // The lines of one file are not held against each other
        assertEquals(2, provider.saveCheckIns(List.of(new CheckIn(eight, null), new CheckIn(eight, null))));
        final List<String> before = everything();
        final List<Long> both = new ArrayList<>();
        for (SavedCheckIn saved : provider.getAllSaved()) {
            if (saved.getMoment().equals(eight)) {
                both.add(saved.getId());
            }
        }
        assertEquals(2, both.size());
        for (long id : both) {
            final ChangedCheckIns changed = provider.change(
                    new CheckInChanges(Map.of(id, eight), Map.of(), Set.of(id), List.of()), now());

            assertNotNull(changed);
            assertEquals(5, provider.getAll().size());
            assertTrue(provider.undo(changed));
            assertEquals(before, everything());
        }
    }

    // It would turn what comes after it from in to out
    @Test
    public void nothingIsChangedIfThereIsOneMoreAroundItThanTheUserHasSeen() {
        final Map<Long, Instant> seen = new HashMap<>();
        for (SavedCheckIn saved : provider.getAllSaved()) {
            seen.put(saved.getId(), saved.getMoment());
        }
        final CheckInChanges changes = new CheckInChanges(seen, Map.of(), Set.of(), List.of(new CheckInChanges.Added(at(15, 0)), new CheckInChanges.Added(at(15, 20))),
                RangesKt.rangeTo(at(0, 0).toInstant(), at(23, 59).toInstant()));
        provider.saveCheckIns(List.of(new CheckIn(at(14, 30).toInstant(), null)));
        final List<String> before = everything();

        assertNull(provider.change(changes, now()));
        assertEquals(before, everything());
    }

    // A check-out that was forgotten, after midnight: the whole of the shift says which day it is of
    @Test
    public void theDayOfAShiftIsSavedWithTheChangeAndTakenBackWithIt() {
        assertNotNull(change(Map.of(), Set.of(at(9, 0), at(12, 0), at(13, 0))));
        final long in = idAt(at(17, 0));
        final List<String> before = everything();
        final ZonedDateTime night = at(0, 0).plusDays(1).plusHours(1);

        final ChangedCheckIns changed = provider.change(new CheckInChanges(
                Map.of(in, at(17, 0).toInstant()), Map.of(), Set.of(),
                List.of(new CheckInChanges.Added(night, DAY, List.of(in))), null, Collections.singletonMap(in, DAY)), now());

        assertNotNull(changed);
        assertEquals(List.of(new CheckIn(night.toInstant(), HOME.getId(), DAY), new CheckIn(at(17, 0).toInstant(), HOME.getId(), DAY)),
                CheckIns.allOf(provider));
        assertTrue(provider.undo(changed));
        assertEquals(before, everything());
    }

    // Moved to the other side of midnight, and back to where it needs no day
    @Test
    public void aTimeThatIsMovedCanGetADayAndLoseIt() {
        final long out = idAt(at(17, 0));
        final Instant night = at(17, 0).plusHours(8).toInstant();
        assertNotNull(provider.change(new CheckInChanges(Map.of(out, at(17, 0).toInstant()), Map.of(out, night), Set.of(), List.of(),
                null, Map.of(out, DAY)), now()));
        assertEquals(DAY, provider.getAllSaved().get(0).getDay());

        assertNotNull(provider.change(new CheckInChanges(Map.of(out, night), Map.of(out, at(17, 0).toInstant()), Set.of(), List.of(),
                null, Collections.singletonMap(out, null)), now()));
        assertNull(provider.getAllSaved().get(0).getDay());
    }

    // ---- Helpers ----

    private ChangedCheckIns change(
            Map<ZonedDateTime, ZonedDateTime> moved, Set<ZonedDateTime> deleted, ZonedDateTime... added) {
        return provider.change(changes(moved, deleted, added), now());
    }

    private CheckInChanges changes(
            Map<ZonedDateTime, ZonedDateTime> moved, Set<ZonedDateTime> deleted, ZonedDateTime... added) {
        final Map<Long, Instant> seen = new HashMap<>();
        final Map<Long, Instant> to = new HashMap<>();
        final Set<Long> gone = new HashSet<>();
        moved.forEach((from, moment) -> {
            seen.put(idAt(from), from.toInstant());
            to.put(idAt(from), moment.toInstant());
        });
        for (ZonedDateTime moment : deleted) {
            seen.put(idAt(moment), moment.toInstant());
            gone.add(idAt(moment));
        }
        return new CheckInChanges(seen, to, gone,
                Arrays.stream(added).map(CheckInChanges.Added::new).collect(Collectors.toList()));
    }

    private long idAt(ZonedDateTime moment) {
        return provider.getAllSaved().stream()
                .filter(saved -> saved.getMoment().equals(moment.toInstant()))
                .findFirst().orElseThrow().getId();
    }

    private static ZonedDateTime at(int hour, int minute) {
        return DAY.atTime(hour, minute).atZone(HOME);
    }

    private static ZonedDateTime now() {
        return ZonedDateTime.now();
    }

    private void assertDay(String... times) {
        final List<String> saved = new ArrayList<>();
        for (LocalDateTime time : provider.getAll()) {
            saved.add(time.toLocalTime().withSecond(0).toString());
        }
        Collections.reverse(saved);
        assertEquals(List.of(times), saved);
    }

    /** Every row, with all that is in it. */
    private List<String> everything() {
        final List<String> rows = new ArrayList<>();
        try (SQLiteDatabase database = open();
                Cursor cursor = database.query(
                        DatabaseHelper.CHECKIN_TABLE, null, null, null, null, null, DatabaseHelper.CHECKIN_ID)) {
            while (cursor.moveToNext()) {
                final StringBuilder row = new StringBuilder();
                for (String column : cursor.getColumnNames()) {
                    row.append(column).append('=').append(cursor.getString(cursor.getColumnIndex(column))).append(' ');
                }
                rows.add(row.toString());
            }
        }
        return rows;
    }

    private void execute(String sql) {
        try (SQLiteDatabase database = open()) {
            database.execSQL(sql);
        }
    }

    private SQLiteDatabase open() {
        return SQLiteDatabase.openDatabase(
                context.getDatabasePath(DatabaseHelper.DATABASE_NAME).getPath(), null, SQLiteDatabase.OPEN_READWRITE);
    }
}
