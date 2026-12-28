package app.cnctv.data.events

import app.cnctv.data.model.Channel
import app.cnctv.data.model.StreamSource
import app.cnctv.data.repo.CncPayloadDecoder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

enum class LiveEventState {
    LIVE,
    UPCOMING,
    FINAL
}

data class LiveEvent(
    val id: String,
    val sport: String,
    val league: String,
    val state: LiveEventState,
    val startTimeMs: Long,
    val statusDetail: String,
    val homeName: String,
    val homeAbbr: String,
    val homeColorHex: String,
    val homeScore: String,
    val awayName: String,
    val awayAbbr: String,
    val awayColorHex: String,
    val awayScore: String,
    val sources: List<StreamSource> = emptyList(),
    val posterUrl: String = "",
    val sectionTitle: String = ""
)

data class LiveEventSection(
    val title: String,
    val events: List<LiveEvent>
)

enum class LiveEventFilter(val label: String) {
    ALL("All"),
    LIVE("Live"),
    TODAY("Today"),
    CRICKET("Cricket"),
    FOOTBALL("Football"),
    BASKETBALL("Basketball"),
    MMA("MMA")
}

class LiveEventsRepository(
    private val cacheFile: File? = null
) {

    fun loadCached(): List<LiveEvent> {
        val file = cacheFile ?: return emptyList()
        if (!file.exists() || file.length() == 0L) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val state = runCatching { LiveEventState.valueOf(o.optString("state", "UPCOMING")) }
                        .getOrDefault(LiveEventState.UPCOMING)
                    val srcArr = o.optJSONArray("sources") ?: JSONArray()
                    val sources = buildList(srcArr.length()) {
                        for (j in 0 until srcArr.length()) {
                            val s = srcArr.optJSONObject(j) ?: continue
                            val addonBase = s.optString("addonBase", "")
                            val rawCncId = s.optString("rawCncId", "")
                            val provider = s.optString("provider", "")
                            if (addonBase.isNotEmpty() && rawCncId.isNotEmpty()) {
                                add(StreamSource(addonBase, rawCncId, provider, emptyList()))
                            }
                        }
                    }
                    add(
                        LiveEvent(
                            id = o.optString("id"),
                            sport = o.optString("sport"),
                            league = o.optString("league"),
                            state = state,
                            startTimeMs = o.optLong("startTimeMs", 0L),
                            statusDetail = o.optString("statusDetail"),
                            homeName = o.optString("homeName"),
                            homeAbbr = o.optString("homeAbbr"),
                            homeColorHex = o.optString("homeColorHex"),
                            homeScore = o.optString("homeScore"),
                            awayName = o.optString("awayName"),
                            awayAbbr = o.optString("awayAbbr"),
                            awayColorHex = o.optString("awayColorHex"),
                            awayScore = o.optString("awayScore"),
                            sources = sources,
                            posterUrl = o.optString("posterUrl", ""),
                            sectionTitle = o.optString("sectionTitle", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearCache() {
        try {
            cacheFile?.delete()
        } catch (_: Exception) {
        }
    }

    private fun saveCache(events: List<LiveEvent>) {
        val file = cacheFile ?: return
        try {
            val arr = JSONArray()
            for (e in events) {
                arr.put(
                    JSONObject().apply {
                        put("id", e.id)
                        put("sport", e.sport)
                        put("league", e.league)
                        put("state", e.state.name)
                        put("startTimeMs", e.startTimeMs)
                        put("statusDetail", e.statusDetail)
                        put("homeName", e.homeName)
                        put("homeAbbr", e.homeAbbr)
                        put("homeColorHex", e.homeColorHex)
                        put("homeScore", e.homeScore)
                        put("awayName", e.awayName)
                        put("awayAbbr", e.awayAbbr)
                        put("awayColorHex", e.awayColorHex)
                        put("awayScore", e.awayScore)
                        put("posterUrl", e.posterUrl)
                        put("sectionTitle", e.sectionTitle)
                        if (e.sources.isNotEmpty()) {
                            val srcArr = JSONArray()
                            for (s in e.sources) {
                                srcArr.put(
                                    JSONObject().apply {
                                        put("addonBase", s.addonBase)
                                        put("rawCncId", s.rawCncId)
                                        put("provider", s.provider)
                                    }
                                )
                            }
                            put("sources", srcArr)
                        }
                    }
                )
            }
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Fetches ALL live events from the user's manifest live-event catalogs
     * (SKTech, PlayZTV, Cricify, SportzX, PlayFy, LivXow, AK47Sports, CrexiFy, GeeSports)
     * plus ESPN public live sports schedules, preserving each provider section row with its
     * artwork poster while attaching cross-provider backup sources for automatic failover.
     */
    fun fetchFreshEvents(
        manifestUrls: List<String> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): List<LiveEvent> {
        val pool = Executors.newFixedThreadPool(6)
        return try {
            val tasks = ArrayList<Callable<List<LiveEvent>>>()
            if (manifestUrls.isNotEmpty()) {
                tasks.add(Callable { fetchManifestLiveEvents(manifestUrls, nowMs) })
            }
            for ((sport, url) in ESPN_FEEDS) {
                tasks.add(Callable {
                    val body = httpGet(url) ?: return@Callable emptyList()
                    parseScoreboardHeader(sport, body, nowMs)
                })
            }

            val manifestEvents = ArrayList<LiveEvent>()
            val espnEvents = ArrayList<LiveEvent>()
            val futures = pool.invokeAll(tasks, 14, TimeUnit.SECONDS)
            futures.forEachIndexed { idx, f ->
                if (!f.isDone || f.isCancelled) return@forEachIndexed
                val list = runCatching { f.get() }.getOrDefault(emptyList())
                if (manifestUrls.isNotEmpty() && idx == 0) {
                    manifestEvents.addAll(list)
                } else {
                    espnEvents.addAll(list)
                }
            }

            // Enrich every provider event with backup sources from matching events across other providers
            val enrichedManifest = attachCrossProviderSources(manifestEvents)
            if (enrichedManifest.isNotEmpty()) {
                saveCache(enrichedManifest)
                enrichedManifest
            } else {
                // Only show manifest-backed live events when manifest supports live events;
                // never mix unrelated external events when the active manifest has none.
                clearCache()
                emptyList()
            }
        } catch (_: Exception) {
            loadCached()
        } finally {
            pool.shutdownNow()
        }
    }

    fun fetchManifestLiveEventsOnly(
        manifestUrls: List<String>,
        nowMs: Long = System.currentTimeMillis()
    ): List<LiveEvent> {
        if (manifestUrls.isEmpty()) {
            clearCache()
            return emptyList()
        }
        val manifestEvents = fetchManifestLiveEvents(manifestUrls, nowMs)
        val enriched = attachCrossProviderSources(manifestEvents)
        if (enriched.isNotEmpty()) {
            saveCache(enriched)
        } else {
            clearCache()
        }
        return enriched
    }

    fun hasLiveEventsSupport(manifestUrls: List<String>): Boolean {
        for (rawUrl in manifestUrls) {
            val manifestUrl = rawUrl.trim()
            if (manifestUrl.isEmpty()) continue
            val manifestJson = httpGet(manifestUrl) ?: continue
            val catalogs = runCatching { JSONObject(manifestJson).optJSONArray("catalogs") }.getOrNull() ?: continue
            for (i in 0 until catalogs.length()) {
                val c = catalogs.optJSONObject(i) ?: continue
                if (c.optString("type", "") != "tv") continue
                val id = c.optString("id", "").trim()
                val rawName = c.optString("name", id)
                    .replace(EMOJI_STRIP_REGEX, "")
                    .replace(TV_SUFFIX_REGEX, "")
                    .trim()
                if (isLiveEventsCatalog(id, rawName)) return true
            }
        }
        return false
    }

    private fun fetchManifestLiveEvents(manifestUrls: List<String>, nowMs: Long): List<LiveEvent> {
        val collected = ArrayList<LiveEvent>(256)
        for (rawUrl in manifestUrls) {
            val manifestUrl = rawUrl.trim()
            if (manifestUrl.isEmpty()) continue
            val addonBase = manifestUrl.trimEnd('/').let {
                if (it.endsWith("/manifest.json", ignoreCase = true)) it.dropLast("/manifest.json".length) else it
            }
            val manifestJson = httpGet(manifestUrl) ?: continue
            val catalogs = runCatching { JSONObject(manifestJson).optJSONArray("catalogs") }.getOrNull() ?: continue

            val eventCatalogs = ArrayList<Pair<String, String>>()
            for (i in 0 until catalogs.length()) {
                val c = catalogs.optJSONObject(i) ?: continue
                if (c.optString("type", "") != "tv") continue
                val id = c.optString("id", "").trim()
                val rawName = c.optString("name", id)
                    .replace(EMOJI_STRIP_REGEX, "")
                    .replace(TV_SUFFIX_REGEX, "")
                    .trim()
                if (isLiveEventsCatalog(id, rawName)) {
                    eventCatalogs.add(id to rawName.ifBlank { prettyProviderTitle(id) })
                }
            }

            if (eventCatalogs.isNotEmpty()) {
                val catPool = app.cnctv.data.repo.SharedNetworkPool.ioExecutor
                val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                val catFutures = eventCatalogs.map { (catId, displayTitle) ->
                    catPool.submit(Callable {
                        val body = httpGet("$addonBase/catalog/tv/$catId.json") ?: return@Callable emptyList()
                        parseManifestLiveEventsCatalog(body, addonBase, nowMs, displayTitle)
                    })
                }
                for (f in catFutures) {
                    val remainingNanos = deadlineNanos - System.nanoTime()
                    if (remainingNanos <= 0L) {
                        f.cancel(true)
                        continue
                    }
                    try {
                        collected.addAll(f.get(remainingNanos, TimeUnit.NANOSECONDS))
                    } catch (_: Throwable) {
                        f.cancel(true)
                    }
                }
            }
        }
        return collected
    }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 8_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "cnc-tv/2.0 (AndroidTV)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private val ESPN_FEEDS = listOf(
            "Cricket" to "https://site.web.api.espn.com/apis/v2/scoreboard/header?sport=cricket",
            "Football" to "https://site.web.api.espn.com/apis/v2/scoreboard/header?sport=soccer",
            "Basketball" to "https://site.web.api.espn.com/apis/v2/scoreboard/header?sport=basketball&league=nba",
            "MMA" to "https://site.web.api.espn.com/apis/v2/scoreboard/header?sport=mma"
        )

        private val FALLBACK_COLORS = listOf(
            "#1E3A8A", "#BE185D", "#0F766E", "#166534", "#991B1B",
            "#B45309", "#5B21B6", "#0369A1", "#3730A3", "#065F46"
        )

        private val PREFERRED_SECTION_ORDER = listOf(
            "SKTech", "PlayZTV", "Cricify", "SportzX", "PlayFy",
            "LivXow", "AK47Sports", "CrexiFy", "GeeSports", "More Live Sports"
        )

        private val EMOJI_STRIP_REGEX = Regex("[\\p{So}\\p{Cs}]+")
        private val LEADING_EMOJI_WS_REGEX = Regex("^[\\p{So}\\p{Cs}\\s]+")
        private val TV_SUFFIX_REGEX = Regex("\\s*\\(tv\\)\\s*$", RegexOption.IGNORE_CASE)
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]")

        const val AUTO_REFRESH_INTERVAL_MS = 60_000L

        /**
         * Matches live-event catalogs across CNCVerse and any other Stremio/IPTV manifest
         * (e.g. `cnc_PlayZTVLiveEvents_tv`, `live_events`, `Live Events`, `Sports Events`).
         */
        fun isLiveEventsCatalog(id: String, name: String): Boolean {
            val hay = "${id.lowercase(Locale.US)} ${name.lowercase(Locale.US)}"
            if (hay.contains("highlight") || hay.contains("replay") || hay.contains("vod")) return false
            return hay.contains("liveevents") ||
                hay.contains("live_events") ||
                hay.contains("live event") ||
                hay.contains("live-event") ||
                hay.contains("sports event")
        }

        private fun prettyProviderTitle(raw: String): String {
            val cleaned = raw.removePrefix("cnc_").removeSuffix("_tv").removeSuffix("LiveEvents")
            return if (cleaned.isBlank()) "Live Events" else "$cleaned Live Events"
        }

        private fun eventMatchKey(e: LiveEvent): String {
            val a = e.homeName.lowercase(Locale.US).replace(NON_ALNUM_REGEX, "")
            val b = e.awayName.lowercase(Locale.US).replace(NON_ALNUM_REGEX, "")
            val pair = if (a <= b) "$a|$b" else "$b|$a"
            return "${e.sport.lowercase(Locale.US)}:$pair"
        }

        private fun attachCrossProviderSources(events: List<LiveEvent>): List<LiveEvent> {
            val poolByKey = HashMap<String, LinkedHashMap<String, StreamSource>>()
            for (ev in events) {
                val map = poolByKey.getOrPut(eventMatchKey(ev)) { LinkedHashMap() }
                for (s in ev.sources) {
                    map["${s.provider}:${s.rawCncId}"] = s
                }
            }
            return events.map { ev ->
                val all = poolByKey[eventMatchKey(ev)]?.values?.toList() ?: ev.sources
                if (all.size <= 1) ev
                else {
                    // Keep this row's own source FIRST, followed by all backup provider sources
                    val ownIds = ev.sources.map { "${it.provider}:${it.rawCncId}" }.toHashSet()
                    val ordered = ev.sources + all.filter { "${it.provider}:${it.rawCncId}" !in ownIds }
                    ev.copy(sources = ordered)
                }
            }
        }

        fun groupIntoSections(events: List<LiveEvent>): List<LiveEventSection> {
            if (events.isEmpty()) return emptyList()
            val grouped = LinkedHashMap<String, MutableList<LiveEvent>>()
            for (ev in events) {
                val section = ev.sectionTitle.ifBlank {
                    ev.sources.firstOrNull()?.provider?.let(::prettyProviderTitle) ?: "More Live Sports"
                }
                grouped.getOrPut(section) { ArrayList() }.add(ev)
            }
            return grouped.entries
                .sortedBy { (title, _) ->
                    val idx = PREFERRED_SECTION_ORDER.indexOfFirst { title.contains(it, ignoreCase = true) }
                    if (idx >= 0) idx else PREFERRED_SECTION_ORDER.size
                }
                .map { (title, list) ->
                    val sorted = list.sortedWith(
                        compareBy<LiveEvent>(
                            {
                                when (it.state) {
                                    LiveEventState.LIVE -> 0
                                    LiveEventState.UPCOMING -> 1
                                    LiveEventState.FINAL -> 2
                                }
                            },
                            { if (it.startTimeMs > 0L) it.startTimeMs else Long.MAX_VALUE }
                        )
                    ).take(24)
                    LiveEventSection(title, sorted)
                }
        }

        /**
         * Parses a CNCVerse live-events catalog JSON (PlayZTVLiveEvents, CricifyLiveEvents,
         * SportzXLiveEvents, PlayFyLiveEvents, LivXowLiveEvents, SKTechLiveEvents,
         * AK47SportsLiveEvents, CrexiFyLiveEvents, GeeSportsLiveEvents).
         */
        fun parseManifestLiveEventsCatalog(
            jsonText: String,
            addonBase: String,
            nowMs: Long = System.currentTimeMillis(),
            sectionTitleOverride: String = ""
        ): List<LiveEvent> {
            return try {
                val metas = JSONObject(jsonText).optJSONArray("metas") ?: return emptyList()
                val out = ArrayList<LiveEvent>(metas.length())
                for (i in 0 until metas.length()) {
                    val meta = metas.optJSONObject(i) ?: continue
                    val rawId = meta.optString("id", "").trim()
                    if (!rawId.startsWith("cnc:")) continue
                    val decoded = CncPayloadDecoder.decodeRawJson(rawId) ?: continue
                    val (provider, obj) = decoded

                    val posterUrl = obj.optString("poster", meta.optString("poster", "")).trim()
                        .let { if (it.equals("null", ignoreCase = true)) "" else it }
                    val params = parseQueryParams(posterUrl)
                    val info = obj.optJSONObject("eventInfo")

                    val rawTitle = obj.optString("title", meta.optString("name", ""))
                        .replace(LEADING_EMOJI_WS_REGEX, "")
                        .trim()
                    if (rawTitle.isBlank()) continue

                    val isLive = params["isLive"].equals("true", ignoreCase = true) ||
                        meta.optString("name", "").contains("\uD83D\uDD34")
                    val isEnded = params["isEnded"].equals("true", ignoreCase = true) ||
                        meta.optString("name", "").contains("\u2705")
                    val state = when {
                        isLive -> LiveEventState.LIVE
                        isEnded -> LiveEventState.FINAL
                        else -> LiveEventState.UPCOMING
                    }
                    if (state == LiveEventState.FINAL) continue

                    val league = params["title"].orEmpty()
                        .ifBlank { info?.optString("eventName", "").orEmpty() }
                        .ifBlank { obj.optString("category", "") }
                        .ifBlank { obj.optString("cat", "") }
                        .ifBlank { provider.removeSuffix("LiveEvents") }
                        .trim()

                    val teamA = params["teamA"].orEmpty()
                        .ifBlank { info?.optString("teamA", "").orEmpty() }
                        .ifBlank { rawTitle.substringBefore(" vs ", rawTitle) }
                        .trim()
                    val teamB = params["teamB"].orEmpty()
                        .ifBlank { info?.optString("teamB", "").orEmpty() }
                        .ifBlank {
                            if (rawTitle.contains(" vs ", ignoreCase = true)) {
                                rawTitle.substringAfter(" vs ", "")
                            } else {
                                ""
                            }
                        }
                        .trim()

                    val startMs = parseEventTimeMs(params["time"].orEmpty())
                    val sport = inferSport(league, rawTitle, obj.optString("category", obj.optString("cat", "")))
                    val source = StreamSource(
                        addonBase = addonBase,
                        rawCncId = rawId,
                        provider = provider,
                        streams = emptyList()
                    )

                    out.add(
                        LiveEvent(
                            id = "${provider}_${obj.optString("eventId", i.toString())}",
                            sport = sport,
                            league = league,
                            state = state,
                            startTimeMs = startMs,
                            statusDetail = if (isLive) "Live" else "Scheduled",
                            homeName = teamA.ifBlank { rawTitle },
                            homeAbbr = makeAbbr(teamA.ifBlank { rawTitle }),
                            homeColorHex = normalizeColorHex("", teamA.ifBlank { rawTitle }),
                            homeScore = "",
                            awayName = teamB.ifBlank { sport },
                            awayAbbr = makeAbbr(teamB.ifBlank { "TV" }),
                            awayColorHex = normalizeColorHex("", teamB.ifBlank { league }),
                            awayScore = "",
                            sources = listOf(source),
                            posterUrl = posterUrl,
                            sectionTitle = sectionTitleOverride.ifBlank { prettyProviderTitle(provider) }
                        )
                    )
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }

        private fun inferSport(league: String, title: String, category: String): String {
            val hay = "$category $league $title".lowercase(Locale.US)
            return when {
                hay.contains("cricket") || hay.contains("t20") || hay.contains("odi") ||
                    hay.contains("test") || hay.contains("bbl") || hay.contains("big bash") ||
                    hay.contains("ipl") || hay.contains("psl") || hay.contains("bpl") ||
                    hay.contains("trophy") || hay.contains("ispl") || hay.contains("sa20") -> "Cricket"
                hay.contains("ufc") || hay.contains("mma") || hay.contains("boxing") ||
                    hay.contains("fight") || hay.contains("wwe") -> "MMA"
                hay.contains("nba") || hay.contains("basketball") -> "Basketball"
                hay.contains("football") || hay.contains("soccer") || hay.contains("premier league") ||
                    hay.contains("la liga") || hay.contains("serie a") || hay.contains("champions league") ||
                    hay.contains("bundesliga") || hay.contains("ucl") || hay.contains("isl") -> "Football"
                else -> "Cricket"
            }
        }

        internal fun parseQueryParams(url: String): Map<String, String> {
            val q = url.substringAfter('?', "").substringBefore('#')
            if (q.isEmpty()) return emptyMap()
            val out = HashMap<String, String>()
            for (pair in q.split('&')) {
                val idx = pair.indexOf('=')
                if (idx <= 0) continue
                val k = pair.substring(0, idx)
                val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }
                    .getOrDefault(pair.substring(idx + 1))
                out[k] = v
            }
            return out
        }

        private fun parseEventTimeMs(raw: String): Long {
            val s = raw.trim()
            if (s.isEmpty()) return 0L
            val iso = parseIsoDateMs(s)
            if (iso > 0L) return iso
            val patterns = listOf(
                "MMM d, yyyy hh:mm a 'UTC'",
                "MMM dd, yyyy hh:mm a 'UTC'",
                "MMM d, yyyy h:mm a 'UTC'"
            )
            for (p in patterns) {
                try {
                    val fmt = SimpleDateFormat(p, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val parsed = fmt.parse(s)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {
                }
            }
            return 0L
        }

        fun mergeEvents(manifestEvents: List<LiveEvent>, espnEvents: List<LiveEvent>): List<LiveEvent> {
            val map = LinkedHashMap<String, LiveEvent>()
            fun upsert(ev: LiveEvent) {
                val key = eventMatchKey(ev)
                val existing = map[key]
                if (existing == null) {
                    map[key] = ev
                } else {
                    val mergedSources = LinkedHashMap<String, StreamSource>()
                    for (s in existing.sources + ev.sources) {
                        mergedSources["${s.provider}:${s.rawCncId}"] = s
                    }
                    val liveState = if (existing.state == LiveEventState.LIVE || ev.state == LiveEventState.LIVE) {
                        LiveEventState.LIVE
                    } else if (existing.state == LiveEventState.UPCOMING || ev.state == LiveEventState.UPCOMING) {
                        LiveEventState.UPCOMING
                    } else {
                        LiveEventState.FINAL
                    }
                    map[key] = existing.copy(
                        state = liveState,
                        startTimeMs = if (existing.startTimeMs > 0L) existing.startTimeMs else ev.startTimeMs,
                        homeScore = existing.homeScore.ifBlank { ev.homeScore },
                        awayScore = existing.awayScore.ifBlank { ev.awayScore },
                        posterUrl = existing.posterUrl.ifBlank { ev.posterUrl },
                        sources = mergedSources.values.toList()
                    )
                }
            }
            manifestEvents.forEach(::upsert)
            espnEvents.forEach(::upsert)
            return map.values.toList()
        }

        fun parseScoreboardHeader(
            sportLabel: String,
            jsonText: String,
            nowMs: Long = System.currentTimeMillis()
        ): List<LiveEvent> {
            return try {
                val root = JSONObject(jsonText)
                val sportsArr = root.optJSONArray("sports") ?: return emptyList()
                val out = ArrayList<LiveEvent>()

                for (sIdx in 0 until sportsArr.length()) {
                    val sportObj = sportsArr.optJSONObject(sIdx) ?: continue
                    val leagues = sportObj.optJSONArray("leagues") ?: continue
                    for (lIdx in 0 until leagues.length()) {
                        val leagueObj = leagues.optJSONObject(lIdx) ?: continue
                        val leagueName = leagueObj.optString("name", "")
                            .ifBlank { leagueObj.optString("shortName", "") }
                            .ifBlank { sportLabel }
                            .trim()
                        val events = leagueObj.optJSONArray("events") ?: continue
                        for (eIdx in 0 until events.length()) {
                            val ev = events.optJSONObject(eIdx) ?: continue
                            val id = ev.optString("id", "").ifBlank { "${lIdx}_$eIdx" }
                            val rawState = ev.optJSONObject("fullStatus")
                                ?.optJSONObject("type")
                                ?.optString("state", "")
                                .orEmpty()
                                .ifBlank { ev.optString("status", "") }
                                .lowercase()
                            val state = when (rawState) {
                                "in", "live" -> LiveEventState.LIVE
                                "post", "final" -> LiveEventState.FINAL
                                else -> LiveEventState.UPCOMING
                            }
                            val statusDetail = ev.optJSONObject("fullStatus")
                                ?.optJSONObject("type")
                                ?.optString("shortDetail", "")
                                .orEmpty()
                                .ifBlank { ev.optString("summary", "") }
                                .trim()

                            val startMs = parseIsoDateMs(ev.optString("date", ""))
                            val comps = ev.optJSONArray("competitors")
                            val c0 = comps?.optJSONObject(0)
                            val c1 = comps?.optJSONObject(1)

                            val eventTitle = ev.optString("shortName", "")
                                .ifBlank { ev.optString("name", "") }
                                .trim()
                            val homeName = extractTeamName(c0, fallback = eventTitle.substringBefore(" vs ", eventTitle))
                            val awayName = extractTeamName(c1, fallback = eventTitle.substringAfter(" vs ", ""))
                            if (homeName.isBlank() && awayName.isBlank()) continue

                            val homeAbbr = extractTeamAbbr(c0, homeName)
                            val awayAbbr = extractTeamAbbr(c1, awayName.ifBlank { "LIVE" })
                            val homeColor = normalizeColorHex(c0?.optString("color", "").orEmpty(), homeName)
                            val awayColor = normalizeColorHex(c1?.optString("color", "").orEmpty(), awayName.ifBlank { leagueName })
                            val homeScore = c0?.optString("score", "").orEmpty().trim()
                            val awayScore = c1?.optString("score", "").orEmpty().trim()

                            if (state == LiveEventState.FINAL && startMs > 0L && (nowMs - startMs) > 12L * 3_600_000L) {
                                continue
                            }
                            if (state == LiveEventState.UPCOMING && startMs > 0L && (startMs - nowMs) > 7L * 86_400_000L) {
                                continue
                            }

                            out.add(
                                LiveEvent(
                                    id = id,
                                    sport = sportLabel,
                                    league = leagueName,
                                    state = state,
                                    startTimeMs = startMs,
                                    statusDetail = statusDetail,
                                    homeName = homeName,
                                    homeAbbr = homeAbbr,
                                    homeColorHex = homeColor,
                                    homeScore = homeScore,
                                    awayName = awayName.ifBlank { sportLabel },
                                    awayAbbr = awayAbbr,
                                    awayColorHex = awayColor,
                                    awayScore = awayScore,
                                    sectionTitle = "More Live Sports"
                                )
                            )
                        }
                    }
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }

        private fun extractTeamName(comp: JSONObject?, fallback: String): String {
            if (comp == null) return fallback.trim()
            return comp.optString("displayName", "")
                .ifBlank { comp.optString("name", "") }
                .ifBlank { comp.optJSONObject("team")?.optString("displayName", "").orEmpty() }
                .ifBlank { fallback }
                .trim()
        }

        private fun makeAbbr(teamName: String): String {
            val words = teamName.split(' ', '-').filter { it.isNotBlank() }
            return when {
                words.size >= 2 -> words.take(3).joinToString("") { it.take(1) }.uppercase(Locale.US)
                teamName.length >= 3 -> teamName.take(3).uppercase(Locale.US)
                teamName.isNotEmpty() -> teamName.uppercase(Locale.US)
                else -> "TV"
            }
        }

        private fun extractTeamAbbr(comp: JSONObject?, teamName: String): String {
            val raw = comp?.optString("abbreviation", "")
                .orEmpty()
                .ifBlank { comp?.optJSONObject("team")?.optString("abbreviation", "").orEmpty() }
                .trim()
            if (raw.isNotEmpty() && raw.length <= 5) return raw.uppercase(Locale.US)
            return makeAbbr(teamName)
        }

        fun normalizeColorHex(raw: String, seed: String): String {
            val clean = raw.trim().removePrefix("#")
            val valid = clean.length == 6 && clean.all {
                it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'
            }
            if (valid) {
                val lower = clean.lowercase(Locale.US)
                if (lower != "ffffff" && lower != "000000" && lower != "010101") {
                    val r = clean.substring(0, 2).toInt(16)
                    val g = clean.substring(2, 4).toInt(16)
                    val b = clean.substring(4, 6).toInt(16)
                    val lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                    return if (lum > 0.55) {
                        val f = 0.52
                        String.format(Locale.US, "#%02x%02x%02x", (r * f).toInt(), (g * f).toInt(), (b * f).toInt())
                    } else {
                        "#$clean"
                    }
                }
            }
            val idx = abs(seed.hashCode()) % FALLBACK_COLORS.size
            return FALLBACK_COLORS[idx]
        }

        fun parseIsoDateMs(raw: String): Long {
            val s = raw.trim()
            if (s.isEmpty()) return 0L
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
            )
            for (p in patterns) {
                try {
                    val fmt = SimpleDateFormat(p, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val parsed = fmt.parse(s)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {
                }
            }
            return 0L
        }

        fun sortAndTrim(events: List<LiveEvent>, nowMs: Long = System.currentTimeMillis()): List<LiveEvent> {
            return events
                .sortedWith(
                    compareBy<LiveEvent>(
                        {
                            when (it.state) {
                                LiveEventState.LIVE -> 0
                                LiveEventState.UPCOMING -> 1
                                LiveEventState.FINAL -> 2
                            }
                        },
                        { if (it.sources.isNotEmpty()) 0 else 1 },
                        { -it.sources.size },
                        { sportPriority(it.sport, it.league) },
                        { if (it.startTimeMs > 0L) it.startTimeMs else Long.MAX_VALUE }
                    )
                )
                .take(80)
        }

        private fun sportPriority(sport: String, league: String): Int {
            val lowerLg = league.lowercase(Locale.US)
            return when {
                sport == "Cricket" && (lowerLg.contains("tour of") || lowerLg.contains("trophy") ||
                    lowerLg.contains("big bash") || lowerLg.contains("ipl") || lowerLg.contains("world cup")) -> 0
                sport == "Cricket" -> 1
                sport == "Football" && (lowerLg.contains("premier") || lowerLg.contains("champions") ||
                    lowerLg.contains("la liga") || lowerLg.contains("indian super")) -> 2
                sport == "Football" -> 3
                sport == "MMA" -> 4
                else -> 5
            }
        }

        fun filterEvents(
            events: List<LiveEvent>,
            filter: LiveEventFilter,
            nowMs: Long = System.currentTimeMillis()
        ): List<LiveEvent> {
            return when (filter) {
                LiveEventFilter.ALL -> events.filter { it.state != LiveEventState.FINAL }.ifEmpty { events }
                LiveEventFilter.LIVE -> events.filter { it.state == LiveEventState.LIVE }
                LiveEventFilter.TODAY -> events.filter { isSameDay(it.startTimeMs, nowMs) || it.state == LiveEventState.LIVE }
                LiveEventFilter.CRICKET -> events.filter { it.sport.equals("Cricket", ignoreCase = true) }
                LiveEventFilter.FOOTBALL -> events.filter { it.sport.equals("Football", ignoreCase = true) }
                LiveEventFilter.BASKETBALL -> events.filter { it.sport.equals("Basketball", ignoreCase = true) }
                LiveEventFilter.MMA -> events.filter { it.sport.equals("MMA", ignoreCase = true) }
            }
        }

        private fun isSameDay(tsMs: Long, nowMs: Long): Boolean {
            if (tsMs <= 0L) return false
            val c1 = Calendar.getInstance().apply { timeInMillis = tsMs }
            val c2 = Calendar.getInstance().apply { timeInMillis = nowMs }
            return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
                c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
        }

        fun formatStartTime(startTimeMs: Long): String {
            if (startTimeMs <= 0L) return "TBD"
            return SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(startTimeMs))
        }

        fun formatCountdown(event: LiveEvent, nowMs: Long = System.currentTimeMillis()): String {
            return when (event.state) {
                LiveEventState.LIVE -> {
                    if (event.startTimeMs > 0L && nowMs > event.startTimeMs) {
                        val elapsedSec = ((nowMs - event.startTimeMs) / 1000L).coerceAtLeast(1L)
                        val h = elapsedSec / 3600L
                        val m = (elapsedSec % 3600L) / 60L
                        val s = elapsedSec % 60L
                        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
                    } else {
                        event.statusDetail.ifBlank { "Live now" }
                    }
                }
                LiveEventState.FINAL -> event.statusDetail.ifBlank { "Final" }
                LiveEventState.UPCOMING -> {
                    if (event.startTimeMs <= 0L) return event.statusDetail.ifBlank { "Scheduled" }
                    val diffSec = (event.startTimeMs - nowMs) / 1000L
                    when {
                        diffSec <= 0L -> "Starting soon"
                        diffSec <= 1800L -> "Starting soon"
                        diffSec < 3L * 3600L -> {
                            val h = diffSec / 3600L
                            val m = (diffSec % 3600L) / 60L
                            val s = diffSec % 60L
                            String.format(Locale.US, "in %d:%02d:%02d", h, m, s)
                        }
                        diffSec < 24L * 3600L -> {
                            val hrs = ((diffSec + 1800L) / 3600L).coerceAtLeast(1L)
                            "in $hrs hour${if (hrs == 1L) "" else "s"}"
                        }
                        else -> "Tomorrow"
                    }
                }
            }
        }

        /**
         * Builds a playable channel using ONLY this live event's own provider source links.
         * Never attaches regular TV channel links.
         */
        fun toPlayableChannel(event: LiveEvent): Channel {
            val title = if (event.awayName.isNotBlank() && event.awayName != event.sport) {
                "${event.homeName} vs ${event.awayName}"
            } else {
                event.homeName
            }
            return Channel(
                number = 0,
                name = title,
                normalizedName = "event_${event.id.lowercase(Locale.US)}",
                category = "Live Events",
                languages = listOf("English"),
                isHd = true,
                poster = event.posterUrl,
                sources = event.sources
            )
        }

        fun matchSportsChannels(event: LiveEvent, channels: List<Channel>): List<Channel> {
            if (channels.isEmpty()) return emptyList()
            val sportsPool = channels.filter { it.category.equals("Sports", ignoreCase = true) }
                .ifEmpty { return emptyList() }
            val preferredKeywords = when (event.sport) {
                "Cricket" -> listOf("star sports 1 hd", "star sports 1", "star sports 2 hd", "star sports", "sony sports ten 1", "sony ten 1", "willow", "sports18", "dd sports")
                "Football" -> listOf("sony sports ten 2", "sony sports ten 5", "star sports select 1", "star sports select", "eurosport", "sports18")
                "MMA" -> listOf("sony sports ten 2", "sony sports ten 3", "sony ten 2", "eurosport")
                "Basketball" -> listOf("sports18", "vh1", "sony sports ten 1", "star sports select")
                else -> listOf("star sports", "sony sports")
            }
            val ranked = LinkedHashMap<String, Channel>()
            for (kw in preferredKeywords) {
                for (ch in sportsPool) {
                    if (ch.normalizedName.contains(kw) || ch.name.lowercase(Locale.US).contains(kw)) {
                        ranked.putIfAbsent(ch.normalizedName, ch)
                    }
                }
            }
            if (ranked.isEmpty()) {
                sportsPool.sortedByDescending { it.isHd }.take(4).forEach { ranked[it.normalizedName] = it }
            }
            return ranked.values.toList()
        }

        fun matchSportsChannel(event: LiveEvent, channels: List<Channel>): Channel? =
            matchSportsChannels(event, channels).firstOrNull()
    }
}
