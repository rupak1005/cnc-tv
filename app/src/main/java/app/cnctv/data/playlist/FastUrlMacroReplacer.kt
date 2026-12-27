package app.cnctv.data.playlist

import java.net.URLEncoder
import java.util.UUID

/**
 * Pure-Kotlin helper that replaces common FAST / SSAI ad-tech URL macros
 * (bracketed `[MACRO]`, URL-encoded `%5BMACRO%5D`, braced `{MACRO}`, and `REPLACE_ME`)
 * with privacy-friendly deterministic values so public FAST streams (e.g. Xiaomi TV+, TCL Channel)
 * resolve cleanly in ExoPlayer.
 */
object FastUrlMacroReplacer {

    private val SESSION_DEVICE_ID: String = UUID.randomUUID().toString()
    private val BRACKET_OR_BRACE_MACRO = Regex("""(%5B|\[|%7B|\{)([A-Za-z0-9_.\-]+)(%5D|\]|%7D|\})""", RegexOption.IGNORE_CASE)
    private val REPLACE_ME_REGEX = Regex("""\bREPLACE_?ME\b""", RegexOption.IGNORE_CASE)

    fun isPlutoTvUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.contains(".pluto.tv/") || lower.contains("://pluto.tv/")
    }

    fun replace(
        rawUrl: String,
        deviceId: String = SESSION_DEVICE_ID,
        appName: String = "cnctv",
        appBundle: String = "app.cnctv",
        appVersion: String = "2.1.0",
        appStoreUrl: String = "https://play.google.com/store",
        deviceMake: String = "AndroidTV",
        deviceModel: String = "TV",
        width: Int = 1920,
        height: Int = 1080
    ): String {
        if (rawUrl.isBlank()) return rawUrl
        val hasMacroHint = rawUrl.contains("REPLACE", ignoreCase = true) ||
            rawUrl.contains('[') || rawUrl.contains('{') ||
            rawUrl.contains("%5B", ignoreCase = true) || rawUrl.contains("%7B", ignoreCase = true)
        if (!hasMacroHint) return rawUrl

        val encStore = urlEncode(appStoreUrl)
        val values = mapOf(
            "ifa" to deviceId,
            "did" to deviceId,
            "device_id" to deviceId,
            "rdid" to deviceId,
            "ifa_type" to "aaid",
            "app_name" to appName,
            "appname" to appName,
            "app_version" to appVersion,
            "app_bundle" to appBundle,
            "tcl_app_bundle" to appBundle,
            "bundleid" to appBundle,
            "app_store_url" to encStore,
            "tcl_app_store_url" to encStore,
            "device_make" to deviceMake,
            "device_model" to deviceModel,
            "lmt" to "1",
            "dnt" to "1",
            "us_privacy" to "1---",
            "gdpr" to "0",
            "isgdpr" to "0",
            "gdpr_consent" to "",
            "consent" to "",
            "coppa" to "0",
            "player_width" to width.toString(),
            "player_height" to height.toString(),
            "custom" to "",
            "givn" to "",
            "u_paln" to ""
        )

        var result = BRACKET_OR_BRACE_MACRO.replace(rawUrl) { match ->
            val key = match.groupValues[2].lowercase()
            values[key] ?: ""
        }

        if (REPLACE_ME_REGEX.containsMatchIn(result)) {
            result = result
                .replace(Regex("""([?&](?:device\[did\]|did|ifa|rdid)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}$deviceId" }
                .replace(Regex("""([?&](?:device\[dnt\]|dnt|lmt)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}1" }
                .replace(Regex("""([?&](?:us_privacy|pr)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}1---" }
                .replace(Regex("""([?&](?:gdpr|coppa)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}0" }
                .replace(Regex("""([?&](?:ifa_type)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}aaid" }
                .replace(Regex("""([?&](?:app_name)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}$appName" }
                .replace(Regex("""([?&](?:app_bundle)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}$appBundle" }
                .replace(Regex("""([?&](?:app_store_url|url)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}$encStore" }
                .replace(Regex("""([?&](?:device_make)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}$deviceMake" }
                .replace(Regex("""([?&](?:device_model)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)) { m -> "${m.groupValues[1]}$deviceModel" }
                .replace(REPLACE_ME_REGEX, "")
        }

        return result
    }

    private fun urlEncode(value: String): String = try {
        URLEncoder.encode(value, "UTF-8")
    } catch (_: Exception) {
        value
    }
}
