package com.harringa.mytime.licenses;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.TreeSet;

/**
 * {@link OpenSourceLicenses#load} reads the list the build generated for this (debug) variant
 * from its runtime classpath, so these tests also cover mytime/oss-licenses.gradle.
 */
@RunWith(RobolectricTestRunner.class)
public class OpenSourceLicensesTest {

    private static final String FLATBUFFERS = "com.google.flatbuffers:flatbuffers-java";

    private static OpenSourceLicenses generated() {
        return OpenSourceLicenses.Companion.load(ApplicationProvider.getApplicationContext());
    }

    private static List<String> coordinatesOf(OpenSourceLicenses licenses) {
        List<String> coordinates = new ArrayList<>();
        for (OpenSourceLicenses.Component component : licenses.getComponents()) {
            coordinates.add(component.getCoordinates());
        }
        return coordinates;
    }

    @Test
    public void listsTheLibrariesTheAppDeclares() {
        List<String> coordinates = coordinatesOf(generated());

        // The dependencies in mytime/build.gradle. A Compose library is published for several
        // platforms, and the one with the code for Android is what the app gets.
        assertTrue(coordinates.toString(), coordinates.contains("androidx.compose.material3:material3-android"));
        assertTrue(coordinates.toString(), coordinates.contains("androidx.activity:activity-compose"));
        assertTrue(coordinates.toString(), coordinates.contains("org.jetbrains.kotlinx:kotlinx-coroutines-android"));
    }

    @Test
    public void listsTheLibrariesThoseBringAlong() {
        List<String> coordinates = coordinatesOf(generated());

        assertTrue(coordinates.toString(), coordinates.contains("org.jetbrains.kotlin:kotlin-stdlib"));
        assertTrue(coordinates.toString(), coordinates.contains("androidx.compose.ui:ui-android"));
        assertTrue(coordinates.toString(), coordinates.contains("androidx.activity:activity"));
        assertTrue(coordinates.toString(), coordinates.contains("org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm"));
        assertTrue(coordinates.toString(), coordinates.contains("androidx.core:core"));
        // Its POM has no <licenses> of its own: they come from its parent POM
        assertTrue(coordinates.toString(), coordinates.contains("com.google.guava:listenablefuture"));
    }

    // emoji2 has FlatBuffers among its own classes, which no POM says. The build knows, and
    // lists it as a library of its own. (BUNDLED in mytime/oss-licenses.gradle; what else a
    // library might carry is tried by the checkOssLicenseRules task.)
    @Test
    public void listsTheCodeThatALibraryCarriesInsideIt() {
        OpenSourceLicenses generated = generated();
        assertTrue(coordinatesOf(generated).contains("androidx.emoji2:emoji2"));

        List<OpenSourceLicenses.Component> flatBuffers = new ArrayList<>();
        for (OpenSourceLicenses.Component component : generated.getComponents()) {
            if (component.getCoordinates().equals(FLATBUFFERS)) {
                flatBuffers.add(component);
            }
        }

        assertEquals(1, flatBuffers.size());
        assertEquals("FlatBuffers (bundled in androidx.emoji2)", flatBuffers.get(0).getName());
        // emoji2 does not say which version it took
        assertEquals("", flatBuffers.get(0).getVersion());
        assertEquals(1, flatBuffers.get(0).getLicenses().size());
        assertEquals("Apache-2.0", flatBuffers.get(0).getLicenses().get(0).getId());
    }

    @Test
    public void leavesOutTheAppsOwnModulesAndWhatOnlyTestsUse() {
        for (String coordinates : coordinatesOf(generated())) {
            assertFalse(coordinates, coordinates.contains("timecalc"));
            assertFalse(coordinates, coordinates.startsWith("junit:"));
            assertFalse(coordinates, coordinates.startsWith("org.robolectric:"));
            assertFalse(coordinates, coordinates.startsWith("androidx.compose.ui:ui-test"));
        }
    }

    @Test
    public void listsEachLibraryOnceSortedByCoordinates() {
        List<String> coordinates = coordinatesOf(generated());

        assertEquals(new ArrayList<>(new TreeSet<>(coordinates)), coordinates);
    }

    @Test
    public void everyLibraryHasANameAVersionAndALicenseWithItsText() {
        OpenSourceLicenses generated = generated();

        for (OpenSourceLicenses.Component component : generated.getComponents()) {
            String coordinates = component.getCoordinates();
            assertFalse(coordinates, component.getName().trim().isEmpty());
            assertFalse(coordinates, component.getName().contains("${"));
            // All but the one that is carried inside another: that has no version of its own
            assertTrue(
                    coordinates + " " + component.getVersion(),
                    component.getVersion().matches(coordinates.equals(FLATBUFFERS) ? "" : "\\d[\\w.+-]*"));
            assertFalse(coordinates, component.getLicenses().isEmpty());
            for (OpenSourceLicenses.License license : component.getLicenses()) {
                assertTrue(coordinates, generated.getLicenses().contains(license));
                assertFalse(coordinates, license.getName().trim().isEmpty());
                assertFalse(coordinates, license.getText().trim().isEmpty());
            }
        }
    }

    @Test
    public void theAppsOwnLicenseIsTheRepositorysLicenseFile() throws IOException {
        OpenSourceLicenses generated = generated();

        assertEquals("Apache-2.0", generated.getAppLicense().getId());
        assertEquals("Apache License 2.0", generated.getAppLicense().getName());
        // Unit tests run in the module directory
        String licenseFile = new String(Files.readAllBytes(Paths.get("../LICENSE")), StandardCharsets.UTF_8);
        assertEquals(licenseFile, generated.getAppLicense().getText());
        assertTrue(generated.getLicenses().contains(generated.getAppLicense()));
    }

    @Test
    public void parsesLibrariesWithSeveralLicenses() {
        OpenSourceLicenses parsed = OpenSourceLicenses.Companion.parse("{"
                + "\"appLicense\": \"B\","
                + "\"licenses\": [{\"id\": \"A\", \"name\": \"License A\", \"text\": \"a\"},"
                + "               {\"id\": \"B\", \"name\": \"License B\", \"text\": \"b\"}],"
                + "\"components\": [{\"name\": \"Lib\", \"coordinates\": \"g:lib\", \"version\": \"1.0\","
                + "                 \"licenses\": [\"A\", \"B\"]}]}");

        assertEquals("License B", parsed.getAppLicense().getName());
        assertEquals(2, parsed.getLicenses().size());
        assertEquals(1, parsed.getComponents().size());
        OpenSourceLicenses.Component lib = parsed.getComponents().get(0);
        assertEquals("Lib", lib.getName());
        assertEquals("g:lib", lib.getCoordinates());
        assertEquals("1.0", lib.getVersion());
        assertEquals(parsed.getLicenses(), lib.getLicenses());
        assertSame(parsed.getAppLicense(), lib.getLicenses().get(1));
        assertEquals("a", lib.getLicenses().get(0).getText());
    }

    // The build never writes these; better to fail loudly than to show a library without a licence
    @Test
    public void rejectsALicenseThatHasNoText() {
        assertThrows(NoSuchElementException.class, () -> OpenSourceLicenses.Companion.parse("{"
                + "\"appLicense\": \"A\","
                + "\"licenses\": [{\"id\": \"A\", \"name\": \"License A\", \"text\": \"a\"}],"
                + "\"components\": [{\"name\": \"Lib\", \"coordinates\": \"g:lib\", \"version\": \"1.0\","
                + "                 \"licenses\": [\"Unknown\"]}]}"));
        assertThrows(NoSuchElementException.class, () -> OpenSourceLicenses.Companion.parse(
                "{\"appLicense\": \"Unknown\", \"licenses\": [], \"components\": []}"));
        assertThrows(JSONException.class, () -> OpenSourceLicenses.Companion.parse(
                "{\"appLicense\": \"A\", \"licenses\": [{\"id\": \"A\", \"name\": \"License A\"}], \"components\": []}"));
    }

    @Test
    public void paragraphsLoseTheirLineBreaksAndIndentation() {
        String text = "        Apache License\n"
                + "   Version 2.0\n"
                + "\n"
                + "   1. Definitions.\n"
                + "\n"
                + "      \"License\" shall mean the terms and conditions for use,\n"
                + "      and distribution as defined by this document.\n";

        assertEquals(
                List.of(
                        "Apache License Version 2.0",
                        "1. Definitions.",
                        "\"License\" shall mean the terms and conditions for use, and distribution as defined by this document."),
                OpenSourceLicensesKt.paragraphsOf(text));
    }

    @Test
    public void paragraphsAreSplitAtAnyRunOfBlankLines() {
        assertEquals(List.of("one", "two", "three"),
                OpenSourceLicensesKt.paragraphsOf("\n\none\n   \n\t\n\ntwo\r\n\r\nthree\n\n"));
        assertEquals(List.of(), OpenSourceLicensesKt.paragraphsOf(" \n\n "));
    }

    @Test
    public void paragraphsKeepEveryWordOfTheLicense() throws IOException {
        String licenseFile = new String(Files.readAllBytes(Paths.get("../LICENSE")), StandardCharsets.UTF_8);

        List<String> paragraphs = OpenSourceLicensesKt.paragraphsOf(licenseFile);

        assertEquals(licenseFile.trim().replaceAll("\\s+", " "), String.join(" ", paragraphs));
        assertTrue("paragraphs: " + paragraphs.size(), paragraphs.size() > 30);
    }
}
