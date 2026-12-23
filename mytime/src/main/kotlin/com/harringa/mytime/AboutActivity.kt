package com.harringa.mytime

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.pm.PackageInfoCompat
import com.harringa.mytime.licenses.OpenSourceLicenses
import com.harringa.mytime.ui.AboutScreen
import com.harringa.mytime.ui.MyTimeTheme

/**
 * The About screen (com.harringa.mytime.ui.AboutScreen), with what the system knows about the
 * installed app and the list of libraries that the build wrote.
 */
class AboutActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // As on the main screen
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val licenses = OpenSourceLicenses.load(this)
        val packageInfo = packageInfo()
        val version = getString(
            R.string.aboutVersion,
            packageInfo.versionName,
            PackageInfoCompat.getLongVersionCode(packageInfo),
        )
        setContent {
            MyTimeTheme {
                // Up goes back to the main screen as it was, like Back
                AboutScreen(version = version, licenses = licenses, onUp = ::finish)
            }
        }
    }

    private fun packageInfo(): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
}
