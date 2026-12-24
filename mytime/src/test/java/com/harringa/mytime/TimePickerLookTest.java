package com.harringa.mytime;

import static com.harringa.mytime.ThemeTest.assertReadable;
import static com.harringa.mytime.testing.TimePickerDialogKt.openTimePicker;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;

import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.Themes;
import com.harringa.mytime.testing.TimePickerDialog;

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
