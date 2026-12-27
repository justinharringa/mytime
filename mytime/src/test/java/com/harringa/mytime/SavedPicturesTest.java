package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.openTimePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimePickerDialog;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * {@link Screen#savePictures}, which the verify skill has a throwaway test use to look at the
 * screens: the pictures are of the whole of a window, and something is drawn on them.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SavedPicturesTest {

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    @Before
    public void saveACheckIn() {
        final Application application = ApplicationProvider.getApplicationContext();
        assertTrue(CheckIns.save(CheckInContentProvider.getInstance(application), LocalDateTime.of(2026, 1, 5, 9, 0)));
    }

    @Test
    @Config(sdk = {26, 36})
    public void aPictureIsOfTheWholeScreenByDayAndByNight() {
        final int day = averageBrightness(PickerScreens.PHONE, "by-day");
        final int night = averageBrightness(PickerScreens.PHONE_BY_NIGHT, "by-night");

        assertTrue("by day " + day + ", by night " + night, day > 150 && night < 100);
    }

    private int averageBrightness(String size, String name) {
        RuntimeEnvironment.setQualifiers(size);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final List<File> pictures = screen.savePictures("test-" + name);

            assertEquals(1, pictures.size());
            final Bitmap picture = read(pictures.get(0));
            scenario.onActivity(activity -> {
                assertEquals(activity.getWindow().getDecorView().getWidth(), picture.getWidth());
                assertEquals(activity.getWindow().getDecorView().getHeight(), picture.getHeight());
            });
            assertSomethingIsDrawnOn(picture);
            return brightness(picture);
        }
    }

    // A dialog has a window of its own, and so has the menu: the picture is of that, not of the
    // screen under it
    @Test
    @Config(sdk = {28, 36}, qualifiers = PickerScreens.PHONE)
    public void aDialogHasAPictureOfItsOwn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);

            final List<File> pictures = screen.savePictures("test-dialog");

            assertEquals(2, pictures.size());
            assertShows(picker.texts(), read(pictures.get(1)));
            assertSomethingIsDrawnOn(read(pictures.get(0)));
        }
    }

    @Test
    @Config(sdk = {26, 36}, qualifiers = PickerScreens.PHONE)
    public void theMenuHasAPictureOfItsOwn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final List<Node> menu = screen.openMenu();

            final List<File> pictures = screen.savePictures("test-menu");

            assertEquals(2, pictures.size());
            assertShows(menu, read(pictures.get(1)));
            assertShows(List.of(screen.checkInButton()), read(pictures.get(0)));
        }
    }

    // Each is in the picture where it is in its window, with the same colour behind it
    private static void assertShows(List<Node> parts, Bitmap picture) {
        assertFalse(parts.isEmpty());
        for (Node part : parts) {
            final int[] bounds = part.bounds();
            assertTrue(part.text() + " is at " + Arrays.toString(bounds) + ", outside " + picture.getWidth()
                            + " x " + picture.getHeight(),
                    bounds[2] <= picture.getWidth() && bounds[3] <= picture.getHeight());
            final Bitmap there = Bitmap.createBitmap(picture, bounds[0], bounds[1],
                    bounds[2] - bounds[0], bounds[3] - bounds[1]);
            assertEquals(part.text(), String.format("#%08X", part.backgroundColor()),
                    String.format("#%08X", mostCommonColor(there)));
        }
    }

    private static int mostCommonColor(Bitmap picture) {
        return Arrays.stream(pixels(picture)).boxed()
                .collect(Collectors.groupingBy(pixel -> pixel, Collectors.counting()))
                .entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    }

    private ActivityScenario<MyTimeMainActivity> launch() {
        final ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class);
        waitUntil("the list", () -> screen.rowCount() == 1);
        return scenario;
    }

    private static Bitmap read(File picture) {
        return BitmapFactory.decodeFile(picture.getPath());
    }

    private static void assertSomethingIsDrawnOn(Bitmap picture) {
        assertTrue(pixels(picture).length > 0);
        final int first = pixels(picture)[0];
        boolean another = false;
        for (int pixel : pixels(picture)) {
            another |= pixel != first;
        }
        assertTrue("All of it has one colour", another);
    }

    private static int brightness(Bitmap picture) {
        long sum = 0;
        for (int pixel : pixels(picture)) {
            sum += (pixel >> 8) & 0xFF;
        }
        return (int) (sum / pixels(picture).length);
    }

    private static int[] pixels(Bitmap picture) {
        final int[] pixels = new int[picture.getWidth() * picture.getHeight()];
        picture.getPixels(pixels, 0, picture.getWidth(), 0, 0, picture.getWidth(), picture.getHeight());
        return pixels;
    }
}
