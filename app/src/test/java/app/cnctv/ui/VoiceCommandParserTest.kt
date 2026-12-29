package app.cnctv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCommandParserTest {

    @Test
    fun parsesAssistantPlayCommandAndStripsAppSuffix() {
        val parsed = VoiceCommandParser.parse("Play Aaj Tak live on cnc tv.")
        assertEquals(ParsedVoiceCommand.Action.PLAY, parsed.action)
        assertEquals("Aaj Tak", parsed.query)
        assertNull(parsed.channelNumber)
    }

    @Test
    fun parsesSearchCommandAndStripsFillerWords() {
        val parsed = VoiceCommandParser.parse("Search for Hindi news channel please!")
        assertEquals(ParsedVoiceCommand.Action.SEARCH, parsed.action)
        assertEquals("Hindi news", parsed.query)
        assertNull(parsed.channelNumber)
    }

    @Test
    fun parsesSpokenChannelNumber() {
        val parsed = VoiceCommandParser.parse("Switch to channel 24 on cnc tv")
        assertEquals(ParsedVoiceCommand.Action.PLAY, parsed.action)
        assertEquals(24, parsed.channelNumber)
        assertEquals("24", parsed.query)
    }

    @Test
    fun preservesRealChannelNamesContainingTvOrLive() {
        val indiaTv = VoiceCommandParser.parse("India TV", defaultToPlay = true)
        assertEquals(ParsedVoiceCommand.Action.PLAY, indiaTv.action)
        assertEquals("India TV", indiaTv.query)

        val liveOnly = VoiceCommandParser.parse("Live")
        assertEquals(ParsedVoiceCommand.Action.SEARCH, liveOnly.action)
        assertEquals("Live", liveOnly.query)
    }

    @Test
    fun returnsEmptyQueryForBlankInput() {
        val parsed = VoiceCommandParser.parse("   ")
        assertEquals("", parsed.query)
        assertEquals(ParsedVoiceCommand.Action.SEARCH, parsed.action)
    }
}
