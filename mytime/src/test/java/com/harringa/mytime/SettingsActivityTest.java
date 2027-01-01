package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewConfiguration;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.SystemInsets;
import com.harringa.mytime.testing.TimePickerDialog;
import com.harringa.mytime.ui.TestTags;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** The Settings screen, and what the main screen makes of it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SettingsActivityTest {

    private static final LocalDate DAY = LocalDate.of(2026, 1, 5);

    private final Application application = ApplicationProvider.getApplicationContext();

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    @Test
    public void theTargetIsEightHoursUntilTheUserSetsAnother() {
        assertEquals(Duration.ofHours(8), new Preferences(application).targetOf(TimeList.FIRST));
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            assertEquals("Settings", screen.tagged(TestTags.SCREEN_TITLE).text());
            scenario.onActivity(activity -> assertEquals("Settings", activity.getTitle().toString()));
            assertEquals("8 hours", shownTarget());
        }
    }

    @Test
    public void aTargetIsSetToTheMinuteAndSaved() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            final TimePickerDialog dialog = openTheTarget();
            // Two fields, in hours of a length of time: no dial, and no AM or PM
            assertFalse(dialog.showsTheDial());
            assertFalse(dialog.canSwitch());
            assertFalse(dialog.has12Hours());
            assertEquals("08", dialog.hourField().typed());

            dialog.set(7, 36);
            dialog.ok();

            assertFalse(dialog.isShowing());
            assertEquals("7 hours 36 minutes", shownTarget());
            assertEquals(Duration.ofMinutes(7 * 60 + 36), new Preferences(application).targetOf(TimeList.FIRST));
        }
        // Also the next time, where the dialog starts from it
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            assertEquals("7 hours 36 minutes", shownTarget());
            final TimePickerDialog dialog = openTheTarget();
            assertEquals("07", dialog.hourField().typed());
        }
    }

    @Test
    public void cancelAndBackChangeNothing() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            TimePickerDialog dialog = openTheTarget();
            dialog.set(6, 0);
            dialog.cancel();
            assertFalse(dialog.isShowing());
            assertEquals("8 hours", shownTarget());

            dialog = openTheTarget();
            // Nor does it start from what was typed before Cancel
            assertEquals("08", dialog.hourField().typed());
            dialog.set(6, 0);
            dialog.back();
            assertFalse(dialog.isShowing());
            assertEquals("8 hours", shownTarget());
            assertEquals(Duration.ofHours(8), new Preferences(application).targetOf(TimeList.FIRST));
        }
    }

    // While "75" is typed, the state still has the last minute there was
    @Test
    public void whatIsNoLengthOfTimeCannotBeSet() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            final TimePickerDialog dialog = openTheTarget();
            dialog.typeMinute("75");
            assertFalse(dialog.okButton().isEnabled());
            dialog.typeMinute("45");
            assertTrue(dialog.okButton().isEnabled());
            dialog.ok();
            assertEquals("8 hours 45 minutes", shownTarget());
        }
    }

    @Test
    public void whatIsTypedStaysThroughARotation() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            openTheTarget().set(7, 30);

            scenario.recreate();
            readTheDialog();

            final TimePickerDialog dialog = timePicker(screen);
            assertNotNull(dialog);
            // Still in the minutes: the next digit does not go to the hours
            assertTrue(dialog.minuteField().hasFocus());
            assertEquals("30", dialog.minuteField().typed());
            // One digit: after two, Material goes on to the minutes
            dialog.typeHour("6");
            scenario.recreate();
            readTheDialog();
            assertTrue(timePicker(screen).hourField().hasFocus());
            assertEquals("6", timePicker(screen).hourField().typed());
            timePicker(screen).ok();
            assertEquals("6 hours 30 minutes", shownTarget());
        }
    }

    // OK would save the length from before, and not the one that is shown
    @Test
    public void whatIsNoLengthOfTimeCannotBeSetAfterARotationEither() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            openTheTarget().typeMinute("75");
            scenario.recreate();
            readTheDialog();
            assertFalse(timePicker(screen).okButton().isEnabled());

            timePicker(screen).set(7, 45);
            scenario.recreate();
            readTheDialog();
            timePicker(screen).ok();
            assertEquals("7 hours 45 minutes", shownTarget());

            openTheTarget().typeHour("36");
            scenario.recreate();
            readTheDialog();
            assertFalse(timePicker(screen).okButton().isEnabled());
        }
    }

    @Test
    public void aTapBesideTheDialogDoesNotThrowAwayWhatIsTyped() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            assertFalse(openTheTarget().goesOnATapBeside());
        }
    }

    @Test
    @Config(sdk = 36, qualifiers = "w360dp-h640dp-mdpi")
    public void theDialogStaysAboveTheKeyboard() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            final TimePickerDialog dialog = openTheTarget();
            assertTrue(dialog.okButton().bounds()[3] > 640 - 300);
            SystemInsets.give(dialog.window(), 24, 48, 0, 300);
            readTheDialog();
            assertTrue(dialog.okButton().bounds()[3] <= 640 - 300);
            assertTrue(dialog.minuteField().bounds()[1] >= 24);
        }
    }

    // The buttons of the dialog are over the setting, or it is under the finger that opened it
    @Test
    public void aSecondTapNeitherAnswersTheDialogNorOpensItAgain() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            readTheDialog();
            final long second = SystemClock.uptimeMillis() + ViewConfiguration.getDoubleTapTimeout() / 2;
            setting().click();
            final TimePickerDialog dialog = timePicker(screen);
            dialog.okButton().getsATapMadeAt(second, second);
            assertTrue(dialog.isShowing());

            readTheDialog();
            final long another = SystemClock.uptimeMillis() + ViewConfiguration.getDoubleTapTimeout() / 2;
            dialog.okButton().click();
            assertFalse(dialog.isShowing());
            setting().getsATapMadeAt(another, another);
            assertNull(timePicker(screen));

            readTheDialog();
            setting().click();
            assertNotNull(timePicker(screen));
        }
    }

    // One thing to stop at, with all it says, and what a double tap does
    @Test
    public void talkBackReadsTheSettingAsOne() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            final Node setting = setting();
            assertTrue(setting.isReadAsOne());
            final AccessibilityNodeInfoCompat forTalkBack = setting.forTalkBack();
            assertTrue(forTalkBack.isClickable());
            CharSequence click = null;
            for (AccessibilityNodeInfoCompat.AccessibilityActionCompat action : forTalkBack.getActionList()) {
                if (action.getId() == AccessibilityNodeInfoCompat.ACTION_CLICK) {
                    click = action.getLabel();
                }
            }
            assertEquals("change", String.valueOf(click));
            final List<String> texts = new ArrayList<>();
            for (Node text : setting.texts()) {
                assertNull(text.contentDescription());
                texts.add(text.text());
            }
            assertEquals(
                    List.of(
                            "Daily target",
                            "8 hours",
                            "A day's total is green with a check mark once it gets there. A day that has ended below it is red."),
                    texts);
        }
    }

    @Test
    public void aKeyboardGetsToTheSettingAndSetsIt() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            final Node setting = setting();
            setting.press("Tab");
            assertTrue(setting.hasFocus());
            setting.press("Enter");
            assertNotNull(timePicker(screen));
        }
    }

    @Test
    public void leftHandedIsOffUntilTheUserSwitchesItOnAndIsSaved() {
        assertFalse(new Preferences(application).getLeftHanded());
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            assertFalse(leftHanded().forTalkBack().isChecked());
            readTheDialog();
            // Its text, not only the switch at the end of the row
            leftHanded().texts().get(0).click();
            assertTrue(leftHanded().forTalkBack().isChecked());
            assertTrue(new Preferences(application).getLeftHanded());
            // The other setting is as it was
            assertEquals("8 hours", shownTarget());
        }
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            assertTrue(leftHanded().forTalkBack().isChecked());
            readTheDialog();
            leftHanded().click();
            assertFalse(leftHanded().forTalkBack().isChecked());
            assertFalse(new Preferences(application).getLeftHanded());
        }
    }

    // One thing to stop at, a switch, with what it is for
    @Test
    public void talkBackReadsTheSwitchWithItsText() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            assertTrue(leftHanded().isReadAsOne());
            final AccessibilityNodeInfoCompat forTalkBack = leftHanded().forTalkBack();
            assertTrue(forTalkBack.isCheckable());
            assertTrue(forTalkBack.isClickable());
            assertEquals("Off", String.valueOf(forTalkBack.getStateDescription()));
            assertTrue(leftHanded().insideForTalkBack().stream()
                    .anyMatch(inside -> "Switch".contentEquals(String.valueOf(inside.getRoleDescription()))));
            final List<String> texts = new ArrayList<>();
            for (Node text : leftHanded().texts()) {
                texts.add(text.text());
            }
            assertEquals(List.of("Left-handed", "Puts the minute buttons, Save and Undo closer to your left thumb."), texts);
        }
    }

    @Test
    public void aKeyboardGetsToTheSwitchAndSwitchesIt() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            waitUntil("the lists", () -> !screen.allTagged(TestTags.REMINDER).isEmpty());
            setting().press("Tab");
            setting().press("Tab");
            assertTrue(screen.tagged(TestTags.REMINDER).hasFocus());
            setting().press("Tab");
            assertTrue(leftHanded().hasFocus());
            leftHanded().press("Enter");
            assertTrue(new Preferences(application).getLeftHanded());
        }
    }

    // The dialog can have been over the switch
    @Test
    public void aSecondTapOnOkDoesNotSwitch() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            final TimePickerDialog dialog = openTheTarget();
            final long second = SystemClock.uptimeMillis() + ViewConfiguration.getDoubleTapTimeout() / 2;
            dialog.okButton().click();
            leftHanded().getsATapMadeAt(second, second);
            assertFalse(new Preferences(application).getLeftHanded());
        }
    }

    // This opens where "Settings" was in the menu, and nothing asks before it is switched
    @Test
    public void aSecondTapOnTheMenuDoesNotSwitch() {
        final long second = SystemClock.uptimeMillis() + ViewConfiguration.getDoubleTapTimeout() / 2;
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            leftHanded().getsATapMadeAt(second, second);
            assertFalse(new Preferences(application).getLeftHanded());
            setting().getsATapMadeAt(second, second);
            assertNull(timePicker(screen));

            readTheDialog();
            leftHanded().click();
            assertTrue(new Preferences(application).getLeftHanded());
        }
    }

    // On its side with the keyboard up, there is no room for buttons under the fields
    @Test
    @Config(qualifiers = "w740dp-h360dp-land")
    public void theButtonsAreBesideTheFieldsOnALowScreen() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            final TimePickerDialog dialog = openTheTarget();
            assertTrue(dialog.okButton().bounds()[0] >= dialog.minuteField().bounds()[2]);
            assertTrue(dialog.okButton().bounds()[1] < dialog.minuteField().bounds()[3]);
        }
    }

    @Test
    public void upGoesBackWithoutRestartingTheMainScreen() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            screen.icon("Navigate up").click();

            scenario.onActivity(activity -> assertTrue(activity.isFinishing()));
            assertNull(shadowOf(application).getNextStartedActivity());
        }
    }

    // The user sets it and goes back: the list is as they left it, but for its colours
    @Test
    public void theListGoesByTheNewTargetWhenTheUserIsBack() {
        final CheckInContentProvider provider = CheckInContentProvider.getInstance(application);
        assertTrue(CheckIns.save(provider, DAY.atTime(9, 0)));
        assertTrue(CheckIns.save(provider, DAY.atTime(16, 30)));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the list", () -> screen.rowCount() == 1);
            assertEquals(0, screen.allTagged(TestTags.TARGET_REACHED).size());
            screen.button("+1 min").click();

            scenario.moveToState(Lifecycle.State.STARTED);
            new Preferences(application).setTarget(TimeList.FIRST, Duration.ofMinutes(7 * 60 + 30));
            scenario.moveToState(Lifecycle.State.RESUMED);

            waitUntil("the check mark", () -> screen.allTagged(TestTags.TARGET_REACHED).size() == 1);
            assertFalse(screen.button("Now").isSelected());

            // And a minute more is a minute too much
            scenario.moveToState(Lifecycle.State.STARTED);
            new Preferences(application).setTarget(TimeList.FIRST, Duration.ofMinutes(7 * 60 + 31));
            scenario.moveToState(Lifecycle.State.RESUMED);
            waitUntil("no check mark", () -> screen.allTagged(TestTags.TARGET_REACHED).isEmpty());
        }
    }

    // The user switches it on and goes back, and what they had picked is still picked
    @Test
    @Config(qualifiers = "w411dp-h891dp")
    public void checkInIsOnTheSideThatTheUserHasSet() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            screen.button("+1 min").click();
            assertTrue(screen.button("−1 min").bounds()[0] > screen.tagged(TestTags.TIME_BUTTON).bounds()[0]);

            scenario.moveToState(Lifecycle.State.STARTED);
            new Preferences(application).setLeftHanded(true);
            scenario.moveToState(Lifecycle.State.RESUMED);
            screen.settle();

            // In line with the list, as the day was
            assertEquals(screen.checkInButton().bounds()[0], screen.button("−1 min").bounds()[0], 1);
            assertTrue(screen.tagged(TestTags.DAY_BUTTON).bounds()[0] >= screen.button("+1 min").bounds()[2]);
            assertFalse(screen.button("Now").isSelected());

            screen.checkInButton().click();
            waitUntil("the check-in", () -> screen.rowCount() == 1);
        }
    }

    @Test
    public void theMenuOpensIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            screen.chooseFromMenu("Settings");

            assertEquals(SettingsActivity.class.getName(),
                    shadowOf(application).getNextStartedActivity().getComponent().getClassName());
            assertNull(shadowOf(application).getNextStartedActivity());
        }
    }

    private Node setting() {
        return screen.tagged(TestTags.DAILY_TARGET);
    }

    private Node leftHanded() {
        return screen.tagged(TestTags.LEFT_HANDED);
    }

    private String shownTarget() {
        return screen.tagged(TestTags.SETTING_VALUE).text();
    }

    private TimePickerDialog openTheTarget() {
        readTheDialog();
        setting().click();
        readTheDialog();
        final TimePickerDialog dialog = timePicker(screen);
        assertNotNull(dialog);
        return dialog;
    }

    // As long as someone takes who reads what has opened, or closed, before the next tap
    private static void readTheDialog() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getDoubleTapTimeout()));
    }
}
