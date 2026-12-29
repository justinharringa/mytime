package com.harringa.mytime;

import static com.harringa.mytime.MyTimeMainActivityTransferTest.choose;
import static com.harringa.mytime.MyTimeMainActivityTransferTest.returnFromPicker;
import static com.harringa.mytime.MyTimeMainActivityTransferTest.waitForMessage;
import static com.harringa.mytime.testing.DatePickerDialogKt.pickDay;
import static com.harringa.mytime.testing.DaySheetOnScreenKt.daySheet;
import static com.harringa.mytime.testing.TimePickerDialogKt.letADoubleTapPass;
import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.SavedCheckIn;
import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.DaySheetOnScreen;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimePickerDialog;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;
import com.harringa.mytime.ui.TestTags;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The main screen with several lists, and with the one that everybody has. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36}, qualifiers = PickerScreens.PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MyTimeMainActivityListsTest {

    private static final long WORK = TimeList.FIRST;

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    @Rule
    public final TimeZoneRule clock = new TimeZoneRule("UTC");

    private final Application application = ApplicationProvider.getApplicationContext();
    private Preferences preferences;
    private CheckInContentProvider provider;
    private LocalDate today;

    @Before
    public void setTheClock() {
        clock.moveToWhereItIs(LocalTime.of(17, 22));
        provider = CheckInContentProvider.getInstance(application);
        preferences = new Preferences(application);
        today = LocalDate.now();
    }

    // ---- One list ----

    @Test
    public void withOneListNothingSaysThatThereAreLists() {
        save(WORK, 0, "09:00");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals(List.of(), screen.allTagged(TestTags.LIST_TAB));
            assertEquals("Today, 5:22 PM", screen.checkInWhen());
            assertEquals(List.of("Totals", "New list", "Export check-ins", "Import check-ins", "Settings", "Help", "About"),
                    screen.openMenu().stream().map(Node::text).collect(Collectors.toList()));
        }
    }

    // One of the two was deleted: its name is not needed to tell it from another any more
    @Test
    public void norOnceTheOthersAreDeleted() {
        final long guitar = provider.addList("Guitar", "Work");
        assertTrue(provider.deleteList(WORK, 0));
        save(guitar, 1, "09:00", "10:00");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals(List.of(), screen.allTagged(TestTags.LIST_TAB));
            assertEquals("Today, 5:22 PM", screen.checkInWhen());
            // It is there, though the one that was open is gone
            assertEquals(1, screen.rowCount());
        }
    }

    // ---- Two ----

    @Test
    public void theButtonNamesTheListAndSavesThere() {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 0, "08:58");
        save(WORK, 1, "09:00", "17:30");
        final List<SavedCheckIn> work = of(WORK);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("Check Out", screen.checkInAction());
            assertEquals("Work · Today, 5:22 PM", screen.checkInWhen());
            assertTrue(tab("Work").isSelected());
            assertFalse(tab("Guitar").isSelected());

            tab("Guitar").click();
            assertTrue(tab("Guitar").isSelected());
            assertEquals("Check In", screen.checkInAction());
            assertEquals("Guitar · Today, 5:22 PM", screen.checkInWhen());
            assertEquals("No check-ins in Guitar yet. Tap Check In when you start, and Check Out when you stop.",
                    screen.tagged(TestTags.NO_CHECK_INS).text());

            letADoubleTapPass();
            checkInAndWait();
            assertEquals(1, of(guitar).size());
            assertEquals(work, of(WORK));
            assertEquals("Checked in at 5:22 PM", screen.status());

            // Its Undo is not there with the other list, and comes back with it
            letADoubleTapPass();
            tab("Work").click();
            assertEquals("Checked in since 8:58 AM", screen.status());
            assertEquals("Check Out", screen.checkInAction());
            assertEquals(2, screen.rowCount());
            letADoubleTapPass();
            tab("Guitar").click();
            assertEquals("Checked in at 5:22 PM", screen.status());
            letADoubleTapPass();
            screen.button("Undo").click();
            waitUntil("the undo", () -> screen.rowCount() == 0);
            assertEquals(work, provider.getAllSaved());
        }
    }

    @Test
    public void aTabSaysThatTheUserIsCheckedInThere() {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 0, "08:58");
        save(guitar, 1, "18:00", "19:00");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("Work, checked in", tab("Work").texts().get(0).contentDescription());
            assertEquals("Guitar", tab("Guitar").texts().get(0).contentDescription());
        }
    }

    // It was for the list that was open, and so was the day
    @Test
    public void whatWasPickedIsNotTakenAlong() {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 0, "08:58");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("−1 min").click();
            assertEquals("Work · Today, 5:21 PM", screen.checkInWhen());

            tab("Guitar").click();
            assertEquals("Guitar · Today, 5:22 PM", screen.checkInWhen());
            letADoubleTapPass();
            tab("Work").click();
            assertEquals("Work · Today, 5:22 PM", screen.checkInWhen());
        }
    }

    @Test
    public void aKeyboardGoesFromListToList() {
        final long guitar = provider.addList("Guitar", "Work");
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            for (int i = 0; i < 10 && !tab("Guitar").hasFocus(); i++) {
                screen.checkInButton().press("Tab");
            }
            assertTrue(tab("Guitar").hasFocus());
            tab("Guitar").press("Enter");
            assertEquals("Guitar · Today, 5:22 PM", screen.checkInWhen());
            // It still has the focus, and another Enter does nothing more
            assertTrue(tab("Guitar").hasFocus());
            tab("Guitar").press("Enter");
            assertEquals("Guitar · Today, 5:22 PM", screen.checkInWhen());
            assertEquals(guitar, preferences.getOpenList());
            assertEquals(List.of(), provider.getAllSaved());
        }
    }

    // The tap that opens a list is not also one on what is there in its place
    @Test
    public void theSecondTapOfADoubleTapOnATabChecksNobodyIn() {
        provider.addList("Guitar", "Work");
        save(WORK, 0, "08:58");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            tab("Guitar").click();
            screen.checkInButton().click();
            screen.settle();
            assertEquals(1, provider.getAllSaved().size());
        }
    }

    // The app is opened again, or the phone is turned
    @Test
    public void theListStaysOpen() {
        provider.addList("Guitar", "Work");
        save(WORK, 0, "08:58");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            tab("Guitar").click();
            scenario.recreate();
            waitUntil("the list", () -> screen.isReadyForTheNext());
            assertTrue(tab("Guitar").isSelected());
        }
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertTrue(tab("Guitar").isSelected());
        }
    }

    @Test
    public void eachHasItsOwnTargetOrNone() {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 1, "09:00", "17:30");
        save(guitar, 1, "09:00", "17:30");
        save(guitar, 2, "09:00");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final Node work = screen.tagged(TestTags.DAY_TOTAL);
            final int green = work.textColor();
            assertEquals(1, screen.allTagged(TestTags.TARGET_REACHED).size());

            tab("Guitar").click();
            // Without a target, neither green nor red, and as black as the date
            final List<Node> totals = screen.allTagged(TestTags.DAY_TOTAL);
            assertEquals(screen.allTagged(TestTags.DAY_DATE).get(0).textColor(), totals.get(0).textColor());
            assertEquals(List.of(), screen.allTagged(TestTags.TARGET_REACHED));
            // A time that is missing is red all the same
            final int red = totals.get(1).textColor();
            assertTrue(red != green && red != totals.get(0).textColor());

            preferences.setTarget(guitar, Duration.ofHours(9));
            scenario.recreate();
            waitUntil("the list", () -> screen.isReadyForTheNext());
            assertEquals(red, screen.allTagged(TestTags.DAY_TOTAL).get(0).textColor());
        }
    }

    // A change to a day goes to its own list, where the other has a day like it
    @Test
    public void theSheetOfADayChangesItsOwnList() {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 1, "09:00", "17:30");
        save(guitar, 1, "09:00", "17:30");
        final List<SavedCheckIn> work = of(WORK);
        preferences.setOpenList(guitar);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.allTagged(TestTags.DAY).get(0).click();
            waitUntil("the sheet", () -> !screen.allTagged(TestTags.SHEET).isEmpty());
            letADoubleTapPass();
            screen.icon("Delete 9:00 AM").click();
            letADoubleTapPass();
            screen.icon("Delete 5:30 PM").click();
            letADoubleTapPass();
            screen.allTagged(TestTags.SHEET).get(0).clickables().stream()
                    .filter(it -> it.texts().stream().anyMatch(text -> text.text().equals("Save"))).findFirst().get().click();
            waitUntil("the change", () -> of(guitar).isEmpty());
            assertEquals(work, provider.getAllSaved());
        }
    }

    // It is of the list that was open, and so is what the user has changed in it. Another can be open since in a second
    // copy of this screen, as when the app was opened from Play and then from its icon.
    @Test
    public void aSheetWithChangesStaysWithItsList() {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 1, "09:00", "12:00");
        save(guitar, 1, "19:00");
        final List<SavedCheckIn> before = of(guitar);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final DaySheetOnScreen sheet = openTheNewestDay();
            sheet.addATime(13, 0);
            scenario.moveToState(Lifecycle.State.STARTED);
            preferences.setOpenList(guitar);
            scenario.moveToState(Lifecycle.State.RESUMED);
            // Before that, there is no saving
            waitUntil("the list", () -> screen.isReadyForTheNext());
            letADoubleTapPass();
            assertTrue(tab("Work").isSelected());
            sheet.tap("Save");
            waitUntil("the change", () -> of(WORK).size() == 3);
            assertEquals(before, of(guitar));
        }
    }

    // The one behind reads the check-ins again as well when something is saved
    @Test
    public void norIsItLostWhenTheOtherCopySaves() throws Exception {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 1, "09:00", "12:00");
        save(guitar, 1, "19:00");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final DaySheetOnScreen sheet = openTheNewestDay();
            sheet.addATime(13, 0);
            scenario.moveToState(Lifecycle.State.CREATED);
            preferences.setOpenList(guitar);
            // As the other copy does it
            TransferOutcomes.of(application).add(new TransferOutcome.Imported(1, 0));
            waitUntil("it to ask for the check-ins", () -> true);
            final AtomicBoolean areRead = new AtomicBoolean();
            Databases.nextOnTheDatabaseThread(() -> areRead.set(true));
            waitUntil("the check-ins to be read", areRead::get);
            waitUntil("them to be there", () -> true);
            scenario.moveToState(Lifecycle.State.RESUMED);
            screen.settle();
            assertTrue(sheet.isShowing());
            assertTrue(tab("Work").isSelected());
            assertEquals(3, sheet.times().size());
        }
    }

    // The Undo of a change is there with its own list only
    @Test
    public void anotherListDoesNotOfferToUndoTheChange() {
        final long guitar = provider.addList("Guitar", "Work");
        save(guitar, 1, "19:00", "20:00");
        preferences.setOpenList(guitar);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final DaySheetOnScreen sheet = openTheNewestDay();
            sheet.addATime(21, 0);
            sheet.tap("Save");
            waitUntil("the change", () -> of(guitar).size() == 3);
            sheet.back();
            waitUntil("Undo", () -> screen.saidOfTheCheckIn() != null);
            letADoubleTapPass();
            tab("Work").click();
            assertNull(screen.saidOfTheCheckIn());
            letADoubleTapPass();
            tab("Guitar").click();
            assertNotNull(screen.saidOfTheCheckIn());
        }
    }

    // A check-in for a day far down shows that day. Later, the newest one is the one to see.
    @Test
    public void aListOpensAtItsTop() {
        provider.addList("Guitar", "Work");
        for (int day = 1; day < 40; day++) {
            save(WORK, day, "09:00", "17:00");
        }
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final String newest = screen.allTagged(TestTags.DAY_DATE).get(0).text();
            pickDay(screen, today.minusDays(50));
            pickTimeOfTheDay();
            screen.checkInButton().click();
            waitUntil("the check-in", () -> of(WORK).size() == 79);
            waitUntil("the day", () -> !screen.allTagged(TestTags.DAY_DATE).get(0).text().equals(newest));
            letADoubleTapPass();
            tab("Guitar").click();
            letADoubleTapPass();
            tab("Work").click();
            assertEquals(newest, screen.allTagged(TestTags.DAY_DATE).get(0).text());
        }
    }

    // ---- Files ----

    // From before there were lists, or from a phone with one
    @Test
    public void aFileWithoutListsGoesToTheOneThatIsOpen() {
        final long guitar = provider.addList("Guitar", "Work");
        preferences.setOpenList(guitar);
        final Uri document = Uri.parse("content://com.example.documents/document/7");
        shadowOf(application.getContentResolver()).registerInputStream(document, new ByteArrayInputStream(
                "mytime-check-ins-v1\r\n2026-01-05T09:00-05:00\r\nmytime-check-ins-end-1\r\n".getBytes(StandardCharsets.UTF_8)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            returnFromPicker(scenario, choose(screen, scenario, "Import check-ins"), document);
            assertEquals("Imported 1 check-in. List: Guitar.", waitForMessage(screen).text());
            assertEquals(1, of(guitar).size());
            assertEquals(1, provider.getAllSaved().size());
        }
    }

    // ---- To the screen of a list, and back ----

    @Test
    public void theMenuOpensTheScreenForANewListAndForTheOpenOne() {
        final long guitar = provider.addList("Guitar", "Work");
        save(guitar, 1, "09:00", "17:30");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            tab("Guitar").click();
            screen.chooseFromMenu("Edit list");
            final Intent edit = shadowOf(application).getNextStartedActivity();
            assertEquals(ListActivity.class.getName(), edit.getComponent().getClassName());
            assertEquals(guitar, edit.getLongExtra("list", 0));
            screen.chooseFromMenu("New list");
            final Intent add = shadowOf(application).getNextStartedActivity();
            assertEquals(ListActivity.class.getName(), add.getComponent().getClassName());
            assertFalse(add.hasExtra("list"));
        }
    }

    @Test
    public void aNewListIsOpenWhenTheUserComesBack() throws Exception {
        save(WORK, 1, "09:00", "17:30");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("−1 min").click();
            screen.chooseFromMenu("New list");
            final Intent add = shadowOf(application).getNextStartedActivity();
            scenario.moveToState(Lifecycle.State.STARTED);
            final Intent made = new Intent().putExtra("list", provider.addList("Guitar", "Work"));
            final CountDownLatch reading = Databases.occupyTheDatabaseThread();
            scenario.onActivity(activity -> shadowOf(activity).receiveResult(add, Activity.RESULT_OK, made));
            scenario.moveToState(Lifecycle.State.RESUMED);
            // Not before it is that list that the button saves to
            screen.settle();
            assertFalse(screen.checkInButton().isEnabled());
            reading.countDown();
            waitUntil("the new list", () -> screen.isReadyForTheNext());
            assertTrue(tab("Guitar").isSelected());
            assertEquals("Guitar · Today, 5:22 PM", screen.checkInWhen());
        }
    }

    // As the system does with a screen that is not in front, when the phone is turned
    @Test
    public void whatWasPickedIsNotForTheNewListIfThePhoneIsTurnedMeanwhile() throws Exception {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("−1 min").click();
            assertEquals("Today, 5:21 PM", screen.checkInWhen());
            screen.chooseFromMenu("New list");
            final Intent add = shadowOf(application).getNextStartedActivity();
            final Intent made = new Intent().putExtra("list", provider.addList("Guitar", "Work"));
            // Turned after the result is there, and before the list is
            final CountDownLatch reading = Databases.occupyTheDatabaseThread();
            scenario.onActivity(activity -> shadowOf(activity).receiveResult(add, Activity.RESULT_OK, made));
            scenario.recreate();
            reading.countDown();
            waitUntil("the new list", () -> screen.isReadyForTheNext());
            assertEquals("Guitar · Today, 5:22 PM", screen.checkInWhen());
            assertEquals(2, preferences.getOpenList());
        }
    }

    // Another one is open in a second copy of this screen, and that is none of its business
    @Test
    public void theListAndWhatIsPickedStayThroughARotationAndAVisitToHelp() {
        final long guitar = provider.addList("Guitar", "Work");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("−1 min").click();
            preferences.setOpenList(guitar);
            scenario.recreate();
            waitUntil("the list", () -> screen.isReadyForTheNext());
            assertEquals("Work · Today, 5:21 PM", screen.checkInWhen());

            for (String title : List.of("Help", "Settings", "Totals")) {
                letADoubleTapPass();
                screen.chooseFromMenu(title);
                assertEquals(WORK, shadowOf(application).getNextStartedActivity().getLongExtra("openList", 0));
                scenario.moveToState(Lifecycle.State.STARTED);
                scenario.moveToState(Lifecycle.State.RESUMED);
                waitUntil("the list", () -> screen.isReadyForTheNext());
                assertEquals("Work · Today, 5:21 PM", screen.checkInWhen());
            }
        }
    }

    // In a second copy, on top of this one, with the sheet of one of its days open here
    @Test
    public void aListThatIsDeletedMeanwhileIsNotTheOpenOneAnyMore() {
        final long guitar = provider.addList("Guitar", "Work");
        final long reading = provider.addList("Reading", null);
        save(reading, 1, "19:00");
        preferences.setOpenList(reading);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final DaySheetOnScreen sheet = openTheNewestDay();
            scenario.moveToState(Lifecycle.State.STARTED);
            assertTrue(provider.deleteList(reading, 1));
            preferences.setOpenList(guitar);
            scenario.moveToState(Lifecycle.State.RESUMED);
            waitUntil("the list", () -> screen.isReadyForTheNext());
            assertFalse(sheet.isShowing());
            assertTrue(tab("Guitar").isSelected());
            assertEquals(guitar, preferences.getOpenList());
        }
    }

    // ---- Many ----

    @Test
    public void whereTheTabsDoNotFitAButtonOpensAMenuOfAll() {
        for (String name : List.of("Guitar", "Volunteering", "Running", "Reading", "Garden", "Spanish", "Side project")) {
            provider.addList(name, "Work");
        }
        final long last = provider.getLists().get(7).getId();
        save(last, 0, "15:10");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("All lists, checked in to Side project", screen.tagged(TestTags.ALL_LISTS).contentDescription());

            screen.tagged(TestTags.ALL_LISTS).click();
            final List<Node> menu = screen.menuItems();
            assertEquals(8, menu.size());
            final List<Node> last8 = menu.get(7).texts();
            assertEquals("Side project", last8.get(0).text());
            assertTrue(last8.get(1).text(), last8.get(1).text().startsWith("Checked in since 3:10"));
            menu.get(7).click();
            waitUntil("the list", () -> screen.checkInWhen().startsWith("Side project"));
            assertTrue(tab("Side project").isSelected());
            // Its tab has scrolled into view, with the clock on it
            waitUntil("the tab", () -> "All lists".equals(screen.tagged(TestTags.ALL_LISTS).contentDescription()));
            final int[] tab = tab("Side project").bounds();
            assertTrue(tab[0] >= 0 && tab[2] <= screen.tagged(TestTags.ALL_LISTS).bounds()[0]);
        }
    }

    // The clock of the button beside them comes and goes as they scroll, and does not move them
    @Test
    @Config(sdk = 36)
    public void aTabThatHasTheFocusIsInView() {
        for (String name : List.of("Guitar", "Volunteering", "Running", "Reading", "Garden", "Spanish", "Side project")) {
            provider.addList(name, "Work");
        }
        save(WORK, 0, "09:00");
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            for (int i = 0; i < 10 && !tab("Work").hasFocus(); i++) {
                screen.checkInButton().press("Tab");
            }
            for (String name : List.of("Guitar", "Volunteering", "Running", "Reading", "Garden", "Spanish", "Side project")) {
                screen.checkInButton().press("Tab");
                letADoubleTapPass();
                assertTrue(name, tab(name).hasFocus());
                final int[] place = tab(name).bounds();
                assertTrue(name + " " + Arrays.toString(place), place[2] - place[0] >= RuntimeEnvironment.getApplication().getResources().getDisplayMetrics().density * 56);
            }
            assertEquals("All lists, checked in to Work", screen.tagged(TestTags.ALL_LISTS).contentDescription());

            // And the open one comes back for who picks it, though it is open already
            assertEquals(List.of(), tabsInView("Work"));
            screen.tagged(TestTags.ALL_LISTS).click();
            screen.menuItems().get(0).click();
            waitUntil("the menu to close", () -> screen.menuItems().isEmpty());
            assertEquals(1, tabsInView("Work").size());
        }
    }

    // The clock of "All" comes because the row goes there
    @Test
    @Config(sdk = {28, 36}, qualifiers = PickerScreens.PHONE)
    public void theLastTabIsInViewWhenItIsOpen() {
        long last = 0;
        for (String name : List.of("Guitar", "Volunteering", "Running", "Reading", "Garden", "Spanish", "Side project")) {
            last = provider.addList(name, "Work");
        }
        save(WORK, 0, "09:00");
        preferences.setOpenList(last);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("All lists, checked in to Work", screen.tagged(TestTags.ALL_LISTS).contentDescription());
            assertFalse(tab("Side project").isPartlyHidden());
        }
    }

    // Or the tabs beside it would move with each clock that comes or goes, and take it away again
    @Test
    @Config(sdk = 36)
    public void theButtonForAllListsIsAsWideWithAClock() {
        for (String name : List.of("Guitar", "Volunteering", "Running", "Reading", "Garden", "Spanish", "Side project")) {
            provider.addList(name, "Work");
        }
        final List<String> without = new ArrayList<>();
        final List<String> with = new ArrayList<>();
        for (List<String> places : List.of(without, with)) {
            for (float text : new float[] {1f, 1.5f, 1.8f, 2f}) {
                RuntimeEnvironment.setFontScale(text);
                try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                    final Node all = screen.tagged(TestTags.ALL_LISTS);
                    assertEquals(places == with ? "All lists, checked in to Side project" : "All lists", all.contentDescription());
                    places.add(Arrays.toString(all.bounds()));
                }
            }
            if (places == without) {
                save(provider.getLists().get(7).getId(), 0, "09:00");
            }
        }
        assertEquals(without, with);
    }

    // Its end is cut off, but not its clock and the start of its name
    @Test
    @Config(sdk = 36, qualifiers = "w320dp-h350dp-port-mdpi")
    public void aTabWithoutTheRoomShowsItsStart() {
        final long client = provider.addList("The very long name of a client in town", "Work");
        provider.addList("Guitar", null);
        save(WORK, 0, "08:00");
        save(client, 0, "09:00");
        preferences.setOpenList(client);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final Node open = screen.allTagged(TestTags.LIST_TAB).stream().filter(Node::isSelected).findFirst().get();
            // The clock, with what is around it
            assertTrue(open.texts().get(0).bounds()[0] - open.bounds()[0] >= 40);
        }
    }

    // On a low screen the tabs are in the top bar: every row is one that the days lose
    @Test
    @Config(sdk = 36, qualifiers = PickerScreens.LOW)
    public void onALowScreenTheTabsAreInTheTopBar() {
        provider.addList("Guitar", "Work");
        save(WORK, 1, "09:00", "17:30");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals(2, screen.allTagged(TestTags.LIST_TAB).size());
            assertEquals(List.of(), screen.allTagged(TestTags.WEEK_TOTAL));
            assertTrue(tab("Work").top() < screen.icon("More options").bottom());
        }
    }

    // Half of a split screen, where the bar with the button takes most of it: the tabs are not under that, and days show
    @Test
    @Config(sdk = 36, qualifiers = "w320dp-h350dp-port-mdpi")
    public void inHalfOfASplitScreenTheTabsAndADayAreInView() {
        provider.addList("Guitar", "Work");
        save(WORK, 1, "09:00", "17:30");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final int bar = screen.tagged(TestTags.CHECK_IN_BAR).top();
            assertTrue(tab("Work").bottom() <= bar);
            final Node date = screen.allTagged(TestTags.DAY_DATE).get(0);
            assertTrue(date.bottom() > date.top());
            assertTrue(date.bottom() <= bar);
        }
    }

    // As of the app opened from Google Play and then from its icon: the one behind has a pick of its own
    @Test
    @Config(sdk = 36)
    public void aSecondCopyOfTheScreenGoesBackToNowByItself() {
        save(WORK, 2, "09:00", "17:30");
        try (ActivityScenario<MyTimeMainActivity> behind = launch()) {
            behind.moveToState(Lifecycle.State.CREATED);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                pickDay(screen, today.minusDays(1));
                pickTimeOfTheDay();
                assertTrue(screen.checkInWhen().endsWith(", 9:00 AM"));
                screen.checkInButton().click();
                waitUntil("the check-in", () -> of(WORK).size() == 3);
                waitUntil("the button", () -> screen.checkInWhen().equals("Today, 5:22 PM"));
                assertNotNull(screen.saidOfTheCheckIn());
            }
        }
    }

    // On a wide screen, two copies can be side by side, and neither is resumed again when the user goes from one to the other
    @Test
    @Config(sdk = 36)
    public void aCheckInDoesNotGoToTheListOfTheCopyBesideIt() {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 0, "09:00");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            // As the other copy does it
            preferences.setOpenList(guitar);
            checkInAndWait();
            assertTrue(tab("Work").isSelected());
            assertNotNull(screen.saidOfTheCheckIn());
            assertEquals(2, of(WORK).size());
        }
    }

    @Test
    @Config(sdk = 36)
    public void theSameTimeStaysPickedInAnotherList() {
        final long guitar = provider.addList("Guitar", "Work");
        preferences.setOpenList(guitar);
        try (ActivityScenario<MyTimeMainActivity> behind = launch()) {
            pickDay(screen, today.minusDays(1));
            pickTimeOfTheDay();
            final String picked = screen.checkInWhen();
            assertTrue(picked.endsWith(", 9:00 AM"));
            // It is there before the other one has gone, or the user would have left the app
            try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                behind.moveToState(Lifecycle.State.CREATED);
                waitUntil("the list", () -> screen.isReadyForTheNext());
                tab("Work").click();
                letADoubleTapPass();
                pickDay(screen, today.minusDays(1));
                pickTimeOfTheDay();
                screen.checkInButton().click();
                waitUntil("the check-in", () -> of(WORK).size() == 1);
                waitUntil("the list", () -> screen.isReadyForTheNext());
                letADoubleTapPass();
                tab("Guitar").click();
                behind.moveToState(Lifecycle.State.RESUMED);
            }
            waitUntil("the list", () -> screen.isReadyForTheNext());
            assertEquals(picked, screen.checkInWhen());
        }
    }

    // The offer to undo a check-in is still there, but this screen has not just changed under anyone's finger
    @Test
    @Config(sdk = 36)
    public void aNewCopyOfTheScreenTakesATapAtOnce() {
        provider.addList("Guitar", "Work");
        try (ActivityScenario<MyTimeMainActivity> behind = launch()) {
            checkInAndWait();
            behind.moveToState(Lifecycle.State.CREATED);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                tab("Guitar").click();
                assertTrue(tab("Guitar").isSelected());
            }
        }
    }

    // A long name leaves the day and the time on the button
    @Test
    public void aLongNameIsShortenedOnTheButton() {
        provider.addList("Guitar", "The very long name of a client in town");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("The very long name… · Today, 5:22 PM", screen.checkInWhen());
        }
    }

    // Then the start does not say which it is
    @Test
    public void twoLongNamesAreNotTheSameOnTheButton() {
        provider.addList("Client Miller Phase 1", "Work");
        final long second = provider.addList("Client Miller Phase 2", null);
        preferences.setOpenList(second);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("Client Mil…r Phase 2 · Today, 5:22 PM", screen.checkInWhen());
        }
        // Nor if they end in the same way too
        provider.addList("Client Miller Team Alpha Phase 2", null);
        preferences.setOpenList(provider.addList("Client Miller Team Delta Phase 2", null));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("Client Miller Team Delta Phase 2 · Today, 5:22 PM", screen.checkInWhen());
        }
    }

    private List<Node> tabsInView(String name) {
        return screen.allTagged(TestTags.LIST_TAB).stream()
                .filter(tab -> tab.bounds()[2] > tab.bounds()[0] && tab.texts().get(0).text().equals(name)).collect(Collectors.toList());
    }

    private Node tab(String name) {
        return screen.allTagged(TestTags.LIST_TAB).stream()
                .filter(tab -> tab.texts().get(0).text().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no tab " + name));
    }

    private DaySheetOnScreen openTheNewestDay() {
        letADoubleTapPass();
        screen.allTagged(TestTags.DAY).get(0).click();
        letADoubleTapPass();
        final DaySheetOnScreen sheet = daySheet(screen);
        assertNotNull(sheet);
        return sheet;
    }

    // The time picker opens for a day that has been picked, for a time of that day
    private void pickTimeOfTheDay() {
        final TimePickerDialog dialog = timePicker(screen);
        if (dialog != null) {
            dialog.set(9, 0);
            dialog.ok();
        }
        letADoubleTapPass();
        waitUntil("the button", () -> screen.checkInButton().isEnabled());
    }

    private void checkInAndWait() {
        final int before = provider.getAllSaved().size();
        screen.checkInButton().click();
        waitUntil("the check-in", () -> provider.getAllSaved().size() == before + 1 && screen.status().startsWith("Checked"));
        waitUntil("the list", () -> screen.isReadyForTheNext());
    }

    private ActivityScenario<MyTimeMainActivity> launch() {
        final ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class);
        waitUntil("the list", () -> screen.isReadyForTheNext());
        return scenario;
    }

    private void save(long list, int daysAgo, String... times) {
        for (String time : times) {
            assertNotNull(provider.saveNew(list, today.minusDays(daysAgo).atTime(LocalTime.parse(time)).atZone(ZoneId.systemDefault()),
                    ZonedDateTime.now()));
        }
    }

    private List<SavedCheckIn> of(long list) {
        return provider.getAllSaved().stream().filter(it -> it.getList() == list).collect(Collectors.toList());
    }
}
