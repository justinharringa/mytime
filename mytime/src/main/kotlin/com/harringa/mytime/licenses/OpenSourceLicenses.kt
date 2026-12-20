package com.harringa.mytime.licenses

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

private const val ASSET = "open_source_licenses.json"

/**
 * The open-source libraries in this build and their licences.
 *
 * Read from an asset that the build writes from the build's own runtime classpath
 * (`mytime/oss-licenses.gradle`), so it always matches what is in the app.
 *
 * @param appLicense the licence of the app itself
 * @param components the libraries, sorted by their coordinates
 * @param licenses every licence named by [appLicense] or [components], each once
 */
class OpenSourceLicenses(
    val appLicense: License,
    val components: List<Component>,
    val licenses: List<License>,
) {

    /** @param id the SPDX identifier, such as `Apache-2.0` */
    class License(val id: String, val name: String, val text: String)

    /**
     * @param name what the library calls itself, or its coordinates when it gives no name
     * @param coordinates `group:artifact`
     */
    class Component(
        val name: String,
        val coordinates: String,
        val version: String,
        val licenses: List<License>,
    )

    companion object {

        fun load(context: Context): OpenSourceLicenses =
            parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })

        /** @throws org.json.JSONException or [NoSuchElementException] if [json] is not what the build writes */
        fun parse(json: String): OpenSourceLicenses {
            val root = JSONObject(json)
            val licenses = root.getJSONArray("licenses").objects().map {
                License(it.getString("id"), it.getString("name"), it.getString("text"))
            }
            val licensesById = licenses.associateBy { it.id }
            val components = root.getJSONArray("components").objects().map { component ->
                Component(
                    name = component.getString("name"),
                    coordinates = component.getString("coordinates"),
                    version = component.getString("version"),
                    licenses = component.getJSONArray("licenses").strings().map(licensesById::getValue),
                )
            }
            return OpenSourceLicenses(
                appLicense = licensesById.getValue(root.getString("appLicense")),
                components = components,
                licenses = licenses,
            )
        }
    }
}

/**
 * The paragraphs of a licence text, without the line breaks inside them.
 *
 * Licence texts are wrapped and indented for an 80-column page, which a phone screen would wrap
 * a second time. Every word is kept, in order; white space between words becomes one space.
 */
fun paragraphsOf(licenseText: String): List<String> =
    licenseText.lines()
        .joinToString("\n") { it.trim() }
        .split(Regex("\n{2,}"))
        .map { it.trim().replace(Regex("\\s+"), " ") }
        .filter { it.isNotEmpty() }

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)

private fun JSONArray.strings(): List<String> = (0 until length()).map(::getString)
