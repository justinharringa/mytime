package com.harringa.mytime.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteException;
import androidx.test.core.app.ApplicationProvider;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.TimeZoneRule;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Several lists in one database: what is done in one leaves the others as they are. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
public class TimeListsTest {

    private static final long WORK = TimeList.FIRST;
    private static final LocalDate DAY = LocalDate.of(2026, 1, 5);
    private static final ZonedDateTime NOW = DAY.atTime(20, 0).atZone(ZoneId.of("America/New_York"));

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    private final Context context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;
    private long guitar;

    @Before
    public void makeASecondList() {
        provider = CheckInContentProvider.getInstance(context);
        assertEquals(List.of(new TimeList(WORK, null)), provider.getLists());
        guitar = provider.addList("Guitar", "Work");
        assertEquals(List.of(new TimeList(WORK, "Work"), new TimeList(guitar, "Guitar")), provider.getLists());
    }

    // ---- What is saved in one ----

    @Test
    public void theSameMinuteCanBeSavedInEach() {
        assertNotNull(save(WORK, 9, 0));
        assertNotNull(save(guitar, 9, 0));

        assertNull(save(guitar, 9, 0));
        assertEquals(hours(9), times(WORK));
        assertEquals(hours(9), times(guitar));
    }

    @Test
    public void aCheckInIsNotSavedInAListThatIsGone() {
        assertTrue(provider.deleteList(guitar, 0));
        // Nor with the changes to a day that had none
        assertNull(provider.change(new CheckInChanges(guitar, Map.of(), Map.of(), Set.of(), List.of(new CheckInChanges.Added(NOW))), NOW));
        assertThrows(SQLiteException.class, () -> save(guitar, 9, 0));
        assertEquals(List.of(), provider.getAllSaved());
    }

    // One for a day that is over gets no zone if those of its day have none: those of its own list
    @Test
    public void theZoneThatIsNotKnownIsThatOfItsOwnList() {
        final LocalDateTime then = DAY.minusDays(3).atTime(9, 0);
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(moment(then), null)), WORK, "x"));

        assertEquals("America/New_York", provider.saveNew(guitar, at(then.withHour(17)), NOW).getCheckIn().getZone());
        assertNull(provider.saveNew(WORK, at(then.withHour(17)), NOW).getCheckIn().getZone());
    }

    @Test
    public void aChangeCannotTouchAnotherList() {
        final long in = save(WORK, 9, 0).getCheckIn().getId();
        save(guitar, 9, 0);
        final List<SavedCheckIn> before = provider.getAllSaved();
        final Instant nine = moment(DAY.atTime(9, 0));

        // Nor is it as the user has seen it, if it is in another list
        assertNull(provider.change(
                new CheckInChanges(guitar, Map.of(in, nine), Map.of(), Set.of(in), List.of()), NOW));
        assertEquals(before, provider.getAllSaved());
    }

    @Test
    public void aTimeIsMovedToAMinuteThatAnotherListHasAndBack() {
        final long in = save(WORK, 9, 0).getCheckIn().getId();
        save(guitar, 10, 0);
        final List<SavedCheckIn> before = provider.getAllSaved();

        final ChangedCheckIns changed = provider.change(new CheckInChanges(
                WORK, Map.of(in, moment(DAY.atTime(9, 0))), Map.of(in, moment(DAY.atTime(10, 0))), Set.of(),
                List.of(new CheckInChanges.Added(at(DAY.atTime(11, 0)))),
                // Those of the other list in it are none that the user would have had to see
                new kotlin.ranges.ClosedRange<Instant>() {
                    @Override public Instant getStart() { return moment(DAY.atStartOfDay()); }
                    @Override public Instant getEndInclusive() { return moment(DAY.atTime(23, 0)); }
                    @Override public boolean contains(Instant value) {
                        return !value.isBefore(getStart()) && !value.isAfter(getEndInclusive());
                    }
                    @Override public boolean isEmpty() { return false; }
                }), NOW);

        assertNotNull(changed);
        assertEquals(hours(10, 11), times(WORK));
        assertEquals(hours(10), times(guitar));
        // The minute that it comes back to is taken in the other list by now, which is no matter here
        final long other = save(guitar, 9, 0).getCheckIn().getId();
        assertTrue(provider.undo(changed));
        assertEquals(before, provider.getAllSaved().stream().filter(it -> it.getId() != other).toList());
    }

    @Test
    public void whatWasDeletedDoesNotComeBackIntoAListThatIsGone() {
        final long in = save(guitar, 9, 0).getCheckIn().getId();
        final ChangedCheckIns changed = provider.change(
                new CheckInChanges(guitar, Map.of(in, moment(DAY.atTime(9, 0))), Map.of(), Set.of(in), List.of()), NOW);
        assertTrue(provider.deleteList(guitar, 0));

        assertFalse(provider.undo(changed));
        assertEquals(List.of(), provider.getAllSaved());
    }

    // ---- The lists ----

    @Test
    public void noTwoHaveTheSameName() {
        assertNull(provider.addList("guitar"));
        assertNull(provider.addList("WORK"));
        assertFalse(provider.renameList(guitar, "work"));
        // Another way to write the same letter
        assertNotNull(provider.addList("\u00DCben"));
        assertNull(provider.addList("U\u0308ben"));

        assertTrue(provider.renameList(guitar, "GUITAR"));
        assertEquals("GUITAR", provider.getLists().get(1).getName());
        assertFalse(provider.renameList(99, "Other"));
    }

    @Test
    public void theFirstGetsItsNameTogetherWithTheSecond() {
        assertTrue(provider.deleteList(guitar, 0));
        ResetCheckInContentProviderRule.reset();
        context.deleteDatabase(DatabaseHelper.DATABASE_NAME);
        provider = CheckInContentProvider.getInstance(context);

        assertNull(provider.addList("Same", "same"));
        assertEquals(List.of(new TimeList(WORK, null)), provider.getLists());

        // An import has made one while the user was asked for both names
        save(WORK, 9, 0);
        importInto(WORK, in("Reading", 9));
        assertEquals("My list", provider.getLists().get(0).getName());
        assertNull(provider.addList("Guitar", "reading", "My list"));
        assertNotNull(provider.addList("Guitar", "Work", "My list"));
        assertEquals(List.of("Work", "Reading", "Guitar"), names());
        // Or it has named the first one as the file does: that stays
        startAnew();
        importInto(WORK, in("Office", 9), in("Piano", 9));
        assertNotNull(provider.addList("Guitar", "Work", "My list"));
        assertEquals(List.of("Office", "Piano", "Guitar"), names());
        // Or it has left the first one the name that the user was shown, and has changed
        startAnew();
        final long left = provider.addList("Old", "Work");
        assertTrue(provider.deleteList(left, 0));
        save(WORK, 7, 0);
        importInto(WORK, in("Reading", 9));
        assertNotNull(provider.addList("Piano", "Job", "Work"));
        assertEquals(List.of("Job", "Reading", "Piano"), names());
        // With one name in the file there is still one list
        startAnew();
        importInto(WORK, in("Office", 9));
        assertNotNull(provider.addList("Guitar", "Work", "My list"));
        assertEquals(List.of("Office", "Guitar"), names());
        // Or the list that the user was asked about is gone, and the first is another one
        assertTrue(provider.deleteList(WORK, 1));
        assertNotNull(provider.addList("Piano", "Work", "Office"));
        assertEquals(List.of("Guitar", "Piano"), names());
    }

    @Test
    public void aDeletedListTakesItsOwnCheckInsAndNoOther() {
        save(WORK, 9, 0);
        save(WORK, 17, 0);
        save(guitar, 9, 0);
        save(guitar, 18, 0);
        save(guitar, 19, 0);
        final List<SavedCheckIn> work = of(WORK);
        assertEquals(3, provider.countIn(guitar));

        // Not what the user was told
        assertFalse(provider.deleteList(guitar, 2));
        assertEquals(5, provider.getAllSaved().size());

        assertTrue(provider.deleteList(guitar, 3));
        assertEquals(work, provider.getAllSaved());
        assertEquals(List.of(new TimeList(WORK, "Work")), provider.getLists());
        // The last one stays
        assertFalse(provider.deleteList(WORK, 2));
        // Its number is not given out again, for nothing of the old one to turn up in the new one
        assertNotEquals(guitar, (long) provider.addList("Guitar"));
    }

    @Test
    public void aDeleteThatFailsDeletesNothing() {
        save(guitar, 9, 0);
        save(guitar, 18, 0);
        Databases.refuseToDelete(context);

        assertThrows(SQLiteException.class, () -> provider.deleteList(guitar, 2));

        assertEquals(2, provider.countIn(guitar));
        assertEquals(2, provider.getLists().size());
    }

    @Test
    public void thereIsAMostOfThem() {
        for (int i = 2; i < TimeList.MOST; i++) {
            assertNotNull(provider.addList("List " + i));
        }
        assertNull(provider.addList("One more"));
        assertEquals(TimeList.MOST, provider.getLists().size());
        assertEquals(SaveResult.TooManyLists.INSTANCE, importInto(WORK, in("One more", 9)));
        assertEquals(List.of(), provider.getAllSaved());
        // Into those that there are, it goes on
        assertEquals(1, ((SaveResult.Saved) importInto(WORK, in("list 2", 9))).getCount());
    }

    // ---- An import ----

    @Test
    public void eachGoesToTheListOfItsNameOrElseToTheOneThatIsOpen() {
        save(WORK, 9, 0);

        final SaveResult result = importInto(guitar, in("work", 9), in("Work", 17), in("Reading", 9), in(null, 9));

        assertEquals(new SaveResult.Saved(3, new SaveResult.Lists(List.of("Work", "Reading", "Guitar"), List.of("Reading"))), result);
        final long reading = provider.getLists().get(2).getId();
        assertEquals(hours(9, 17), times(WORK));
        assertEquals(hours(9), times(guitar));
        assertEquals(hours(9), times(reading));
        // Twice adds nothing
        assertEquals(0, ((SaveResult.Saved) importInto(guitar, in("work", 9), in("Work", 17), in("Reading", 9), in(null, 9))).getCount());
    }

    @Test
    public void aListThatIsGoneTakesNothingIn() {
        assertTrue(provider.deleteList(guitar, 0));
        assertEquals(SaveResult.NoSuchList.INSTANCE, importInto(guitar, in("Reading", 9), in(null, 9)));
        assertEquals(List.of(), provider.getAllSaved());
        // It is not needed for those that say where they belong
        assertEquals(1, ((SaveResult.Saved) importInto(guitar, in("Reading", 9))).getCount());
        // Nor is it deleted again
        provider.addList("Running", null);
        assertFalse(provider.deleteList(guitar, 0));
    }

    @Test
    public void theLimitOfADayIsForEachList() {
        save(WORK, 9, 0);
        save(WORK, 10, 0);
        final CheckInLimits two = new CheckInLimits(100, 2);
        assertEquals(1, ((SaveResult.Saved) provider.saveCheckIns(List.of(in("Guitar", 11)), two, WORK, "x")).getCount());
        assertEquals(new SaveResult.TooManyOnOneDay(DAY), provider.saveCheckIns(List.of(in(null, 11)), two, WORK, "x"));
        // Those with the name of the open list, and those without one, are of one list
        assertEquals(new SaveResult.TooManyOnOneDay(DAY),
                provider.saveCheckIns(List.of(in(null, 12), in("Guitar", 13)), two, guitar, "x"));
    }

    // Someone with one list, which has no name
    @Test
    public void aNewPhoneGetsTheListsOfTheFile() {
        startAnew();
        final SaveResult result = importInto(WORK, in("Work", 9), in("Guitar", 18));

        assertEquals(new SaveResult.Saved(2, new SaveResult.Lists(List.of("Work", "Guitar"), List.of("Work", "Guitar"))), result);
        assertEquals(List.of("Work", "Guitar"), names());
        assertEquals(hours(9), times(WORK));
    }

    @Test
    public void whatThereWasIsNotMixedWithTheListsOfTheFile() {
        startAnew();
        save(WORK, 7, 0);

        final SaveResult result = importInto(WORK, in("My list", 9), in("Guitar", 18), in(null, 8));

        assertEquals(List.of("My list 2", "My list", "Guitar"), names());
        assertEquals("My list 2", ((SaveResult.Saved) result).getLists().getFirstIsNow());
        assertEquals(hours(7, 8), times(WORK));
    }

    // The screen does not say that it has a name, so the message does, and an empty one does not stay beside the others
    @Test
    public void theOnlyListThatIsLeftGoesOnUnderItsName() {
        startAnew();
        final long left = provider.addList("Guitar", "Work");
        assertTrue(provider.deleteList(WORK, 0));
        save(left, 7, 0);
        final SaveResult result = importInto(left, in("Office", 9), in("Piano", 18));
        assertEquals("Guitar", ((SaveResult.Saved) result).getLists().getFirstIsNow());
        assertEquals(List.of("Guitar", "Office", "Piano"), names());
    }

    @Test
    public void anEmptyListThatIsLeftTakesTheNameOfTheFirstInTheFile() {
        startAnew();
        final long left = provider.addList("Guitar", "Work");
        assertTrue(provider.deleteList(WORK, 0));
        final SaveResult result = importInto(left, in("Office", 9), in("Piano", 18));
        assertNull(((SaveResult.Saved) result).getLists().getFirstIsNow());
        assertEquals(List.of("Office", "Piano"), names());
        assertEquals(hours(9), times(left));
    }

    // Not if that is in the file as well
    @Test
    public void anEmptyListThatIsLeftGetsItsOwnCheckInsBack() {
        startAnew();
        final long left = provider.addList("Guitar", "Work");
        assertTrue(provider.deleteList(WORK, 0));
        importInto(left, in("Office", 9), in("Guitar", 18));
        assertEquals(List.of("Guitar", "Office"), names());
        assertEquals(hours(18), times(left));
    }

    // None that the user would have had
    @Test
    public void anEmptyListIsNotSaidToHaveHadCheckIns() {
        startAnew();
        final SaveResult result = importInto(WORK, in(null, 9), in("Piano", 18));
        assertNull(((SaveResult.Saved) result).getLists().getFirstIsNow());
        assertEquals(List.of("My list", "Piano"), names());
    }

    @Test
    public void aFileWithoutListsLeavesTheOneListWithoutAName() {
        startAnew();
        save(WORK, 7, 0);
        assertEquals(new SaveResult.Saved(1), importInto(WORK, in(null, 9)));
        assertEquals(Collections.singletonList(null), names());
    }

    // ---- Names ----

    // What is put into a name ends where there is no more room, and what was there stays
    @Test
    public void thereIsRoomForFortyCharacters() {
        final String full = "a".repeat(20) + "b".repeat(20);
        assertEquals(full, TimeList.Companion.withRoom(full, full.substring(0, 20) + "x" + full.substring(20)));
        assertEquals("c".repeat(40), TimeList.Companion.withRoom(full, "c".repeat(50)));
        assertEquals("Client and, the garden in the north 1234",
                TimeList.Companion.withRoom("Client, the garden in the north 1234", "Client and Sons, the garden in the north 1234"));
        assertEquals("d".repeat(40), TimeList.Companion.withRoom("d".repeat(39), "d".repeat(45)));
        // Not half of one that takes two
        assertEquals("e".repeat(39), TimeList.Companion.withRoom("e".repeat(39), "e".repeat(39) + "\ud83c\udfb8"));
        assertEquals("short", TimeList.Companion.withRoom("", "short"));
    }

    @Test
    public void aNameIsWhatCanBeSeenOfIt() {
        assertEquals("Work", TimeList.Companion.nameOf("  Work \n"));
        assertEquals("a b", TimeList.Companion.nameOf("a\nb"));
        assertNull(TimeList.Companion.nameOf(" \t\u00A0"));
        assertNull(TimeList.Companion.nameOf("\u200B\u200D"));
        // The database would leave it out, and there would be two of one name
        assertEquals("Work", TimeList.Companion.nameOf("\uFEFFWork"));
        assertEquals("Work", TimeList.Companion.nameOf("\uFEFF Work"));
        assertEquals("a".repeat(40), TimeList.Companion.cut("a".repeat(50), TimeList.LONGEST_NAME));
        // Not half of a guitar
        assertEquals("a".repeat(39), TimeList.Companion.cut("a".repeat(39) + "\uD83C\uDFB8", TimeList.LONGEST_NAME));
    }

    private void startAnew() {
        ResetCheckInContentProviderRule.reset();
        context.deleteDatabase(DatabaseHelper.DATABASE_NAME);
        provider = CheckInContentProvider.getInstance(context);
    }

    private SaveResult importInto(long open, CheckIn... checkIns) {
        return provider.saveCheckIns(List.of(checkIns), new CheckInLimits(1000, 100), open, "My list");
    }

    private static CheckIn in(String list, int hour) {
        return new CheckIn(moment(DAY.atTime(hour, 0)), "America/New_York", null, list);
    }

    private NewCheckIn save(long list, int hour, int minute) {
        return provider.saveNew(list, at(DAY.atTime(hour, minute)), NOW);
    }

    private List<SavedCheckIn> of(long list) {
        return provider.getAllSaved().stream().filter(it -> it.getList() == list).collect(Collectors.toList());
    }

    // Earliest first
    private List<Instant> times(long list) {
        return of(list).stream().map(SavedCheckIn::getMoment).sorted().collect(Collectors.toList());
    }

    private static List<Instant> hours(int... hours) {
        final List<Instant> times = new ArrayList<>();
        for (int hour : hours) {
            times.add(moment(DAY.atTime(hour, 0)));
        }
        return times;
    }

    private List<String> names() {
        return provider.getLists().stream().map(TimeList::getName).collect(Collectors.toList());
    }

    private static ZonedDateTime at(LocalDateTime time) {
        return time.atZone(ZoneId.of("America/New_York"));
    }

    private static Instant moment(LocalDateTime time) {
        return at(time).toInstant();
    }
}
