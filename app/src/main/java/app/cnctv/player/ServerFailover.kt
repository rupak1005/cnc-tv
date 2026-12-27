package app.cnctv.player

import app.cnctv.data.model.Channel
import app.cnctv.data.model.StreamSource
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * Pure-Kotlin helper to normalize ClearKey DRM payloads for MPEG-DASH (.mpd) playback.
 * Supports:
 * - Standard W3C ClearKey JWK JSON (`{"keys":[{"kty":"oct","k":"...","kid":"..."}]}`)
 * - Inline or remote `kid:key` hex pairs (comma- or newline-separated for multi-key streams)
 * - `clearkey://kid:key` or `keyId:key` strings passed directly in `licenseUrl`
 */
object ClearKeyFormatter {

    private val HEX_PAIR_REGEX = Regex("^[0-9a-fA-F-]{16,72}:[0-9a-fA-F-]{16,72}$")
    private val B64_PAIR_REGEX = Regex("^[A-Za-z0-9+/_-]{16,44}={0,2}:[A-Za-z0-9+/_-]{16,44}={0,2}$")
    private val B64_TOKEN_REGEX = Regex("^[A-Za-z0-9+/_-]{16,44}={0,2}$")
    private const val B64URL_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /**
     * If [rawLicense] already contains inline ClearKey material (JSON or hex `kid:key` pair(s)),
     * returns normalized W3C ClearKey JWK JSON bytes ready for ExoPlayer's ClearKey CDM.
     * Returns `null` if [rawLicense] is an HTTP(S) URL that must be fetched remotely.
     */
    fun tryParseInlineLicense(rawLicense: String): ByteArray? {
        val trimmed = rawLicense.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val stripped = when {
            trimmed.startsWith("data:", ignoreCase = true) -> {
                val payload = trimmed.substringAfter(',', "")
                val meta = trimmed.substringBefore(',')
                if (payload.isEmpty()) return null
                return if (meta.contains(";base64", ignoreCase = true)) {
                    val decoded = app.cnctv.data.repo.CncPayloadDecoder.decodeBase64Flexible(payload)
                        ?: return null
                    normalizeLicenseResponse(decoded) ?: decoded
                } else {
                    normalizeLicenseResponse(payload.toByteArray(Charsets.UTF_8))
                }
            }
            trimmed.startsWith("clearkey:", ignoreCase = true) ->
                trimmed.substringAfter(':').trimStart('/')
            else -> trimmed
        }
        return normalizeLicenseResponse(stripped.toByteArray(Charsets.UTF_8))
    }

    /**
     * Normalizes a remote ClearKey license response body into W3C JWK JSON if it is
     * raw `kid:key` hex text; otherwise returns [bytes] unchanged when already valid JSON.
     */
    fun normalizeLicenseResponse(bytes: ByteArray): ByteArray? {
        if (bytes.isEmpty()) return null
        val text = String(bytes, Charsets.UTF_8).trim()
        if (text.isEmpty()) return null

        // Already a JSON object (W3C ClearKey JWK or { "kid": "key" } map)
        if (text.startsWith("{")) {
            return try {
                val obj = JSONObject(text)
                if (obj.has("keys")) {
                    val rawKeys = obj.optJSONArray("keys") ?: return null
                    if (rawKeys.length() == 0) return null
                    val normalizedKeys = JSONArray()
                    for (i in 0 until rawKeys.length()) {
                        val item = rawKeys.optJSONObject(i) ?: continue
                        val rawKid = item.optString("kid", "").trim()
                        val rawK = item.optString("k", "").trim()
                        if (rawKid.isEmpty() || rawK.isEmpty()) continue
                        val normKid = normalizeKeyMaterial(rawKid)
                        val normK = normalizeKeyMaterial(rawK)
                        normalizedKeys.put(
                            JSONObject().apply {
                                put("kty", item.optString("kty", "oct").ifBlank { "oct" })
                                put("kid", normKid)
                                put("k", normK)
                            }
                        )
                    }
                    if (normalizedKeys.length() == 0) return null
                    JSONObject().apply {
                        put("keys", normalizedKeys)
                        put("type", obj.optString("type", "temporary").ifBlank { "temporary" })
                    }.toString().toByteArray(Charsets.UTF_8)
                } else {
                    val normKeys = JSONArray()
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val kid = keys.next().trim()
                        val key = obj.optString(kid, "").trim()
                        if (kid.isEmpty() || key.isEmpty()) continue
                        if (isValidKeyToken(kid) && isValidKeyToken(key)) {
                            normKeys.put(
                                JSONObject().apply {
                                    put("kty", "oct")
                                    put("kid", normalizeKeyMaterial(kid))
                                    put("k", normalizeKeyMaterial(key))
                                }
                            )
                        }
                    }
                    if (normKeys.length() > 0) {
                        JSONObject().apply {
                            put("keys", normKeys)
                            put("type", "temporary")
                        }.toString().toByteArray(Charsets.UTF_8)
                    } else {
                        null
                    }
                }
            } catch (_: Exception) {
                null
            }
        }

        // Plaintext `kid:key` pair(s) (hex OR Base64/Base64URL), separated by comma/semicolon/whitespace
        val tokens = text.split(',', ';', '\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty() || !tokens.all { HEX_PAIR_REGEX.matches(it) || B64_PAIR_REGEX.matches(it) }) {
            return null
        }
        val normKeys = JSONArray()
        for (token in tokens) {
            val parts = token.split(':')
            if (parts.size != 2) continue
            val rawKid = parts[0].trim()
            val rawKey = parts[1].trim()
            if (isValidKeyToken(rawKid) && isValidKeyToken(rawKey)) {
                normKeys.put(
                    JSONObject().apply {
                        put("kty", "oct")
                        put("kid", normalizeKeyMaterial(rawKid))
                        put("k", normalizeKeyMaterial(rawKey))
                    }
                )
            }
        }
        return if (normKeys.length() == 0) null else JSONObject().apply {
            put("keys", normKeys)
            put("type", "temporary")
        }.toString().toByteArray(Charsets.UTF_8)
    }

    private fun isValidKeyToken(raw: String): Boolean {
        val cleanHex = raw.replace("-", "")
        if (isHex(cleanHex) && cleanHex.length in 16..72) return true
        return B64_TOKEN_REGEX.matches(raw)
    }

    /**
     * Converts a key or key ID string into strictly unpadded Base64URL as required by
     * Android's FrameworkMediaDrm ClearKey CDM.
     * - 32-char (or even-length) hex strings are decoded to raw bytes first.
     * - Standard Base64 strings have `+`/`/` converted to `-`/`_` and `=` padding stripped.
     */
    private fun normalizeKeyMaterial(raw: String): String {
        val cleanHex = raw.replace("-", "")
        if (cleanHex.length == 32 && isHex(cleanHex)) {
            return base64UrlEncode(hexToBytes(cleanHex))
        }
        return raw.replace('+', '-').replace('/', '_').trimEnd('=')
    }

    fun buildJwkJson(hexPairs: List<Pair<String, String>>): String {
        val keysArr = JSONArray()
        for ((kidHex, keyHex) in hexPairs) {
            val kidB64 = base64UrlEncode(hexToBytes(kidHex))
            val keyB64 = base64UrlEncode(hexToBytes(keyHex))
            keysArr.put(
                JSONObject().apply {
                    put("kty", "oct")
                    put("kid", kidB64)
                    put("k", keyB64)
                }
            )
        }
        return JSONObject().apply {
            put("keys", keysArr)
            put("type", "temporary")
        }.toString()
    }

    private fun isHex(s: String): Boolean =
        s.isNotEmpty() && s.length % 2 == 0 && s.all {
            it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'
        }

    internal fun hexToBytes(hex: String): ByteArray {
        val clean = if (hex.length % 2 == 0) hex else "0$hex"
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val hi = hexDigit(clean[i * 2])
            val lo = hexDigit(clean[i * 2 + 1])
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> 0
    }

    internal fun base64UrlEncode(data: ByteArray): String {
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val hasB1 = i + 1 < data.size
            val b1 = if (hasB1) data[i + 1].toInt() and 0xFF else 0
            val hasB2 = i + 2 < data.size
            val b2 = if (hasB2) data[i + 2].toInt() and 0xFF else 0

            sb.append(B64URL_CHARS[b0 shr 2])
            sb.append(B64URL_CHARS[((b0 and 0x03) shl 4) or (b1 shr 4)])
            if (hasB1) {
                sb.append(B64URL_CHARS[((b1 and 0x0F) shl 2) or (b2 shr 6)])
            }
            if (hasB2) {
                sb.append(B64URL_CHARS[b2 and 0x3F])
            }
            i += 3
        }
        return sb.toString()
    }
}

/**
 * Lightweight, thread-safe circuit breaker & server health tracker for automatic server failover.
 *
 * When a server host or provider fails repeatedly, it enters a temporary cooldown window so
 * subsequent tunes immediately route to healthy backup servers first while still falling back
 * to the cooled-down server if no healthy server is available.
 */
class ServerHealthTracker(
    private val failureThreshold: Int = DEFAULT_FAILURE_THRESHOLD,
    private val baseCooldownMs: Long = DEFAULT_BASE_COOLDOWN_MS,
    private val maxCooldownMs: Long = DEFAULT_MAX_COOLDOWN_MS
) {

    private data class HealthEntry(
        var consecutiveFailures: Int = 0,
        var cooldownUntilMs: Long = 0L,
        var lastFailureMs: Long = 0L,
        var lastSuccessMs: Long = 0L,
        var smoothedLatencyMs: Long = Long.MAX_VALUE
    )

    private val entries = HashMap<String, HealthEntry>()

    @Synchronized
    fun recordFailure(serverKey: String, nowMs: Long = System.currentTimeMillis()) {
        if (serverKey.isBlank()) return
        val key = serverKey.lowercase().trim()
        val entry = entries.getOrPut(key) { HealthEntry() }
        entry.consecutiveFailures++
        entry.lastFailureMs = nowMs
        if (entry.consecutiveFailures >= failureThreshold) {
            val exponent = (entry.consecutiveFailures - failureThreshold).coerceIn(0, 4)
            val cooldown = (baseCooldownMs shl exponent).coerceAtMost(maxCooldownMs)
            entry.cooldownUntilMs = nowMs + cooldown
        }
    }

    @Synchronized
    fun recordSuccess(
        serverKey: String,
        nowMs: Long = System.currentTimeMillis(),
        latencyMs: Long = -1L
    ) {
        if (serverKey.isBlank()) return
        val key = serverKey.lowercase().trim()
        val entry = entries.getOrPut(key) { HealthEntry() }
        entry.consecutiveFailures = 0
        entry.cooldownUntilMs = 0L
        entry.lastSuccessMs = nowMs
        if (latencyMs in 1L..30_000L) {
            entry.smoothedLatencyMs = if (entry.smoothedLatencyMs == Long.MAX_VALUE) {
                latencyMs
            } else {
                (entry.smoothedLatencyMs * 2L + latencyMs) / 3L
            }
        }
    }

    @Synchronized
    fun getLatencyMs(serverKey: String): Long {
        if (serverKey.isBlank()) return Long.MAX_VALUE
        return entries[serverKey.lowercase().trim()]?.smoothedLatencyMs ?: Long.MAX_VALUE
    }

    @Synchronized
    fun isDegraded(serverKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (serverKey.isBlank()) return false
        val entry = entries[serverKey.lowercase().trim()] ?: return false
        return entry.cooldownUntilMs > nowMs
    }

    @Synchronized
    fun failureCount(serverKey: String): Int {
        if (serverKey.isBlank()) return 0
        return entries[serverKey.lowercase().trim()]?.consecutiveFailures ?: 0
    }

    @Synchronized
    fun reset() {
        entries.clear()
    }

    /**
     * Reorders already-prioritized candidates so healthy servers are always attempted before
     * temporarily degraded servers, preserving relative priority within each tier.
     */
    @Synchronized
    fun rankCandidates(
        candidates: List<PlaybackCandidate>,
        nowMs: Long = System.currentTimeMillis()
    ): List<PlaybackCandidate> {
        if (candidates.size <= 1) return candidates
        val healthy = ArrayList<PlaybackCandidate>(candidates.size)
        val degraded = ArrayList<PlaybackCandidate>()
        for (c in candidates) {
            val hostKey = extractHostKey(c.url)
            val providerKey = providerKey(c.provider)
            if (isDegraded(hostKey, nowMs) || isDegraded(providerKey, nowMs)) {
                degraded.add(c)
            } else {
                healthy.add(c)
            }
        }
        if (degraded.isEmpty()) {
            // Within healthy tier, nudge faster-measured hosts ahead when latency data exists
            val hasLatency = healthy.any { getLatencyMs(extractHostKey(it.url)) < Long.MAX_VALUE }
            return if (!hasLatency) candidates else healthy.sortedBy { c ->
                val l = getLatencyMs(extractHostKey(c.url))
                if (l < Long.MAX_VALUE) l else 5_000L
            }
        }
        val sortedHealthy = healthy.sortedBy { c ->
            val l = getLatencyMs(extractHostKey(c.url))
            if (l < Long.MAX_VALUE) l else 5_000L
        }
        return sortedHealthy + degraded
    }

    /**
     * Reorders channel sources (for bridge fallback) so healthy addon hosts & providers run first.
     */
    @Synchronized
    fun rankSourcePairs(
        sources: List<Pair<Int, StreamSource>>,
        nowMs: Long = System.currentTimeMillis()
    ): List<Pair<Int, StreamSource>> {
        if (sources.size <= 1) return sources
        val healthy = ArrayList<Pair<Int, StreamSource>>(sources.size)
        val degraded = ArrayList<Pair<Int, StreamSource>>()
        for (pair in sources) {
            val src = pair.second
            val hostKey = extractHostKey(src.addonBase)
            val provKey = providerKey(src.provider)
            if (isDegraded(hostKey, nowMs) || isDegraded(provKey, nowMs)) {
                degraded.add(pair)
            } else {
                healthy.add(pair)
            }
        }
        return if (degraded.isEmpty()) sources else healthy + degraded
    }

    @Synchronized
    fun recordCandidateOutcome(
        candidate: PlaybackCandidate,
        succeeded: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        latencyMs: Long = -1L
    ) {
        val hostKey = extractHostKey(candidate.url)
        val provKey = providerKey(candidate.provider)
        if (succeeded) {
            recordSuccess(hostKey, nowMs, latencyMs)
            recordSuccess(provKey, nowMs, latencyMs)
        } else {
            recordFailure(hostKey, nowMs)
        }
    }

    companion object {
        const val DEFAULT_FAILURE_THRESHOLD = 2
        const val DEFAULT_BASE_COOLDOWN_MS = 90_000L // 1.5 min
        const val DEFAULT_MAX_COOLDOWN_MS = 600_000L // 10 min

        fun providerKey(provider: String): String =
            if (provider.isBlank()) "" else "provider:${provider.lowercase().trim()}"

        fun extractHostKey(url: String): String {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return ""
            return try {
                val host = URI(trimmed).host
                if (!host.isNullOrBlank()) "host:${host.lowercase()}" else ""
            } catch (_: Exception) {
                ""
            }
        }

        fun extractHostDisplay(url: String): String {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return ""
            return try {
                URI(trimmed).host?.lowercase().orEmpty()
            } catch (_: Exception) {
                ""
            }
        }

        fun distinctServerSummary(channel: Channel): Int {
            val hosts = HashSet<String>()
            for (src in channel.sources) {
                extractHostKey(src.addonBase).takeIf { it.isNotEmpty() }?.let(hosts::add)
                for (sp in src.streams) {
                    extractHostKey(sp.url).takeIf { it.isNotEmpty() }?.let(hosts::add)
                }
            }
            return hosts.size
        }
    }
}

/**
 * Pure-Kotlin helper for classifying HTTP failure codes and detecting whether a
 * manifest refresh delivered updated stream URLs/cookies for a channel.
 */
object HttpStatusHelper {
    private val NON_RETRYABLE_CLIENT_CODES = setOf(401, 403, 404, 410)
    private val STALE_AUTH_CODES = setOf(401, 403, 410)

    fun isNonRetryableClientStatus(statusCode: Int): Boolean =
        statusCode in NON_RETRYABLE_CLIENT_CODES

    fun isStaleAuthStatus(statusCode: Int): Boolean =
        statusCode in STALE_AUTH_CODES

    fun formatFailureMessage(statusCode: Int): String = when {
        statusCode == 401 -> "Auth required (HTTP 401)"
        statusCode == 403 -> "Server refused stream (HTTP 403)"
        statusCode == 404 -> "Stream not found (HTTP 404)"
        statusCode == 410 -> "Link expired (HTTP 410)"
        statusCode == 429 -> "Too many requests (HTTP 429)"
        statusCode in 500..599 -> "Server error (HTTP $statusCode)"
        statusCode in 400..499 -> "Server refused stream (HTTP $statusCode)"
        else -> "Server refused stream"
    }

    fun hasDifferentStreams(oldChannel: Channel, newChannel: Channel): Boolean {
        val oldSig = streamSignature(oldChannel)
        val newSig = streamSignature(newChannel)
        return newSig.isNotEmpty() && oldSig != newSig
    }

    private fun streamSignature(ch: Channel): Set<String> {
        val out = LinkedHashSet<String>()
        for (src in ch.sources) {
            out.add("src:${src.provider}|${src.rawCncId}")
            for (st in src.streams) {
                out.add("st:${st.url}|${st.cookie}|${st.licenseUrl}")
            }
        }
        return out
    }
}
