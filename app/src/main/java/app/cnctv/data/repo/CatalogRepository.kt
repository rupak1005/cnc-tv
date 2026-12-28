package app.cnctv.data.repo

import app.cnctv.data.lang.LanguageClassifier
import app.cnctv.data.model.Channel
import app.cnctv.data.model.FilterMode
import app.cnctv.data.model.RawStreamSpec
import app.cnctv.data.model.RefreshInterval
import app.cnctv.data.model.StreamSource
import app.cnctv.data.playlist.CustomPlaylistRepository
import app.cnctv.data.playlist.ParsedM3uChannel
import app.cnctv.data.playlist.PublicIptvRepository
import app.cnctv.data.playlist.SamsungTvPlusRepository
import app.cnctv.data.playlist.TclChannelRepository
import app.cnctv.data.playlist.XiaomiTvPlusRepository
import app.cnctv.data.playlist.ZeeRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

interface HttpStreamFetcher {
    fun openStream(url: String): InputStream
}

data class ExtraPlaylistConfig(
    val zeeEnabled: Boolean = false,
    val samsungEnabled: Boolean = false,
    val samsungRegion: String = SamsungTvPlusRepository.DEFAULT_REGION,
    val xiaomiEnabled: Boolean = false,
    val xiaomiRegion: String = "all",
    val tclEnabled: Boolean = false,
    val tclRegion: String = "all",
    val publicIptvEnabled: Boolean = true,
    val publicIptvCountry: String = PublicIptvRepository.DEFAULT_COUNTRY,
    val customPlaylistUrls: List<String> = emptyList()
) {
    fun hasAnyEnabled(): Boolean =
        zeeEnabled || samsungEnabled || xiaomiEnabled || tclEnabled ||
            publicIptvEnabled || customPlaylistUrls.isNotEmpty()
}

class DefaultHttpStreamFetcher : HttpStreamFetcher {
    override fun openStream(url: String): InputStream {
        var currentUrl = url
        var redirects = 0
        while (true) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "cnc-tv/1.0 (AndroidTV)")
                setRequestProperty("Accept-Encoding", "gzip")
            }
            val code = conn.responseCode
            if (code in 301..308 && code != 304 && redirects < MAX_REDIRECTS) {
                val location = conn.getHeaderField("Location").orEmpty().trim()
                conn.disconnect()
                if (location.isNotEmpty()) {
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IllegalStateException("HTTP $code for $currentUrl")
            }
            val raw = java.io.BufferedInputStream(conn.inputStream, 32 * 1024)
            val encoding = conn.contentEncoding.orEmpty()
            val decoded: InputStream = if (encoding.equals("gzip", ignoreCase = true) && !currentUrl.endsWith(".gz", ignoreCase = true)) {
                GZIPInputStream(raw)
            } else {
                raw
            }
            return object : java.io.FilterInputStream(decoded) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        conn.disconnect()
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_REDIRECTS = 5
    }
}

class CatalogRepository(
    private val cacheFile: File,
    private val classifier: LanguageClassifier,
    private val fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
) {

    private class MutableMergedChannel(
        val name: String,
        val normalizedName: String,
        val category: String,
        val isHd: Boolean,
        var poster: String,
        val languages: LinkedHashSet<String>,
        val sources: MutableList<StreamSource>
    )

    fun loadCachedCatalogs(): List<Channel> {
        if (!cacheFile.exists() || cacheFile.length() == 0L) return emptyList()
        return try {
            java.io.BufferedInputStream(cacheFile.inputStream(), 32 * 1024).use { bis ->
                bis.mark(5)
                val b0 = bis.read()
                val b1 = bis.read()
                val b2 = bis.read()
                val b3 = bis.read()
                val b4 = bis.read()
                if (b0 == 'C'.code && b1 == 'N'.code && b2 == 'C'.code && b3 == 'T'.code && b4 == BINARY_CACHE_VERSION) {
                    readBinaryCatalog(java.io.DataInputStream(bis))
                } else {
                    bis.reset()
                    readJsonCatalog(bis)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun readJsonCatalog(stream: InputStream): List<Channel> {
        val result = ArrayList<Channel>(512)
        stream.bufferedReader(Charsets.UTF_8).use { reader ->
            val firstLine = reader.readLine()?.trim() ?: return emptyList()
            if (firstLine.startsWith("[")) {
                // Legacy JSONArray cache fallback
                val rest = reader.readText()
                val arr = JSONArray(firstLine + rest)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    deserializeChannel(obj)?.let(result::add)
                }
            } else {
                if (firstLine.isNotEmpty()) {
                    deserializeChannel(JSONObject(firstLine))?.let(result::add)
                }
                var line = reader.readLine()
                while (line != null) {
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        deserializeChannel(JSONObject(trimmed))?.let(result::add)
                    }
                    line = reader.readLine()
                }
            }
        }
        return result
    }

    fun refreshFromManifests(
        manifestUrls: List<String>,
        allowPartial: Boolean = false,
        extraPlaylists: ExtraPlaylistConfig? = null
    ): Result<List<Channel>> {
        val mergedMap = LinkedHashMap<String, MutableMergedChannel>(2048)
        var anyError: Throwable? = null
        var succeededCount = 0

        val hasExtras = extraPlaylists != null && extraPlaylists.hasAnyEnabled()
        // Kick off extra playlists AND Jio channel index in parallel with manifest fetch
        // so full app refresh (including heavy 20k playlists) completes well within 20 seconds.
        val parallelExec = Executors.newFixedThreadPool(2)
        val extrasFuture = if (hasExtras) {
            parallelExec.submit(Callable<List<ParsedM3uChannel>> {
                try { fetchExtraPlaylists(extraPlaylists!!) } catch (_: Throwable) { emptyList() }
            })
        } else null
        val jioFuture = parallelExec.submit(Callable<Map<String, JioMeta>> {
            try { fetchJioNumberIndex() } catch (_: Throwable) { emptyMap() }
        })

        try {
            for (rawManifestUrl in manifestUrls) {
                val manifestUrl = rawManifestUrl.trim()
                if (manifestUrl.isEmpty()) continue
                try {
                    val addonBase = deriveAddonBase(manifestUrl)
                    val manifestText = fetcher.openStream(manifestUrl).use {
                        it.bufferedReader(Charsets.UTF_8).readText()
                    }
                    val manifestJson = JSONObject(manifestText)
                    val catalogsArr = manifestJson.optJSONArray("catalogs") ?: continue

                    val tvCatalogIds = ArrayList<String>(catalogsArr.length())
                    for (i in 0 until catalogsArr.length()) {
                        val catObj = catalogsArr.optJSONObject(i) ?: continue
                        if (catObj.optString("type", "") != "tv") continue
                        val catalogId = catObj.optString("id", "").trim()
                        if (catalogId.isNotEmpty()) tvCatalogIds.add(catalogId)
                    }

                    if (tvCatalogIds.size <= 1) {
                        for (catalogId in tvCatalogIds) {
                            val catalogUrl = "$addonBase/catalog/tv/$catalogId.json"
                            fetcher.openStream(catalogUrl).use { stream ->
                                BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 64 * 1024).use { reader ->
                                    streamMetasArray(reader) { metaObj ->
                                        ingestMeta(metaObj, addonBase, mergedMap)
                                    }
                                }
                            }
                        }
                    } else {
                        val catPool = Executors.newFixedThreadPool(tvCatalogIds.size.coerceAtMost(4))
                        try {
                            val futures = tvCatalogIds.map { catalogId ->
                                catPool.submit(Callable<List<JSONObject>> {
                                    val catalogUrl = "$addonBase/catalog/tv/$catalogId.json"
                                    val items = ArrayList<JSONObject>(512)
                                    fetcher.openStream(catalogUrl).use { stream ->
                                        BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 64 * 1024).use { reader ->
                                            streamMetasArray(reader) { metaObj ->
                                                items.add(metaObj)
                                            }
                                        }
                                    }
                                    items
                                })
                            }
                            for (future in futures) {
                                val items = future.get()
                                for (metaObj in items) {
                                    ingestMeta(metaObj, addonBase, mergedMap)
                                }
                            }
                        } finally {
                            catPool.shutdownNow()
                        }
                    }
                    succeededCount++
                } catch (t: Throwable) {
                    anyError = t
                }
            }

            if (anyError != null && !allowPartial) {
                return Result.failure(anyError)
            }
            if (extrasFuture != null) {
                val extras = try {
                    extrasFuture.get(18, TimeUnit.SECONDS)
                } catch (_: Throwable) {
                    emptyList()
                }
                for (ch in extras) {
                    ingestParsedM3uChannel(ch, mergedMap)
                }
            }
            if (anyError != null && ((succeededCount == 0 && !hasExtras) || mergedMap.isEmpty())) {
                return Result.failure(anyError)
            }

            if (mergedMap.isEmpty()) {
                return Result.failure(anyError ?: IllegalStateException("No channels returned from manifest"))
            }

            val jioIndex = try {
                jioFuture.get(6, TimeUnit.SECONDS)
            } catch (_: Throwable) {
                emptyMap()
            }
            val usedNumbers = HashSet<Int>(mergedMap.size)
            val matchedNumbers = HashMap<String, Int>(mergedMap.size)
            var maxMatched = 0

            for ((normKey, m) in mergedMap) {
                val jioMeta = lookupJioMeta(m.name, jioIndex)
                if (jioMeta != null && jioMeta.orderNumber in 1..MAX_CHANNEL_NUMBER && usedNumbers.add(jioMeta.orderNumber)) {
                    matchedNumbers[normKey] = jioMeta.orderNumber
                    if (jioMeta.orderNumber > maxMatched) maxMatched = jioMeta.orderNumber
                    if (!jioMeta.language.isNullOrBlank() &&
                        ((m.languages.size == 1 && m.languages.first() == "Others") || !classifier.hasExactRule(m.name))
                    ) {
                        m.languages.clear()
                        m.languages.add(jioMeta.language)
                    }
                }
            }

            var fallbackCursor = if (maxMatched in 1 until MAX_CHANNEL_NUMBER) maxOf(maxMatched + 1, 5000) else 101
            val channels = mergedMap.entries.map { (normKey, m) ->
                val chNumber = matchedNumbers[normKey] ?: run {
                    var candidate = fallbackCursor
                    while (candidate <= MAX_CHANNEL_NUMBER && !usedNumbers.add(candidate)) {
                        candidate++
                    }
                    if (candidate > MAX_CHANNEL_NUMBER) {
                        candidate = 1
                        while (!usedNumbers.add(candidate)) candidate++
                    }
                    fallbackCursor = (candidate + 1).coerceAtMost(MAX_CHANNEL_NUMBER)
                    candidate
                }
                Channel(
                    number = chNumber,
                    name = m.name,
                    normalizedName = m.normalizedName,
                    category = m.category,
                    languages = m.languages.toList(),
                    isHd = m.isHd,
                    poster = m.poster,
                    sources = m.sources.toList()
                )
            }.sortedWith(compareBy<Channel> { it.number }.thenBy { it.name })

            saveCacheAtomically(channels)
            return Result.success(channels)
        } finally {
            parallelExec.shutdownNow()
        }
    }

    private data class JioMeta(val orderNumber: Int, val language: String?)

    private fun fetchJioNumberIndex(): Map<String, JioMeta> {
        return try {
            val jioCacheFile = File(cacheFile.parentFile, "jio_channel_index_v3.json")
            val now = System.currentTimeMillis()
            val text = if (jioCacheFile.exists() && jioCacheFile.length() > 0L &&
                (now - jioCacheFile.lastModified()) < JIO_CACHE_MAX_AGE_MS
            ) {
                jioCacheFile.readText(Charsets.UTF_8)
            } else {
                val fetched = fetcher.openStream(JIO_V30_CHANNEL_LIST_URL).use {
                    it.bufferedReader(Charsets.UTF_8).readText()
                }
                if (fetched.isNotBlank()) {
                    try {
                        jioCacheFile.parentFile?.mkdirs()
                        jioCacheFile.writeText(fetched, Charsets.UTF_8)
                    } catch (_: Exception) {
                    }
                }
                fetched
            }
            val arr = JSONObject(text).optJSONArray("result") ?: return emptyMap()
            val map = HashMap<String, JioMeta>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("channel_name", "").trim()
                val channelId = obj.optInt("channel_id", 0)
                val orderNum = obj.optInt("channel_order", 0)
                val stb = obj.optInt("stbChannelNumber", 0)
                val num = when {
                    channelId in 1..MAX_CHANNEL_NUMBER -> channelId
                    orderNum in 1..MAX_CHANNEL_NUMBER -> orderNum
                    stb in 1..MAX_CHANNEL_NUMBER -> stb
                    else -> 0
                }
                if (name.isEmpty() || num <= 0) continue
                val langId = obj.optInt("channelLanguageId", 0).toString()
                val lang = JIO_LANG_MAP[langId]
                val key = alnumKey(name)
                if (key.isNotEmpty() && key !in map) {
                    map[key] = JioMeta(num, lang)
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun lookupJioMeta(name: String, index: Map<String, JioMeta>): JioMeta? {
        if (index.isEmpty()) return null
        val exact = alnumKey(name)
        index[exact]?.let { return it }
        val noDigital = exact.removeSuffix("digital")
        if (noDigital != exact) index[noDigital]?.let { return it }
        val noSports = exact.replace("sonysportsten", "sonyten")
        if (noSports != exact) index[noSports]?.let { return it }
        return null
    }

    private fun alnumKey(s: String): String =
        s.lowercase().replace(ALNUM_REGEX, "")

    private fun ingestMeta(
        metaObj: JSONObject,
        addonBase: String,
        mergedMap: LinkedHashMap<String, MutableMergedChannel>
    ) {
        val rawId = metaObj.optString("id", "").trim()
        val name = metaObj.optString("name", "").trim()
        if (rawId.isEmpty() || name.isEmpty()) return

        val normalizedName = LanguageClassifier.normalizeKey(name)
        if (TEST_CHANNEL_NAMES.contains(normalizedName)) return

        val decoded = CncPayloadDecoder.decode(rawId) ?: return
        val (provider, rawSpecs) = decoded
        // Drop dead Jio PayWall/Fallback stub streams (e.g. "Sony Max HD EPG")
        val specs = rawSpecs.filterNot { isPaywallFallbackUrl(it.url) }
        val isEpgPlaceholder = name.endsWith(" EPG", ignoreCase = true)
        if (specs.isEmpty() && rawSpecs.isNotEmpty()) return
        if (isEpgPlaceholder && specs.isEmpty()) return

        val cleanName = if (isEpgPlaceholder) name.dropLast(4).trim() else name
        if (cleanName.isEmpty()) return
        val mergedNormName = LanguageClassifier.normalizeKey(cleanName)
        if (TEST_CHANNEL_NAMES.contains(mergedNormName)) return

        val rawCat = specs.firstOrNull { it.nation.isNotBlank() }?.nation
            ?: if (provider.contains("LiveEvents", ignoreCase = true) || provider.contains("Highlights", ignoreCase = true)) {
                "Live Events"
            } else ""
        val category = normalizeCategory(rawCat)
        val poster = metaObj.optString("poster", "").ifBlank {
            specs.firstOrNull { it.poster.isNotBlank() }?.poster ?: ""
        }
        val isHd = isHdName(cleanName)
        val langs = classifier.classify(cleanName, category)
        val source = StreamSource(
            addonBase = addonBase,
            rawCncId = rawId,
            provider = provider,
            streams = specs
        )

        val existing = mergedMap[mergedNormName]
        if (existing == null) {
            mergedMap[mergedNormName] = MutableMergedChannel(
                name = cleanName,
                normalizedName = mergedNormName,
                category = category,
                isHd = isHd,
                poster = poster,
                languages = LinkedHashSet(langs),
                sources = mutableListOf(source)
            )
        } else {
            if (existing.poster.isBlank() && poster.isNotBlank()) {
                existing.poster = poster
            }
            existing.languages.addAll(langs)
            if (existing.sources.none { it.rawCncId == rawId }) {
                existing.sources.add(source)
            }
        }
    }

    private fun fetchExtraPlaylists(config: ExtraPlaylistConfig): List<ParsedM3uChannel> {
        val tasks = ArrayList<Callable<List<ParsedM3uChannel>>>(6)
        if (config.zeeEnabled) {
            tasks.add(Callable {
                try { ZeeRepository(fetcher).fetchChannels() } catch (_: Throwable) { emptyList() }
            })
        }
        if (config.samsungEnabled) {
            tasks.add(Callable {
                try { SamsungTvPlusRepository(fetcher).fetchChannels(config.samsungRegion) } catch (_: Throwable) { emptyList() }
            })
        }
        if (config.xiaomiEnabled) {
            tasks.add(Callable {
                try { XiaomiTvPlusRepository(fetcher).fetchChannels(regionFilter = config.xiaomiRegion) } catch (_: Throwable) { emptyList() }
            })
        }
        if (config.tclEnabled) {
            tasks.add(Callable {
                try { TclChannelRepository(fetcher).fetchChannels(regionFilter = config.tclRegion) } catch (_: Throwable) { emptyList() }
            })
        }
        if (config.publicIptvEnabled) {
            tasks.add(Callable {
                try { PublicIptvRepository(fetcher).fetchChannels(config.publicIptvCountry) } catch (_: Throwable) { emptyList() }
            })
        }
        if (config.customPlaylistUrls.isNotEmpty()) {
            tasks.add(Callable {
                try { CustomPlaylistRepository(fetcher).fetchAll(config.customPlaylistUrls, timeoutSeconds = 16L) } catch (_: Throwable) { emptyList() }
            })
        }
        if (tasks.isEmpty()) return emptyList()

        // Download and parse all enabled playlists concurrently with a strict 18s ceiling
        val pool = Executors.newFixedThreadPool(tasks.size.coerceAtMost(6))
        val extras = ArrayList<ParsedM3uChannel>(2048)
        try {
            val futures = pool.invokeAll(tasks, 18L, TimeUnit.SECONDS)
            for (f in futures) {
                if (f.isCancelled) continue
                try {
                    extras.addAll(f.get())
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        } finally {
            pool.shutdownNow()
        }
        return extras
    }

    private fun ingestParsedM3uChannel(
        ch: ParsedM3uChannel,
        mergedMap: LinkedHashMap<String, MutableMergedChannel>
    ) {
        val name = ch.name.trim()
        val url = ch.url.trim()
        if (name.isEmpty() || url.isEmpty() || isPaywallFallbackUrl(url)) return

        val normalizedName = LanguageClassifier.normalizeKey(name)
        if (normalizedName.isEmpty() || TEST_CHANNEL_NAMES.contains(normalizedName)) return

        val category = normalizeCategory(ch.group)
        val isHd = isHdName(name)
        val detectedLangs = LinkedHashSet<String>()
        if (ch.language.isNotBlank()) {
            ch.language.split(';', ',', '/').map { it.trim() }.filter { it.isNotEmpty() }.forEach {
                detectedLangs.add(it.replaceFirstChar { c -> c.uppercase() })
            }
        }
        if (detectedLangs.isEmpty()) {
            detectedLangs.addAll(classifier.classify(name, category))
        }

        val spec = RawStreamSpec(
            url = url,
            title = name,
            poster = ch.logo,
            nation = category,
            licenseUrl = ch.licenseUrl,
            userAgent = ch.userAgent,
            cookie = ch.cookie,
            headers = ch.headers
        )
        val sourceId = "m3u:${ch.provider}:${url.hashCode()}"
        val source = StreamSource(
            addonBase = "",
            rawCncId = sourceId,
            provider = ch.provider,
            streams = listOf(spec)
        )

        val existing = mergedMap[normalizedName]
        if (existing == null) {
            mergedMap[normalizedName] = MutableMergedChannel(
                name = name,
                normalizedName = normalizedName,
                category = category,
                isHd = isHd,
                poster = ch.logo,
                languages = detectedLangs,
                sources = mutableListOf(source)
            )
        } else {
            if (existing.poster.isBlank() && ch.logo.isNotBlank()) {
                existing.poster = ch.logo
            }
            existing.languages.addAll(detectedLangs)
            if (existing.sources.none { src -> src.streams.any { it.url == url } }) {
                existing.sources.add(source)
            }
        }
    }

    fun buildCategories(
        channels: List<Channel>,
        excludedLanguages: Set<String>,
        hiddenCategories: Set<String> = emptySet(),
        categoryOrder: List<String> = emptyList()
    ): List<String> {
        val available = LinkedHashSet<String>()
        for (ch in channels) {
            if (hasVisibleLanguage(ch, excludedLanguages) && ch.category !in hiddenCategories) {
                available.add(ch.category)
            }
        }
        val ordered = ArrayList<String>(available.size)
        for (custom in categoryOrder) {
            if (available.remove(custom)) ordered.add(custom)
        }
        for (pref in PREFERRED_CATEGORY_ORDER) {
            if (available.remove(pref)) ordered.add(pref)
        }
        val remaining = available.filter { it != "Others" }.sorted()
        ordered.addAll(remaining)
        if (available.contains("Others")) ordered.add("Others")
        return ordered
    }

    fun buildLanguagesForCategory(
        channels: List<Channel>,
        category: String,
        excludedLanguages: Set<String>
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        for (ch in channels) {
            if (!ch.category.equals(category, ignoreCase = true)) continue
            for (lang in ch.languages) {
                if (lang !in excludedLanguages) {
                    counts[lang] = (counts[lang] ?: 0) + 1
                }
            }
        }
        return counts.entries
            .sortedWith(
                compareBy<Map.Entry<String, Int>> { it.key == "Others" }
                    .thenBy {
                        when (it.key) {
                            "Hindi" -> 0
                            "English" -> 1
                            else -> 2
                        }
                    }
                    .thenByDescending { it.value }
                    .thenBy { it.key }
            )
            .map { it.key }
    }

    fun filterChannels(
        channels: List<Channel>,
        filterMode: FilterMode,
        excludedLanguages: Set<String>,
        favourites: Set<String>,
        recentNames: List<String>
    ): List<Channel> {
        return when (filterMode) {
            FilterMode.All -> channels.filter { hasVisibleLanguage(it, excludedLanguages) }
            FilterMode.HdChannels -> channels.filter { it.isHd && hasVisibleLanguage(it, excludedLanguages) }
            FilterMode.Favourites -> channels.filter {
                it.normalizedName in favourites && hasVisibleLanguage(it, excludedLanguages)
            }
            FilterMode.RecentlyViewed -> {
                if (recentNames.isEmpty()) emptyList()
                else if (recentNames.size <= 64 && channels.size > 256) {
                    val found = HashMap<String, Channel>(recentNames.size * 2)
                    val needed = HashSet<String>(recentNames)
                    for (ch in channels) {
                        if (ch.normalizedName in needed && ch.normalizedName !in found) {
                            if (hasVisibleLanguage(ch, excludedLanguages)) {
                                found[ch.normalizedName] = ch
                            }
                            if (found.size == needed.size) break
                        }
                    }
                    recentNames.mapNotNull { found[it] }
                } else {
                    val byKey = channels.associateBy { it.normalizedName }
                    recentNames.mapNotNull { key ->
                        val ch = byKey[key]
                        if (ch != null && hasVisibleLanguage(ch, excludedLanguages)) ch else null
                    }
                }
            }
            is FilterMode.Category -> {
                channels.filter { ch ->
                    if (!ch.category.equals(filterMode.category, ignoreCase = true)) return@filter false
                    val lang = filterMode.language
                    if (lang == null || lang == "All") {
                        hasVisibleLanguage(ch, excludedLanguages)
                    } else {
                        lang !in excludedLanguages && ch.languages.any { it.equals(lang, ignoreCase = true) }
                    }
                }
            }
            is FilterMode.Search -> {
                val q = filterMode.query.trim()
                if (q.isEmpty()) emptyList()
                else channels.filter {
                    it.name.contains(q, ignoreCase = true) && hasVisibleLanguage(it, excludedLanguages)
                }
            }
        }
    }

    private fun hasVisibleLanguage(channel: Channel, excludedLanguages: Set<String>): Boolean =
        channel.languages.any { it !in excludedLanguages }

    private fun saveCacheAtomically(channels: List<Channel>) {
        cacheFile.parentFile?.mkdirs()
        val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
        java.io.DataOutputStream(java.io.BufferedOutputStream(tmp.outputStream(), 32 * 1024)).use { out ->
            writeBinaryCatalog(out, channels)
        }
        if (!tmp.renameTo(cacheFile)) {
            tmp.copyTo(cacheFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun writeBinaryCatalog(out: java.io.DataOutputStream, channels: List<Channel>) {
        val pool = LinkedHashMap<String, Int>(64)
        val poolList = ArrayList<String>(64)
        fun intern(s: String): Int {
            pool[s]?.let { return it }
            val idx = poolList.size
            poolList.add(s)
            pool[s] = idx
            return idx
        }
        for (ch in channels) {
            intern(ch.category)
            for (l in ch.languages) intern(l)
            for (s in ch.sources) {
                intern(s.addonBase)
                intern(s.provider)
                for (sp in s.streams) {
                    intern(sp.nation)
                }
            }
        }

        out.writeByte('C'.code)
        out.writeByte('N'.code)
        out.writeByte('C'.code)
        out.writeByte('T'.code)
        out.writeByte(BINARY_CACHE_VERSION)

        out.writeInt(poolList.size)
        for (s in poolList) writeLenUtf8(out, s)

        out.writeInt(channels.size)
        for (ch in channels) {
            out.writeInt(ch.number)
            out.writeBoolean(ch.isHd)
            writeLenUtf8(out, ch.name)
            writeLenUtf8(out, ch.normalizedName)
            writeLenUtf8(out, ch.poster)
            out.writeInt(pool[ch.category] ?: 0)
            out.writeInt(ch.languages.size)
            for (l in ch.languages) out.writeInt(pool[l] ?: 0)
            out.writeInt(ch.sources.size)
            for (s in ch.sources) {
                out.writeInt(pool[s.addonBase] ?: 0)
                out.writeInt(pool[s.provider] ?: 0)
                writeLenUtf8(out, s.rawCncId)
                out.writeInt(s.streams.size)
                for (sp in s.streams) {
                    writeLenUtf8(out, sp.url)
                    writeLenUtf8(out, sp.title)
                    writeLenUtf8(out, sp.poster)
                    out.writeInt(pool[sp.nation] ?: 0)
                    writeLenUtf8(out, sp.licenseUrl)
                    writeLenUtf8(out, sp.userAgent)
                    writeLenUtf8(out, sp.cookie)
                    out.writeInt(sp.headers.size)
                    for ((k, v) in sp.headers) {
                        writeLenUtf8(out, k)
                        writeLenUtf8(out, v)
                    }
                }
            }
        }
    }

    private fun readBinaryCatalog(input: java.io.DataInputStream): List<Channel> {
        val poolSize = input.readInt()
        if (poolSize < 0 || poolSize > MAX_BINARY_POOL_SIZE) return emptyList()
        val buf = ByteArray(1024)
        var workBuf = buf
        fun readStr(): String {
            val len = input.readInt()
            if (len <= 0) return ""
            if (len > MAX_BINARY_STR_BYTES) throw IllegalStateException("Corrupt cache string length: $len")
            if (len > workBuf.size) {
                workBuf = ByteArray(maxOf(len, workBuf.size * 2))
            }
            input.readFully(workBuf, 0, len)
            return String(workBuf, 0, len, Charsets.UTF_8)
        }
        val pool = Array(poolSize) { readStr() }
        val chCount = input.readInt()
        if (chCount < 0 || chCount > MAX_BINARY_CHANNELS) return emptyList()
        val result = ArrayList<Channel>(chCount)
        for (i in 0 until chCount) {
            val number = input.readInt()
            val isHd = input.readBoolean()
            val name = readStr()
            val normalizedName = readStr()
            val poster = readStr()
            val category = pool[input.readInt()]
            val langCount = input.readInt()
            val languages = if (langCount == 0) {
                OTHERS_LIST
            } else if (langCount == 1) {
                listOf(pool[input.readInt()])
            } else {
                val list = ArrayList<String>(langCount)
                for (l in 0 until langCount) list.add(pool[input.readInt()])
                list
            }
            val srcCount = input.readInt()
            val sources = ArrayList<StreamSource>(srcCount)
            for (s in 0 until srcCount) {
                val addonBase = pool[input.readInt()]
                val provider = pool[input.readInt()]
                val rawCncId = readStr()
                val streamCount = input.readInt()
                val streams = ArrayList<RawStreamSpec>(streamCount)
                for (sp in 0 until streamCount) {
                    val url = readStr()
                    val title = readStr()
                    val spPoster = readStr()
                    val nation = pool[input.readInt()]
                    val licenseUrl = readStr()
                    val userAgent = readStr()
                    val cookie = readStr()
                    val headerCount = input.readInt()
                    val headers = if (headerCount == 0) {
                        emptyMap()
                    } else {
                        val map = LinkedHashMap<String, String>(headerCount)
                        for (h in 0 until headerCount) {
                            val k = readStr()
                            val v = readStr()
                            map[k] = v
                        }
                        map
                    }
                    streams.add(
                        RawStreamSpec(
                            url = url,
                            title = title,
                            poster = spPoster,
                            nation = nation,
                            licenseUrl = licenseUrl,
                            userAgent = userAgent,
                            cookie = cookie,
                            headers = headers
                        )
                    )
                }
                sources.add(
                    StreamSource(
                        addonBase = addonBase,
                        rawCncId = rawCncId,
                        provider = provider,
                        streams = streams
                    )
                )
            }
            if (sources.isNotEmpty() && name.isNotEmpty() && normalizedName.isNotEmpty()) {
                result.add(
                    Channel(
                        number = number,
                        name = name,
                        normalizedName = normalizedName,
                        category = category,
                        languages = languages,
                        isHd = isHd,
                        poster = poster,
                        sources = sources
                    )
                )
            }
        }
        return result
    }

    private fun writeLenUtf8(out: java.io.DataOutputStream, s: String) {
        if (s.isEmpty()) {
            out.writeInt(0)
            return
        }
        val bytes = s.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun serializeChannel(ch: Channel): JSONObject = JSONObject().apply {
        put("number", ch.number)
        put("name", ch.name)
        put("normalizedName", ch.normalizedName)
        put("category", ch.category)
        put("isHd", ch.isHd)
        put("poster", ch.poster)
        put("languages", JSONArray(ch.languages))
        val srcArr = JSONArray()
        for (s in ch.sources) {
            val sObj = JSONObject().apply {
                put("addonBase", s.addonBase)
                put("rawCncId", s.rawCncId)
                put("provider", s.provider)
                val specArr = JSONArray()
                for (sp in s.streams) {
                    specArr.put(JSONObject().apply {
                        put("url", sp.url)
                        put("title", sp.title)
                        put("poster", sp.poster)
                        put("nation", sp.nation)
                        put("licenseUrl", sp.licenseUrl)
                        put("userAgent", sp.userAgent)
                        put("cookie", sp.cookie)
                        put("headers", JSONObject(sp.headers))
                    })
                }
                put("streams", specArr)
            }
            srcArr.put(sObj)
        }
        put("sources", srcArr)
    }

    private fun deserializeChannel(obj: JSONObject): Channel? {
        val name = obj.optString("name", "").trim()
        val normalizedName = obj.optString("normalizedName", "").trim()
        if (name.isEmpty() || normalizedName.isEmpty()) return null

        val langsArr = obj.optJSONArray("languages") ?: JSONArray()
        val langs = buildList(langsArr.length()) {
            for (i in 0 until langsArr.length()) {
                val l = langsArr.optString(i, "")
                if (l.isNotEmpty()) add(l)
            }
        }
        val srcArr = obj.optJSONArray("sources") ?: JSONArray()
        val sources = buildList(srcArr.length()) {
            for (i in 0 until srcArr.length()) {
                val sObj = srcArr.optJSONObject(i) ?: continue
                val specArr = sObj.optJSONArray("streams") ?: JSONArray()
                val specs = buildList(specArr.length()) {
                    for (j in 0 until specArr.length()) {
                        val sp = specArr.optJSONObject(j) ?: continue
                        val hdrObj = sp.optJSONObject("headers")
                        val hdrs = if (hdrObj != null) {
                            buildMap {
                                val keys = hdrObj.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    put(k, hdrObj.optString(k, ""))
                                }
                            }
                        } else emptyMap()
                        add(
                            RawStreamSpec(
                                url = sp.optString("url", ""),
                                title = sp.optString("title", ""),
                                poster = sp.optString("poster", ""),
                                nation = sp.optString("nation", ""),
                                licenseUrl = sp.optString("licenseUrl", ""),
                                userAgent = sp.optString("userAgent", ""),
                                cookie = sp.optString("cookie", ""),
                                headers = hdrs
                            )
                        )
                    }
                }
                add(
                    StreamSource(
                        addonBase = sObj.optString("addonBase", ""),
                        rawCncId = sObj.optString("rawCncId", ""),
                        provider = sObj.optString("provider", ""),
                        streams = specs
                    )
                )
            }
        }
        if (sources.isEmpty()) return null
        return Channel(
            number = obj.optInt("number", 0),
            name = name,
            normalizedName = normalizedName,
            category = normalizeCategory(obj.optString("category", "Others")),
            languages = langs.ifEmpty { listOf("Others") },
            isHd = obj.optBoolean("isHd", false),
            poster = obj.optString("poster", ""),
            sources = sources
        )
    }

    companion object {
        const val MAX_CHANNEL_NUMBER = 999_999
        private const val BINARY_CACHE_VERSION = 1
        private const val MAX_BINARY_POOL_SIZE = 100_000
        private const val MAX_BINARY_CHANNELS = 500_000
        private const val MAX_BINARY_STR_BYTES = 1024 * 1024
        private val OTHERS_LIST = listOf("Others")

        /**
         * Preserves provider/Jio channel ordering while assigning contiguous numbers
         * 1, 2, 3, ..., N with zero gaps. Non-positive entries (e.g. live events with number 0)
         * are kept unchanged.
         */
        fun renumberSequentially(channels: List<Channel>): List<Channel> {
            if (channels.isEmpty()) return emptyList()
            val sorted = channels.sortedWith(
                compareBy<Channel> { if (it.number > 0) 0 else 1 }
                    .thenBy { it.number }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.normalizedName }
            )
            var nextNum = 1
            return sorted.map { ch ->
                if (ch.number > 0) ch.copy(number = nextNum++) else ch
            }
        }
        const val JIO_V30_CHANNEL_LIST_URL =
            "https://jiotv.data.cdn.jio.com/apis/v3.0/getMobileChannelList/get/?os=android&devicetype=phone&usertype=tvYR7NSNn7rymo3F"
        private const val JIO_CACHE_MAX_AGE_MS = 30L * 24L * 60L * 60L * 1000L

        private val ALNUM_REGEX = Regex("[^a-z0-9]")

        private val JIO_LANG_MAP = mapOf(
            "1" to "Hindi", "2" to "Marathi", "3" to "Punjabi", "4" to "Urdu",
            "5" to "Bengali", "6" to "English", "7" to "Malayalam", "8" to "Tamil",
            "9" to "Gujarati", "10" to "Odia", "11" to "Telugu", "12" to "Bhojpuri",
            "13" to "Kannada", "14" to "Assamese", "15" to "Nepali", "16" to "French"
        )

        private val TEST_CHANNEL_NAMES = setOf(
            "plus test 1",
            "plus test2 hd",
            "plustest3hd",
            "test tv+"
        )

        private val CATEGORY_ALIASES = mapOf(
            "business news" to "Business"
        )

        private val PREFERRED_CATEGORY_ORDER = listOf(
            "Live Events",
            "News",
            "Entertainment",
            "Movies",
            "Music",
            "Sports",
            "Kids",
            "Infotainment",
            "Lifestyle",
            "Devotional",
            "Educational",
            "Business",
            "Comedy",
            "Shopping"
        )

        private val HD_REGEX = Regex("(\\bHD\\+?\\b|\\bHD\\b|HD\\+?$)", RegexOption.IGNORE_CASE)

        fun shouldRefresh(
            nowMs: Long,
            lastSyncMs: Long,
            interval: RefreshInterval,
            hasCache: Boolean
        ): Boolean {
            if (!hasCache) return true
            if (interval == RefreshInterval.NEVER) return false
            return (nowMs - lastSyncMs) >= interval.maxAgeMs
        }

        fun deriveAddonBase(manifestUrl: String): String {
            val trimmed = manifestUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/manifest.json", ignoreCase = true)) {
                trimmed.dropLast("/manifest.json".length)
            } else {
                trimmed
            }
        }

        fun isPaywallFallbackUrl(url: String): Boolean {
            val lower = url.trim().lowercase()
            return lower.contains("/paywall/fallback/") ||
                lower.contains("sony_paywall/fallback") ||
                lower.contains("/fallback/index.m3u8")
        }

        private val PIPE_PREFIX_REGEX = Regex("^[A-Za-z0-9\\- ]+\\|\\s*")
        private val LIVE_EVENT_LABELS = setOf("live events", "live event", "highlights")
        private val CANONICAL_CATEGORIES = (PREFERRED_CATEGORY_ORDER + "Others").toHashSet()

        /**
         * Collapses every raw catalog category (including semicolon-delimited tags like
         * `Animation;Classic;Entertainment`, pipe-prefixed regional tags like `AR-SP| ARABE-SPORTS`,
         * or quality suffixes like `ALBANIA SPORTS FHD`) into the app's clean main categories.
         */
        fun normalizeCategory(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "Others"
            if (trimmed in CANONICAL_CATEGORIES) return trimmed
            val trimmedLower = trimmed.lowercase()
            CATEGORY_ALIASES[trimmedLower]?.let { return it }

            val cleaned = if (trimmed.indexOf('|') >= 0) {
                trimmed.replace(PIPE_PREFIX_REGEX, "").trim()
            } else {
                trimmed
            }
            val lower = if (cleaned === trimmed) trimmedLower else cleaned.lowercase()
            if (lower in LIVE_EVENT_LABELS) return "Live Events"

            val hay = if (lower.indexOf(';') >= 0 || lower.indexOf('/') >= 0 || lower.indexOf(',') >= 0) {
                val sb = StringBuilder(lower.length)
                for (i in lower.indices) {
                    val c = lower[i]
                    sb.append(if (c == ';' || c == '/' || c == ',') ' ' else c)
                }
                sb.toString()
            } else {
                lower
            }

            return when {
                hay.contains("live event") -> "Live Events"
                hay.contains("sport") || hay.contains("cricket") || hay.contains("football") ||
                    hay.contains("soccer") || hay.contains("racing") || hay.contains("tennis") ||
                    hay.contains("golf") || hay.contains("wrestling") || hay.contains("wwe") ||
                    hay.contains("ufc") || hay.contains("mma") || hay.contains("boxing") ||
                    hay.contains("f1") || hay.contains("motorsport") -> "Sports"
                hay.contains("business") || hay.contains("finance") || hay.contains("market") -> "Business"
                hay.contains("news") || hay.contains("weather") -> "News"
                hay.contains("movie") || hay.contains("cinema") || hay.contains("film") -> "Movies"
                hay.contains("kid") || hay.contains("child") || hay.contains("cartoon") ||
                    hay.contains("animat") || hay.contains("anime") || hay.contains("family") -> "Kids"
                hay.contains("music") || hay.contains("songs") || hay.contains("radio") -> "Music"
                hay.contains("comedy") || hay.contains("humor") -> "Comedy"
                hay.contains("devot") || hay.contains("relig") || hay.contains("spirit") ||
                    hay.contains("bhakti") || hay.contains("islamic") || hay.contains("christian") -> "Devotional"
                hay.contains("educat") || hay.contains("learn") || hay.contains("science") -> "Educational"
                hay.contains("shop") -> "Shopping"
                hay.contains("infotain") || hay.contains("documentary") || hay.contains("docu") ||
                    hay.contains("nature") || hay.contains("history") || hay.contains("wildlife") ||
                    hay.contains("auto") || hay.contains("outdoor") -> "Infotainment"
                hay.contains("lifestyle") || hay.contains("cook") || hay.contains("food") ||
                    hay.contains("travel") || hay.contains("fashion") || hay.contains("health") ||
                    hay.contains("home") || hay.contains("culture") -> "Lifestyle"
                hay.contains("entertain") || hay.contains("general") || hay.contains("series") ||
                    hay.contains("drama") || hay.contains("classic") || hay.contains("tv show") -> "Entertainment"
                else -> "Others"
            }
        }

        fun isHdName(name: String): Boolean = HD_REGEX.containsMatchIn(name)

        /**
         * Streams `"metas": [ {...}, {...} ]` one JSON object at a time without loading the full
         * catalog file into memory as a single String/DOM tree.
         */
        internal fun streamMetasArray(reader: Reader, onMeta: (JSONObject) -> Unit) {
            val buf = CharArray(16 * 1024)
            val sb = StringBuilder(2048)
            val keyBuf = StringBuilder(32)
            var foundMetasArray = false
            var inString = false
            var escaped = false
            var arrayDepth = 0
            var objDepth = 0
            var readingKey = false
            var sawMetasKey = false
            var expectMetasArray = false

            while (true) {
                val read = reader.read(buf)
                if (read <= 0) break
                var i = 0
                while (i < read) {
                    if (!foundMetasArray) {
                        val c = buf[i++]
                        if (inString) {
                            if (escaped) {
                                escaped = false
                            } else if (c == '\\') {
                                escaped = true
                            } else if (c == '"') {
                                inString = false
                                readingKey = false
                                sawMetasKey = keyBuf.length == 5 &&
                                    keyBuf[0] == 'm' && keyBuf[1] == 'e' && keyBuf[2] == 't' &&
                                    keyBuf[3] == 'a' && keyBuf[4] == 's'
                                expectMetasArray = false
                            } else if (readingKey && keyBuf.length < 16) {
                                keyBuf.append(c)
                            }
                        } else {
                            when {
                                c == '"' -> {
                                    inString = true
                                    keyBuf.setLength(0)
                                    readingKey = true
                                    sawMetasKey = false
                                    expectMetasArray = false
                                }
                                c == ':' && sawMetasKey -> {
                                    expectMetasArray = true
                                    sawMetasKey = false
                                }
                                c == '[' && expectMetasArray -> {
                                    foundMetasArray = true
                                    arrayDepth = 1
                                }
                                !c.isWhitespace() -> {
                                    sawMetasKey = false
                                    expectMetasArray = false
                                }
                            }
                        }
                        continue
                    }

                    // Inside "metas": [ ... ]
                    if (objDepth > 0) {
                        val spanStart = i
                        if (inString) {
                            while (i < read) {
                                val c = buf[i++]
                                if (escaped) {
                                    escaped = false
                                } else if (c == '\\') {
                                    escaped = true
                                } else if (c == '"') {
                                    inString = false
                                    break
                                }
                            }
                            sb.append(buf, spanStart, i - spanStart)
                        } else {
                            while (i < read) {
                                val c = buf[i++]
                                if (c == '"') {
                                    inString = true
                                    sb.append(buf, spanStart, i - spanStart)
                                    break
                                } else if (c == '{') {
                                    objDepth++
                                } else if (c == '}') {
                                    objDepth--
                                    if (objDepth == 0) {
                                        sb.append(buf, spanStart, i - spanStart)
                                        try {
                                            onMeta(JSONObject(sb.toString()))
                                        } catch (_: Exception) {
                                            // Skip malformed individual entry
                                        }
                                        sb.setLength(0)
                                        break
                                    }
                                }
                                if (i == read) {
                                    sb.append(buf, spanStart, i - spanStart)
                                }
                            }
                        }
                    } else {
                        val c = buf[i++]
                        if (inString) {
                            if (escaped) escaped = false
                            else if (c == '\\') escaped = true
                            else if (c == '"') inString = false
                        } else {
                            when (c) {
                                '"' -> inString = true
                                '{' -> {
                                    objDepth = 1
                                    sb.setLength(0)
                                    sb.append('{')
                                }
                                '[' -> arrayDepth++
                                ']' -> {
                                    arrayDepth--
                                    if (arrayDepth <= 0) return
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
