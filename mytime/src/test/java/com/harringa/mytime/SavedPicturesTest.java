package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.openTimePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;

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
import java.util.List;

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

    // A dialog has a window of its own
    @Test
    @Config(sdk = {28, 36}, qualifiers = PickerScreens.PHONE)
    public void aDialogHasAPictureOfItsOwn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openTimePicker(screen);

            final List<File> pictures = screen.savePictures("test-dialog");

            assertEquals(2, pictures.size());
            for (File picture : pictures) {
                assertSomethingIsDrawnOn(read(picture));
            }
        }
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
