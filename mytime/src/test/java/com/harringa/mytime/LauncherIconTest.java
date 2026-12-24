package com.harringa.mytime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/**
 * The launcher icon is adaptive, so a launcher gives it its own shape, and has a monochrome
 * layer, which themed icons (Android 13) are drawn from.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 36})
public class LauncherIconTest {

    private final Application application = ApplicationProvider.getApplicationContext();

    @Test
    public void theAppsIconIsTheAdaptiveOne() {
        assertEquals(R.mipmap.ic_launcher, application.getApplicationInfo().icon);
    }

    // ApplicationInfo keeps android:roundIcon in a field that is not part of the SDK
    @Test
    public void theAppsRoundIconIsDeclared() {
        final int declared = ReflectionHelpers.getField(application.getApplicationInfo(), "roundIconRes");
        assertEquals(R.mipmap.ic_launcher_round, declared);
    }

    @Test
    public void theIconHasEveryLayer() {
        assertEveryLayer(R.mipmap.ic_launcher);
    }

    @Test
    public void theRoundIconHasEveryLayer() {
        assertEveryLayer(R.mipmap.ic_launcher_round);
    }

    private void assertEveryLayer(int icon) {
        final Drawable drawable = application.getDrawable(icon);
        assertTrue(String.valueOf(drawable), drawable instanceof AdaptiveIconDrawable);
        final AdaptiveIconDrawable adaptive = (AdaptiveIconDrawable) drawable;
        assertNotNull(adaptive.getBackground());
        assertNotNull(adaptive.getForeground());
        assertNotNull(adaptive.getMonochrome());
    }
}
