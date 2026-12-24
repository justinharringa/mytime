package com.harringa.mytime.testing

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.harringa.mytime.ui.LocalTotalColors
import com.harringa.mytime.ui.MyTimeTheme
import org.robolectric.Robolectric

/**
 * The colours of a theme, each as an ARGB int.
 *
 * @param roles the colours of Material's colour scheme, by the name of their role: "primary",
 * "onPrimary", "surface" and so on
 */
class ThemeColors internal constructor(
    val roles: Map<String, Int>,
    val totalBelowTarget: Int,
    val totalReachedTarget: Int,
)

/** The app's theme and the colour schemes it chooses from, for the tests in Java. */
object Themes {

    /**
     * What [MyTimeTheme] gives a screen, on this version of Android and with the system set to
     * light or dark as it is. Composed in an activity of its own while [screen] applies.
     */
    @JvmStatic
    fun ofTheApp(screen: Screen): ThemeColors {
        var colors: ThemeColors? = null
        val host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            host.get().setContent {
                MyTimeTheme {
                    val scheme = MaterialTheme.colorScheme
                    val totals = LocalTotalColors.current
                    SideEffect {
                        colors = ThemeColors(
                            rolesOf(scheme),
                            totals.belowTarget.toArgb(),
                            totals.reachedTarget.toArgb(),
                        )
                    }
                }
            }
            screen.settle()
        } finally {
            host.pause().stop().destroy()
        }
        return checkNotNull(colors) { "the theme was not composed" }
    }

    /** The Material library's own light scheme. */
    @JvmStatic
    fun librarysLight(): Map<String, Int> = rolesOf(expressiveLightColorScheme())

    /** The Material library's own dark scheme. */
    @JvmStatic
    fun librarysDark(): Map<String, Int> = rolesOf(darkColorScheme())

    /** The light scheme of the colours that Android 12 and later make from the wallpaper. */
    @JvmStatic
    @RequiresApi(31)
    fun systemsLight(context: Context): Map<String, Int> = rolesOf(dynamicLightColorScheme(context))

    /** The dark scheme of the colours that Android 12 and later make from the wallpaper. */
    @JvmStatic
    @RequiresApi(31)
    fun systemsDark(context: Context): Map<String, Int> = rolesOf(dynamicDarkColorScheme(context))

    // Every role there is, also those of a later Material version: a colour is a value class
    // over a long, and each has a getter with its role in the name ("getPrimary-0d7_KjU")
    private fun rolesOf(scheme: ColorScheme): Map<String, Int> =
        ColorScheme::class.java.methods
            .filter { it.name.startsWith("get") && it.returnType == Long::class.javaPrimitiveType }
            .filter { it.parameterCount == 0 }
            .associate { getter ->
                val role = getter.name.removePrefix("get").substringBefore('-')
                role.replaceFirstChar(Char::lowercaseChar) to
                    Color((getter.invoke(scheme) as Long).toULong()).toArgb()
            }
            .toSortedMap()
            .also { check(it.size >= 30 && "primary" in it && "surface" in it) { "roles: ${it.keys}" } }
}
