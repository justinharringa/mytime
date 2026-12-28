package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.checkInDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.checkInTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.openTimePicker;
import static com.harringa.mytime.testing.TimePickerDialogKt.isForNow;
import static com.harringa.mytime.testing.TimePickerDialogKt.pickTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewConfiguration;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.math.TimeCalculator;
import com.harringa.mytime.repository.CheckIn;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimePickerDialog;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;
import com.harringa.mytime.ui.TestTags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

/**
 * Adding the check-in that a day of the list is missing: a tap on the day opens the time picker
 * for it, and Check In saves the time on that day.
 */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = PickerScreens.PHONE)
public class MyTimeMainActivityMissingCheckInTest {

    private static final String ADD = "add the missing check-in";

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    @Rule
    public final TimeZoneRule clock = new TimeZoneRule("UTC");

    private CheckInContentProvider provider;

    // Ten days ago, further back than the button for the day goes
    private LocalDate missing;

    @Before
    public void saveADayThatIsMissingACheckIn() {
        clock.moveToWhereItIs(LocalTime.NOON);
        missing = LocalDate.now().minusDays(10);
        provider = CheckInContentProvider.getInstance(ApplicationProvider.getApplicationContext());
        save(missing.atTime(9, 0));
    }

    @Test
    public void aTapOnTheDayOpensTheTimePickerForIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            assertEquals("Missing a time", total(missing));

            final TimePickerDialog picker = tap(missing);
            assertEquals(1, titles(inShort(missing)).size());
            assertEquals("Check-in on " + inFull(missing), titles(inShort(missing)).get(0).contentDescription());
            picker.set(17, 30);
            picker.ok();

            // Nothing is saved before Check In, which says what it will save
            assertEquals(1, provider.getAll().size());
            assertFalse(isForNow(screen));
            assertEquals(LocalTime.of(17, 30), checkInTime(screen));
            assertEquals(inShort(missing), shownDay());

            checkIn(2);
            assertEquals(missing.atTime(17, 30), provider.getAll().get(0));
            waitUntil("the total", () -> "8h 30m".equals(total(missing)));
        }
    }

    // The user was in Tokyo that day and is not now. The list shows the day as it was there, and a time
    // that is added is one of there too: the picker says so.
    @Test
    public void theTimeThatWasMissingHasTheTimeZoneOfItsDayAndACheckInForNowThatOfThePhone() {
        final LocalDate inTokyo = missing.minusDays(1);
        final Instant nine = inTokyo.atTime(9, 0).atZone(ZoneId.of("Asia/Tokyo")).toInstant();
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(nine, "Asia/Tokyo"))));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final TimePickerDialog picker = tap(inTokyo);
            final List<Node> titles = titles(inShort(inTokyo) + ", Japan Time");
            assertEquals(1, titles.size());
            assertEquals("Check-in on " + inFull(inTokyo) + ", Japan Time", titles.get(0).contentDescription());
            picker.set(17, 30);
            picker.ok();
            assertEquals(inShort(inTokyo) + ", 5:30 PM Japan Time", screen.tagged(TestTags.CHECK_IN_WHEN).text());
            checkIn(3);
            waitUntil("the total", () -> "8h 30m".equals(total(inTokyo)));
            waitUntil("the button", screen::isReadyForTheNext);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));

            checkIn(4);
        }

        assertEquals(
                List.of(new CheckIn(nine.plus(Duration.ofMinutes(8 * 60 + 30)), "Asia/Tokyo"), new CheckIn(nine, "Asia/Tokyo")),
                CheckIns.allOf(provider).subList(2, 4));
        assertEquals(ZoneId.systemDefault().getId(), CheckIns.allOf(provider).get(0).getZone());
    }

    // It has a plus sign, where a day at its target has a check mark
    @Test
    public void onlyADayThatIsMissingACheckInOffersIt() {
        final LocalDate whole = missing.minusDays(1);
        final LocalDate today = LocalDate.now();
        save(whole.atTime(9, 0), whole.atTime(17, 0), today.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(3)) {
            for (LocalDate day : List.of(today, missing, whole)) {
                final Node row = screen.row(listed(day));
                final boolean offers = day.equals(missing);
                assertEquals(offers, row.canBeClicked());
                assertEquals(offers, row.forTalkBack().isClickable());
                assertEquals(offers ? 1 : 0, row.tagged(TestTags.ADDS_A_CHECK_IN).size());
                if (!offers) {
                    row.click();
                    readTheDialog();
                    assertNull(timePicker(screen));
                }
            }
            assertNotNull(tap(missing));
        }
    }

    // It starts from the time that it is, as it does for today, and OK on that is an answer too
    @Test
    public void okOnTheTimeThePickerOpensWithIsOfThatDay() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            screen.button("+1 min").click();
            // Allow for the clock going on to the next minute in between
            final LocalTime before = LocalTime.now().truncatedTo(ChronoUnit.MINUTES);
            tap(missing).ok();
            final LocalTime after = LocalTime.now().truncatedTo(ChronoUnit.MINUTES);

            final LocalTime shown = checkInTime(screen);
            assertTrue(shown + " at " + before, shown.equals(before) || shown.equals(after));
            assertEquals(inShort(missing), shownDay());
        }
    }

    @Test
    public void cancelChangesNothing() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            tap(missing).cancel();

            assertNull(timePicker(screen));
            assertTrue(isForNow(screen));
            assertEquals("Today", shownDay());
            // And the next picker is not for that day
            openTimePicker(screen);
            assertEquals(0, titles(inShort(missing)).size());
        }
    }

    // The day is the user's own choice: another time does not change it
    @Test
    public void theDayStaysThroughRotationsAndACorrection() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            tap(missing).set(17, 30);
            scenario.recreate();
            readTheDialog();
            assertEquals(1, titles(inShort(missing)).size());
            timePicker(screen).ok();
            assertEquals(LocalTime.of(17, 30), checkInTime(screen));
            assertEquals(inShort(missing), shownDay());

            scenario.recreate();
            final TimePickerDialog again = openTimePicker(screen);
            again.set(18, 0);
            again.ok();
            assertEquals(LocalTime.of(18, 0), checkInTime(screen));
            assertEquals(inShort(missing), shownDay());

            checkIn(2);
            assertEquals(missing.atTime(18, 0), provider.getAll().get(0));
        }
    }

    @Test
    public void theDayIsForgottenWhenTheUserLeavesTheApp() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            tap(missing).ok();
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            assertTrue(isForNow(screen));

            tap(missing);
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            readTheDialog();
            assertNull(timePicker(screen));
        }
    }

    // The day of a time that has been saved gives way to a new guess in the time picker. Here the
    // user has said which day, also when it is the very same time once more.
    @Test
    public void theSameTimeCanBeAddedAgainAfterADelete() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            tap(missing).ok();
            final LocalTime saved = checkInTime(screen);
            checkIn(2);
            waitUntil("the total", () -> !"Missing a time".equals(total(missing)));
            screen.row(listed(missing)).longPress();
            screen.latestMessage().choices().get(1).click();
            readTheDialog();
            screen.latestMessage().button("Delete").click();
            readTheDialog();
            waitUntil("the delete", () -> "Missing a time".equals(total(missing)));

            final TimePickerDialog picker = tap(missing);
            picker.set(saved.getHour(), saved.getMinute());
            picker.ok();

            assertEquals(inShort(missing), shownDay());
            checkIn(2);
            assertEquals(missing.atTime(saved), provider.getAll().get(0));
        }
    }

    // The next check-in is not for that day because the last one was
    @Test
    public void afterTheCheckInTheNextTimeIsGuessedAnew() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final TimePickerDialog picker = tap(missing);
            picker.set(11, 30);
            picker.ok();
            checkIn(2);

            pickTime(screen, 11, 30);

            assertEquals(LocalTime.of(11, 30), checkInTime(screen));
            assertEquals("Today", shownDay());
        }
    }

    // A day of last year has the same date as one of this year, or nearly
    @Test
    public void aDayLongPastIsShownWithItsYear() {
        final LocalDate old = LocalDate.now().minusYears(1);
        save(old.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final String shown = old.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US));
            final TimePickerDialog picker = tap(old);
            assertEquals(1, titles(shown).size());
            picker.ok();
            assertEquals(shown, shownDay());
            checkIn(3);
            assertEquals(old, provider.getAll().get(2).toLocalDate());
        }
    }

    // ---- TalkBack and keys ----

    @Test
    public void talkBackSaysWhatATapDoesAndItsClickDoesIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Node row = screen.row(listed(missing));
            assertEquals(ADD, row.forTalkBack().getActionList().stream()
                    .filter(action -> action.getId() == AccessibilityActionCompat.ACTION_CLICK.getId())
                    .findFirst().orElseThrow().getLabel());
            assertTrue(row.isReadAsOne());
            assertTrue(row.tagged(TestTags.ADDS_A_CHECK_IN).get(0).isHiddenFromTalkBack());

            row.accessibilityClick();

            assertNotNull(timePicker(screen));
            assertEquals(1, titles(inShort(missing)).size());
        }
    }

    @Test
    public void enterOnTheDayOpensThePickerToo() {
        save(missing.minusDays(1).atTime(9, 0), missing.minusDays(1).atTime(17, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            list.press("Down");
            list.press("Enter");
            assertNull("a day that has its check-ins", timePicker(screen));
            list.press("Up");
            assertEquals(List.of(listed(missing)), screen.chosenDays());

            // Held down it is a long press, and only that
            list.hold("Enter");
            assertNull(timePicker(screen));
            assertEquals("Delete a check-in", screen.latestMessage().title().text());
            screen.latestMessage().button("Cancel").click();
            readTheDialog();

            list.press("Enter");
            assertNotNull(timePicker(screen));
            assertEquals(1, titles(inShort(missing)).size());
        }
    }

    // The list can get another row while the key is down, and another day is then in the place of
    // the one that it went down on
    @Test
    public void enterDoesNotOpenThePickerForAnotherDayThanItWentDownOn() {
        save(missing.minusDays(1).atTime(9, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            list.press("Down");
            screen.settle();
            assertEquals(List.of(listed(missing.minusDays(1))), screen.chosenDays());
            list.enterDown();
            screen.checkInButton().accessibilityClick();
            waitUntil("the day that is new", () -> screen.rowCount() == 3);
            assertEquals(List.of(listed(missing)), screen.chosenDays());

            list.enterUp();

            assertNull(timePicker(screen));
            list.press("Enter");
            assertEquals(1, titles(inShort(missing)).size());
        }
    }

    // ---- The list ----

    // A check-in of today shows at the top of the list, and one of a day further down does not
    @Test
    public void theListStaysAtTheDayThatGotTheCheckIn() {
        final LocalDate newest = LocalDate.now().minusDays(11);
        final LocalDate further = newest.minusDays(20);
        for (int day = 0; day < 40; day++) {
            save(newest.minusDays(day).atTime(9, 0));
            if (day != 20) {
                save(newest.minusDays(day).atTime(17, 0));
            }
        }
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the list", () -> screen.rowCount() > 1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.scrollToRow(20, 7);
            TimePickerDialog picker = tap(further);
            picker.set(17, 0);
            picker.ok();
            final int top = screen.row(listed(further)).top();

            checkIn(81);

            waitUntil("the total", () -> "8h 00m".equals(total(further)));
            settle();
            assertEquals(top, screen.row(listed(further)).top());

            // Where the list has gone somewhere else in between, it goes to the day
            list.scrollToRow(0, 0);
            picker = tap(missing);
            picker.set(17, 0);
            picker.ok();
            list.scrollToRow(30, 0);
            assertNull(screen.rowOrNull(listed(missing)));

            checkIn(82);

            // In one look, while the rows are changing
            waitUntil("the day", () -> screen.shownDates().contains(listed(missing)));
            waitUntil("the total", () -> "8h 00m".equals(total(missing)));

            // And one of today shows at the top as ever
            list.scrollToRow(30, 0);
            screen.button("Now").click();
            checkIn(83);
            waitUntil("the top", () -> list.scrolledBy() == 0);
        }
    }

    // ---- Taps that are not meant for it ----

    // The day is under the picker, and the second tap of a double tap on Cancel or OK is on it
    @Test
    public void aSecondTapOnAButtonOfThePickerDoesNotOpenItAgain() {
        for (String button : List.of("Cancel", "OK")) {
            try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
                final TimePickerDialog picker = tap(missing);
                final Node row = screen.row(listed(missing));
                final long tapped = SystemClock.uptimeMillis();
                screen.button(button).click();
                assertFalse(picker.isShowing());

                final long left = tapped + ViewConfiguration.getDoubleTapTimeout() * 5L / 6 - SystemClock.uptimeMillis();
                assertTrue("it is later than that already, by " + -left, left >= 0);
                letPass(left);
                row.fingerDown();
                readTheDialog();
                row.fingerUp();
                settle();

                assertNull(button, timePicker(screen));
                assertNotNull(tap(missing));
            }
        }
    }

    // The picker opens under the finger that tapped the day
    @Test
    public void aSecondTapOnTheDayDoesNotAnswerThePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            screen.row(listed(missing)).click();
            final long opened = SystemClock.uptimeMillis();
            final TimePickerDialog picker = timePicker(screen);
            screen.button("OK").getsATapMadeAt(opened, opened);
            settle();
            assertTrue(picker.isShowing());
        }
    }

    @Test
    public void thePickerDoesNotOpenOnTopOfAMessage() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Runnable click = screen.row(listed(missing)).whenClicked();
            TransferOutcomes.of(ApplicationProvider.getApplicationContext())
                    .add(TransferOutcome.ExportFailed.INSTANCE);
            waitUntil("the message", () -> screen.latestMessage() != null);
            screen.atOnce(click);
            assertNull(timePicker(screen));

            screen.latestMessage().ok();
            readTheDialog();
            assertNotNull(tap(missing));
        }
    }

    // Nor does the second tap on a message's OK, which is in the middle of the list
    @Test
    public void aSecondTapOnTheOkOfAMessageDoesNotOpenThePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            TransferOutcomes.of(ApplicationProvider.getApplicationContext())
                    .add(TransferOutcome.ExportFailed.INSTANCE);
            waitUntil("the message", () -> screen.latestMessage() != null);
            final Node row = screen.row(listed(missing));
            final long tapped = SystemClock.uptimeMillis();
            screen.latestMessage().ok();

            final long left = tapped + ViewConfiguration.getDoubleTapTimeout() * 5L / 6 - SystemClock.uptimeMillis();
            assertTrue("it is later than that already, by " + -left, left >= 0);
            letPass(left);
            row.fingerDown();
            readTheDialog();
            row.fingerUp();
            settle();

            assertNull(timePicker(screen));
            assertNotNull(tap(missing));
        }
    }

    // A check-in that is open becomes a missing one at midnight, with the app open too
    @Test
    public void theDayThatHasJustEndedCanBeAddedTo() {
        clock.moveToWhereItIs(LocalTime.of(23, 58));
        final LocalDate today = LocalDate.now();
        save(today.atTime(20, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            assertEquals("3h 58m", total(today));
            assertFalse(screen.row(listed(today)).canBeClicked());

            clock.letPassOnTheClock(Duration.ofMinutes(3));
            letPass(Duration.ofMinutes(1).toMillis());

            waitUntil("the day to be over", () -> "Missing a time".equals(total(today)));
            tap(today).ok();
            assertEquals(inShort(today), shownDay());
        }
    }

    // While the user is checked in, today's total goes on with the clock, also with the app open
    @Test
    public void todaysTotalGoesUpWithTheClock() {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        final LocalDate today = LocalDate.now();
        save(today.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            assertEquals("8h 05m", total(today));

            // One is the clock of the screen, the other that of the total
            clock.letPassOnTheClock(Duration.ofMinutes(10));
            TimeCalculator.setClock(Clock.offset(Clock.systemDefaultZone(), Duration.ofMinutes(10)));
            letPass(Duration.ofMinutes(1).toMillis());

            waitUntil("ten minutes more", () -> "8h 15m".equals(total(today)));
        } finally {
            TimeCalculator.setClock(Clock.systemDefaultZone());
        }
    }

    // ---- Small screens and large text ----

    @Test
    @Config(sdk = 36)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theDayIsWholeOnTheScreenAlsoWithTheLargestText() {
        for (String size : List.of("w320dp-h470dp-port-xhdpi", "w360dp-h740dp-port-xxhdpi", "w740dp-h360dp-land-xxhdpi")) {
            for (float scale : new float[] {1f, 2f}) {
                RuntimeEnvironment.setQualifiers("en-rUS-" + size);
                RuntimeEnvironment.setFontScale(scale);
                final String where = size + " at " + scale;
                try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
                    final Node plus = screen.row(listed(missing)).tagged(TestTags.ADDS_A_CHECK_IN).get(0);
                    final Node total = screen.row(listed(missing)).tagged(TestTags.DAY_TOTAL).get(0);
                    assertFalse(where, total.isCutOff());
                    assertTrue(where, plus.bounds()[0] >= total.bounds()[2]);
                    assertTrue(where, plus.bounds()[2] <= screen.row(listed(missing)).bounds()[2]);

                    final TimePickerDialog picker = tap(missing);
                    final Node title = titles(inShort(missing)).get(0);
                    assertFalse(where, title.isCutOff());
                    assertEquals(where, 1, title.lines());
                    picker.ok();
                    assertEquals(where, inShort(missing), shownDay());
                    assertFalse(where, screen.tagged(TestTags.CHECK_IN_WHEN).isCutOff());
                }
            }
        }
    }

    // The year is what tells the day from the same date a year later: it must not be the part that
    // has no room. The longest dates are not the English ones.
    @Test
    @Config(sdk = 36)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theYearOfADayLongPastIsNotCutOff() {
        final LocalDate old = LocalDate.now().minusMonths(10);
        save(old.atTime(9, 0));
        // On the second one the day takes two lines
        for (String size : List.of(
                "en-rUS-w280dp-h653dp", "pt-rBR-w280dp-h653dp", "pt-rBR-w320dp-h640dp", "pt-rBR-w360dp-h740dp")) {
            RuntimeEnvironment.setQualifiers(size + "-port-xhdpi");
            RuntimeEnvironment.setFontScale(2f);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
                screen.tagged(TestTags.CHECK_IN_LIST).scrollToRow(1, 0);
                // Not a tap, for which the middle of the row has to be in view
                // Older than half a year, so with its year in the list too
                final String inTheList = String.valueOf(old.getYear());
                screen.allTagged(TestTags.DAY).stream()
                        .filter(row -> row.tagged(TestTags.DAY_DATE).get(0).text().contains(inTheList))
                        .findFirst().orElseThrow().accessibilityClick();
                readTheDialog();
                // Not timePicker(), which knows Material's picker by its English texts
                final Node title = screen.texts().stream()
                        .filter(text -> String.valueOf(text.contentDescription()).startsWith("Check-in on "))
                        .findFirst().orElseThrow();
                assertTrue(title.text(), title.text().contains(String.valueOf(old.getYear())));
                assertFalse(size, title.isCutOff());
                if (!size.startsWith("pt-rBR-w280dp")) {
                    assertEquals(size, 1, title.lines());
                }
                screen.button("OK").click();
                readTheDialog();
                final Node day = screen.tagged(TestTags.CHECK_IN_WHEN);
                assertTrue(day.text(), day.text().contains(String.valueOf(old.getYear())));
                assertFalse(size + ": " + day.text(), day.isCutOff());
            }
        }
    }

    // ---- Helpers ----

    private ActivityScenario<MyTimeMainActivity> launch(int days) {
        final ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class);
        waitUntil("the list", () -> screen.rowCount() == days);
        settle();
        return scenario;
    }

    private void save(LocalDateTime... checkIns) {
        for (LocalDateTime checkIn : checkIns) {
            assertTrue(CheckIns.save(provider, checkIn));
        }
    }

    private TimePickerDialog tap(LocalDate day) {
        screen.row(listed(day)).click();
        readTheDialog();
        return timePicker(screen);
    }

    private List<Node> titles(String text) {
        return timePicker(screen).texts().stream().filter(node -> node.text().equals(text)).toList();
    }

    private void checkIn(int saved) {
        // It does nothing until the list has been read again, after a rotation or another time
        waitUntil("the button to be enabled", () -> screen.isReadyForTheNext());
        screen.checkInButton().click();
        waitUntil("the check-in to be saved", () -> provider.getAll().size() == saved);
        waitUntil("the button", () -> screen.isReadyForTheNext());
    }

    private String total(LocalDate day) {
        return screen.row(listed(day)).tagged(TestTags.DAY_TOTAL).get(0).text();
    }

    private String shownDay() {
        return checkInDay(screen);
    }

    private static String listed(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("MM/dd/yy"));
    }

    private static String inShort(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US));
    }

    private static String inFull(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US));
    }

    private static void readTheDialog() {
        letPass(ViewConfiguration.getDoubleTapTimeout());
    }

    private static void letPass(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static void settle() {
        final long[] rounds = {0};
        waitUntil("three rounds", () -> ++rounds[0] > 3);
    }
}
