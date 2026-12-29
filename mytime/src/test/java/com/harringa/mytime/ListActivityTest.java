package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.letADoubleTapPass;
import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static com.harringa.mytime.testing.Waits.waitUntilWithTheClockStill;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Activity;
import android.content.Intent;
import android.os.SystemClock;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.SaveResult;
import com.harringa.mytime.repository.SavedCheckIn;
import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.Message;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimePickerDialog;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;
import com.harringa.mytime.ui.TestTags;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The screen for a new list, and to change or delete one. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 36}, qualifiers = PickerScreens.PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ListActivityTest {

    private static final long WORK = TimeList.FIRST;

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    private final Application application = ApplicationProvider.getApplicationContext();
    private Preferences preferences;
    private CheckInContentProvider provider;

    @Before
    public void openTheDatabase() {
        provider = CheckInContentProvider.getInstance(application);
        preferences = new Preferences(application);
    }

    // ---- A new one ----

    @Test
    public void theSecondListAlsoNamesTheFirst() {
        save(WORK, 9, 17);
        final List<SavedCheckIn> before = provider.getAllSaved();
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            assertEquals("New list", screen.tagged(TestTags.SCREEN_TITLE).text());
            assertEquals("Work", screen.tagged(TestTags.FIRST_LIST_NAME).typed());
            assertFalse(screen.tagged(TestTags.HAS_A_TARGET).isSelected());
            assertEquals(List.of(), screen.allTagged(TestTags.DAILY_TARGET));
            assertEquals(List.of(), screen.allTagged(TestTags.DELETE_LIST));

            screen.tagged(TestTags.LIST_NAME).type(" Guitar ");
            save();
            waitUntilClosed(scenario);
        }
        final List<TimeList> lists = provider.getLists();
        assertEquals(List.of(new TimeList(WORK, "Work"), new TimeList(2, "Guitar")), lists);
        assertEquals(2, preferences.getOpenList());
        assertNull(preferences.targetOf(2));
        // The first is as it was
        assertEquals(Duration.ofHours(8), preferences.targetOf(WORK));
        assertEquals(before, provider.getAllSaved());
    }

    @Test
    public void aThirdOneAsksForItsOwnNameOnlyAndCanHaveATarget() {
        provider.addList("Guitar", "Work");
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            assertEquals(List.of(), screen.allTagged(TestTags.FIRST_LIST_NAME));
            screen.tagged(TestTags.LIST_NAME).type("Reading");
            tap(TestTags.HAS_A_TARGET);
            assertEquals("8 hours", screen.tagged(TestTags.SETTING_VALUE).text());
            tap(TestTags.DAILY_TARGET);
            letADoubleTapPass();
            final TimePickerDialog dialog = timePicker(screen);
            dialog.set(0, 45);
            dialog.ok();
            assertEquals("45 minutes", screen.tagged(TestTags.SETTING_VALUE).text());

            // The phone is turned
            scenario.recreate();
            waitUntil("the form", () -> !screen.allTagged(TestTags.SAVE_LIST).isEmpty());
            letADoubleTapPass();
            assertEquals("Reading", screen.tagged(TestTags.LIST_NAME).typed());
            save();
            waitUntilClosed(scenario);
        }
        assertEquals("Reading", provider.getLists().get(2).getName());
        assertEquals(Duration.ofMinutes(45), preferences.targetOf(3));
    }

    @Test
    public void aNameIsNeededAndNoneThatThereIs() {
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            save();
            assertShows("Type a name");
            screen.tagged(TestTags.LIST_NAME).type("??");
            assertShows("Type another name");
            screen.tagged(TestTags.LIST_NAME).type("work");
            assertShows("Another list has this name");
            save();
            assertEquals(1, provider.getLists().size());
            screen.tagged(TestTags.FIRST_LIST_NAME).type("  ");
            assertShows("Type a name");
            save();
            screen.settle();
            assertEquals(List.of(new TimeList(WORK, null)), provider.getLists());
        }
        provider.addList("Guitar", "Work");
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            screen.tagged(TestTags.LIST_NAME).type("GUITAR");
            save();
            waitUntil("the message", () -> shows("Another list has this name"));
            scenario.onActivity(activity -> assertFalse(activity.isFinishing()));
            assertEquals(2, provider.getLists().size());
            // It is there for as long as it is so
            scenario.recreate();
            waitUntil("the message", () -> shows("Another list has this name"));
            screen.tagged(TestTags.LIST_NAME).type("Garden");
            assertFalse(shows("Another list has this name"));
        }
    }

    @Test
    public void whatCannotBeSavedSaysSoAndStays() {
        // It is made when it is first used
        provider.getLists();
        Databases.refuseLists(application);
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            screen.tagged(TestTags.LIST_NAME).type("Guitar");
            save();
            waitUntil("the message", () -> shows("The list could not be saved. The phone may be out of space."));
            assertEquals("Guitar", screen.tagged(TestTags.LIST_NAME).typed());
            assertEquals(List.of(new TimeList(WORK, null)), provider.getLists());
            assertEquals(WORK, preferences.getOpenList());
        }
    }

    @Test
    public void aDoubleTapMakesOne() {
        provider.addList("Guitar", "Work");
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            screen.tagged(TestTags.LIST_NAME).type("Reading");
            screen.tagged(TestTags.SAVE_LIST).scrollIntoView();
            // Neither is one that the screen drops because it has just opened
            final Runnable tap = screen.tagged(TestTags.SAVE_LIST).whenClicked();
            screen.atOnce(tap, tap);
            waitUntilClosed(scenario);
        }
        assertEquals(3, provider.getLists().size());
    }

    // With one list left, it has a name that nothing has said since the others are gone
    @Test
    public void theNameOfTheListThatIsLeftIsFilledIn() {
        final long guitar = provider.addList("Guitar", "Work");
        assertTrue(provider.deleteList(WORK, 0));
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            assertEquals("Guitar", screen.tagged(TestTags.FIRST_LIST_NAME).typed());
            screen.tagged(TestTags.FIRST_LIST_NAME).type("Practice");
            screen.tagged(TestTags.LIST_NAME).type("Guitar");
            save();
            waitUntilClosed(scenario);
        }
        assertEquals(List.of(new TimeList(guitar, "Practice"), new TimeList(3, "Guitar")), provider.getLists());
    }

    // With all that it had in memory. The import has ended before that.
    @Test
    public void theNameIsForTheListThatTheUserWasAskedAboutThoughAndroidHasStoppedTheApp() {
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            assertEquals("Work", screen.tagged(TestTags.FIRST_LIST_NAME).typed());
            screen.tagged(TestTags.LIST_NAME).type("Piano");
            // As an import does with an empty list
            assertTrue(provider.renameList(WORK, "Office"));
            comeBackToAStoppedApp(scenario);
            save();
            waitUntilClosed(scenario);
        }
        assertEquals(List.of("Office", "Piano"), names());

        assertTrue(provider.deleteList(2, 0));
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            assertEquals("Office", screen.tagged(TestTags.FIRST_LIST_NAME).typed());
            screen.tagged(TestTags.FIRST_LIST_NAME).type("Job");
            screen.tagged(TestTags.LIST_NAME).type("Guitar");
            provider.addList("Reading");
            comeBackToAStoppedApp(scenario);
            save();
            waitUntilClosed(scenario);
        }
        assertEquals(List.of("Job", "Reading", "Guitar"), names());
    }

    private void comeBackToAStoppedApp(ActivityScenario<ListActivity> scenario) {
        scenario.onActivity(activity -> activity.getViewModelStore().clear());
        scenario.recreate();
        waitUntil("the form", () -> !screen.allTagged(TestTags.SAVE_LIST).isEmpty());
        letADoubleTapPass();
    }

    private List<String> names() {
        return provider.getLists().stream().map(TimeList::getName).collect(Collectors.toList());
    }

    // It is shown once the user is back on the main screen
    @Test
    public void whatAnImportHasToSayGoesByTheNewNames() {
        save(WORK, 9, 17);
        final TransferOutcomes outcomes = TransferOutcomes.of(application);
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            screen.tagged(TestTags.LIST_NAME).type("Piano");
            provider.addList("Reading", "My list");
            outcomes.add(new TransferOutcome.Imported(1, 0, new SaveResult.Lists(List.of("Reading"), List.of("Reading"), "My list")));
            save();
            waitUntilClosed(scenario);
        }
        assertEquals(List.of(new SaveResult.Lists(List.of("Reading"), List.of("Reading"), "Work")), listsIn(outcomes));

        try (ActivityScenario<ListActivity> scenario = launch(2L)) {
            screen.tagged(TestTags.LIST_NAME).type("Books");
            save();
            waitUntilClosed(scenario);
        }
        assertEquals(List.of(new SaveResult.Lists(List.of("Books"), List.of("Books"), "Work")), listsIn(outcomes));
    }

    private static List<SaveResult.Lists> listsIn(TransferOutcomes outcomes) {
        return outcomes.getUnseen().getValue().stream()
                .map(it -> ((TransferOutcome.Imported) it.getOutcome()).getLists())
                .collect(Collectors.toList());
    }

    // What is wrong is said at the field
    // It kept the name that the user was shown, and not one from the file
    @Test
    public void anotherNameForTheListThatIsLeftIsSavedThoughAnImportEndsMeanwhile() {
        final long guitar = provider.addList("Guitar", "Work");
        provider.deleteList(guitar, 0);
        save(WORK, 9, 17);
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            screen.tagged(TestTags.FIRST_LIST_NAME).type("Job");
            screen.tagged(TestTags.LIST_NAME).type("Piano");
            provider.addList("Reading");
            // Also once the phone is turned
            scenario.recreate();
            waitUntil("the form", () -> !screen.allTagged(TestTags.SAVE_LIST).isEmpty());
            letADoubleTapPass();
            save();
            waitUntilClosed(scenario);
        }
        assertEquals(List.of("Job", "Reading", "Piano"), provider.getLists().stream().map(TimeList::getName).collect(Collectors.toList()));
    }

    @Test
    @Config(sdk = 36, qualifiers = PickerScreens.LOW)
    public void whatIsMissingIsBroughtIntoView() {
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            screen.tagged(TestTags.FIRST_LIST_NAME).type("Office");
            save();
            waitUntil("the field", () -> {
                screen.settle();
                return !screen.tagged(TestTags.LIST_NAME).isPartlyHidden();
            });
            assertTrue(screen.tagged(TestTags.LIST_NAME).hasFocus());
            assertShows("Type a name");
            // It has the focus already
            save();
            waitUntil("the field", () -> {
                screen.settle();
                return !screen.tagged(TestTags.LIST_NAME).isPartlyHidden();
            });
        }
    }

    @Test
    public void eachOfTheTwoHasItsTitleForTalkBack() {
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            scenario.onActivity(activity -> assertEquals("New list", activity.getTitle()));
        }
        provider.addList("Guitar", "Work");
        try (ActivityScenario<ListActivity> scenario = launch(WORK)) {
            scenario.onActivity(activity -> assertEquals("Edit list", activity.getTitle()));
        }
    }

    // ---- One that there is ----

    // In Settings, OK in the same dialog has saved it
    @Test
    public void backAsksBeforeAChangeIsLost() {
        final long guitar = provider.addList("Guitar", "Work");
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            tap(TestTags.HAS_A_TARGET);
            back(scenario);
            waitUntil("the question", () -> shows("Discard the changes?"));
            letADoubleTapPass();
            screen.button("Keep editing").click();
            assertTrue(screen.tagged(TestTags.HAS_A_TARGET).forTalkBack().isChecked());
            letADoubleTapPass();
            back(scenario);
            waitUntil("the question", () -> shows("Discard the changes?"));
            letADoubleTapPass();
            screen.button("Discard").click();
            waitUntilClosed(scenario);
        }
        assertNull(preferences.targetOf(guitar));
        // With nothing to lose, it closes at once
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            back(scenario);
            waitUntilClosed(scenario);
        }
    }

    @Test
    public void aListGetsAnotherNameAndLosesItsTarget() {
        provider.addList("Guitar", "Work");
        save(WORK, 9, 17);
        final List<SavedCheckIn> before = provider.getAllSaved();
        try (ActivityScenario<ListActivity> scenario = launch(WORK)) {
            assertEquals("Edit list", screen.tagged(TestTags.SCREEN_TITLE).text());
            assertEquals("Work", screen.tagged(TestTags.LIST_NAME).typed());
            assertEquals("8 hours", screen.tagged(TestTags.SETTING_VALUE).text());
            screen.tagged(TestTags.LIST_NAME).type("Office");
            tap(TestTags.HAS_A_TARGET);
            save();
            waitUntilClosed(scenario);
        }
        assertEquals("Office", provider.getLists().get(0).getName());
        assertNull(preferences.targetOf(WORK));
        assertEquals(before, provider.getAllSaved());
    }

    @Test
    public void deletingSaysHowManyCheckInsGoWithIt() {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 9, 17);
        save(guitar, 18, 19);
        preferences.setOpenList(guitar);
        preferences.setTarget(guitar, Duration.ofHours(1));
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            Message question = askToDelete();
            question.button("Cancel").click();
            assertFalse(question.isShowing());
            assertEquals(4, provider.getAllSaved().size());

            // And one more while the user is asked
            letADoubleTapPass();
            question = askToDelete();
            save(guitar, 20);
            letADoubleTapPass();
            question.button("Delete 2 check-ins").click();
            waitUntil("the question again", () -> shows("Delete 3 check-ins"));
            assertEquals(5, provider.getAllSaved().size());
            letADoubleTapPass();
            screen.latestMessage().button("Delete 3 check-ins").click();
            waitUntilClosed(scenario);
        }
        assertEquals(List.of(new TimeList(WORK, "Work")), provider.getLists());
        assertEquals(2, provider.getAllSaved().size());
        assertEquals(WORK, preferences.getOpenList());
        assertNull(preferences.targetOf(guitar));
    }

    // The number has become another at the first tap, under the finger
    @Test
    public void aDoubleTapDoesNotDeleteMoreThanTheUserWasTold() throws Exception {
        final long guitar = provider.addList("Guitar", "Work");
        save(guitar, 18, 19);
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            final Message question = askToDelete();
            save(guitar, 20);
            letADoubleTapPass();
            final long tapped = SystemClock.uptimeMillis();
            question.button("Delete 2 check-ins").click();
            waitUntilWithTheClockStill("the question again", () -> shows("Delete 3 check-ins"));
            // However long the app has taken over it
            question.button("Delete 3 check-ins").getsATapMadeAt(tapped + 150, SystemClock.uptimeMillis());
            // Nor does a second Enter
            question.button("Delete 3 check-ins").accessibilityClick();
            screen.settle();
            final AtomicBoolean isDone = new AtomicBoolean();
            Databases.nextOnTheDatabaseThread(() -> isDone.set(true));
            waitUntil("whatever they asked for", isDone::get);
            assertEquals(2, provider.getLists().size());
            assertTrue(question.isShowing());
        }
    }

    // From another copy of the main screen. There is nothing left to save or to delete here.
    @Test
    public void aListThatIsGoneByThenClosesTheScreen() {
        long guitar = provider.addList("Guitar", "Work");
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            screen.tagged(TestTags.LIST_NAME).type("Violin");
            assertTrue(provider.deleteList(guitar, 0));
            save();
            waitUntilClosed(scenario);
        }
        assertEquals(List.of("Work"), provider.getLists().stream().map(TimeList::getName).collect(Collectors.toList()));

        guitar = provider.addList("Guitar", null);
        save(guitar, 18, 19);
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            final Message question = askToDelete();
            assertTrue(provider.deleteList(guitar, 2));
            letADoubleTapPass();
            question.button("Delete 2 check-ins").click();
            waitUntilClosed(scenario);
        }
        assertEquals(1, provider.getLists().size());
    }

    @Test
    public void theOnlyListLeftIsNotDeletedAndThatIsSaid() {
        final long guitar = provider.addList("Guitar", "Work");
        save(guitar, 18, 19);
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            final Message question = askToDelete();
            assertTrue(provider.deleteList(WORK, 0));
            letADoubleTapPass();
            question.button("Delete 2 check-ins").click();
            waitUntil("the message", () -> shows("The list could not be deleted. It is as it was."));
            assertEquals(2, provider.countIn(guitar));
        }
    }

    // It cannot be called back, so the user is not asked whether to discard it
    @Test
    public void backWaitsForAListThatIsBeingMade() throws Exception {
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            screen.tagged(TestTags.LIST_NAME).type("Guitar");
            final CountDownLatch busy = Databases.occupyTheDatabaseThread();
            save();
            back(scenario);
            screen.settle();
            assertNull(screen.latestMessage());
            scenario.onActivity(activity -> assertFalse(activity.isFinishing()));
            // Where there is nothing to see until the lists have been read
            scenario.recreate();
            back(scenario);
            scenario.onActivity(activity -> assertFalse(activity.isFinishing()));
            busy.countDown();
            waitUntilClosed(scenario);
        }
        assertEquals(2, provider.getLists().size());
    }

    // It would look as if that had called it off
    @Test
    public void theQuestionStaysOnceTheUserHasSaidYes() throws Exception {
        final long guitar = provider.addList("Guitar", "Work");
        save(guitar, 18, 19);
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            final Message question = askToDelete();
            letADoubleTapPass();
            final CountDownLatch busy = Databases.occupyTheDatabaseThread();
            question.button("Delete 2 check-ins").click();
            question.button("Cancel").click();
            screen.settle();
            final boolean isShowing = question.isShowing();
            busy.countDown();
            assertTrue(isShowing);
            waitUntilClosed(scenario);
        }
        assertEquals(1, provider.getLists().size());
    }

    // There can be two copies of the main screen, each with its own list
    @Test
    public void totalsSettingsAndHelpAreForTheListTheUserComesFrom() {
        final long guitar = provider.addList("Guitar", "Work");
        assertEquals(WORK, preferences.getOpenList());
        try (ActivityScenario<TotalsActivity> scenario = ActivityScenario.launch(from(guitar, TotalsActivity.class))) {
            waitUntil("the list", () -> shows("Totals · Guitar"));
        }
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(from(guitar, SettingsActivity.class))) {
            waitUntil("the list", () -> screen.tagged(TestTags.SETTING_VALUE).text().startsWith("Guitar"));
        }
        try (ActivityScenario<HelpActivity> scenario = ActivityScenario.launch(from(guitar, HelpActivity.class))) {
            assertTrue(screen.texts().stream().anyMatch(it -> it.text().contains("There is none at the moment")));
        }
    }

    private Intent from(long list, Class<? extends Activity> screen) {
        return new Intent(application, screen).putExtra("openList", list);
    }

    // It reads the title of a part of the screen that appears
    @Test
    public void talkBackIsToldWhyAListIsNotSaved() {
        provider.addList("Guitar", "Work");
        try (ActivityScenario<ListActivity> scenario = launch(null)) {
            screen.tagged(TestTags.LIST_NAME).type("Guitar");
            // Nor is there an empty stop for it before
            assertEquals(List.of(), screen.allTagged(TestTags.LIST_PROBLEM));
            save();
            waitUntil("the message", () -> shows("Another list has this name"));
            assertEquals("Another list has this name", screen.tagged(TestTags.LIST_PROBLEM).forTalkBack().getPaneTitle());
        }
    }

    @Test
    public void theQuestionStaysThroughARotation() {
        final long guitar = provider.addList("Guitar", "Work");
        save(guitar, 18, 19);
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            askToDelete();
            scenario.recreate();
            waitUntil("the question", () -> shows("Delete 2 check-ins"));
            assertEquals(2, provider.getAllSaved().size());
        }
    }

    @Test
    public void whatCannotBeDeletedSaysSo() {
        final long guitar = provider.addList("Guitar", "Work");
        save(guitar, 18, 19);
        Databases.refuseToDelete(application);
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            final Message question = askToDelete();
            letADoubleTapPass();
            question.button("Delete 2 check-ins").click();
            waitUntil("the message", () -> shows("The list could not be deleted. It is as it was."));
            assertEquals(2, provider.countIn(guitar));
        }
    }

    // The last one: there is always one to check in to
    @Test
    public void theOnlyListCannotBeDeleted() {
        final long guitar = provider.addList("Guitar", "Work");
        assertTrue(provider.deleteList(WORK, 0));
        try (ActivityScenario<ListActivity> scenario = launch(guitar)) {
            assertEquals(List.of(), screen.allTagged(TestTags.DELETE_LIST));
        }
    }

    // ---- From Settings ----

    @Test
    public void settingsHasTheTargetOfTheOpenListAndOpensIt() {
        final long guitar = provider.addList("Guitar", "Work");
        preferences.setOpenList(guitar);
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            waitUntil("the list", () -> screen.tagged(TestTags.SETTING_VALUE).text().equals("Guitar: None"));
            letADoubleTapPass();
            screen.tagged(TestTags.DAILY_TARGET).click();
            final Intent edit = shadowOf(application).getNextStartedActivity();
            assertEquals(guitar, edit.getLongExtra("list", 0));

            preferences.setTarget(guitar, Duration.ofHours(1));
            scenario.recreate();
            waitUntil("the target", () -> screen.tagged(TestTags.SETTING_VALUE).text().equals("Guitar: 1 hour"));
        }
    }

    // The one that is left has a name, and the user is not to see that
    @Test
    public void settingsDoesNotSpeakOfListsOnceThereIsOne() {
        final long guitar = provider.addList("Guitar", "Work");
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            waitUntil("the list", () -> screen.tagged(TestTags.SETTING_VALUE).text().equals("Work: 8 hours"));
            assertTrue(provider.deleteList(guitar, 0));
            scenario.moveToState(Lifecycle.State.STARTED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            waitUntil("the target", () -> screen.tagged(TestTags.SETTING_VALUE).text().equals("8 hours"));
            assertFalse(shows("Each list has its own, or none."));
            letADoubleTapPass();
            screen.tagged(TestTags.DAILY_TARGET).click();
            assertNotNull(timePicker(screen));
            assertNull(shadowOf(application).getNextStartedActivity());
        }
    }

    @Test
    public void totalsAreThoseOfTheOpenListAndSayWhich() {
        final long guitar = provider.addList("Guitar", "Work");
        save(WORK, 9, 17);
        save(guitar, 18, 19);
        preferences.setOpenList(guitar);
        try (ActivityScenario<TotalsActivity> scenario = ActivityScenario.launch(TotalsActivity.class)) {
            waitUntil("the totals", () -> !screen.allTagged(TestTags.TOTAL).isEmpty());
            assertEquals("Totals · Guitar", screen.tagged(TestTags.SCREEN_TITLE).text());
            assertTrue(shows("1h 00m"));
            assertFalse(shows("8h 00m"));
        }
    }

    private static void back(ActivityScenario<ListActivity> scenario) {
        scenario.onActivity(activity -> activity.getOnBackPressedDispatcher().onBackPressed());
    }

    private Message askToDelete() {
        tap(TestTags.DELETE_LIST);
        waitUntil("the question", () -> {
            screen.settle();
            return screen.latestMessage() != null && screen.latestMessage().isShowing();
        });
        final Message question = screen.latestMessage();
        assertTrue(shows("Delete Guitar?"));
        assertTrue(shows("Its 2 check-ins are deleted with it. This cannot be undone. To keep a copy, export your check-ins first."));
        return question;
    }

    private void save() {
        tap(TestTags.SAVE_LIST);
    }

    private void tap(String tag) {
        screen.tagged(tag).scrollIntoView();
        screen.tagged(tag).click();
        screen.settle();
    }

    private boolean shows(String text) {
        return screen.shows(text);
    }

    private void assertShows(String text) {
        assertTrue(text, shows(text));
    }

    private ActivityScenario<ListActivity> launch(Long list) {
        final ActivityScenario<ListActivity> scenario = ActivityScenario.launch(ListActivity.intent(application, list));
        waitUntil("the form", () -> !screen.allTagged(TestTags.SAVE_LIST).isEmpty());
        letADoubleTapPass();
        return scenario;
    }

    private static void waitUntilClosed(ActivityScenario<ListActivity> scenario) {
        final boolean[] isFinishing = new boolean[1];
        waitUntil("the screen to close", () -> {
            scenario.onActivity(activity -> isFinishing[0] = activity.isFinishing());
            return isFinishing[0];
        });
    }

    private void save(long list, int... hours) {
        for (int hour : hours) {
            assertNotNull(provider.saveNew(
                    list, LocalDate.of(2026, 1, 5).atTime(hour, 0).atZone(ZoneId.systemDefault()), ZonedDateTime.now()));
        }
    }
}
