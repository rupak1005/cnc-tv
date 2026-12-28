package app.cnctv.data.lang

import org.json.JSONObject

class LanguageClassifier(rulesJson: String) {

    private val exactRules: Map<String, List<String>>

    init {
        val root = JSONObject(rulesJson)
        val map = HashMap<String, List<String>>(root.length())
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val arr = root.optJSONArray(key) ?: continue
            val langs = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val lang = arr.optString(i, "").trim()
                if (lang.isNotEmpty()) langs.add(lang)
            }
            if (langs.isNotEmpty()) {
                map[normalizeKey(key)] = langs
            }
        }
        exactRules = map
    }

    fun hasExactRule(name: String): Boolean {
        val key = normalizeKey(name)
        if (key in exactRules) return true
        if (!hasPotentialSuffix(key)) return false
        val stripped = key.replace(SUFFIX_REGEX, "").trim()
        return stripped.isNotEmpty() && stripped in exactRules
    }

    fun classify(name: String, category: String): List<String> {
        val key = normalizeKey(name)
        exactRules[key]?.let { return it }

        // Strip trailing Digital / HD / Plus suffixes to match known base channels
        if (hasPotentialSuffix(key)) {
            val stripped = key
                .replace(SUFFIX_REGEX, "")
                .trim()
            if (stripped.isNotEmpty()) {
                exactRules[stripped]?.let { return it }
            }
        }

        for (i in KEYWORD_RULES.indices) {
            val rule = KEYWORD_RULES[i]
            if (rule.first.containsMatchIn(key)) {
                return rule.second
            }
        }

        if (category.equals("Educational", ignoreCase = true) &&
            (key.contains("swayam") || key.contains("vidya"))
        ) {
            return HINDI_ENGLISH_LIST
        }

        return OTHERS_LIST
    }

    companion object {
        private val SUFFIX_REGEX = Regex("\\b(digital|hd\\+?|sd)\\b")
        private val OTHERS_LIST = listOf("Others")
        private val HINDI_ENGLISH_LIST = listOf("Hindi", "English")

        private val KEYWORD_RULES = arrayOf(
            Regex("\\b(tamil|tamizh|thirai|seithigal|thanthi|puthiya|kalaignar|jaya|polimer|vijay)\\b") to listOf("Tamil"),
            Regex("\\b(telugu|cinemalu|maa|etv|gemini|sakshi|ntv|abn|v6)\\b") to listOf("Telugu"),
            Regex("\\b(kannada|suvarna|udaya|chandana|siri|kasturi)\\b") to listOf("Kannada"),
            Regex("\\b(malayalam|asianet|mazhavil|manorama|kairali|mathrubhumi|surya|keralam|amrita|kaumudy)\\b") to listOf("Malayalam"),
            Regex("\\b(marathi|pravah|majha|taas|saam|lokshahi|pudhari|talkies)\\b") to listOf("Marathi"),
            Regex("\\b(bengali|bangla|jalsha|ananda|ghanta|aath|kolkata|rupashi|sangeet bangla)\\b") to listOf("Bengali"),
            Regex("\\b(gujarati|gujarat|asmita|girnar|kalak|sandesh|mantavya|vande gujarat)\\b") to listOf("Gujarati"),
            Regex("\\b(punjabi|panjab|punjab|sanjha|ptc|tashan|pitaara|balle)\\b") to listOf("Punjabi"),
            Regex("\\b(odia|oriya|kalinga|kanak|tarang|sarthak|otv|prameya|alankar|kiran)\\b") to listOf("Odia"),
            Regex("\\b(bhojpuri|biskope|mahua|anjan)\\b") to listOf("Bhojpuri"),
            Regex("\\b(assamese|assam|asom|prag|pratidin|jonack|rang|ramdhenu)\\b") to listOf("Assamese"),
            Regex("\\b(urdu|kashir|munsif|salaam|tehzeeb)\\b") to listOf("Urdu"),
            Regex("\\b(haryanvi)\\b") to listOf("Haryanvi"),
            Regex("\\b(nepali|nepal)\\b") to listOf("Nepali"),
            Regex("\\b(hindi|bharat|aaj tak|khabar|samachar|bhakti|aagam|sanskar|satsang|utsav|bharatvarsh|navbharat)\\b") to listOf("Hindi"),
            Regex("\\b(english|cnn|bbc|wion|bloomberg|aljazeera|al jazeera|euronews|france 24|nhk|eurosport|movies now|mnx|romedy|pix)\\b") to listOf("English")
        )

        private fun hasPotentialSuffix(key: String): Boolean =
            key.contains("hd") || key.contains("sd") || key.contains("digital")

        fun normalizeKey(raw: String): String {
            val len = raw.length
            var start = 0
            var end = len
            while (start < end && raw[start].isWhitespace()) start++
            while (end > start && raw[end - 1].isWhitespace()) end--
            if (start == end) return ""

            var needsRebuild = start > 0 || end < len
            var prevSpace = false
            if (!needsRebuild) {
                for (i in start until end) {
                    val c = raw[i]
                    if (c.isUpperCase()) {
                        needsRebuild = true
                        break
                    }
                    if (c.isWhitespace()) {
                        if (c != ' ' || prevSpace) {
                            needsRebuild = true
                            break
                        }
                        prevSpace = true
                    } else {
                        prevSpace = false
                    }
                }
            }
            if (!needsRebuild) return raw

            val sb = StringBuilder(end - start)
            prevSpace = false
            for (i in start until end) {
                val c = raw[i]
                if (c.isWhitespace()) {
                    if (!prevSpace) {
                        sb.append(' ')
                        prevSpace = true
                    }
                } else {
                    sb.append(c.lowercaseChar())
                    prevSpace = false
                }
            }
            return sb.toString()
        }
    }
}
