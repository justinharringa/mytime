package com.harringa.mytime;

import static com.harringa.mytime.MyTimeMainActivityTransferTest.waitForMessage;
import static com.harringa.mytime.testing.DatePickerDialogKt.dayButton;
import static com.harringa.mytime.testing.DatePickerDialogKt.pickDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.pickTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.timeButton;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.app.Activity;
import android.app.Application;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.provider.Settings;
import android.util.TypedValue;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Message;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.SystemInsets;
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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        assertTrue(CheckIns.save(provider, PAST_DAY.atTime(9, 0)));
        assertTrue(CheckIns.save(provider, PAST_DAY.atTime(17, 30)));
        assertTrue(CheckIns.save(provider, PAST_DAY.plusDays(1).atTime(9, 0)));
        assertTrue(CheckIns.save(provider, PAST_DAY.plusDays(1).atTime(12, 15)));
        assertTrue(CheckIns.save(provider, PAST_DAY.plusDays(2).atTime(9, 0)));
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

    // The bar at the top, the list, a row, and the bar under the list
    private List<Integer> backgroundsOfTheMainScreen() {
        final List<Integer> backgrounds = new ArrayList<>();
        backgrounds.add(screen.tagged(TestTags.SCREEN_TITLE).backgroundColor());
        backgrounds.add(screen.tagged(TestTags.CHECK_IN_LIST).backgroundColor());
        backgrounds.add(screen.allTagged(TestTags.DAY).get(0).backgroundColor());
        backgrounds.add(screen.tagged(TestTags.CHECK_IN_BAR).backgroundColor());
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

    // What shows before the first frame is drawn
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
            // The title in the bar at the top, three texts in each row, what there is to pick
            // for the check-in, its day, its time, and the button's label
            final List<Node> texts = screen.texts();
            assertEquals(1 + 3 * 3 + 3 + 1 + 1 + 1, texts.size());
            for (Node text : texts) {
                assertReadable(text.text(), text.textColor(), text.backgroundColor());
            }

            // The menu, which opens on a surface of its own
            final List<Node> menu = screen.openMenu();
            assertEquals(5, menu.size());
            for (Node item : menu) {
                final Node label = item.texts().get(0);
                assertReadable(label.text(), label.textColor(), label.backgroundColor());
            }
        }
        // What is said after a check-in, on a surface of its own too
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            screen.button("Check In").click();
            waitUntil("the check-in", () -> screen.saidOfTheCheckIn() != null);
            // It fades in
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            screen.settle();
            for (Node text : List.of(screen.saidOfTheCheckIn(), screen.button("Undo").texts().get(0))) {
                assertReadable(text.text(), text.textColor(), text.backgroundColor());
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

    @Test
    public void everyTextOnTheSettingsScreenCanBeRead() {
        assertEveryTextOnTheSettingsScreenCanBeRead();
    }

    @Test
    @Config(qualifiers = "night")
    public void everyTextOnTheSettingsScreenCanBeReadByNight() {
        assertEveryTextOnTheSettingsScreenCanBeRead();
    }

    @Test
    public void theSwitchLooksOnOnlyWhenItIs() {
        final int primary = Themes.ofTheApp(screen).getRoles().get("primary");
        for (boolean on : new boolean[] {false, true}) {
            new Preferences(application).setLeftHanded(on);
            try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
                assertEquals(on, screen.tagged(TestTags.LEFT_HANDED).hasPixelOf(primary));
            }
        }
    }

    private void assertEveryTextOnTheSettingsScreenCanBeRead() {
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            final List<Node> texts = screen.texts();
            assertEquals(1 + 3 + 2, texts.size());
            for (Node text : texts) {
                assertReadable(text.text(), text.textColor(), text.backgroundColor());
            }
        }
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
            // The rows start under the bar at the top, and the list can be scrolled until the
            // last one is above the times to pick from
            assertTrue(screen.allTagged(TestTags.DAY).get(0).bounds()[1] >= title[3]);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.scrollDownBy(1_000_000);
            final List<Node> rows = screen.allTagged(TestTags.DAY);
            final int lastRowEndsAt = rows.get(rows.size() - 1).bounds()[3];
            assertTrue(lastRowEndsAt <= screen.tagged(TestTags.CHECK_IN_OPTIONS).bounds()[1]);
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

    // The bar that has the time and the button hides what is behind it: a row that showed
    // through would be read with the time of the check-in.
    @Test
    public void rowsDoNotShowThroughTheBarWithTheButton() {
        final CheckInContentProvider provider = CheckInContentProvider.getInstance(application);
        for (int day = 3; day < 33; day++) {
            assertTrue(CheckIns.save(provider, PAST_DAY.plusDays(day).atTime(9, 0)));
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

    // It has no check mark, which is for a day that has reached its target. What tells it from the
    // others is not only a colour: it is dark where they are light, or the other way round, by as
    // much as a symbol has to stand out.
    @Test
    public void theTimeThatIsPickedStandsOut() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            for (String mode : List.of("notnight", "night")) {
                show(scenario, "en-rUS-w411dp-h891dp-port-" + mode, 1f);
                final List<String> options = List.of("−1 min", "Now", "+1 min");
                for (String picked : options) {
                    screen.button(picked).click();
                    final int its = screen.button(picked).backgroundColor();
                    for (String option : options) {
                        final Node chip = screen.button(option);
                        assertEquals(option, option.equals(picked), chip.isSelected());
                        final double contrast = ColorUtils.calculateContrast(its, chip.backgroundColor());
                        assertTrue(option + " with " + picked + " picked, " + mode + ": " + contrast,
                                option.equals(picked) || contrast >= 3.0);
                    }
                }
            }
        }
    }

    // A second row is one that the list loses. The most common narrow phones are 360dp wide. With
    // the pixels of a real phone: with fewer, each label is rounded up to a wider one.
    @Test
    public void theTimesToPickFromAreInOneRowOnAPhone() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            for (String size : List.of("w360dp-h640dp-port-xxhdpi", "w411dp-h891dp-port-420dpi")) {
                show(scenario, "en-rUS-" + size, 1f);
                final List<String> options = List.of("−1 min", "Now", "+1 min");
                for (String picked : options) {
                    screen.button(picked).click();
                    final int row = screen.button(picked).bounds()[1];
                    for (String option : options) {
                        assertEquals(option + " with " + picked + " picked, " + size,
                                row, screen.button(option).bounds()[1]);
                    }
                }
            }
        }
    }

    // Large text, or a narrow screen, has no room for the times to pick from in one row, or for the
    // day, the time and Check In. They are all there, whole, on one line each and apart from each other and from Check In:
    // a tap meant for one of them must not make a check-in.
    @Test
    @Config(qualifiers = "w320dp-h470dp")
    public void theBarHasRoomForEverythingOnANarrowScreen() {
        assertTheBarHasRoomForEverything();
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    public void theBarHasRoomForEverythingOnItsSide() {
        assertTheBarHasRoomForEverything();
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    public void theBarHasRoomForEverythingWithLargeText() {
        RuntimeEnvironment.setFontScale(1.3f);
        assertTheBarHasRoomForEverything();
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    public void theBarHasRoomForEverythingWithTheLargestText() {
        RuntimeEnvironment.setFontScale(2f);
        assertTheBarHasRoomForEverything();
    }

    private void assertTheBarHasRoomForEverything() {
        assertTheBarHasRoomForEverythingOnEitherSide(false);
        new Preferences(application).setLeftHanded(true);
        assertTheBarHasRoomForEverythingOnEitherSide(true);
    }

    private void assertTheBarHasRoomForEverythingOnEitherSide(boolean leftHanded) {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            for (String day : List.of("today", "another day")) {
                if (day.equals("another day")) {
                    // A date is longer than "Today"
                    pickTime(screen, 22, 30);
                    pickDay(screen, LocalDate.now().minusDays(1));
                }
                final int[] bar = screen.tagged(TestTags.CHECK_IN_BAR).bounds();
                final List<Node> parts = new ArrayList<>();
                for (String label : List.of("−1 min", "Now", "+1 min", "Check In")) {
                    parts.add(screen.button(label).texts().get(0));
                    assertEquals(label, parts.get(parts.size() - 1).text());
                }
                parts.add(screen.tagged(TestTags.CHECK_IN_TIME));
                parts.add(screen.tagged(TestTags.CHECK_IN_DATE));
                final int[] checkIn = screen.button("Check In").bounds();
                final float margin = 16 * density();
                assertEquals(margin, leftHanded ? checkIn[0] - bar[0] : bar[2] - checkIn[2], 1);
                // And the day and the time at the other edge, not beside the button
                final int[] dayAt = dayButton(screen).bounds();
                final int[] timeAt = timeButton(screen).bounds();
                assertEquals(margin, leftHanded
                        ? bar[2] - Math.max(dayAt[2], timeAt[2]) : Math.min(dayAt[0], timeAt[0]) - bar[0], 1);
                // Under the options, or all in one row, and each large enough for a finger
                final int[][] buttons = {dayAt, timeAt, checkIn};
                for (int[] at : buttons) {
                    assertTrue(Arrays.toString(at), at[3] - at[1] >= 48 * density() - 1);
                    for (int[] other : buttons) {
                        assertTrue(day, at == other || !overlap(at, other));
                    }
                }
                for (Node part : parts) {
                    final int[] at = part.bounds();
                    final String what = part.text() + " at " + Arrays.toString(at) + " in " + Arrays.toString(bar);
                    assertTrue(what, at[0] > bar[0] && at[1] > bar[1] && at[2] < bar[2] && at[3] < bar[3]);
                    assertEquals(what, 1, part.lines());
                    assertFalse(what + " is cut off", part.isCutOff());
                }
                for (int i = 0; i < parts.size(); i++) {
                    for (int j = i + 1; j < parts.size(); j++) {
                        assertFalse(parts.get(i).text() + " is on " + parts.get(j).text(),
                                overlap(parts.get(i).bounds(), parts.get(j).bounds()));
                    }
                }
            }
            // And there is still a list to see, also with a day in the bar
            pickTime(screen, 22, 30);
            assertTrue(screen.tagged(TestTags.CHECK_IN_LIST).height() >= 48 * density());
        }
    }

    // Small screens, the narrowest that phones have (the outside of one that folds), and a low one.
    // The time is as long as the phone's language makes it, though the app is in English:
    // "10:30 PM", and in Albanian "10:30 e pasdites".
    private static final List<String> NARROW_SCREENS = List.of(
            "w280dp-h653dp-port", "w320dp-h480dp-port", "w360dp-h640dp-port", "w411dp-h891dp-port",
            "w500dp-h320dp-land");

    private static final float[] TEXT_SCALES = {1f, 1.5f, 2f};

    // It used to get what the total left of the line: 01, /0, 7/ and 26 under each other
    @Test
    public void theDateOfADayIsOnOneLineWhateverTheRoom() {
        final List<String> sizes = new ArrayList<>(NARROW_SCREENS);
        // At 200% these have room for both, but next to none between them (Android 8, and 16)
        sizes.addAll(List.of("w406dp-h891dp-port", "w408dp-h891dp-port"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            for (String size : sizes) {
                for (float scale : TEXT_SCALES) {
                    show(scenario, "en-rUS-" + size, scale);
                    int rows = 0;
                    for (Node row : screen.allTagged(TestTags.DAY)) {
                        final Node date = row.tagged(TestTags.DAY_DATE).get(0);
                        final Node total = row.tagged(TestTags.DAY_TOTAL).get(0);
                        if (date.isPartlyHidden() || total.isPartlyHidden()) {
                            continue; // At the end of what the list shows
                        }
                        rows++;
                        final String what = date.text() + " and " + total.text() + " on " + size + " at " + scale;
                        assertEquals(what, 1, date.lines());
                        assertFalse(what, date.isCutOff());
                        assertFalse(what, total.isCutOff());
                        assertEquals(what, 1, total.lines());
                        assertEquals(what, total.text().equals("08h 30m") ? 1 : 0,
                                row.tagged(TestTags.TARGET_REACHED).size());
                        final int[] dateAt = date.bounds();
                        final int[] totalAt = total.bounds();
                        // Beside each other and apart, or the total on the next line, under the date
                        if (dateAt[3] > totalAt[1]) {
                            assertTrue(what, dateAt[2] + 4 * density() <= totalAt[0]);
                        } else {
                            assertEquals(what, dateAt[0], totalAt[0]);
                        }
                    }
                    assertTrue("a row on " + size + " at " + scale, rows > 0);
                }
            }
        }
    }

    // Under the date it would cost the list a line. The totals line up.
    @Test
    @Config(qualifiers = "w411dp-h891dp")
    public void theTotalOfADayIsBesideTheDateWhereThereIsRoom() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            for (float scale : TEXT_SCALES) {
                show(scenario, "w411dp-h891dp", scale);
                final Set<Integer> ends = new HashSet<>();
                for (Node row : screen.allTagged(TestTags.DAY)) {
                    final int[] date = row.tagged(TestTags.DAY_DATE).get(0).bounds();
                    final int[] total = row.tagged(TestTags.DAY_TOTAL).get(0).bounds();
                    assertTrue("at " + scale, date[2] < total[0] && date[1] < total[3] && total[1] < date[3]);
                    assertEquals("at " + scale, date[1] + date[3], total[1] + total[3], 2);
                    ends.add(total[2]);
                }
                assertEquals("at " + scale, 1, ends.size());
            }
        }
    }

    // It gets smaller where the day and the button leave it little room, but not smaller than the
    // totals in the list (16sp, of 24): there the button goes under it. In a low window, which has
    // no room for that, a little smaller still. It never loses its AM or PM.
    // Android makes large text grow less, so at 150% and 200% those two are closer to each other.
    @Test
    public void theTimeOfTheCheckInIsOnOneLineWhateverTheRoom() {
        assertTheTimeIsOnOneLineWhateverTheRoom(false);
    }

    // And beside a date, which is longer than "Today"
    @Test
    public void theTimeOfTheCheckInIsOnOneLineWhateverTheRoomOnTheOtherSideAndOnAnotherDayToo() {
        new Preferences(application).setLeftHanded(true);
        assertTheTimeIsOnOneLineWhateverTheRoom(true);
    }

    private void assertTheTimeIsOnOneLineWhateverTheRoom(boolean leftHanded) {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            // Set while the time picker has the words that the tests know
            pickTime(screen, 22, 30);
            if (leftHanded) {
                pickDay(screen, LocalDate.now().minusDays(1));
            }
            for (String language : List.of("en-rUS", "sq-rAL")) {
                for (float scale : TEXT_SCALES) {
                    show(scenario, language + "-w900dp-h900dp-port", scale);
                    final float full = screen.tagged(TestTags.CHECK_IN_TIME).textWidth();
                    final int fullHeight = screen.tagged(TestTags.CHECK_IN_TIME).height();
                    final List<String> sizes = new ArrayList<>(NARROW_SCREENS);
                    // Here "10:30 PM" at 200% would fit if it were a little smaller still
                    sizes.add("w304dp-h653dp-port");
                    for (String size : sizes) {
                        show(scenario, language + "-" + size, scale);
                        final Node time = screen.tagged(TestTags.CHECK_IN_TIME);
                        final Node button = screen.button("Check In");
                        final Node day = screen.tagged(TestTags.CHECK_IN_DATE);
                        final int high = Integer.parseInt(size.replaceAll(".*-h(\\d+)dp.*", "$1"));
                        // Another tenth off, in a low window: that is of the button, with its padding
                        final float smallest = (scale == 1f ? 0.66f : 0.77f) * (high < 300 * scale ? 0.85f : 1f);
                        final String what = time.text() + " on " + size + " at " + scale + ": "
                                + time.textWidth() / full + " of its size";
                        assertEquals(what, 1, time.lines());
                        assertFalse(what, time.isCutOff());
                        assertTrue(what, time.text().endsWith(language.equals("en-rUS") ? "PM" : "pasdites"));
                        assertTrue(what, time.textWidth() / full >= smallest);
                        assertTrue(what, time.height() <= fullHeight);
                        assertEquals(what, 1, day.lines());
                        assertFalse(what, day.isCutOff());
                        assertFalse(what, overlap(dayButton(screen).bounds(), timeButton(screen).bounds()));
                        final int[] timeAt = time.bounds();
                        final int[] buttonAt = button.bounds();
                        final int[] bar = screen.tagged(TestTags.CHECK_IN_BAR).bounds();
                        assertEquals(what, 16 * density(), leftHanded ? buttonAt[0] - bar[0] : bar[2] - buttonAt[2], 1);
                        if (buttonAt[1] < timeAt[3]) {
                            assertTrue(what, leftHanded
                                    ? buttonAt[2] + 8 * density() <= timeAt[0]
                                    : timeAt[2] + 8 * density() <= buttonAt[0]);
                            assertEquals(what, timeAt[1] + timeAt[3], buttonAt[1] + buttonAt[3], 2);
                        } else if (timeAt[2] - timeAt[0] > full + 1) {
                            assertEquals(what, full, time.textWidth(), 1);
                        }
                        assertFalse(what, button.isPartlyHidden());
                        assertTrue(what, screen.tagged(TestTags.CHECK_IN_LIST).height() >= 48 * density());
                    }
                }
            }
        }
    }

    // "22:30", or "22.30" in Finnish, has no space to break a line at, and gets smaller all the
    // same before the button goes under it, which costs the list a line
    @Test
    public void aTimeWithoutASpaceGetsSmallerToStayBesideTheButton() {
        Settings.System.putString(application.getContentResolver(), Settings.System.TIME_12_24, "24");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickTime(screen, 22, 30);
            for (String language : List.of("en-rUS", "fi-rFI")) {
                show(scenario, language + "-w900dp-h900dp-port", 2f);
                final float full = screen.tagged(TestTags.CHECK_IN_TIME).textWidth();
                // From where the button is under it, to where there is room for all of it
                boolean wasSmallerBesideTheButton = false;
                for (int width = 320; width <= 480; width += 8) {
                    show(scenario, language + "-w" + width + "dp-h653dp-port", 2f);
                    final Node time = screen.tagged(TestTags.CHECK_IN_TIME);
                    final String what = time.text() + ": " + time.textWidth() / full + " of its size";
                    assertEquals(what, 1, time.lines());
                    assertFalse(what, time.isCutOff());
                    wasSmallerBesideTheButton |= time.textWidth() < full - 1
                            && screen.button("Check In").bounds()[1] < time.bounds()[3];
                }
                assertTrue(language, wasSmallerBesideTheButton);
            }
        }
    }

    // A small part of a split screen. Lower than this there is no room for the bar by itself.
    @Test
    public void theButtonIsThereInTheLowestWindow() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickTime(screen, 22, 30);
            for (String window : List.of("en-rUS-w280dp", "sq-rAL-w280dp", "sq-rAL-w360dp")) {
                for (int height = 170; height <= 260; height += 10) {
                    show(scenario, window + "-h" + height + "dp", 2f);
                    final String what = window + " " + height + "dp high";
                    assertEquals(what, 1, screen.allTagged(TestTags.CHECK_IN_TIME).size());
                    final Node button = screen.button("Check In");
                    assertFalse(what, button.isPartlyHidden());
                    assertFalse(what, button.texts().get(0).isCutOff());
                    assertFalse(what, screen.tagged(TestTags.CHECK_IN_TIME).isCutOff());
                    assertFalse(what, screen.tagged(TestTags.CHECK_IN_DATE).isCutOff());
                }
            }
        }
    }

    // As large as the user has asked for, to the pixel, at every size of text
    @Test
    @Config(sdk = 36, qualifiers = "w411dp-h891dp")
    public void theTimeOfTheCheckInHasItsFullSizeWhereThereIsRoom() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickTime(screen, 22, 30);
            for (float scale : new float[] {0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f}) {
                // On a phone too, with text of the usual size
                show(scenario, "en-rUS-" + (scale > 1.15f ? "w600dp" : "w411dp") + "-h891dp-420dpi", scale);
                final Node time = screen.tagged(TestTags.CHECK_IN_TIME);
                final Paint paint = new Paint();
                scenario.onActivity(activity -> paint.setTextSize(TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_SP, 24, activity.getResources().getDisplayMetrics())));
                assertEquals("at " + scale, paint.measureText(time.text()), time.textWidth(), 1.5);
            }
        }
    }

    // The app is in English, and laid out from left to right in every language of the phone
    @Test
    public void theTimeOfTheCheckInIsLeftToRightAsTheRestOfTheScreen() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickTime(screen, 22, 30);
            for (String language : List.of("ar-rEG", "iw-rIL", "fa-rIR", "ur-rPK")) {
                for (float scale : TEXT_SCALES) {
                    show(scenario, language + "-w360dp-h640dp-port", scale);
                    final Node time = screen.tagged(TestTags.CHECK_IN_TIME);
                    assertFalse(language + " at " + scale + ": " + time.text(), time.isRightToLeft());
                }
            }
        }
    }

    // A phone on its side is wide, but low: a day must not take more of the list there
    @Test
    public void aWideScreenHasNoMoreSpaceAroundThings() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            show(scenario, "en-rUS-w411dp-h891dp-port", 1f);
            final int dayOnAPhone = daysApart();
            for (String size : List.of("w800dp-h411dp-land", "w918dp-h411dp-land", "w1280dp-h800dp-land")) {
                show(scenario, "en-rUS-" + size, 1f);
                assertEquals(size, dayOnAPhone, daysApart());
                final int edge = screen.tagged(TestTags.SCREEN_TITLE).bounds()[0];
                assertEquals(size, edge, screen.allTagged(TestTags.DAY_DATE).get(0).bounds()[0], 1);
                assertEquals(size, edge, dayButton(screen).bounds()[0], 1);
            }
        }
    }

    // From the top of a day in the list to that of the next
    private int daysApart() {
        final List<Node> dates = screen.allTagged(TestTags.DAY_DATE);
        assertTrue("only one day is on the screen", dates.size() > 1);
        return dates.get(1).bounds()[1] - dates.get(0).bounds()[1];
    }

    private void show(ActivityScenario<MyTimeMainActivity> scenario, String qualifiers, float scale) {
        RuntimeEnvironment.setQualifiers(qualifiers);
        RuntimeEnvironment.setFontScale(scale);
        scenario.recreate();
        waitUntil("the list", () -> screen.rowCount() > 0);
        screen.settle();
    }

    static boolean overlap(int[] one, int[] other) {
        return one[0] < other[2] && other[0] < one[2] && one[1] < other[3] && other[1] < one[3];
    }

    // A phone held sideways has its camera cut-out at one end of the screen
    @Test
    @Config(sdk = 36)
    public void screensKeepClearOfADisplayCutout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final int rowStartedAt = screen.allTagged(TestTags.DAY_DATE).get(0).bounds()[0];
            final int barStartedAt = dayButton(screen).bounds()[0];
            giveSystemBars(scenario, 60, 90, 40);

            assertTrue(screen.tagged(TestTags.SCREEN_TITLE).bounds()[0] >= 40);
            assertEquals(rowStartedAt + 40, screen.allTagged(TestTags.DAY_DATE).get(0).bounds()[0]);
            assertEquals(barStartedAt + 40, dayButton(screen).bounds()[0]);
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

    static void assertReadable(String what, int text, int background) {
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
        final int[] windowHeight = new int[1];
        scenario.onActivity(activity -> windowHeight[0] = SystemInsets.give(
                activity.getWindow(), statusBar, navigationBar, cutoutAtTheStart, 0));
        screen.settle();
        return windowHeight[0];
    }

    private void waitForListRows(int rows) {
        waitUntil("the list to show " + rows + " row(s)", () -> screen.rowCount() == rows);
    }
}
