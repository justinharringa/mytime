package com.harringa.mytime;

import static com.harringa.mytime.MyTimeMainActivityTransferTest.waitForMessage;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.NumberPicker;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.Message;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.ThemeColors;
import com.harringa.mytime.testing.Themes;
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
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The Material 3 theme, by day and by night ({@code qualifiers = "night"}), with the library's
 * own colours (API 26) and with the system's (API 36, where Android has a palette to give): the
 * screens follow the setting, every text on them can be read, and the colours with a meaning
 * are the theme's.
 *
 * <p>With Robolectric's native graphics, which draw the screens as a device does: what a text
 * is read on is the colour that is drawn behind it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ThemeTest {

    /** WCAG AA for text */
    private static final double READABLE = 4.5;

    private static final List<Path> LAUNCHER_ICON = List.of(
            Paths.get("src/main/res/drawable/ic_launcher_background.xml"),
            Paths.get("src/main/res/drawable/ic_launcher_foreground.xml"));

    private static final LocalDate PAST_DAY = LocalDate.of(2026, 1, 5);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    private final Application application = ApplicationProvider.getApplicationContext();

    // Three days, newest first in the list: a missing check-in, under 8 hours, and 8 hours
    @Before
    public void saveADayOfEachKind() {
        CheckInContentProvider provider = CheckInContentProvider.getInstance(application);
        assertTrue(provider.saveCheckIn(PAST_DAY.atTime(9, 0)));
        assertTrue(provider.saveCheckIn(PAST_DAY.atTime(17, 30)));
        assertTrue(provider.saveCheckIn(PAST_DAY.plusDays(1).atTime(9, 0)));
        assertTrue(provider.saveCheckIn(PAST_DAY.plusDays(1).atTime(12, 15)));
        assertTrue(provider.saveCheckIn(PAST_DAY.plusDays(2).atTime(9, 0)));
    }

    // ---- The screens follow the system setting ----

    @Test
    public void mainScreenIsLightByDay() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            for (int background : backgroundsOfTheMainScreen()) {
                assertTrue(String.format("#%08X", background), isLight(background));
            }
        }
    }

    @Test
    @Config(qualifiers = "night")
    public void mainScreenIsDarkByNight() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            for (int background : backgroundsOfTheMainScreen()) {
                assertTrue(String.format("#%08X", background), isDark(background));
            }
        }
    }

    // The bar at the top, the list, a row, and the window that shows before the first frame
    // and behind the time picker
    private List<Integer> backgroundsOfTheMainScreen() {
        final List<Integer> backgrounds = new ArrayList<>();
        backgrounds.add(screen.tagged(TestTags.SCREEN_TITLE).backgroundColor());
        backgrounds.add(screen.tagged(TestTags.CHECK_IN_LIST).backgroundColor());
        backgrounds.add(screen.allTagged(TestTags.DAY).get(0).backgroundColor());
        return backgrounds;
    }

    @Test
    public void aboutScreenIsLightByDay() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            assertTrue(isLight(screen.tagged(TestTags.SCREEN_TITLE).backgroundColor()));
            assertTrue(isLight(screen.tagged(TestTags.ABOUT_CONTENT).backgroundColor()));
        }
    }

    @Test
    @Config(qualifiers = "night")
    public void aboutScreenIsDarkByNight() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            assertTrue(isDark(screen.tagged(TestTags.SCREEN_TITLE).backgroundColor()));
            assertTrue(isDark(screen.tagged(TestTags.ABOUT_CONTENT).backgroundColor()));
        }
    }

    // What shows before the first frame is drawn, and where the keyboard pushes the screen up
    @Test
    public void theWindowBehindTheScreensIsLightByDay() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            main.onActivity(activity -> assertTrue(isLight(windowBackgroundOf(activity))));
        }
        try (ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
            about.onActivity(activity -> assertTrue(isLight(windowBackgroundOf(activity))));
        }
    }

    @Test
    @Config(qualifiers = "night")
    public void theWindowBehindTheScreensIsDarkByNight() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            main.onActivity(activity -> assertTrue(isDark(windowBackgroundOf(activity))));
        }
        try (ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
            about.onActivity(activity -> assertTrue(isDark(windowBackgroundOf(activity))));
        }
    }

    // The system bars are see-through, so their icons must suit the screen behind them
    @Test
    public void systemBarIconsAreDarkByDay() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            main.onActivity(activity -> assertTrue(hasDarkSystemBarIcons(activity)));
        }
        try (ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
            about.onActivity(activity -> assertTrue(hasDarkSystemBarIcons(activity)));
        }
    }

    @Test
    @Config(qualifiers = "night")
    public void systemBarIconsAreLightByNight() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            main.onActivity(activity -> assertFalse(hasDarkSystemBarIcons(activity)));
        }
        try (ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
            about.onActivity(activity -> assertFalse(hasDarkSystemBarIcons(activity)));
        }
    }

    // ---- Where the colours come from ----

    // Android 12+ has a palette made from the user's wallpaper
    @Test
    @Config(sdk = 36)
    public void coloursAreTheSystemsWhereItHasAPalette() {
        final Map<String, Integer> theme = Themes.ofTheApp(screen).getRoles();

        assertEquals(Themes.systemsLight(application), theme);
        assertNotEquals(Themes.librarysLight(), theme);
        // One of them, as the system names it
        assertEquals(application.getColor(android.R.color.system_primary_light), (int) theme.get("primary"));
        assertShowsOnBothScreens(theme);
    }

    @Test
    @Config(sdk = 36, qualifiers = "night")
    public void coloursAreTheSystemsWhereItHasAPaletteByNight() {
        final Map<String, Integer> theme = Themes.ofTheApp(screen).getRoles();

        assertEquals(Themes.systemsDark(application), theme);
        assertNotEquals(Themes.librarysDark(), theme);
        assertEquals(application.getColor(android.R.color.system_primary_dark), (int) theme.get("primary"));
        assertShowsOnBothScreens(theme);
    }

    // Below Android 12: the Material library's own scheme
    @Test
    @Config(sdk = 26)
    public void coloursAreTheLibrarysWhereTheSystemHasNoPalette() {
        final Map<String, Integer> theme = Themes.ofTheApp(screen).getRoles();

        assertEquals(Themes.librarysLight(), theme);
        assertShowsOnBothScreens(theme);
    }

    @Test
    @Config(sdk = 26, qualifiers = "night")
    public void coloursAreTheLibrarysWhereTheSystemHasNoPaletteByNight() {
        final Map<String, Integer> theme = Themes.ofTheApp(screen).getRoles();

        assertEquals(Themes.librarysDark(), theme);
        assertNotEquals(Themes.librarysLight(), theme);
        assertShowsOnBothScreens(theme);
    }

    // Both screens are in the theme: the bar at the top and the texts have its colours
    private void assertShowsOnBothScreens(Map<String, Integer> theme) {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final Node title = screen.tagged(TestTags.SCREEN_TITLE);
            assertEquals((int) theme.get("onSurface"), title.textColor());
            assertEquals((int) theme.get("surface"), title.backgroundColor());
            assertEquals((int) theme.get("primary"), screen.button("Check In").backgroundColor());
        }
        try (ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
            final Node title = screen.tagged(TestTags.SCREEN_TITLE);
            assertEquals((int) theme.get("onSurface"), title.textColor());
            assertEquals((int) theme.get("surface"), title.backgroundColor());
            assertEquals((int) theme.get("primary"), screen.tagged(TestTags.ABOUT_SOURCE_LINK).link().getColor());
        }
    }

    // ---- The colours with a meaning ----

    @Test
    public void totalsHaveTheThemesDayColours() {
        assertTotalsHaveTheThemesColours();
    }

    @Test
    @Config(qualifiers = "night")
    public void totalsHaveTheThemesNightColours() {
        assertTotalsHaveTheThemesColours();
    }

    private void assertTotalsHaveTheThemesColours() {
        final ThemeColors theme = Themes.ofTheApp(screen);
        assertNotEquals(theme.getTotalBelowTarget(), theme.getTotalReachedTarget());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final List<Node> totals = screen.allTagged(TestTags.DAY_TOTAL);
            assertEquals("Missing Check In", totals.get(0).text());
            assertEquals("03h 15m", totals.get(1).text());
            assertEquals("08h 30m", totals.get(2).text());

            assertEquals(theme.getTotalBelowTarget(), totals.get(0).textColor());
            assertEquals(theme.getTotalBelowTarget(), totals.get(1).textColor());
            assertEquals(theme.getTotalReachedTarget(), totals.get(2).textColor());
            for (Node total : totals) {
                // Drawn in it, and WCAG AA on what is drawn behind it
                assertTrue(total.text(), total.hasPixelOf(total.textColor()));
                assertReadable(total.text(), total.textColor(), total.backgroundColor());
            }
        }
    }

    // The day's colours are not the night's: each pair is made for its own background
    @Test
    @Config(qualifiers = "night")
    public void theNightColoursOfTheTotalsWouldNotDoByDay() {
        final ThemeColors night = Themes.ofTheApp(screen);

        assertTrue(ColorUtils.calculateContrast(night.getTotalBelowTarget(), Color.WHITE) < READABLE);
        assertTrue(ColorUtils.calculateContrast(night.getTotalReachedTarget(), Color.WHITE) < READABLE);
    }

    // On Android 12+ the background is made from the user's wallpaper. Whatever its hue, it
    // has a set lightness: tone 98 by day and tone 6 by night for a screen, and tones 87 to 100
    // and 4 to 24 for anything a row could ever sit on. The two colours hold on all of them.
    @Test
    public void totalsCanBeReadOnAnyWallpapersColours() {
        assertTotalsCanBeReadOnTones(87, 100);
    }

    @Test
    @Config(qualifiers = "night")
    public void totalsCanBeReadOnAnyWallpapersColoursByNight() {
        assertTotalsCanBeReadOnTones(4, 24);
    }

    private void assertTotalsCanBeReadOnTones(int darkest, int lightest) {
        final ThemeColors theme = Themes.ofTheApp(screen);
        // Where the rows are now is in the range
        final double tone = toneOf(theme.getRoles().get("background"));
        assertTrue("tone " + tone, darkest <= tone && tone <= lightest);
        for (int grey = darkest; grey <= lightest; grey++) {
            int background = ColorUtils.LABToColor(grey, 0, 0);
            assertReadable("below 8 hours, tone " + grey, theme.getTotalBelowTarget(), background);
            assertReadable("8 hours or more, tone " + grey, theme.getTotalReachedTarget(), background);
        }
    }

    // Colour is not the only sign: red and green are the two that are hardest to tell apart
    @Test
    public void checkMarkIsShownOnlyBesideATotalOfEightHoursOrMore() {
        assertCheckMarkIsShownOnlyBesideATotalOfEightHoursOrMore();
    }

    @Test
    @Config(qualifiers = "night")
    public void checkMarkIsShownOnlyBesideATotalOfEightHoursOrMoreByNight() {
        assertCheckMarkIsShownOnlyBesideATotalOfEightHoursOrMore();
    }

    private void assertCheckMarkIsShownOnlyBesideATotalOfEightHoursOrMore() {
        final ThemeColors theme = Themes.ofTheApp(screen);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final List<Node> rows = screen.allTagged(TestTags.DAY);
            assertEquals(0, rows.get(0).tagged(TestTags.TARGET_REACHED).size());
            assertEquals(0, rows.get(1).tagged(TestTags.TARGET_REACHED).size());
            assertEquals(1, rows.get(2).tagged(TestTags.TARGET_REACHED).size());

            // Beside the total, as tall as a letter or more, and drawn in the total's colour
            final Node mark = rows.get(2).tagged(TestTags.TARGET_REACHED).get(0);
            final int[] markAt = mark.bounds();
            final int[] totalAt = rows.get(2).tagged(TestTags.DAY_TOTAL).get(0).bounds();
            assertTrue(markAt[0] >= totalAt[2] && markAt[0] - totalAt[2] <= 8 * density());
            assertTrue(markAt[1] >= totalAt[1] && markAt[3] <= totalAt[3]);
            assertTrue(markAt[3] - markAt[1] >= 16 * density() && markAt[2] - markAt[0] >= 16 * density());
            assertTrue(mark.hasPixelOf(theme.getTotalReachedTarget()));
            assertFalse(mark.hasPixelOf(theme.getTotalBelowTarget()));
            // The totals still line up
            assertEquals(totalAt[2], rows.get(1).tagged(TestTags.DAY_TOTAL).get(0).bounds()[2]);
        }
    }

    // ---- Every text can be read ----

    @Test
    public void everyTextOnTheMainScreenCanBeRead() {
        assertEveryTextOnTheMainScreenCanBeRead();
    }

    @Test
    @Config(qualifiers = "night")
    public void everyTextOnTheMainScreenCanBeReadByNight() {
        assertEveryTextOnTheMainScreenCanBeRead();
    }

    private void assertEveryTextOnTheMainScreenCanBeRead() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            // The title in the bar at the top, three texts in each row, and the button's label
            final List<Node> texts = screen.texts();
            assertEquals(11, texts.size());
            for (Node text : texts) {
                assertReadable(text.text(), text.textColor(), text.backgroundColor());
            }

            // The time picker is a view, in the window's own theme, on the screen's background
            final int background = screen.tagged(TestTags.CHECK_IN_LIST).backgroundColor();
            scenario.onActivity(activity -> {
                final List<TextView> numbers = textViewsIn(activity.findViewById(R.id.timePicker));
                assertTrue("texts in the time picker: " + numbers.size(), numbers.size() >= 2);
                for (TextView number : numbers) {
                    // Android's own text colours are black or white that is partly see-through
                    assertReadable(
                            "time picker",
                            ColorUtils.compositeColors(number.getCurrentTextColor(), background),
                            background);
                }
            });

            // The menu, which opens on a surface of its own
            final List<Node> menu = screen.openMenu();
            assertEquals(3, menu.size());
            for (Node item : menu) {
                final Node label = item.texts().get(0);
                assertReadable(label.text(), label.textColor(), label.backgroundColor());
            }
        }
    }

    @Test
    public void everyTextOnTheAboutScreenCanBeRead() {
        assertEveryTextOnTheAboutScreenCanBeRead();
    }

    @Test
    @Config(qualifiers = "night")
    public void everyTextOnTheAboutScreenCanBeReadByNight() {
        assertEveryTextOnTheAboutScreenCanBeRead();
    }

    private void assertEveryTextOnTheAboutScreenCanBeRead() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final Node title = screen.tagged(TestTags.SCREEN_TITLE);
            assertReadable(title.text(), title.textColor(), title.backgroundColor());
            final int background = screen.tagged(TestTags.ABOUT_CONTENT).backgroundColor();
            final List<Node> texts = screen.tagged(TestTags.ABOUT_CONTENT).texts();
            assertTrue("texts: " + texts.size(), texts.size() > 60);
            for (Node text : texts) {
                assertReadable(text.text(), text.textColor(), background);
            }
            // The link is drawn in the link colour, not the text colour
            final Node link = screen.tagged(TestTags.ABOUT_SOURCE_LINK);
            assertNotEquals(link.textColor(), link.link().getColor());
            assertTrue(link.hasPixelOf(link.link().getColor()));
            assertEquals(background, link.backgroundColor());
            assertReadable("the link", link.link().getColor(), background);
        }
    }

    // The messages about an export, an import or a check-in that was not saved
    @Test
    public void messageCanBeRead() {
        assertMessageCanBeRead();
    }

    @Test
    @Config(qualifiers = "night")
    public void messageCanBeReadByNight() {
        assertMessageCanBeRead();
    }

    private void assertMessageCanBeRead() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            scenario.onActivity(activity ->
                    TransferOutcomes.of(application).add(new TransferOutcome.Exported(2)));
            final Message message = waitForMessage(screen);

            // The dialog has a surface of its own, which is not the screen's
            final int surface = Themes.ofTheApp(screen).getRoles().get("surfaceContainerHigh");
            final Node title = message.title();
            final Node text = screen.tagged(TestTags.MESSAGE_TEXT);
            final Node ok = screen.button("OK").texts().get(0);
            assertEquals("Export check-ins", title.text());
            assertEquals("Exported 2 check-ins", text.text());
            for (Node part : List.of(title, text, ok)) {
                assertReadable(part.text(), part.textColor(), surface);
                // Compose's test library can only look at a dialog on Android 9 and later
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    assertTrue(part.text(), part.hasPixelOf(part.textColor()));
                    assertEquals(part.text(), surface, part.backgroundColor());
                }
            }
        }
    }

    // ---- Edge to edge (#23) ----

    // The app draws behind the system bars. Nothing of it may end up under them: the title
    // starts below the status bar, and the button ends above the navigation bar.
    @Test
    public void mainScreenKeepsClearOfTheSystemBars() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final int[] before = screen.tagged(TestTags.SCREEN_TITLE).bounds();
            final int height = giveSystemBars(scenario, 60, 90);

            final int[] title = screen.tagged(TestTags.SCREEN_TITLE).bounds();
            assertTrue("the title starts at " + title[1], title[1] >= 60);
            assertEquals(before[1] + 60, title[1]);
            final int[] checkIn = screen.button("Check In").bounds();
            assertTrue(checkIn[3] > checkIn[1]);
            assertTrue("the button ends at " + checkIn[3], checkIn[3] <= height - 90);
            scenario.onActivity(activity -> {
                View picker = activity.findViewById(R.id.timePicker);
                assertTrue(picker.getHeight() > 0);
                assertTrue(bottomOnScreen(picker) <= height - 90);
            });
            // The rows start under the bar at the top, and the list can be scrolled until the
            // last one is above the time picker
            assertTrue(screen.allTagged(TestTags.DAY).get(0).bounds()[1] >= title[3]);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.scrollDownBy(1_000_000);
            final List<Node> rows = screen.allTagged(TestTags.DAY);
            final int lastRowEndsAt = rows.get(rows.size() - 1).bounds()[3];
            scenario.onActivity(activity -> {
                View picker = activity.findViewById(R.id.timePicker);
                assertTrue(lastRowEndsAt <= bottomOnScreen(picker) - picker.getHeight());
            });
            // The list itself is between the two bars, which are as wide as the window
            assertEquals(screen.tagged(TestTags.CHECK_IN_BAR).bounds()[1], list.bounds()[3]);
            assertTrue(list.bounds()[1] >= title[3]);
            assertEquals(height, screen.tagged(TestTags.CHECK_IN_BAR).bounds()[3]);
        }
    }

    // Someone with a keyboard must see where the focus is: the day that the keys act on gets
    // a border in the theme's colour for what is active, and TalkBack is told it is selected
    @Test
    public void theListShowsTheDayThatTheKeysAreOn() {
        assertTheListShowsTheDayThatTheKeysAreOn();
    }

    @Test
    @Config(qualifiers = "night")
    public void theListShowsTheDayThatTheKeysAreOnByNight() {
        assertTheListShowsTheDayThatTheKeysAreOn();
    }

    // The list keeps the focus when the user goes on with a finger, and can be given it
    // without a keyboard. The border is for the keyboard: around a day of someone who taps,
    // it is a frame that nothing explains.
    @Test
    public void theListShowsNoDayToSomeoneWhoUsesAFinger() {
        final int primary = Themes.ofTheApp(screen).getRoles().get("primary");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);

            list.focus();

            assertTrue(list.hasFocus());
            assertFalse(list.hasPixelOf(primary));
            assertEquals(List.of(), screen.chosenDays());
        }
    }

    private void assertTheListShowsTheDayThatTheKeysAreOn() {
        final ThemeColors theme = Themes.ofTheApp(screen);
        final int primary = theme.getRoles().get("primary");
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            assertFalse(list.hasFocus());
            assertFalse(list.hasPixelOf(primary));
            assertEquals(List.of(), screen.chosenDays());

            list.focus();

            assertTrue(list.hasFocus());
            final List<Node> days = screen.allTagged(TestTags.DAY);
            assertTrue(days.get(0).isSelected());
            assertTrue(days.get(0).hasPixelOf(primary));
            assertFalse(days.get(1).isSelected());
            assertFalse(days.get(1).hasPixelOf(primary));
            // WCAG asks 3:1 of what is not text
            assertTrue(ColorUtils.calculateContrast(primary, days.get(0).backgroundColor()) >= 3.0);

            list.press("Down");

            assertFalse(days.get(0).hasPixelOf(primary));
            assertTrue(days.get(1).isSelected());
            assertTrue(days.get(1).hasPixelOf(primary));
        }
    }

    // The bar that has the time picker and the button hides what is behind it: a row that
    // showed through would be read with the picker's numbers.
    @Test
    public void rowsDoNotShowThroughTheBarWithTheTimePicker() {
        final CheckInContentProvider provider = CheckInContentProvider.getInstance(application);
        for (int day = 3; day < 33; day++) {
            assertTrue(provider.saveCheckIn(PAST_DAY.plusDays(day).atTime(9, 0)));
        }
        final int totalOfEveryRow = Themes.ofTheApp(screen).getTotalBelowTarget();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the list to show its rows", () -> screen.rowCount() > 3);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            final Node bar = screen.tagged(TestTags.CHECK_IN_BAR);
            assertTrue(list.hasPixelOf(totalOfEveryRow));

            // A little at a time, so that every part of the bar has had a total behind it
            for (int step = 0; step < 10; step++) {
                assertFalse("after " + step + " steps", bar.hasPixelOf(totalOfEveryRow));
                list.scrollDownBy(17);
            }
        }
    }

    @Test
    public void aboutScreenKeepsClearOfTheSystemBars() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final int height = giveSystemBars(scenario, 60, 90);

            assertTrue(screen.tagged(TestTags.SCREEN_TITLE).bounds()[1] >= 60);
            assertTrue(screen.icon("Navigate up").bounds()[1] >= 60);
            // The text scrolls from the bar at the top, not from behind it, on under the
            // navigation bar, and its last line comes clear of that
            final Node content = screen.tagged(TestTags.ABOUT_CONTENT);
            final int arrowEndsAt = screen.icon("Navigate up").bounds()[3];
            assertTrue("the text starts at " + content.bounds()[1] + ", the arrow ends at " + arrowEndsAt,
                    content.bounds()[1] >= arrowEndsAt && content.bounds()[1] < arrowEndsAt + 16 * density());
            assertEquals(height, content.bounds()[3]);
            final List<Node> paragraphs = screen.allTagged(TestTags.ABOUT_LICENSE_PARAGRAPH);
            final Node last = paragraphs.get(paragraphs.size() - 1);
            content.scrollDownBy(1_000_000);
            assertTrue("the last line ends at " + last.bounds()[3], last.bounds()[3] <= height - 90);
            assertTrue(last.bounds()[3] > height - 90 - 40 * density());
        }
    }

    // Page Down brings up what could not be read yet and no more: the text under the navigation
    // bar is not counted as read, and a step of the old screenful stays for the eye
    @Test
    public void aPageOfTheAboutTextIsWhatCanBeReadBetweenTheBars() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final int height = giveSystemBars(scenario, 60, 90);
            final Node content = screen.tagged(TestTags.ABOUT_CONTENT);
            final int readable = height - 90 - content.bounds()[1];
            assertTrue(content.bounds()[1] >= screen.icon("Navigate up").bounds()[3]);
            content.press("Tab");
            content.press("Down");
            final int step = content.scrolledBy();
            assertTrue(step > 0 && step < readable / 2);

            content.press("PageDown");

            assertEquals(readable, content.scrolledBy());
            content.press("PageUp");
            assertEquals(step, content.scrolledBy());
        }
    }

    // On a small phone held sideways, less than a step of the text can be read between the
    // bars. Page Down still goes down, by a step, and Page Up up.
    @Test
    @Config(qualifiers = "w320dp-h200dp")
    public void aPageIsAtLeastAStepWhereLittleCanBeRead() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final int height = giveSystemBars(scenario, 24, 90);
            final Node content = screen.tagged(TestTags.ABOUT_CONTENT);
            content.press("Tab");
            final int start = content.scrolledBy();
            content.press("Down");
            final int step = content.scrolledBy() - start;
            assertTrue("a step of " + step + " where " + (height - 90 - content.bounds()[1]) + " can be read",
                    step > 0 && height - 90 - content.bounds()[1] < step);

            content.press("PageDown");

            assertEquals(start + 2 * step, content.scrolledBy());
            content.press("PageUp");
            assertEquals(start + step, content.scrolledBy());
        }
    }

    // A tap on the picker's hour or minute brings up the keyboard, to type the time. The app
    // draws behind the keyboard as it does behind the system bars, so the bar with the picker
    // and the button moves up by itself: what is typed can be read, and Check In reached.
    @Test
    public void theTimePickerAndTheButtonAreAboveTheKeyboard() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final int height = giveSystemBars(scenario, 60, 90);
            final int[] buttonBefore = screen.button("Check In").bounds();
            final int[] barBefore = screen.tagged(TestTags.CHECK_IN_BAR).bounds();

            giveSystemBarsAndAKeyboard(scenario, 60, 90, 0, 200);

            // By the keyboard's height, which includes the navigation bar's: not by both
            final int[] button = screen.button("Check In").bounds();
            assertEquals(buttonBefore[3] - (200 - 90), button[3]);
            assertEquals(buttonBefore[1] - (200 - 90), button[1]);
            scenario.onActivity(activity -> {
                View picker = activity.findViewById(R.id.timePicker);
                assertTrue(picker.getHeight() > 0);
                assertTrue("the picker ends at " + bottomOnScreen(picker), bottomOnScreen(picker) <= height - 200);
            });
            // The bar still reaches the bottom of the window, and the list ends where it starts
            final int[] bar = screen.tagged(TestTags.CHECK_IN_BAR).bounds();
            assertEquals(barBefore[1] - (200 - 90), bar[1]);
            assertEquals(height, bar[3]);
            assertEquals(bar[1], screen.tagged(TestTags.CHECK_IN_LIST).bounds()[3]);

            // And down again when the keyboard goes
            giveSystemBars(scenario, 60, 90);
            assertArrayEquals(buttonBefore, screen.button("Check In").bounds());
        }
    }

    // Before Android 11 a window is only told of the keyboard if it asks to be resized for it,
    // and the system's own choice depends on what it finds in the window
    @Test
    public void theMainScreenAsksToBeToldOfTheKeyboard() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            scenario.onActivity(activity -> assertEquals(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                    activity.getWindow().getAttributes().softInputMode
                            & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST));
        }
    }

    // A narrow screen, or large text, has no room for the whole time picker and the button
    // side by side. The button is still beside the picker and never on it: a tap meant for AM
    // or PM would make a check-in.
    @Test
    public void theButtonIsNotOnTheTimePickerOnANarrowScreen() {
        assertTheButtonIsNotOnTheTimePicker();
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    public void theButtonIsNotOnTheTimePickerWithLargeText() {
        RuntimeEnvironment.setFontScale(1.3f);
        assertTheButtonIsNotOnTheTimePicker();
    }

    private void assertTheButtonIsNotOnTheTimePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final int[] button = screen.button("Check In").bounds();
            final int[] bar = screen.tagged(TestTags.CHECK_IN_BAR).bounds();
            // The whole button, with its label on one line
            assertTrue(button[2] <= bar[2] && button[0] > bar[0]);
            assertTrue("the button is " + (button[3] - button[1]) + " high",
                    button[3] - button[1] <= 48 * density() * application.getResources().getConfiguration().fontScale);
            scenario.onActivity(activity -> {
                final View picker = activity.findViewById(R.id.timePicker);
                final int[] location = new int[2];
                picker.getLocationOnScreen(location);
                assertTrue(picker.getWidth() > 0);
                final int pickerEndsAt = location[0] + picker.getWidth();
                assertTrue("the picker ends at " + pickerEndsAt + ", the button starts at " + button[0],
                        pickerEndsAt <= button[0]);
                // What is left of the picker still shows whether it is AM or PM
                final TextView amOrPm = amOrPmOf(picker);
                final Rect shown = new Rect();
                assertTrue(amOrPm.getGlobalVisibleRect(shown));
                amOrPm.getLocationOnScreen(location);
                final float textWidth = amOrPm.getPaint().measureText(amOrPm.getText().toString());
                final float textEndsAt = location[0] + (amOrPm.getWidth() + textWidth) / 2;
                assertTrue("\"" + amOrPm.getText() + "\" ends at " + textEndsAt + ", what is shown of its field at "
                        + shown.right, textWidth > 0 && textEndsAt <= shown.right);
            });
        }
    }

    // A phone held sideways has its camera cut-out at one end of the screen
    @Test
    @Config(sdk = 36)
    public void screensKeepClearOfADisplayCutout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final int rowStartedAt = screen.allTagged(TestTags.DAY_DATE).get(0).bounds()[0];
            giveSystemBars(scenario, 60, 90, 40);

            assertTrue(screen.tagged(TestTags.SCREEN_TITLE).bounds()[0] >= 40);
            assertEquals(rowStartedAt + 40, screen.allTagged(TestTags.DAY_DATE).get(0).bounds()[0]);
            scenario.onActivity(activity -> {
                int[] location = new int[2];
                activity.findViewById(R.id.timePicker).getLocationOnScreen(location);
                assertEquals(40, location[0]);
            });
        }
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final int textStartedAt = screen.tagged(TestTags.ABOUT_VERSION).bounds()[0];
            giveSystemBars(scenario, 60, 90, 40);

            assertTrue(screen.icon("Navigate up").bounds()[0] >= 40);
            assertEquals(textStartedAt + 40, screen.tagged(TestTags.ABOUT_VERSION).bounds()[0]);
        }
    }

    // ---- No colour outside the theme ----

    // A colour written into a screen is right for day or for night, not both. The colours the
    // app names itself are in Theme.kt, and the screens take theirs from the theme. A vector
    // drawable has to name a colour: white, which the screen that shows it replaces. The launcher
    // icon's two vectors name their own: a launcher draws them, outside the app and its theme.
    @Test
    @Config(sdk = 36)
    public void noColourIsWrittenOutsideTheTheme() throws IOException {
        Pattern inResources = Pattern.compile("\"#[0-9a-fA-F]{3,8}\"|>#[0-9a-fA-F]{3,8}<|@color/|@android:color/\\w+");
        Pattern inCode = Pattern.compile(
                "\\bColor\\s*\\(|\\bColor\\.[A-Z]\\w*|\\bR\\.color\\.|\\b0x[0-9a-fA-F]{6,8}\\b|\"#[0-9a-fA-F]{3,8}\"");
        List<String> found = new ArrayList<>();
        int files = 0;
        for (Path file : filesUnder("src/main/res")) {
            if (!file.toString().endsWith(".xml") || LAUNCHER_ICON.contains(file)) {
                continue;
            }
            files++;
            boolean vector = file.getParent().getFileName().toString().startsWith("drawable");
            for (String match : matches(inResources, file)) {
                if (!(vector && match.endsWith(": @android:color/white"))) {
                    found.add(match);
                }
            }
        }
        boolean themeHasColours = false;
        for (Path file : filesUnder("src/main/kotlin")) {
            files++;
            if (file.endsWith("ui/Theme.kt")) {
                themeHasColours = !matches(inCode, file).isEmpty();
            } else {
                found.addAll(matches(inCode, file));
            }
        }
        assertTrue("only " + files + " files were read", files > 25);
        assertTrue("this test no longer knows a colour when it sees one", themeHasColours);
        assertEquals(List.of(), found);
    }

    private static List<Path> filesUnder(String directory) throws IOException {
        try (Stream<Path> files = Files.walk(Paths.get(directory))) {
            return files.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
        }
    }

    private static List<String> matches(Pattern pattern, Path file) {
        List<String> found = new ArrayList<>();
        try {
            Matcher matcher = pattern.matcher(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            while (matcher.find()) {
                found.add(file + ": " + matcher.group());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return found;
    }

    // ---- Helpers ----

    private static void assertReadable(String what, int text, int background) {
        assertEquals(what + ": the text colour is see-through", 0xFF, Color.alpha(text));
        assertEquals(what + ": the background is see-through", 0xFF, Color.alpha(background));
        double contrast = ColorUtils.calculateContrast(text, background);
        assertTrue(
                String.format("\"%s\": #%08X on #%08X has a contrast of %.2f", what, text, background, contrast),
                contrast >= READABLE);
    }

    private static boolean isLight(int color) {
        return ColorUtils.calculateLuminance(color) > 0.8;
    }

    private static boolean isDark(int color) {
        return ColorUtils.calculateLuminance(color) < 0.05;
    }

    /** The lightness of a colour as Material counts it, from 0 (black) to 100 (white). */
    private static double toneOf(int color) {
        final double[] lab = new double[3];
        ColorUtils.colorToLAB(color, lab);
        return lab[0];
    }

    private float density() {
        return application.getResources().getDisplayMetrics().density;
    }

    private static int windowBackgroundOf(Activity activity) {
        final android.util.TypedValue value = new android.util.TypedValue();
        assertTrue(activity.getTheme().resolveAttribute(android.R.attr.colorBackground, value, true));
        return value.data;
    }

    private static boolean hasDarkSystemBarIcons(Activity activity) {
        WindowInsetsControllerCompat bars =
                new WindowInsetsControllerCompat(activity.getWindow(), activity.getWindow().getDecorView());
        assertEquals(bars.isAppearanceLightStatusBars(), bars.isAppearanceLightNavigationBars());
        return bars.isAppearanceLightStatusBars();
    }

    /**
     * A status bar and a navigation bar of these heights, as the system would report them.
     *
     * @return the height of the window
     */
    private <A extends Activity> int giveSystemBars(ActivityScenario<A> scenario, int statusBar, int navigationBar) {
        return giveSystemBars(scenario, statusBar, navigationBar, 0);
    }

    /** @param cutoutAtTheStart the width of a display cutout at the left. Android 11 and later. */
    private <A extends Activity> int giveSystemBars(
            ActivityScenario<A> scenario, int statusBar, int navigationBar, int cutoutAtTheStart) {
        return giveSystemBarsAndAKeyboard(scenario, statusBar, navigationBar, cutoutAtTheStart, 0);
    }

    /** @param keyboard the height of the keyboard, from the bottom of the window; 0 for none */
    @SuppressWarnings("deprecation") // replaceSystemWindowInsets: what there is before API 30
    private <A extends Activity> int giveSystemBarsAndAKeyboard(
            ActivityScenario<A> scenario, int statusBar, int navigationBar, int cutoutAtTheStart, int keyboard) {
        final int[] windowHeight = new int[1];
        scenario.onActivity(activity -> {
            View decor = activity.getWindow().getDecorView();
            WindowInsets insets;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets = new WindowInsets.Builder()
                        .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, statusBar, 0, 0))
                        .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, navigationBar))
                        .setInsets(WindowInsets.Type.displayCutout(), Insets.of(cutoutAtTheStart, 0, 0, 0))
                        .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboard))
                        .setVisible(WindowInsets.Type.ime(), keyboard > 0)
                        .build();
            } else {
                assertEquals(0, cutoutAtTheStart);
                // Before Android 11, a bar is what is in the insets and also in the window's
                // "stable" insets: what is only in the first is the keyboard. A view cannot be
                // handed the second, so the window is told.
                Object window = ReflectionHelpers.callInstanceMethod(decor, "getViewRootImpl");
                Object attachInfo = ReflectionHelpers.getField(decor, "mAttachInfo");
                for (Rect stable : List.of(
                        ReflectionHelpers.<Rect>getField(attachInfo, "mStableInsets"),
                        ReflectionHelpers.<Rect>getField(window, "mPendingStableInsets"),
                        ReflectionHelpers.<Rect>getField(window, "mDispatchStableInsets"))) {
                    stable.set(0, statusBar, 0, navigationBar);
                }
                ReflectionHelpers.setField(window, "mLastWindowInsets", null);
                insets = decor.getRootWindowInsets()
                        .replaceSystemWindowInsets(0, statusBar, 0, Math.max(navigationBar, keyboard));
            }
            assertTrue("the window was not laid out", decor.getWidth() > 0 && decor.getHeight() > 0);
            // Whenever the window hands out insets, which under Robolectric are none: these
            decor.setOnApplyWindowInsetsListener((view, none) -> view.onApplyWindowInsets(insets));
            decor.requestApplyInsets();
            decor.dispatchApplyWindowInsets(insets);
            windowHeight[0] = decor.getHeight();
        });
        screen.settle();
        return windowHeight[0];
    }

    private static int bottomOnScreen(View view) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return location[1] + view.getHeight();
    }

    // The field of the spinner that has two values
    private static TextView amOrPmOf(View view) {
        if (view instanceof NumberPicker && ((NumberPicker) view).getMaxValue() == 1) {
            return textViewsIn(view).get(0);
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                final TextView found = amOrPmOf(((ViewGroup) view).getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static List<TextView> textViewsIn(View view) {
        List<TextView> found = new ArrayList<>();
        if (view instanceof TextView) {
            found.add((TextView) view);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                found.addAll(textViewsIn(group.getChildAt(i)));
            }
        }
        return found;
    }

    private void waitForListRows(int rows) {
        waitUntil("the list to show " + rows + " row(s)", () -> screen.rowCount() == rows);
    }
}
