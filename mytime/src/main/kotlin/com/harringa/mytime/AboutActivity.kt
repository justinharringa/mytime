package com.harringa.mytime

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.URLSpan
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
 * can be skipped, and the link is a URLSpan over its whole text, which TalkBack announces as a
 * link, in a view that opens it on a click, however the click arrives.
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
        // The view opens its link, not a LinkMovementMethod: that only answers a touch on the
        // link, where Switch Access, Voice Access, a keyboard and (depending on its version)
        // TalkBack click the view. Having both would open the link twice on a tap.
        findViewById<TextView>(R.id.aboutSourceLink).setOnClickListener { view ->
            val text = (view as TextView).text as Spanned
            text.getSpans(0, text.length, URLSpan::class.java).single().onClick(view)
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
