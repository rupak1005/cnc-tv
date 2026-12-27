package app.cnctv.data.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class CncPayloadDecoderTest {

    @Test
    fun decodes_jioTvPlus_array_payload_with_standard_base64() {
        val payload = """JioTvPlus::[{"url":"https://sxcce.dpdns.org/jtv/sun/301007.mpd","title":"IND 24","poster":"https://img.media.jio.com/a.jpg","nation":"News","licenseUrl":"https://sxcce.dpdns.org/jtv/ck/301007","userAgent":"","cookie":"","headers":{}},{"url":"https://sxcce.dpdns.org/jtv/301007.m3u8","title":"IND 24","poster":"https://img.media.jio.com/a.jpg","nation":"News","licenseUrl":"","userAgent":"","cookie":"","headers":{}}]"""
        val id = "cnc:" + Base64.getEncoder().encodeToString(payload.toByteArray(Charsets.UTF_8))

        val decoded = CncPayloadDecoder.decode(id)
        assertNotNull(decoded)
        assertEquals("JioTvPlus", decoded!!.first)
        assertEquals(2, decoded.second.size)
        assertEquals("https://sxcce.dpdns.org/jtv/sun/301007.mpd", decoded.second[0].url)
        assertEquals("News", decoded.second[0].nation)
        assertEquals("https://sxcce.dpdns.org/jtv/ck/301007", decoded.second[0].licenseUrl)
        assertEquals("https://sxcce.dpdns.org/jtv/301007.m3u8", decoded.second[1].url)
    }

    @Test
    fun decodes_jioHotstar2_single_object_payload_with_urlsafe_base64_and_cookie() {
        val payload = """JioHotstar2::{"url":"https://livetv.hotstar.com/mp1/index.mpd?hdntl=abc~def","title":"Star Suvarna","poster":"https://img10.hotstar.com/a","nation":"Entertainment","userAgent":"Hotstar;in.startv.hotstar/25 (Android/15)","cookie":"hdntl=exp=123","licenseUrl":"https://alex4528.site/jiohotstar/license?id=126","headers":{"X-Custom":"1"}}"""
        val urlSafeB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray(Charsets.UTF_8))
        val id = "cnc:$urlSafeB64"

        val decoded = CncPayloadDecoder.decode(id)
        assertNotNull(decoded)
        assertEquals("JioHotstar2", decoded!!.first)
        assertEquals(1, decoded.second.size)
        val spec = decoded.second[0]
        assertEquals("Entertainment", spec.nation)
        assertEquals("Hotstar;in.startv.hotstar/25 (Android/15)", spec.userAgent)
        assertEquals("hdntl=exp=123", spec.cookie)
        assertEquals("https://alex4528.site/jiohotstar/license?id=126", spec.licenseUrl)
        assertEquals("1", spec.headers["X-Custom"])
    }

    @Test
    fun decodes_fallback_license_and_header_aliases() {
        val clearKeyPayload = """Other::{"url":"https://example.com/live.mpd","clearKey":"00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100","user_agent":"CustomUA/1.0","headers":{"Cookie":"tok=abc","User-Agent":"IgnoredWhenUaPresent"}}"""
        val clearKeyId = "cnc:" + Base64.getEncoder().encodeToString(clearKeyPayload.toByteArray(Charsets.UTF_8))
        val decodedCk = CncPayloadDecoder.decode(clearKeyId)
        assertNotNull(decodedCk)
        assertEquals(
            "00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100",
            decodedCk!!.second[0].licenseUrl
        )
        assertEquals("CustomUA/1.0", decodedCk.second[0].userAgent)
        assertEquals("tok=abc", decodedCk.second[0].cookie)

        val keysObjPayload = """Other::{"url":"https://example.com/live2.mpd","keys":{"00112233445566778899aabbccddeeff":"ffeeddccbbaa99887766554433221100"},"headers":{"User-Agent":"HeaderUA/2.0"}}"""
        val keysObjId = "cnc:" + Base64.getEncoder().encodeToString(keysObjPayload.toByteArray(Charsets.UTF_8))
        val decodedKeys = CncPayloadDecoder.decode(keysObjId)
        assertNotNull(decodedKeys)
        assertEquals("HeaderUA/2.0", decodedKeys!!.second[0].userAgent)
        assertEquals(
            """{"00112233445566778899aabbccddeeff":"ffeeddccbbaa99887766554433221100"}""",
            decodedKeys.second[0].licenseUrl
        )

        val snakeCasePayload = """Other::{"url":"https://example.com/live3.mpd","license_url":"https://lic.example.com/ck"}"""
        val snakeId = "cnc:" + Base64.getEncoder().encodeToString(snakeCasePayload.toByteArray(Charsets.UTF_8))
        val decodedSnake = CncPayloadDecoder.decode(snakeId)
        assertNotNull(decodedSnake)
        assertEquals("https://lic.example.com/ck", decodedSnake!!.second[0].licenseUrl)
    }

    @Test
    fun decodes_jioTvPlus_multikey_drmKeys_and_keyid_key_pair() {
        val colorsHdPayload = """JioTvPlus::[{"url":"https://jiotvbpkmob.cdn.jio.com/bpk-tv/ColorsHD_MOB/WDVLive/index.mpd","title":"Colors HD","poster":"https://jiotvimages.cdn.jio.com/dare_images/images/ColorsHD1.png","nation":"Entertainment","key":"ea4d5c4ff90587084f41c97716428ba2","keyid":"4d51ad3a562d56688ce10ad699a7a023","userAgent":"plaYtv/7.1.4 (Linux;Android 10) 1.0","cookie":"__hdnea__=st=1~exp=2","licenseUrl":"","drmKeys":{"4d51ad3a562d56688ce10ad699a7a023":"ea4d5c4ff90587084f41c97716428ba2","ffbc25270a4e52808a2b3b3ce03cf911":"fa49a171d1f489cb048191f4bf7308d0"},"headers":{}}]"""
        val colorsId = "cnc:" + Base64.getEncoder().encodeToString(colorsHdPayload.toByteArray(Charsets.UTF_8))
        val decodedColors = CncPayloadDecoder.decode(colorsId)
        assertNotNull(decodedColors)
        val spec = decodedColors!!.second[0]
        val jwkBytes = app.cnctv.player.ClearKeyFormatter.tryParseInlineLicense(spec.licenseUrl)
        assertNotNull("Expected drmKeys to decode into inline ClearKey JWK bytes", jwkBytes)
        val jwkJson = org.json.JSONObject(String(jwkBytes!!, Charsets.UTF_8))
        assertEquals(2, jwkJson.getJSONArray("keys").length())

        val keyidOnlyPayload = """JioTvPlus::{"url":"https://example.com/single.mpd","keyid":"4d51ad3a562d56688ce10ad699a7a023","key":"ea4d5c4ff90587084f41c97716428ba2","licenseUrl":"","drmKeys":{}}"""
        val keyidId = "cnc:" + Base64.getEncoder().encodeToString(keyidOnlyPayload.toByteArray(Charsets.UTF_8))
        val decodedPair = CncPayloadDecoder.decode(keyidId)
        assertNotNull(decodedPair)
        assertEquals("4d51ad3a562d56688ce10ad699a7a023:ea4d5c4ff90587084f41c97716428ba2", decodedPair!!.second[0].licenseUrl)
        assertNotNull(app.cnctv.player.ClearKeyFormatter.tryParseInlineLicense(decodedPair.second[0].licenseUrl))

        val bareKeyPayload = """JioTvPlus::{"url":"https://example.com/broken.mpd","key":"ea4d5c4ff90587084f41c97716428ba2","licenseUrl":""}"""
        val bareId = "cnc:" + Base64.getEncoder().encodeToString(bareKeyPayload.toByteArray(Charsets.UTF_8))
        val decodedBare = CncPayloadDecoder.decode(bareId)
        assertNotNull(decodedBare)
        assertEquals("", decodedBare!!.second[0].licenseUrl)
    }

    @Test
    fun decodes_jioHotstar2_base64url_keyid_key_pair_and_clown_iptv_org_fields() {
        val disneyPayload = """JioHotstar2::{"url":"https://livetv.hotstar.com/mp2/gec-india-1540075053/index.mpd","title":"Disney Channel Digital","poster":"https://img10.hotstar.com/a.jpg","nation":"Kids","key":"X3Q4QcOWRHuVDZwr6VDe4A","keyid":"5rMczQpURbOu-cQOWg4AAA","userAgent":"Hotstar","cookie":"hdntl=exp=1","licenseUrl":"","drmKeys":{},"headers":{"Referer":"https://www.hotstar.com/"}}"""
        val disneyId = "cnc:" + Base64.getEncoder().encodeToString(disneyPayload.toByteArray(Charsets.UTF_8))
        val decodedDisney = CncPayloadDecoder.decode(disneyId)
        assertNotNull(decodedDisney)
        val lic = decodedDisney!!.second[0].licenseUrl
        assertEquals("5rMczQpURbOu-cQOWg4AAA:X3Q4QcOWRHuVDZwr6VDe4A", lic)
        val jwkBytes = app.cnctv.player.ClearKeyFormatter.tryParseInlineLicense(lic)
        assertNotNull("Expected Base64URL kid:key to parse into ClearKey JWK", jwkBytes)
        val jwk = org.json.JSONObject(String(jwkBytes!!, Charsets.UTF_8))
        assertEquals("5rMczQpURbOu-cQOWg4AAA", jwk.getJSONArray("keys").getJSONObject(0).getString("kid"))
        assertEquals("X3Q4QcOWRHuVDZwr6VDe4A", jwk.getJSONArray("keys").getJSONObject(0).getString("k"))

        val iptvPayload = """IPTVOrgall::{"url":"https://d1.example.com/a.m3u8","title":"Free Movies","userAgent":null,"referer":"https://ref.example.com/","logo":"https://img.example.com/l.png","groupTitle":"Movies"}"""
        val iptvId = "cnc:" + Base64.getEncoder().encodeToString(iptvPayload.toByteArray(Charsets.UTF_8))
        val decodedIptv = CncPayloadDecoder.decode(iptvId)
        assertNotNull(decodedIptv)
        assertEquals("", decodedIptv!!.second[0].userAgent)
        assertEquals("https://ref.example.com/", decodedIptv.second[0].headers["Referer"])
        assertEquals("Movies", decodedIptv.second[0].nation)
        assertEquals("https://img.example.com/l.png", decodedIptv.second[0].poster)

        val clownPayload = """ClownIPTV::{"name":"JIO EVENTS FHD","url":"https://sxcce.dpdns.org/live/1410912.m3u8","logo":"https://lo1.in/ind/flg.png","section":"ASIA SPORT"}"""
        val clownId = "cnc:" + Base64.getEncoder().encodeToString(clownPayload.toByteArray(Charsets.UTF_8))
        val decodedClown = CncPayloadDecoder.decode(clownId)
        assertNotNull(decodedClown)
        assertEquals("JIO EVENTS FHD", decodedClown!!.second[0].title)
        assertEquals("ASIA SPORT", decodedClown.second[0].nation)
        assertEquals("https://lo1.in/ind/flg.png", decodedClown.second[0].poster)
    }

    @Test
    fun decodes_nested_drm_objects_and_pipe_delimited_headers_automatically() {
        val nestedPayload = """CustomProvider::{"url":"https://cdn.example.com/live.mpd|User-Agent=PipeUA/1.0&Referer=https://origin.example.com/","title":"Custom Channel","drm":{"clearKeys":{"00112233445566778899aabbccddeeff":"ffeeddccbbaa99887766554433221100"},"headers":{"X-Drm-Auth":"tok99"}}}"""
        val nestedId = "cnc:" + Base64.getEncoder().encodeToString(nestedPayload.toByteArray(Charsets.UTF_8))
        val decoded = CncPayloadDecoder.decode(nestedId)
        assertNotNull(decoded)
        val spec = decoded!!.second[0]
        assertEquals("https://cdn.example.com/live.mpd", spec.url)
        assertEquals("PipeUA/1.0", spec.userAgent)
        assertEquals("https://origin.example.com/", spec.headers["Referer"])
        assertEquals("tok99", spec.headers["X-Drm-Auth"])
        assertNotNull(app.cnctv.player.ClearKeyFormatter.tryParseInlineLicense(spec.licenseUrl))

        val pipeLicPayload = """Other::{"url":"https://cdn.example.com/wv.mpd","licenseUrl":"https://lic.example.com/wv|Origin=https://app.example.com"}"""
        val pipeLicId = "cnc:" + Base64.getEncoder().encodeToString(pipeLicPayload.toByteArray(Charsets.UTF_8))
        val decodedLic = CncPayloadDecoder.decode(pipeLicId)
        assertNotNull(decodedLic)
        assertEquals("https://lic.example.com/wv", decodedLic!!.second[0].licenseUrl)
        assertEquals("https://app.example.com", decodedLic.second[0].headers["Origin"])
    }

    @Test
    fun returns_null_for_non_cnc_or_malformed_id() {
        assertNull(CncPayloadDecoder.decode("tt1234567"))
        assertNull(CncPayloadDecoder.decode("cnc:not-valid-base64!!!"))
        assertNull(CncPayloadDecoder.decode("cnc:" + Base64.getEncoder().encodeToString("NoSeparator".toByteArray())))
    }
}
