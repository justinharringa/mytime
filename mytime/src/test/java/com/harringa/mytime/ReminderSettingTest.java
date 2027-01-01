package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.view.ViewConfiguration;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.Phone;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimePickerDialog;
import com.harringa.mytime.ui.TestTags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowActivity;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/** The switch for the reminder, in Settings and for each list, and what Android has to say about it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReminderSettingTest {

    private static final long WORK = TimeList.FIRST;
    private static final String NOT_ALLOWED = "Notifications are not allowed";

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Phone phone = new Phone();

    @Rule
    public final Screen screen = new Screen();

    private final Application application = ApplicationProvider.getApplicationContext();
    private final Preferences preferences = new Preferences(application);
    private CheckInContentProvider provider;
    private ShadowActivity.PermissionsRequest answered;

    @Before
    public void openTheDatabase() {
        phone.setClock("2026-01-05T08:00");
        provider = CheckInContentProvider.getInstance(application);
        // As after the installation: from Android 13 on, only once the user has said yes
        allow(!isAsked());
    }

    // ---- In Settings ----

    @Test
    public void itIsOffAndNobodyIsAskedUntilTheUserSwitchesItOn() {
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            assertFalse(isOn());
            assertEquals(List.of(), screen.allTagged(TestTags.REMINDER_BEFORE));
            assertFalse(screen.shows(NOT_ALLOWED));
            assertNull(question(scenario));
        }
        phone.letTheAppFinish();
        assertNothingIsLeft();
        assertFalse(preferences.getHasReminders());
    }

    @Test
    public void onceTheUserAllowsItItIsOnAndSaved() {
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            tap(TestTags.REMINDER);
            if (isAsked()) {
                assertFalse(isOn());
                assertFalse(screen.shows(NOT_ALLOWED));
                answer(scenario, true);
            }
            assertNull(question(scenario));
            assertTrue(isOn());
            assertEquals(new Reminder(true, Duration.ofMinutes(15)), preferences.reminderOf(WORK));
            assertTrue(screen.tagged(TestTags.REMINDER_BEFORE).text(), screen.shows("15 minutes"));
            phone.letTheAppFinish();
            assertTrue(phone.isListening());
            assertEquals("Reminder before the target", channel().getName().toString());

            // Off takes everything away again, and on does not ask again
            tap(TestTags.REMINDER);
            assertFalse(isOn());
            phone.letTheAppFinish();
            assertNothingIsLeft();
            tap(TestTags.REMINDER);
            assertTrue(isOn());
            assertNull(question(scenario));
        }
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            assertTrue(isOn());
        }
    }

    @Test
    public void howLongBeforeIsSetToTheMinute() {
        allow(true);
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            tap(TestTags.REMINDER);
            setTo(TestTags.REMINDER_BEFORE, 0, 45, "15");
            assertTrue(screen.shows("45 minutes"));
            assertTrue(screen.shows("Hours and minutes before the target"));
            assertEquals(new Reminder(true, Duration.ofMinutes(45)), preferences.reminderOf(WORK));
            // The target is as it was
            assertEquals(Duration.ofHours(8), preferences.targetOf(WORK));

            // It would come at the check-in
            setTo(TestTags.REMINDER_BEFORE, 8, 0, "45");
            assertTrue(screen.shows("No reminder comes: that is as long as the target, or longer."));

            // It is still there after off and on
            tap(TestTags.REMINDER);
            assertEquals(List.of(), screen.allTagged(TestTags.REMINDER_BEFORE));
            tap(TestTags.REMINDER);
            assertTrue(screen.tagged(TestTags.REMINDER_BEFORE).text().contains("8 hours"));
        }
    }

    @Test
    @Config(sdk = 36)
    public void whoDoesNotAllowItReadsWhyItIsOffAndWhereToAllowIt() {
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            tap(TestTags.REMINDER);
            answer(scenario, false);
            assertFalse(isOn());
            assertFalse(preferences.reminderOf(WORK).isOn());
            assertTrue(screen.shows(NOT_ALLOWED));
            assertTrue(screen.tagged(TestTags.NOT_ALLOWED).isReadAsOne());
            // TalkBack is on the switch, and reads this out as it appears
            assertEquals(NOT_ALLOWED + ". Android does not let My Time show any, so no reminder comes. Tap here to allow them.",
                    String.valueOf(screen.tagged(TestTags.NOT_ALLOWED).forTalkBack().getPaneTitle()));

            // Also once the phone is turned
            scenario.recreate();
            waitUntil("the screen", () -> screen.shows(NOT_ALLOWED));
            readTheScreen();

            // The switch and the line lead to the same place, and Android is not asked for a question that it may not show
            tap(TestTags.REMINDER);
            assertNull(question(scenario));
            assertSettingsOpened(scenario, Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            comeBack(scenario);
            assertFalse(isOn());
            assertTrue(screen.shows(NOT_ALLOWED));

            tap(TestTags.NOT_ALLOWED);
            assertSettingsOpened(scenario, Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            allow(true);
            comeBack(scenario);
            assertTrue(isOn());
            assertFalse(screen.shows(NOT_ALLOWED));
            assertTrue(preferences.reminderOf(WORK).isOn());
        }
    }

    // Before Android 13, the app may show them until the user says no
    @Test
    @Config(sdk = 26)
    public void whereAndroidDoesNotAskTheLineIsThereAtOnce() {
        allow(false);
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            assertFalse(screen.shows(NOT_ALLOWED));
            tap(TestTags.REMINDER);
            assertFalse(isOn());
            assertTrue(screen.shows(NOT_ALLOWED));
            tap(TestTags.NOT_ALLOWED);
            assertSettingsOpened(scenario, Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        }
    }

    // It is below the switch, where a small screen with large text has no room
    @Test
    @Config(sdk = 36, qualifiers = PickerScreens.SMALL)
    public void theLineIsBroughtIntoView() {
        RuntimeEnvironment.setFontScale(2);
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            screen.tagged(TestTags.REMINDER).click();
            readTheScreen();
            answer(scenario, false);
            waitUntil("the line", () -> {
                screen.settle();
                return screen.shows(NOT_ALLOWED) && !screen.tagged(TestTags.NOT_ALLOWED).isPartlyHidden();
            });
        }
    }

    // In Android's settings, there is a switch for the app and one for each kind that it has
    @Test
    public void theOneKindCanBeOffAsWell() {
        allow(true);
        preferences.setReminder(WORK, new Reminder(true, Duration.ofMinutes(15)));
        phone.letTheAppFinish();
        final NotificationChannel channel = channel();
        channel.setImportance(NotificationManager.IMPORTANCE_NONE);
        phone.notificationManager().createNotificationChannel(channel);
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            assertTrue(screen.shows(NOT_ALLOWED));
            tap(TestTags.NOT_ALLOWED);
            final Intent opened = assertSettingsOpened(scenario, Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
            assertEquals(channel().getId(), opened.getStringExtra(Settings.EXTRA_CHANNEL_ID));
        }
    }

    @Test
    public void whatIsOnSaysSoWhenAndroidNoLongerAllowsIt() {
        allow(true);
        preferences.setReminder(WORK, new Reminder(true, Duration.ofMinutes(15)));
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            assertTrue(isOn());
            allow(false);
            comeBack(scenario);
            assertTrue(screen.shows(NOT_ALLOWED));
            assertFalse(phone.isListening());
            // Without a tap here
            allow(true);
            comeBack(scenario);
            assertTrue(isOn());
            assertFalse(screen.shows(NOT_ALLOWED));
            assertTrue(phone.isListening());

            // Or the user can be rid of it
            allow(false);
            comeBack(scenario);
            tap(TestTags.REMINDER);
            assertFalse(isOn());
            assertFalse(screen.shows(NOT_ALLOWED));
            assertFalse(preferences.getHasReminders());
        }
    }

    // Android can stop the app meanwhile, and turning the phone does much the same
    @Test
    public void whatIsAllowedAfterARotationIsOnAsWell() {
        allow(false);
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            tap(TestTags.REMINDER);
            if (isAsked()) {
                answer(scenario, false);
            }
            tap(TestTags.NOT_ALLOWED);
            // A second tap opens nothing more
            screen.tagged(TestTags.NOT_ALLOWED).click();
            assertSettingsOpened(scenario, Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            scenario.onActivity(activity -> assertNull(shadowOf(activity).getNextStartedActivity()));
            allow(true);
            scenario.recreate();
            waitUntil("the switch", this::isOn);
            assertTrue(preferences.reminderOf(WORK).isOn());
        }
    }

    @Test
    public void aKeyboardIsOnTheSwitchOnceTheLineIsGone() {
        screen.isUsedWithAKeyboard();
        allow(false);
        preferences.setReminder(WORK, new Reminder(true, Duration.ofMinutes(15)));
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            screen.tagged(TestTags.NOT_ALLOWED).focus();
            screen.tagged(TestTags.NOT_ALLOWED).press("Enter");
            allow(true);
            comeBack(scenario);
            assertFalse(screen.shows(NOT_ALLOWED));
            assertTrue(screen.tagged(TestTags.REMINDER).hasFocus());
        }
    }

    @Test
    public void withMoreListsItIsNotInSettings() {
        provider.addList("Guitar", "Work");
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            waitUntil("the lists", () -> screen.shows("Each list has its own, or none, and its own reminder."));
            assertEquals(List.of(), screen.allTagged(TestTags.REMINDER));
        }
    }

    @Test
    public void withoutATargetThereIsNothingToRemindOf() {
        preferences.setTarget(WORK, null);
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            assertEquals(List.of(), screen.allTagged(TestTags.REMINDER));
        }
    }

    // What the app has made of the one kind goes with the last reminder. Android remembers that the user has it off.
    @Test
    public void theOneKindIsStillOffAfterTheAppHasTakenItAway() {
        allow(true);
        preferences.setReminder(WORK, new Reminder(true, Duration.ofMinutes(15)));
        phone.letTheAppFinish();
        final NotificationChannel channel = channel();
        channel.setImportance(NotificationManager.IMPORTANCE_NONE);
        phone.notificationManager().createNotificationChannel(channel);
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            tap(TestTags.REMINDER);
            phone.letTheAppFinish();
            assertNull(channel());
            tap(TestTags.REMINDER);
            assertFalse(isOn());
            assertTrue(screen.shows(NOT_ALLOWED));
            for (int time = 0; time < 2; time++) {
                // There is a screen for it to lead to
                tap(TestTags.NOT_ALLOWED);
                assertSettingsOpened(scenario, Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
                assertNotNull(channel());
                comeBack(scenario);
            }
        }
    }

    @Test
    public void theLineGoesWithTheSwitch() {
        allow(false);
        preferences.setReminder(WORK, new Reminder(true, Duration.ofMinutes(15)));
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            tap(TestTags.NOT_ALLOWED);
            comeBack(scenario);
            assertTrue(screen.shows(NOT_ALLOWED));
            tap(TestTags.REMINDER);
            assertFalse(isOn());
            assertFalse(screen.shows(NOT_ALLOWED));
        }
    }

    // The answer to a second question is no, before the user has seen the first
    @Test
    @Config(sdk = 36)
    public void aDoubleTapAsksOnce() {
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            screen.tagged(TestTags.REMINDER).click();
            screen.tagged(TestTags.REMINDER).click();
            readTheScreen();
            assertFalse(screen.shows(NOT_ALLOWED));
            answer(scenario, true);
            assertTrue(isOn());
        }
    }

    // It would be there for a moment, and what is under it would move under the finger
    @Test
    public void itIsNotThereBeforeTheListsAreRead() throws Exception {
        provider.addList("Guitar", "Work");
        final CountDownLatch release = Databases.occupyTheDatabaseThread();
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            readTheScreen();
            assertEquals(List.of(), screen.allTagged(TestTags.REMINDER));
            release.countDown();
            waitUntil("the lists", () -> screen.shows("Each list has its own, or none, and its own reminder."));
            assertEquals(List.of(), screen.allTagged(TestTags.REMINDER));
        } finally {
            release.countDown();
        }
    }

    // With one list left it comes where Left-handed was, under the finger
    @Test
    @Config(sdk = 36)
    public void aTapAsItAppearsDoesNotSwitchItOn() throws Exception {
        final long guitar = provider.addList("Guitar", "Work");
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            waitUntil("the lists", () -> screen.shows("Each list has its own, or none, and its own reminder."));
            scenario.moveToState(Lifecycle.State.CREATED);
            assertTrue(provider.deleteList(guitar, 0));
            final CountDownLatch release = Databases.occupyTheDatabaseThread();
            try {
                scenario.moveToState(Lifecycle.State.RESUMED);
                readTheScreen();
            } finally {
                release.countDown();
            }
            waitUntil("the reminder", () -> !screen.allTagged(TestTags.REMINDER).isEmpty());
            screen.tagged(TestTags.REMINDER).click();
            assertNull(question(scenario));
            readTheScreen();
            tap(TestTags.REMINDER);
            assertNotNull(question(scenario));
        }
    }

    // It was opened for the list that was the first, which is gone by then
    @Test
    @Config(sdk = 36)
    public void whatIsAllowedAfterARotationIsForTheListThatIsLeft() throws Exception {
        final long guitar = provider.addList("Guitar", "Work");
        preferences.setTarget(guitar, Duration.ofHours(1));
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            scenario.moveToState(Lifecycle.State.CREATED);
            assertTrue(provider.deleteList(WORK, 0));
            preferences.forget(WORK);
            scenario.moveToState(Lifecycle.State.RESUMED);
            waitUntil("the reminder", () -> !screen.allTagged(TestTags.REMINDER).isEmpty());
            readTheScreen();
            tap(TestTags.REMINDER);
            answer(scenario, false);
            tap(TestTags.NOT_ALLOWED);
            allow(true);
            final CountDownLatch release = Databases.occupyTheDatabaseThread();
            try {
                scenario.recreate();
                readTheScreen();
            } finally {
                release.countDown();
            }
            phone.letTheAppFinish();
            waitUntil("the switch", this::isOn);
        }
        assertTrue(preferences.reminderOf(guitar).isOn());
        assertFalse(preferences.reminderOf(WORK).isOn());
    }

    @Test
    @Config(sdk = 36, qualifiers = PickerScreens.SMALL)
    public void aRotationLeavesTheScreenWhereItWas() {
        allow(true);
        preferences.setReminder(WORK, new Reminder(true, Duration.ofMinutes(15)));
        RuntimeEnvironment.setFontScale(2);
        try (ActivityScenario<SettingsActivity> scenario = settings()) {
            screen.tagged(TestTags.LEFT_HANDED).scrollIntoView();
            readTheScreen();
            final int scrolled = screen.tagged(TestTags.SETTINGS_CONTENT).scrolledBy();
            assertTrue(scrolled > 0);
            scenario.recreate();
            phone.letTheAppFinish();
            readTheScreen();
            assertEquals(scrolled, screen.tagged(TestTags.SETTINGS_CONTENT).scrolledBy());
        }
    }

    // Its alarm is gone if the user has stopped the app in Android's settings
    @Test
    public void openingTheAppSetsTheAlarmAgain() {
        allow(true);
        phone.setClock("2026-01-05T09:00");
        assertNotNull(provider.saveNew(WORK, phone.now(), phone.now()));
        preferences.setReminder(WORK, new Reminder(true, Duration.ofMinutes(15)));
        phone.letTheAppFinish();
        application.getSystemService(AlarmManager.class).cancel(phone.alarm().operation);
        assertNull(phone.alarm());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            phone.letTheAppFinish();
            assertNotNull(phone.alarm());
        }
    }

    // ---- For each list ----

    @Test
    public void aListHasItsOwnOnceItIsSaved() {
        allow(true);
        final long guitar = provider.addList("Guitar", "Work");
        preferences.setTarget(guitar, Duration.ofHours(1));
        try (ActivityScenario<ListActivity> scenario = list(guitar)) {
            assertFalse(isOn());
            tap(TestTags.REMINDER);
            assertTrue(isOn());
            setTo(TestTags.REMINDER_BEFORE, 0, 5, "15");
            assertFalse(preferences.getHasReminders());
            tap(TestTags.SAVE_LIST);
            waitUntilClosed(scenario);
        }
        assertEquals(new Reminder(true, Duration.ofMinutes(5)), preferences.reminderOf(guitar));
        assertFalse(preferences.reminderOf(WORK).isOn());
        try (ActivityScenario<ListActivity> scenario = list(guitar)) {
            assertTrue(isOn());
            // It goes with the target
            tap(TestTags.HAS_A_TARGET);
            assertEquals(List.of(), screen.allTagged(TestTags.REMINDER));
        }
    }

    @Test
    public void whatIsNotSavedLeavesNothingBehind() {
        allow(true);
        provider.addList("Guitar", "Work");
        try (ActivityScenario<ListActivity> scenario = list(WORK)) {
            tap(TestTags.REMINDER);
            assertTrue(isOn());
            scenario.onActivity(activity -> activity.getOnBackPressedDispatcher().onBackPressed());
            waitUntil("the question", () -> screen.shows("Discard the changes?"));
            readTheScreen();
            screen.button("Discard").click();
            waitUntilClosed(scenario);
        }
        assertFalse(preferences.getHasReminders());
        // The next screen looks
        try (ActivityScenario<ListActivity> scenario = list(WORK)) {
            assertFalse(isOn());
            phone.letTheAppFinish();
            assertNothingIsLeft();
        }
    }

    @Test
    public void aNewListCanHaveOne() {
        allow(true);
        try (ActivityScenario<ListActivity> scenario = list(null)) {
            assertEquals(List.of(), screen.allTagged(TestTags.REMINDER));
            screen.tagged(TestTags.LIST_NAME).type("Guitar");
            tap(TestTags.HAS_A_TARGET);
            tap(TestTags.REMINDER);
            // The phone is turned
            scenario.recreate();
            waitUntil("the form", () -> !screen.allTagged(TestTags.SAVE_LIST).isEmpty());
            readTheScreen();
            assertTrue(isOn());
            tap(TestTags.SAVE_LIST);
            waitUntilClosed(scenario);
        }
        assertTrue(preferences.reminderOf(2).isOn());
        assertFalse(preferences.reminderOf(WORK).isOn());
    }

    // ---- The user and Android ----

    private static boolean isAsked() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    private void allow(boolean isAllowed) {
        shadowOf(phone.notificationManager()).setNotificationsEnabled(isAllowed);
        if (isAsked()) {
            if (isAllowed) {
                shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
            } else {
                shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private ActivityScenario<SettingsActivity> settings() {
        final ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class);
        waitUntil("the screen", () -> !screen.allTagged(TestTags.DAILY_TARGET).isEmpty());
        phone.letTheAppFinish();
        readTheScreen();
        return scenario;
    }

    private ActivityScenario<ListActivity> list(Long list) {
        final ActivityScenario<ListActivity> scenario = ActivityScenario.launch(list == null
                ? new Intent(application, ListActivity.class)
                : new Intent(application, ListActivity.class).putExtra("list", (long) list));
        waitUntil("the form", () -> !screen.allTagged(TestTags.SAVE_LIST).isEmpty());
        readTheScreen();
        return scenario;
    }

    private ShadowActivity.PermissionsRequest question(ActivityScenario<? extends Activity> scenario) {
        final ShadowActivity.PermissionsRequest[] last = {null};
        scenario.onActivity(activity -> last[0] = shadowOf(activity).getLastRequestedPermission());
        return last[0] == answered ? null : last[0];
    }

    private void answer(ActivityScenario<? extends Activity> scenario, boolean yes) {
        final ShadowActivity.PermissionsRequest question = question(scenario);
        assertNotNull(question);
        assertArrayEquals(new String[] {Manifest.permission.POST_NOTIFICATIONS}, question.requestedPermissions);
        answered = question;
        allow(yes);
        scenario.onActivity(activity -> {
            activity.onRequestPermissionsResult(question.requestCode, question.requestedPermissions,
                    new int[] {yes ? PackageManager.PERMISSION_GRANTED : PackageManager.PERMISSION_DENIED});
            // Which was the question
            shadowOf(activity).getNextStartedActivity();
        });
        readTheScreen();
    }

    private Intent assertSettingsOpened(ActivityScenario<? extends Activity> scenario, String action) {
        final Intent[] opened = {null};
        scenario.onActivity(activity -> opened[0] = shadowOf(activity).getNextStartedActivity());
        assertNotNull(opened[0]);
        assertEquals(action, opened[0].getAction());
        assertEquals(application.getPackageName(), opened[0].getStringExtra(Settings.EXTRA_APP_PACKAGE));
        return opened[0];
    }

    private void comeBack(ActivityScenario<? extends Activity> scenario) {
        scenario.moveToState(Lifecycle.State.CREATED);
        scenario.moveToState(Lifecycle.State.RESUMED);
        phone.letTheAppFinish();
        readTheScreen();
    }

    private boolean isOn() {
        return screen.tagged(TestTags.REMINDER).forTalkBack().isChecked();
    }

    private void tap(String tag) {
        screen.tagged(tag).scrollIntoView();
        screen.tagged(tag).click();
        readTheScreen();
    }

    private void setTo(String tag, int hours, int minutes, String before) {
        tap(tag);
        final TimePickerDialog dialog = timePicker(screen);
        assertNotNull(dialog);
        assertTrue(screen.shows("How long before"));
        assertTrue(before + " in the dialog", (dialog.hourField().typed() + dialog.minuteField().typed()).contains(before));
        dialog.set(hours, minutes);
        dialog.ok();
        readTheScreen();
    }

    private static void waitUntilClosed(ActivityScenario<? extends Activity> scenario) {
        waitUntil("the screen to close", () -> scenario.getState() == Lifecycle.State.DESTROYED || isFinishing(scenario));
    }

    private static boolean isFinishing(ActivityScenario<? extends Activity> scenario) {
        final boolean[] is = {false};
        scenario.onActivity(activity -> is[0] = activity.isFinishing());
        return is[0];
    }

    private void readTheScreen() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getDoubleTapTimeout()));
        screen.settle();
    }

    private NotificationChannel channel() {
        final List<NotificationChannel> channels = phone.notificationManager().getNotificationChannels();
        return channels.isEmpty() ? null : channels.get(0);
    }

    private void assertNothingIsLeft() {
        assertNull(phone.alarm());
        assertNull(channel());
        assertFalse(phone.isListening());
    }
}
