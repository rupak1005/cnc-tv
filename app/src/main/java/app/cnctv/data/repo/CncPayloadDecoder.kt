package app.cnctv.data.repo

import app.cnctv.data.model.RawStreamSpec
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

object CncPayloadDecoder {

    private val B64_LOOKUP = IntArray(256) { -1 }.apply {
        for (c in 'A'..'Z') this[c.code] = c - 'A'
        for (c in 'a'..'z') this[c.code] = c - 'a' + 26
        for (c in '0'..'9') this[c.code] = c - '0' + 52
        this['+'.code] = 62
        this['-'.code] = 62
        this['/'.code] = 63
        this['_'.code] = 63
    }

    /**
     * Decodes a `cnc:` payload and returns the provider name + first raw JSONObject (for live-event catalogs).
     */
    fun decodeRawJson(rawId: String): Pair<String, JSONObject>? {
        if (!rawId.startsWith("cnc:")) return null
        val decodedBytes = decodeBase64Flexible(rawId.substring(4)) ?: return null
        val decodedStr = String(decodedBytes, Charsets.UTF_8)
        val sepIdx = decodedStr.indexOf("::")
        if (sepIdx <= 0) return null
        val provider = decodedStr.substring(0, sepIdx).trim()
        val jsonText = decodedStr.substring(sepIdx + 2).trim()
        if (provider.isEmpty() || !jsonText.startsWith("{")) return null
        return try {
            provider to JSONObject(jsonText)
        } catch (_: Exception) {
            null
        }
    }

    fun decode(rawId: String): Pair<String, List<RawStreamSpec>>? {
        if (!rawId.startsWith("cnc:")) return null
        val b64Part = rawId.substring(4)
        val decodedBytes = decodeBase64Flexible(b64Part) ?: return null
        val decodedStr = String(decodedBytes, Charsets.UTF_8)
        val sepIdx = decodedStr.indexOf("::")
        if (sepIdx <= 0) return null

        val provider = decodedStr.substring(0, sepIdx).trim()
        val jsonText = decodedStr.substring(sepIdx + 2).trim()
        if (provider.isEmpty() || jsonText.isEmpty()) return null

        return try {
            val parsed = JSONTokener(jsonText).nextValue()
            val specs = when (parsed) {
                is JSONArray -> buildList(parsed.length()) {
                    for (i in 0 until parsed.length()) {
                        val obj = parsed.optJSONObject(i) ?: continue
                        parseSpec(obj)?.let(::add)
                    }
                }
                is JSONObject -> listOfNotNull(parseSpec(parsed))
                else -> emptyList()
            }
            if (specs.isEmpty()) null else Pair(provider, specs)
        } catch (_: Exception) {
            null
        }
    }

    private fun cleanOpt(obj: JSONObject, key: String): String {
        if (obj.isNull(key)) return ""
        val v = obj.optString(key, "").trim()
        return if (v.equals("null", ignoreCase = true)) "" else v
    }

    private fun isValidStreamUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("<") || trimmed.startsWith("{error", ignoreCase = true)) return false
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("rtsp://", ignoreCase = true) ||
            trimmed.startsWith("rtsps://", ignoreCase = true) ||
            trimmed.startsWith("rtmp://", ignoreCase = true)
    }

    private fun parseUrlAndHeaders(raw: String): Pair<String, Map<String, String>> {
        val trimmed = raw.trim()
        val pipeIdx = trimmed.indexOf('|')
        if (pipeIdx <= 0) return trimmed to emptyMap()
        val baseUrl = trimmed.substring(0, pipeIdx).trim()
        val headerPart = trimmed.substring(pipeIdx + 1).trim()
        val extra = LinkedHashMap<String, String>()
        for (pair in headerPart.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val k = pair.substring(0, eqIdx).trim()
            val v = pair.substring(eqIdx + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) extra[k] = v
        }
        return baseUrl to extra
    }

    private fun parseSpec(obj: JSONObject): RawStreamSpec? {
        val (rawUrl, urlPipeHeaders) = parseUrlAndHeaders(cleanOpt(obj, "url"))
        val hasBridgeRef = cleanOpt(obj, "slug").isNotEmpty() ||
            cleanOpt(obj, "eventId").isNotEmpty() ||
            cleanOpt(obj, "channelId").isNotEmpty() ||
            obj.optJSONArray("formats") != null
        val url = when {
            isValidStreamUrl(rawUrl) -> rawUrl
            rawUrl.isEmpty() && hasBridgeRef -> ""
            else -> return null
        }
        val headersObj = obj.optJSONObject("headers")
        val headers = LinkedHashMap<String, String>()
        if (headersObj != null && headersObj.length() > 0) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = cleanOpt(headersObj, k)
                if (v.isNotEmpty()) headers[k] = v
            }
        }
        urlPipeHeaders.forEach { (k, v) ->
            if (headers.keys.none { it.equals(k, ignoreCase = true) }) headers[k] = v
        }
        val referer = cleanOpt(obj, "referer").ifBlank { cleanOpt(obj, "Referer") }
        if (referer.isNotEmpty() && headers.keys.none { it.equals("Referer", ignoreCase = true) }) {
            headers["Referer"] = referer
        }
        val rawLicense = extractLicenseMaterial(obj)
        val (licenseUrl, licPipeHeaders) = if (rawLicense.startsWith("http", ignoreCase = true)) {
            parseUrlAndHeaders(rawLicense)
        } else {
            rawLicense to emptyMap()
        }
        licPipeHeaders.forEach { (k, v) ->
            if (headers.keys.none { it.equals(k, ignoreCase = true) }) headers[k] = v
        }
        // Pull headers from nested drm object if present
        for (drmKey in listOf("drm", "drmInfo", "drm_info")) {
            val drmHdrs = obj.optJSONObject(drmKey)?.optJSONObject("headers") ?: continue
            val keys = drmHdrs.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = cleanOpt(drmHdrs, k)
                if (v.isNotEmpty() && headers.keys.none { it.equals(k, ignoreCase = true) }) headers[k] = v
            }
        }
        val userAgent = cleanOpt(obj, "userAgent")
            .ifBlank { cleanOpt(obj, "user_agent") }
            .ifBlank { cleanOpt(obj, "ua") }
            .ifBlank { headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value.orEmpty() }
            .trim()
        val cookie = cleanOpt(obj, "cookie")
            .ifBlank { headers.entries.firstOrNull { it.key.equals("Cookie", ignoreCase = true) }?.value.orEmpty() }
            .trim()
        val title = cleanOpt(obj, "title").ifBlank { cleanOpt(obj, "name") }
        val poster = cleanOpt(obj, "poster").ifBlank { cleanOpt(obj, "logo") }
        val nation = cleanOpt(obj, "nation")
            .ifBlank { cleanOpt(obj, "groupTitle") }
            .ifBlank { cleanOpt(obj, "section") }
            .ifBlank { cleanOpt(obj, "category") }
            .ifBlank { cleanOpt(obj, "cat") }
        return RawStreamSpec(
            url = url,
            title = title,
            poster = poster,
            nation = nation,
            licenseUrl = licenseUrl,
            userAgent = userAgent,
            cookie = cookie,
            headers = headers
        )
    }

    /**
     * Extracts DRM license URL or inline ClearKey material from a stream JSON object.
     * Supports:
     * - Remote license URLs (`licenseUrl`, `license_url`, `license`, `drmLicense`, `drm_license`)
     * - Multi-key maps (`drmKeys`, `drm_keys`, `clearKeys`, `clearkeys`, `keys`)
     * - Single ClearKey fields (`clearKey`, `clearkey`) as string or object
     * - Separate `keyid`/`keyId`/`kid` + `key`/`k` fields combined as `kid:key`
     */
    internal fun extractLicenseMaterial(obj: JSONObject): String {
        val direct = extractLicenseFromSingleObject(obj)
        if (direct.isNotEmpty()) return direct

        // Check nested DRM objects used by third-party manifests (drm, drmInfo, drm_info, behaviorHints.drm)
        for (nestedKey in listOf("drm", "drmInfo", "drm_info")) {
            val nested = obj.optJSONObject(nestedKey) ?: continue
            val fromNested = extractLicenseFromSingleObject(nested)
            if (fromNested.isNotEmpty()) return fromNested
        }
        val hintsDrm = obj.optJSONObject("behaviorHints")?.optJSONObject("drm")
        if (hintsDrm != null) {
            val fromHints = extractLicenseFromSingleObject(hintsDrm)
            if (fromHints.isNotEmpty()) return fromHints
        }
        return ""
    }

    private fun extractLicenseFromSingleObject(obj: JSONObject): String {
        val remoteUrl = listOf("licenseUrl", "license_url", "license", "drmLicense", "drm_license", "licUrl", "lic_url")
            .firstNotNullOfOrNull { k -> cleanOpt(obj, k).takeIf { it.isNotEmpty() } }
        if (remoteUrl != null) return remoteUrl

        for (mapKey in listOf("drmKeys", "drm_keys", "clearKeys", "clearkeys", "keys")) {
            val mapObj = obj.optJSONObject(mapKey)
            if (mapObj != null && mapObj.length() > 0) {
                return mapObj.toString()
            }
            val arrObj = obj.optJSONArray(mapKey)
            if (arrObj != null && arrObj.length() > 0) {
                return JSONObject().put("keys", arrObj).toString()
            }
        }

        for (ckKey in listOf("clearKey", "clearkey")) {
            val ckObj = obj.optJSONObject(ckKey)
            if (ckObj != null && ckObj.length() > 0) {
                return ckObj.toString()
            }
            val ckStr = cleanOpt(obj, ckKey)
            if (ckStr.isNotEmpty()) return ckStr
        }

        val kid = listOf("keyid", "keyId", "key_id", "kid")
            .firstNotNullOfOrNull { k -> cleanOpt(obj, k).takeIf { it.isNotEmpty() } }
        val key = listOf("key", "k")
            .firstNotNullOfOrNull { k -> cleanOpt(obj, k).takeIf { it.isNotEmpty() } }
        if (kid != null && key != null) {
            return "$kid:$key"
        }

        // Only accept bare `key` if it is already a URL, data URI, JSON, or `kid:key` pair
        // (never treat a lone hex key without keyid as an HTTP URL).
        val bareKey = cleanOpt(obj, "key")
        if (bareKey.startsWith("http://", ignoreCase = true) ||
            bareKey.startsWith("https://", ignoreCase = true) ||
            bareKey.startsWith("data:", ignoreCase = true) ||
            bareKey.startsWith("clearkey:", ignoreCase = true) ||
            bareKey.startsWith("{") ||
            bareKey.contains(':')
        ) {
            return bareKey
        }
        return ""
    }

    /**
     * Pure-Kotlin Base64 decoder supporting standard (+/) and URL-safe (-_) alphabets
     * with or without '=' padding, compatible with Android API 24+ and JVM unit tests.
     */
    internal fun decodeBase64Flexible(input: String): ByteArray? {
        val cleanLen = input.indexOf('=').let { if (it >= 0) it else input.length }
        if (cleanLen == 0) return null
        val out = ByteArray((cleanLen * 3) / 4)
        var outIdx = 0
        var buffer = 0
        var bitsLeft = 0

        for (i in 0 until cleanLen) {
            val ch = input[i]
            if (ch == '\n' || ch == '\r' || ch == ' ') continue
            val code = ch.code
            if (code >= 256) return null
            val v = B64_LOOKUP[code]
            if (v < 0) return null
            buffer = (buffer shl 6) or v
            bitsLeft += 6
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                if (outIdx < out.size) {
                    out[outIdx++] = ((buffer shr bitsLeft) and 0xFF).toByte()
                }
            }
        }
        return if (outIdx == out.size) out else out.copyOf(outIdx)
    }
}
