package com.olbyine.music.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ListenTogetherInvitationRoutingTest {
    private fun fixture() = JSONObject(javaClass.getResource("/invitation-card-sanitized.json")!!.readText())

    private val native = "orpheus://nm/multiListenTogether/joinRoom?roomId=valid-room_123&inviterId=123456"
    private val web = "https://st.music.163.com/listen-together/multishare/index.html?roomId=valid-room_123&inviterUid=123456&isFLT=false"
    private fun wrap(raw: String, fallback: String = "https://st.music.163.com/app-upgrade/index/index.html?type=confidantCard") =
        "orpheus://open?url1=${java.net.URLEncoder.encode(raw, "UTF-8")}&url2=${java.net.URLEncoder.encode(fallback, "UTF-8")}"
    private fun rejects(raw: String) = assertTrue(raw, runCatching { ListenTogetherProtocol.parseInvitation(raw) }.isFailure)

    @Test
    fun nativeAndHttpsKeepExactIdentifiers() {
        listOf(native, web, wrap(native), wrap(web), (1..4).fold(native) { raw, _ -> wrap(raw) }).forEach {
            assertEquals(MultiRoomInvitation("valid-room_123", "123456"), ListenTogetherProtocol.parseInvitation(it))
            assertTrue(NeteaseLinks.resolve(it) is NeteaseTarget.ListenTogether)
        }
        assertEquals("000123", ListenTogetherProtocol.parseInvitation(native.replace("123456", "000123")).inviterUid)
        assertEquals("900719925474099312345678", ListenTogetherProtocol.parseInvitation(native.replace("123456", "900719925474099312345678")).inviterUid)
    }

    @Test
    fun wrappersCannotJoinFallbackOrBypassLimits() {
        rejects((1..5).fold(native) { raw, _ -> wrap(raw) })
        rejects(wrap("https://st.music.163.com/app-upgrade/index/index.html", native))
        rejects(wrap("http://st.music.163.com/listen-together/multishare/index.html?roomId=r&inviterUid=1", native))
        rejects(wrap(native) + "&url1=" + java.net.URLEncoder.encode(native, "UTF-8"))
        rejects(wrap(native).replace("orpheus://open?", "orpheus://user@open?"))
        rejects(wrap(native).replace("orpheus://open?", "orpheus://open:80?"))
        rejects(wrap(native).replace("orpheus://open?", "orpheus://open.evil.example?"))
        rejects(wrap(native) + "&isFLT=unknown")
        rejects(wrap(native) + "&roomId=r&roomId=r")
        rejects(wrap(native) + "&inviterId=1&inviterId=1")
        rejects(wrap(native) + "&inviterUid=1&inviterUid=1")
        rejects(native + "&padding=" + "x".repeat(16000))
    }

    @Test
    fun invalidNativeAndHttpsAreNeverJoinable() {
        listOf(native + "&roomId=other", native + "&inviterId=1", native + "&inviterUid=1", native.replace("inviterId=", "inviterUid="),
            native.replace("roomId=valid-room_123", "roomId=a%2Fb"), native.replace("roomId=valid-room_123", "roomId=a%252Fb"),
            native.replace("123456", "+123"), native.replace("123456", "1e5"), native.replace("123456", "1.0"), native.replace("123456", " 1"),
            native.replace("123456", "1".repeat(25)), native.replace("valid-room_123", "r".repeat(129)), native.replace("123456", ""),
            native + "&isFLT=true", native + "&isFLT=unknown", native + "&isFLT=false&isFLT=false",
            native.replace("nm/", "nm.evil.example/"), native.replace("nm/", "user@nm/"), native.replace("nm/", "nm:80/"),
            native.replace("/multiListenTogether/", "/multiListenTogether%2F"), native + "#fragment",
            web.replace("st.music.163.com", "st.music.163.com.evil.example"), web.replace("st.music.163.com", "evil@st.music.163.com"),
            web.replace("st.music.163.com", "st.music.163.com:443"), web.replace("https:", "http:"),
            web.replace("/listen-together/", "/listen-together%2F"), web + "&inviterUid=1", web + "&roomId=r", web.replace("false", "unknown")
        ).forEach { rejects(it); rejects(wrap(it)) }
    }

    @Test
    fun emptyExplicitPortsAreRejected() {
        rejects(native.replace("nm/", "nm:/"))
        rejects(web.replace("st.music.163.com/", "st.music.163.com:/"))
        rejects(wrap(native).replace("orpheus://open?", "orpheus://open:?"))
    }

    @Test
    fun brokenInvitationShowsJoinErrorInsteadOfUpgradePage() {
        val broken = wrap(native + "&invalid=%ZZ")
        rejects(broken)
        assertTrue(NeteaseLinks.resolve(broken) is NeteaseTarget.ListenTogether)
        val body = fixture()
        body.getJSONObject("generalMsg").put("nativeUrl", broken)
        assertTrue(NeteaseLinks.card(body)?.target is NeteaseTarget.ListenTogether)
    }

    @Test
    fun malformedNativeWrappersRemainErrorRoutes() {
        listOf(native.replace("/multiListenTogether/", "/multiListenTogether%2F"),
            wrap(native).replace("&url2=", "&broken=%ZZ&url2="),
            wrap(native).replace("%26inviterId", "%ZZ%26inviterId"),
            native + "&padding=" + "x".repeat(16000)).forEach {
            rejects(it)
            assertTrue(it, NeteaseLinks.resolve(it) is NeteaseTarget.ListenTogether)
            val body = fixture()
            body.getJSONObject("generalMsg").put("nativeUrl", it)
            assertTrue(NeteaseLinks.card(body)?.target is NeteaseTarget.ListenTogether)
        }
    }

    @Test
    fun recursiveCardSearchUsesVerifiedInvitationInsteadOfTitleOrUpgrade() {
        val body = JSONObject().put("title", "加入多人一起听").put("url", "https://example.test/article")
        assertTrue(NeteaseLinks.card(body)?.target is NeteaseTarget.Web)
        body.put("nested", org.json.JSONArray().put(JSONObject().put("unrelated", "x")).put(JSONObject().put("payload", JSONObject().put("h5Url", web).toString())))
        assertTrue(NeteaseLinks.card(body)?.target is NeteaseTarget.ListenTogether)
        body.put("nativeUrl", native.replace("123456", "invalid"))
        val card = NeteaseLinks.card(body)!!
        assertEquals(MultiRoomInvitation("valid-room_123", "123456"), ListenTogetherProtocol.parseInvitation((card.target as NeteaseTarget.ListenTogether).url))
    }

    @Test
    fun rawNativeNeverExtractsUnencodedFallbackAsMainTarget() {
        val raw = "orpheus://open?url1=https%3A%2F%2Fexample.test%2Farticle&url2=$web"
        rejects(raw)
        assertNull(NeteaseLinks.resolve(raw))
    }

    @Test
    fun ordinaryTargetsKeepExistingBehavior() {
        listOf("song" to NeteaseTarget.Song(42), "playlist" to NeteaseTarget.Playlist(42), "album" to NeteaseTarget.Album(42),
            "artist" to NeteaseTarget.Artist(42), "user" to NeteaseTarget.User(42), "mv" to NeteaseTarget.Mv(42)).forEach { (kind, expected) ->
            assertEquals(expected, NeteaseLinks.resolve("https://music.163.com/$kind?id=42"))
            assertEquals(expected, NeteaseLinks.resolve("orpheus://$kind/42"))
        }
        assertEquals(NeteaseTarget.Web("https://example.test/article"), NeteaseLinks.resolve("https://example.test/article"))
        assertEquals(NeteaseTarget.Song(42), NeteaseLinks.card(JSONObject("""{"song":{"id":42,"name":"Song"}}"""))?.target)
        assertFalse(NeteaseLinks.resolve(wrap("https://st.music.163.com/app-upgrade/index/index.html", native)) is NeteaseTarget.ListenTogether)
    }

    @Test
    fun realDoubleNativeCardKeepsRoomAndInviter() {
        val body = fixture()
        val raw = body.getJSONObject("generalMsg").getString("nativeUrl")
        val invitation = ListenTogetherProtocol.parseInvitation(raw)
        assertEquals("valid-room_123", invitation.roomId)
        assertEquals("123456", invitation.inviterUid)
        assertEquals("ListenTogether", NeteaseLinks.card(body)?.target?.javaClass?.simpleName)
        assertEquals("ListenTogether", NeteaseLinks.resolve(raw)?.javaClass?.simpleName)
        assertEquals("一起听", NeteaseLinks.card(body)?.label)
    }
}
