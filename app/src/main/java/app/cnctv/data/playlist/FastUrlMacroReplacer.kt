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

    private val REPLACE_ME_PARAM_REGEX = Regex("""([?&]([A-Za-z0-9_.\[\]-]+)=)REPLACE_?ME""", RegexOption.IGNORE_CASE)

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
        val hasBracket = rawUrl.indexOf('[') >= 0 || rawUrl.indexOf('{') >= 0 ||
            rawUrl.contains("%5B", ignoreCase = true) || rawUrl.contains("%7B", ignoreCase = true)
        val hasReplace = rawUrl.contains("REPLACE", ignoreCase = true)
        if (!hasBracket && !hasReplace) return rawUrl

        val encStore = urlEncode(appStoreUrl)
        var result = if (hasBracket) {
            BRACKET_OR_BRACE_MACRO.replace(rawUrl) { match ->
                val key = match.groupValues[2].lowercase()
                resolveMacroValue(
                    key = key,
                    deviceId = deviceId,
                    appName = appName,
                    appBundle = appBundle,
                    appVersion = appVersion,
                    encStore = encStore,
                    deviceMake = deviceMake,
                    deviceModel = deviceModel,
                    width = width,
                    height = height
                )
            }
        } else {
            rawUrl
        }

        if (hasReplace) {
            result = REPLACE_ME_PARAM_REGEX.replace(result) { match ->
                val prefix = match.groupValues[1]
                val value = when (match.groupValues[2].lowercase()) {
                    "device[did]", "did", "ifa", "rdid" -> deviceId
                    "device[dnt]", "dnt", "lmt" -> "1"
                    "us_privacy", "pr" -> "1---"
                    "gdpr", "coppa" -> "0"
                    "ifa_type" -> "aaid"
                    "app_name" -> appName
                    "app_bundle" -> appBundle
                    "app_store_url", "url" -> encStore
                    "device_make" -> deviceMake
                    "device_model" -> deviceModel
                    else -> ""
                }
                if (value.isEmpty()) prefix else "$prefix$value"
            }
            if (result.contains("REPLACE", ignoreCase = true)) {
                result = REPLACE_ME_REGEX.replace(result, "")
            }
        }

        return result
    }

    private fun resolveMacroValue(
        key: String,
        deviceId: String,
        appName: String,
        appBundle: String,
        appVersion: String,
        encStore: String,
        deviceMake: String,
        deviceModel: String,
        width: Int,
        height: Int
    ): String = when (key) {
        "ifa", "did", "device_id", "rdid" -> deviceId
        "ifa_type" -> "aaid"
        "app_name", "appname" -> appName
        "app_version" -> appVersion
        "app_bundle", "tcl_app_bundle", "bundleid" -> appBundle
        "app_store_url", "tcl_app_store_url" -> encStore
        "device_make" -> deviceMake
        "device_model" -> deviceModel
        "lmt", "dnt" -> "1"
        "us_privacy" -> "1---"
        "gdpr", "isgdpr", "coppa" -> "0"
        "player_width" -> width.toString()
        "player_height" -> height.toString()
        else -> ""
    }

    private fun urlEncode(value: String): String = try {
        URLEncoder.encode(value, "UTF-8")
    } catch (_: Exception) {
        value
    }
}
