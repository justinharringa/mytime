package com.harringa.mytime.testing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;

import org.robolectric.util.ReflectionHelpers;

import java.util.List;

/** What the system draws over a window, of which there is nothing under Robolectric. */
public final class SystemInsets {

    private SystemInsets() {
    }

    /**
     * Tells {@code window} of system bars and a keyboard of these heights, in pixels, as the
     * system would. Let the screen settle after it.
     *
     * @param cutoutAtTheStart the width of a display cutout at the left. Android 11 and later.
     * @param keyboard the height of the keyboard, from the bottom of the window; 0 for none
     * @return the height of the window
     */
    @SuppressWarnings("deprecation") // replaceSystemWindowInsets: what there is before API 30
    public static int give(Window window, int statusBar, int navigationBar, int cutoutAtTheStart, int keyboard) {
        final View decor = window.getDecorView();
        final WindowInsets insets;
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
            // Before Android 11, a bar is what is in the insets and also in the window's "stable"
            // insets: what is only in the first is the keyboard. A view cannot be handed the
            // second, so the window is told.
            final Object root = ReflectionHelpers.callInstanceMethod(decor, "getViewRootImpl");
            final Object attachInfo = ReflectionHelpers.getField(decor, "mAttachInfo");
            for (Rect stable : List.of(
                    ReflectionHelpers.<Rect>getField(attachInfo, "mStableInsets"),
                    ReflectionHelpers.<Rect>getField(root, "mPendingStableInsets"),
                    ReflectionHelpers.<Rect>getField(root, "mDispatchStableInsets"))) {
                stable.set(0, statusBar, 0, navigationBar);
            }
            ReflectionHelpers.setField(root, "mLastWindowInsets", null);
            insets = decor.getRootWindowInsets()
                    .replaceSystemWindowInsets(0, statusBar, 0, Math.max(navigationBar, keyboard));
        }
        assertTrue("the window was not laid out", decor.getWidth() > 0 && decor.getHeight() > 0);
        // Whenever the window hands out insets, which under Robolectric are none: these
        decor.setOnApplyWindowInsetsListener((view, none) -> view.onApplyWindowInsets(insets));
        decor.requestApplyInsets();
        decor.dispatchApplyWindowInsets(insets);
        return decor.getHeight();
    }
}
