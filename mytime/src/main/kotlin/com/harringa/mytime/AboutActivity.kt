package com.harringa.mytime

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.StyleSpan
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.view.ViewCompat
import com.harringa.mytime.licenses.OpenSourceLicenses
import com.harringa.mytime.licenses.paragraphsOf

/**
 * The app's name, version, licence and source, then the open-source libraries it is built with
 * and the full text of their licences.
 *
 * For TalkBack: every text is a plain TextView without a contentDescription (which would replace
 * the text), each section title is an accessibility heading so the long list and licence text
 * can be skipped, and the link is a URLSpan, which TalkBack announces as a link.
 */
class AboutActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        actionBar?.setDisplayHomeAsUpEnabled(true)

        val licenses = OpenSourceLicenses.load(this)

        markAsHeading(findViewById(R.id.aboutAppName))
        val packageInfo = packageInfo()
        findViewById<TextView>(R.id.aboutVersion).text = getString(
            R.string.aboutVersion,
            packageInfo.versionName,
            PackageInfoCompat.getLongVersionCode(packageInfo),
        )
        findViewById<TextView>(R.id.aboutAppLicense).text =
            getString(R.string.aboutAppLicense, licenses.appLicense.name)
        findViewById<TextView>(R.id.aboutSourceLink).apply {
            // Opens the link's URL on a tap. It also makes the view long-clickable, and older
            // Android versions tell TalkBack so, which then offers a long press that does nothing.
            movementMethod = LinkMovementMethod.getInstance()
            isLongClickable = false
        }

        markAsHeading(findViewById(R.id.aboutLicensesHeading))
        val components = findViewById<ViewGroup>(R.id.aboutComponents)
        for (component in licenses.components) {
            add(components, R.layout.about_component).text = describe(component)
        }
        val licenseTexts = findViewById<ViewGroup>(R.id.aboutLicenseTexts)
        for (license in licenses.licenses) {
            markAsHeading(add(licenseTexts, R.layout.about_heading).apply { text = license.name })
            for (paragraph in paragraphsOf(license.text)) {
                add(licenseTexts, R.layout.about_paragraph).text = paragraph
            }
        }
    }

    // Up goes back to the main screen as it was, like Back. The default would start it again.
    override fun onNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun packageInfo(): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }

    // Name and version in bold, then the coordinates (unless the name already is them) and the
    // licence, each on its own line
    private fun describe(component: OpenSourceLicenses.Component): CharSequence {
        val title = "${component.name} ${component.version}"
        val lines = listOfNotNull(
            title,
            component.coordinates.takeIf { it != component.name },
            component.licenses.joinToString { it.name },
        )
        return SpannableString(lines.joinToString("\n")).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun add(parent: ViewGroup, layout: Int): TextView =
        (layoutInflater.inflate(layout, parent, false) as TextView).also(parent::addView)

    // android:accessibilityHeading only exists from API 28. ViewCompat also covers 26 and 27.
    private fun markAsHeading(view: TextView) = ViewCompat.setAccessibilityHeading(view, true)
}
