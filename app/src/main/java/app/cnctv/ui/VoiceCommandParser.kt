package app.cnctv.ui

data class ParsedVoiceCommand(
    val action: Action,
    val query: String,
    val channelNumber: Int? = null
) {
    enum class Action {
        PLAY,
        SEARCH
    }
}

/**
 * Normalizes spoken queries and Assistant / Alexa voice intents into playable
 * channel lookups or clean search text.
 */
object VoiceCommandParser {

    private val trailingPunctuationRegex = Regex("[.,!?;:]+$")
    private val whitespaceRegex = Regex("\\s+")
    private val trailingAppSuffixRegex = Regex(
        "\\s+(?:on|in)\\s+(?:cnc\\s*tv|live\\s*tv|the\\s+app)$",
        RegexOption.IGNORE_CASE
    )
    private val trailingPoliteRegex = Regex(
        "\\s+(?:please|now)$",
        RegexOption.IGNORE_CASE
    )
    private val playPrefixRegex = Regex(
        "^(?:please\\s+)?(?:play|watch|open|turn\\s+on|switch\\s+to|tune\\s+to|put\\s+on|start)\\s+",
        RegexOption.IGNORE_CASE
    )
    private val searchPrefixRegex = Regex(
        "^(?:please\\s+)?(?:search\\s+for|search|find|show\\s+me|show|look\\s+for)\\s+",
        RegexOption.IGNORE_CASE
    )
    private val channelNumberRegex = Regex(
        "^(?:channel|ch|number|no\\.?)\\s*(\\d{1,5})$",
        RegexOption.IGNORE_CASE
    )
    private val pureNumberRegex = Regex("^\\d{1,5}$")
    private val trailingNoiseWordRegex = Regex(
        "\\s+(?:tv\\s+channel|channel|live)$",
        RegexOption.IGNORE_CASE
    )

    fun parse(rawInput: String, defaultToPlay: Boolean = false): ParsedVoiceCommand {
        var text = rawInput.trim()
            .replace(whitespaceRegex, " ")
            .replace(trailingPunctuationRegex, "")
            .trim()
        if (text.isEmpty()) {
            return ParsedVoiceCommand(
                action = if (defaultToPlay) ParsedVoiceCommand.Action.PLAY else ParsedVoiceCommand.Action.SEARCH,
                query = ""
            )
        }

        // Strip trailing polite words & app suffix ("on cnc tv", "please", etc.)
        repeat(2) {
            text = text
                .replace(trailingPoliteRegex, "")
                .replace(trailingAppSuffixRegex, "")
                .replace(trailingPunctuationRegex, "")
                .trim()
        }

        val action = when {
            playPrefixRegex.containsMatchIn(text) -> {
                text = text.replaceFirst(playPrefixRegex, "").trim()
                ParsedVoiceCommand.Action.PLAY
            }
            searchPrefixRegex.containsMatchIn(text) -> {
                text = text.replaceFirst(searchPrefixRegex, "").trim()
                ParsedVoiceCommand.Action.SEARCH
            }
            defaultToPlay -> ParsedVoiceCommand.Action.PLAY
            else -> ParsedVoiceCommand.Action.SEARCH
        }

        // Remove leading "the " after command verbs (e.g. "open the news")
        text = text.replace(Regex("^the\\s+", RegexOption.IGNORE_CASE), "").trim()

        // Match spoken channel numbers ("channel 21", "ch 11", or "21" with play intent)
        val numMatch = channelNumberRegex.matchEntire(text)
        if (numMatch != null) {
            val number = numMatch.groupValues[1].toIntOrNull()
            if (number != null && number > 0) {
                return ParsedVoiceCommand(
                    action = ParsedVoiceCommand.Action.PLAY,
                    query = number.toString(),
                    channelNumber = number
                )
            }
        }
        if (pureNumberRegex.matches(text)) {
            val number = text.toIntOrNull()
            if (number != null && number > 0) {
                return ParsedVoiceCommand(
                    action = ParsedVoiceCommand.Action.PLAY,
                    query = number.toString(),
                    channelNumber = number
                )
            }
        }

        // Strip trailing "channel" / "live" only if a non-empty name remains
        val stripped = text.replace(trailingNoiseWordRegex, "").trim()
        if (stripped.isNotEmpty()) {
            text = stripped
        }

        return ParsedVoiceCommand(
            action = action,
            query = text,
            channelNumber = null
        )
    }
}
