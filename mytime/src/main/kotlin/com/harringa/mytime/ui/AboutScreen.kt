package com.harringa.mytime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.harringa.mytime.R
import com.harringa.mytime.licenses.OpenSourceLicenses
import com.harringa.mytime.licenses.paragraphsOf

/**
 * The app's name, version, licence and source, then the open-source libraries it is built with
 * and the full text of their licences.
 *
 * For TalkBack: every text is a plain text without a contentDescription (which would replace
 * it), each section title is a heading so the long list and licence text can be skipped, and
 * the link is a link over its whole text, which TalkBack announces as one.
 *
 * @param version the installed version, as [R.string.aboutVersion] words it
 * @param onUp called for the arrow in the top bar
 */
@Composable
fun AboutScreen(version: String, licenses: OpenSourceLicenses, onUp: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.aboutTitle), Modifier.testTag(TestTags.SCREEN_TITLE)) },
                navigationIcon = {
                    IconButton(onClick = onUp) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.navigateUp),
                        )
                    }
                },
            )
        },
    ) { padding ->
        // All of it at once rather than row by row as it scrolls into view: it is a hundred
        // or two short texts, and the place the user had scrolled to survives a rotation
        // With a keyboard: once the link has the focus, the keys scroll the text
        val scrollState = rememberScrollState()
        val scope = rememberCoroutineScope()
        val layoutDirection = LocalLayoutDirection.current
        val density = LocalDensity.current
        val step = with(density) { KeyboardScrollStep.toPx() }
        val underNavigationBar = with(density) { padding.calculateBottomPadding().toPx() }
        Column(
            Modifier
                .fillMaxSize()
                // From the bar at the top, not from behind it: what is scrolled to the top,
                // by a key or because it has the focus, can be seen
                .padding(top = padding.calculateTopPadding())
                .testTag(TestTags.ABOUT_CONTENT)
                .scrolledByKeys(
                    scrollState,
                    scope,
                    step = step,
                    // What can be read, less a step, so the eye finds its place again
                    page = { scrollState.viewportSize - underNavigationBar - step },
                )
                .verticalScroll(scrollState)
                // Inside the scrolling, so the text runs on under the navigation bar and its
                // end still comes clear of it
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection),
                    bottom = padding.calculateBottomPadding(),
                )
                .padding(
                    horizontal = dimensionResource(R.dimen.activity_horizontal_margin),
                    vertical = dimensionResource(R.dimen.activity_vertical_margin),
                ),
        ) {
            Heading(stringResource(R.string.app_name), Modifier.testTag(TestTags.ABOUT_APP_NAME))
            Paragraph(version, Modifier.testTag(TestTags.ABOUT_VERSION))
            Paragraph(
                stringResource(R.string.aboutAppLicense, licenses.appLicense.name),
                Modifier.testTag(TestTags.ABOUT_APP_LICENSE),
            )
            SourceLink()

            Heading(
                stringResource(R.string.aboutLicensesHeading),
                Modifier.padding(top = SectionSpacing),
            )
            Paragraph(stringResource(R.string.aboutLicensesIntro))
            for (component in licenses.components) {
                Paragraph(
                    remember(component) { describe(component) },
                    Modifier.testTag(TestTags.ABOUT_COMPONENT),
                )
            }
            for (license in licenses.licenses) {
                Heading(
                    license.name,
                    Modifier
                        .padding(top = SectionSpacing)
                        .testTag(TestTags.ABOUT_LICENSE_NAME),
                )
                for (paragraph in remember(license) { paragraphsOf(license.text) }) {
                    Paragraph(paragraph, Modifier.testTag(TestTags.ABOUT_LICENSE_PARAGRAPH))
                }
            }
        }
    }
}

private val SectionSpacing = 24.dp
private val ParagraphSpacing = 8.dp

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
private fun Paragraph(text: String, modifier: Modifier = Modifier) =
    Paragraph(AnnotatedString(text), modifier)

@Composable
private fun Paragraph(text: AnnotatedString, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = ParagraphSpacing),
        style = MaterialTheme.typography.bodyMedium,
    )
}

// The whole text is the link, so TalkBack reads it and says it is a link. That alone opens it
// on a tap on the text, and from TalkBack's menu of links. Compose does not hand a link to
// accessibility services as something to click, though, so the text is clickable as well: for
// Switch Access, Voice Access and TalkBack's double tap, and for a tap beside the text, in the
// 48dp it is given. A tap on the text itself goes to the link only, so the link opens once.
@Composable
private fun SourceLink() {
    val url = stringResource(R.string.aboutSourceUrl)
    val label = stringResource(R.string.aboutSourceLink)
    val uriHandler = LocalUriHandler.current
    val linkColor = MaterialTheme.colorScheme.primary
    // With a keyboard's focus on it, the link is marked like a selection
    val focusedColor = MaterialTheme.colorScheme.onPrimaryContainer
    val focusedBackground = MaterialTheme.colorScheme.primaryContainer
    val text = remember(url, label, linkColor, focusedColor, focusedBackground) {
        buildAnnotatedString {
            val styles = TextLinkStyles(
                style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                focusedStyle = SpanStyle(color = focusedColor, background = focusedBackground),
            )
            withLink(LinkAnnotation.Url(url, styles)) { append(label) }
        }
    }
    Text(
        text,
        modifier = Modifier
            .testTag(TestTags.ABOUT_SOURCE_LINK)
            .heightIn(min = 48.dp)
            // Not a second stop for a keyboard: the link in the text is the one
            .focusProperties { canFocus = false }
            .clickable {
                try {
                    uriHandler.openUri(url)
                } catch (_: IllegalArgumentException) {
                    // No app to open it with. The link itself does nothing then, either.
                }
            }
            .wrapContentHeight(Alignment.CenterVertically),
        style = MaterialTheme.typography.bodyMedium,
    )
}

// Name and version in bold, then the coordinates (unless the name already is them) and the
// licence, each on its own line. Code that a library bundles has no version of its own.
private fun describe(component: OpenSourceLicenses.Component): AnnotatedString =
    buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(listOf(component.name, component.version).filter(String::isNotEmpty).joinToString(" "))
        }
        if (component.coordinates != component.name) {
            append("\n")
            append(component.coordinates)
        }
        append("\n")
        append(component.licenses.joinToString { it.name })
    }
