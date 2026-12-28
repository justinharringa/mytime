package com.harringa.mytime;

import static com.harringa.mytime.ThemeTest.assertReadable;
import static com.harringa.mytime.testing.TimePickerDialogKt.checkInTime;
import static com.harringa.mytime.testing.DaySheetOnScreenKt.openDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.openTimePicker;
import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.view.WindowManager;

import androidx.test.core.app.ActivityScenario;

import com.harringa.mytime.testing.DaySheetOnScreen;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.SystemInsets;
import com.harringa.mytime.testing.Themes;
import com.harringa.mytime.testing.TimePickerDialog;

import androidx.test.core.app.ApplicationProvider;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.CheckIn;
import com.harringa.mytime.ui.TestTags;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import static com.harringa.mytime.testing.Waits.waitUntil;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * How the time picker looks: all of it is on the screen, whatever the size of that, and can be
 * read by day and by night.
 *
 * <p>Drawn as on a device, like {@link ThemeTest}. With the library's own colours on API 28, the
 * first on which Compose's test library can look at a dialog, and the system's on API 36.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 36})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TimePickerLookTest {

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    // ---- All of it is on the screen ----

    // The dial does not get smaller with the screen: what has no room is cut off, or drawn over
    // something else. These are the smallest screens that it is shown on.
    @Test
    @Config(sdk = 36)
    public void theDialFitsUnderTheTimeOnTheSmallestScreenThatHasIt() {
        assertAllOfItShows("w304dp-h560dp-port-mdpi", 1f, true);
        assertAllOfItShows("w304dp-h560dp-port-mdpi", 2f, true);
    }

    @Test
    @Config(sdk = 36)
    public void theDialFitsBesideTheTimeOnTheLowestScreenThatHasIt() {
        assertAllOfItShows("w556dp-h300dp-land-mdpi", 1f, true);
        assertAllOfItShows("w556dp-h300dp-land-mdpi", 2f, true);
    }

    @Test
    @Config(sdk = 36)
    public void aScreenThatIsTooSmallForTheDialHasTheFields() {
        assertAllOfItShows("w303dp-h800dp-port-mdpi", 1f, false);
        assertAllOfItShows("w320dp-h480dp-port-mdpi", 2f, false);
        assertAllOfItShows("w555dp-h320dp-land-mdpi", 1f, false);
        assertAllOfItShows("w640dp-h299dp-land-mdpi", 2f, false);
    }

    @Test
    @Config(sdk = 36)
    public void phonesAndTabletsHaveTheDial() {
        assertAllOfItShows("w360dp-h640dp-port-mdpi", 1.3f, true);
        assertAllOfItShows("w800dp-h360dp-land-mdpi", 1.3f, true);
        assertAllOfItShows("w1280dp-h800dp-land-mdpi", 1f, true);
    }

    // The day is the title then, with a zone that has a long name
    @Test
    @Config(sdk = 36)
    public void theDialFitsForADayThatWasSpentElsewhere() {
        final CheckInContentProvider provider = CheckInContentProvider.getInstance(ApplicationProvider.getApplicationContext());
        final LocalDate day = LocalDate.now().minusDays(400);
        final Instant nine = day.atTime(9, 0).atZone(ZoneId.of("America/Phoenix")).toInstant();
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(nine, "America/Phoenix"))));
        for (String size : List.of("w304dp-h560dp-port-mdpi", "w556dp-h300dp-land-mdpi", PickerScreens.SMALL)) {
            for (float fontScale : new float[] {1f, 2f}) {
                RuntimeEnvironment.setQualifiers(size);
                RuntimeEnvironment.setFontScale(fontScale);
                // For a break it has the zone in place of the day: "Break starts, Mountain Standard Time"
                for (String button : List.of("Add a time", "Add a break")) {
                    try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                        waitUntil("the list", () -> screen.rowCount() > 0);
                        final DaySheetOnScreen sheet = openDay(screen, day.format(DateTimeFormatter.ofPattern("MM/dd/yy")));
                        sheet.tap(button);
                        final TimePickerDialog picker = timePicker(screen);
                        assertTrue(size, picker.showsTheDial());
                        for (Node part : picker.parts()) {
                            assertFalse(size + " at " + fontScale + ": " + part.contentDescription() + " at "
                                    + Arrays.toString(part.bounds()) + " is partly hidden", part.isPartlyHidden());
                        }
                        final Node title = picker.texts().stream()
                                .filter(text -> text.text().endsWith(", Mountain Standard Time")).findFirst().orElseThrow();
                        assertEquals(1, title.lines());
                        assertFalse(size + " at " + fontScale + ": the title is cut off", title.isCutOff());
                        for (Node number : picker.numbersOnTheDial()) {
                            assertFalse(size + " at " + fontScale + ": " + number.contentDescription() + " is on the title",
                                    ThemeTest.overlap(number.bounds(), title.bounds()));
                        }
                    }
                }
            }
        }
    }

    private void assertAllOfItShows(String size, float fontScale, boolean dial) {
        RuntimeEnvironment.setQualifiers(size);
        RuntimeEnvironment.setFontScale(fontScale);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final TimePickerDialog picker = openTimePicker(screen);

            assertEquals(size, dial, picker.showsTheDial());
            // Where only typing is possible, nothing offers the dial
            assertEquals(size, dial, picker.canSwitch());
            assertTrue(picker.parts().size() > 10);
            for (Node part : picker.parts()) {
                assertFalse(size + ": " + part.contentDescription() + " at " + Arrays.toString(part.bounds())
                        + " is partly hidden", part.isPartlyHidden());
            }
            for (Node text : picker.texts()) {
                assertEquals(size + ": " + text.text(), 1, text.lines());
            }
            if (dial) {
                final List<Node> numbers = picker.numbersOnTheDial();
                assertEquals(12, numbers.size());
                for (Node text : picker.texts()) {
                    for (Node number : numbers) {
                        assertFalse(size + ": " + number.contentDescription() + " is on " + text.text(),
                                ThemeTest.overlap(number.bounds(), text.bounds()));
                    }
                }
            }
        }
    }

    // ---- With the keyboard over it ----

    // The keyboard opens with the fields, and takes more than half of a phone that is held
    // sideways. The field that is typed in and OK are both above it.
    @Test
    public void theFieldAndOkAreAboveTheKeyboardOnAPhoneOnItsSide() {
        for (String size : List.of("w800dp-h360dp-land-mdpi", "w640dp-h360dp-land-mdpi", "w569dp-h320dp-land-mdpi")) {
            RuntimeEnvironment.setQualifiers(size);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                final TimePickerDialog picker = openTheFields();
                final int keyboard = size.contains("h320dp") ? 176 : 200;

                final int height = SystemInsets.give(picker.window(), 24, 0, 0, keyboard);
                screen.settle();

                assertAbove(size, picker.hourField(), 24, height - keyboard);
                assertAbove(size, picker.okButton(), 24, height - keyboard);
                picker.typeHour("07");
                picker.typeMinute("45");
                assertAbove(size, picker.minuteField(), 24, height - keyboard);
                assertAbove(size, picker.okButton(), 24, height - keyboard);
                picker.ok();
                assertFalse(picker.isShowing());
                assertEquals(45, checkInTime(screen).getMinute());
            }
        }
    }

    // Upright there is room for all of it above the keyboard, and for Cancel and the way back to
    // the dial too
    @Test
    public void allOfItIsAboveTheKeyboardOnAPhoneThatIsUpright() {
        for (String size : List.of("w411dp-h891dp-port-mdpi", "w360dp-h640dp-port-mdpi")) {
            RuntimeEnvironment.setQualifiers(size);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                final TimePickerDialog picker = openTheFields();

                final int height = SystemInsets.give(picker.window(), 24, 48, 0, 300);
                screen.settle();

                for (Node button : picker.buttons()) {
                    assertAbove(size, button, 24, height - 300);
                }
                assertTrue(picker.canSwitch());
            }
        }
    }

    // A split screen or large text may leave no room for all of it at once. It scrolls then, and
    // nothing in it is out of reach.
    @Test
    public void whatHasNoRoomAboveTheKeyboardIsScrolledTo() {
        RuntimeEnvironment.setQualifiers("w320dp-h420dp-port-mdpi");
        RuntimeEnvironment.setFontScale(2f);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTheFields();
            final int height = SystemInsets.give(picker.window(), 24, 48, 0, 250);
            screen.settle();
            assertAbove("the field", picker.hourField(), 24, height - 250);

            for (Node button : List.of(picker.cancelButton(), picker.okButton())) {
                button.scrollIntoView();
                assertAbove(button.text(), button, 24, height - 250);
            }
            picker.ok();
            assertFalse(picker.isShowing());
        }
    }

    // It ends above the navigation bar, and goes back to the middle when the keyboard goes
    @Test
    public void thePickerIsWhereItWasWhenTheKeyboardIsGone() {
        RuntimeEnvironment.setQualifiers("w800dp-h360dp-land-mdpi");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTheFields();
            SystemInsets.give(picker.window(), 24, 48, 0, 0);
            screen.settle();
            final int[] before = picker.okButton().bounds();

            SystemInsets.give(picker.window(), 24, 48, 0, 200);
            screen.settle();
            assertTrue(picker.okButton().bounds()[3] < before[3]);
            SystemInsets.give(picker.window(), 24, 48, 0, 0);
            screen.settle();

            assertArrayEquals(before, picker.okButton().bounds());
        }
    }

    // Before Android 11 a window is only told of the keyboard if it asks to be resized for it
    @Test
    @Config(sdk = 28)
    public void thePickerAsksToBeToldOfTheKeyboard() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                    openTheFields().window().getAttributes().softInputMode
                            & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
        }
    }

    private ActivityScenario<MyTimeMainActivity> launch() {
        return ActivityScenario.launch(MyTimeMainActivity.class);
    }

    private TimePickerDialog openTheFields() {
        final TimePickerDialog picker = openTimePicker(screen);
        if (picker.showsTheDial()) {
            picker.switchToTyping();
        }
        return picker;
    }

    private static void assertAbove(String what, Node node, int top, int bottom) {
        final int[] bounds = node.bounds();
        assertFalse(what + ": " + Arrays.toString(bounds) + " is partly hidden", node.isPartlyHidden());
        assertTrue(what + ": " + Arrays.toString(bounds) + " is not between " + top + " and " + bottom,
                bounds[1] >= top && bounds[3] <= bottom);
    }

    // ---- And can be read ----

    @Test
    @Config(qualifiers = PickerScreens.PHONE)
    public void theDialCanBeRead() {
        assertTheDialCanBeRead();
    }

    @Test
    @Config(qualifiers = PickerScreens.PHONE_BY_NIGHT)
    public void theDialCanBeReadByNight() {
        assertTheDialCanBeRead();
    }

    private void assertTheDialCanBeRead() {
        final Map<String, Integer> theme = Themes.ofTheApp(screen).getRoles();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final TimePickerDialog picker = openTimePicker(screen);
            assertTrue(picker.showsTheDial());
            assertTextsCanBeRead(picker);

            // TalkBack is told what the numbers are, and has no text of them: what is drawn is
            // all there is to look at. One is under the hand of the dial.
            picker.set(6, 30);
            picker.switchToTheDial();
            picker.toTheHours();
            assertNumbersCanBeRead(picker, theme, "6 o'clock");
            picker.tapOnTheDial("6 o'clock");
            assertNumbersCanBeRead(picker, theme, "30 minutes");
        }
    }

    private static void assertNumbersCanBeRead(TimePickerDialog picker, Map<String, Integer> theme, String set) {
        final List<Node> numbers = picker.numbersOnTheDial();
        assertEquals(12, numbers.size());
        assertEquals(1, numbers.stream().filter(number -> number.contentDescription().equals(set)).count());
        for (Node number : numbers) {
            final String what = number.contentDescription();
            final int digits = theme.get(what.equals(set) ? "onPrimary" : "onSurface");
            assertEquals(what, theme.get(what.equals(set) ? "primary" : "surfaceContainerHighest").intValue(),
                    number.backgroundColor());
            assertTrue(what, number.hasPixelOf(digits));
            assertReadable(what, digits, number.backgroundColor());
        }
    }

    @Test
    @Config(qualifiers = PickerScreens.PHONE)
    public void theFieldsCanBeRead() {
        assertTheFieldsCanBeRead();
    }

    @Test
    @Config(qualifiers = PickerScreens.PHONE_BY_NIGHT)
    public void theFieldsCanBeReadByNight() {
        assertTheFieldsCanBeRead();
    }

    private void assertTheFieldsCanBeRead() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.switchToTyping();
            assertFalse(picker.showsTheDial());
            assertTextsCanBeRead(picker);
            // Also what says that there is no such hour
            picker.typeHour("19");
            assertFalse(picker.okButton().isEnabled());
            for (Node text : picker.texts()) {
                // OK is greyed out, which is not to be read
                if (!text.text().equals("OK")) {
                    assertReadable(text.text(), text.textColor(), text.backgroundColor());
                }
            }
        }
    }

    private void assertTextsCanBeRead(TimePickerDialog picker) {
        final List<Node> texts = picker.texts();
        assertTrue("texts: " + texts.size(), texts.size() >= 7);
        for (Node text : texts) {
            assertReadable(text.text(), text.textColor(), text.backgroundColor());
        }
    }

    // Material's picker, not the framework's in the window's theme: it is in the app's colours
    @Test
    @Config(qualifiers = PickerScreens.PHONE)
    public void thePickerIsInTheThemesColours() {
        final Map<String, Integer> theme = Themes.ofTheApp(screen).getRoles();
        assertNotEquals(theme.get("surfaceContainerHigh"), theme.get("surface"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final TimePickerDialog picker = openTimePicker(screen);

            assertEquals((int) theme.get("surfaceContainerHigh"), picker.cancelButton().backgroundColor());
            assertEquals((int) theme.get("primary"), picker.cancelButton().texts().get(0).textColor());
        }
    }
}
