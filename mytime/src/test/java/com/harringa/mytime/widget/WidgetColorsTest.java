package com.harringa.mytime.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Build;

import androidx.core.graphics.ColorUtils;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.R;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.ThemeColors;
import com.harringa.mytime.testing.Themes;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** That the widget, which the launcher draws without the app's theme, has the colours of that. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 33, 36})
public class WidgetColorsTest {

    private final Application application = ApplicationProvider.getApplicationContext();

    @Rule
    public final Screen screen = new Screen();

    @Test
    public void theColoursAreThoseOfTheThemeByDay() {
        assertSameAsTheTheme();
    }

    @Test
    public void andByNight() {
        RuntimeEnvironment.setQualifiers("+night");
        assertSameAsTheTheme();
    }

    private void assertSameAsTheTheme() {
        final ThemeColors theme = Themes.ofTheApp(screen);
        assertSame(theme, "onSurface", R.color.widgetOnSurface);
        assertSame(theme, "onSurfaceVariant", R.color.widgetOnSurfaceVariant);
        assertSame(theme, "primary", R.color.widgetPrimary);
        assertSame(theme, "onPrimary", R.color.widgetOnPrimary);
        assertSame(theme, "secondaryContainer", R.color.widgetTonal);
        assertSame(theme, "onSecondaryContainer", R.color.widgetOnTonal);
        final int surface = application.getColor(R.color.widgetSurface);
        if (Build.VERSION.SDK_INT == 33) {
            // Android has none that is the same there, only one that looks like it
            final double[] itsOwn = new double[3];
            final double[] ofTheApp = new double[3];
            ColorUtils.colorToLAB(surface, itsOwn);
            ColorUtils.colorToLAB(theme.getRoles().get("surface"), ofTheApp);
            assertTrue(ColorUtils.distanceEuclidean(itsOwn, ofTheApp) < 8);
        } else {
            assertEquals((int) theme.getRoles().get("surface"), surface);
        }
        assertTrue(ColorUtils.calculateContrast(application.getColor(R.color.widgetOnSurfaceVariant), surface) >= 4.5);
    }

    private void assertSame(ThemeColors theme, String role, int color) {
        assertEquals(role, Integer.toHexString(theme.getRoles().get(role)), Integer.toHexString(application.getColor(color)));
    }
}
