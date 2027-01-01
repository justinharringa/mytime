package com.harringa.mytime.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * The colours of a day's total, which Material's colour scheme has no roles for.
 *
 * @param belowTarget for a total under the target, and for a day that is missing a check-in
 * @param reachedTarget for a total that has reached the target
 */
@Immutable
class TotalColors(val belowTarget: Color, val reachedTarget: Color)

// Every colour the app names itself is in this file, but for those of the widget on the home screen, which are the
// theme's once more (res/values/widget_colors.xml). The rest come from the colour scheme.
//
// Both pairs have a contrast of at least 4.5:1 (WCAG AA) on any background the theme can give a
// row: the system's colours are made from the wallpaper, but their lightness is fixed, and
// ThemeTest checks these against the whole range of it. The red and the green of a pair are
// about equally light, so someone who cannot tell them apart needs the check mark that a total
// at the target also gets.
private val DayTotalColors = TotalColors(
    belowTarget = Color(0xFFB3261E),
    reachedTarget = Color(0xFF1B6B2C),
)
private val NightTotalColors = TotalColors(
    belowTarget = Color(0xFFF2B8B5),
    reachedTarget = Color(0xFF8FD88A),
)

/** The [TotalColors] of the theme: read it as `LocalTotalColors.current` inside [MyTimeTheme]. */
val LocalTotalColors = staticCompositionLocalOf<TotalColors> {
    error("No TotalColors: the content is not inside MyTimeTheme")
}

/**
 * The app's theme: Material 3 Expressive, light or dark as the system is set (Android has that
 * setting from version 10), in the colours the system makes from the wallpaper where it does
 * (Android 12 and later) and in Material's own elsewhere.
 */
@Composable
fun MyTimeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> darkColorScheme()
        else -> expressiveLightColorScheme()
    }
    CompositionLocalProvider(
        LocalTotalColors provides if (dark) NightTotalColors else DayTotalColors,
    ) {
        MaterialExpressiveTheme(colorScheme = colorScheme, content = content)
    }
}
