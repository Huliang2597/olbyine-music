package com.olbyine.music.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ListenTogetherProtocolTest {
    @Test
    fun invitationKeepsOfficialRoomAndInviterExactly() {
        val link = "https://st.music.163.com/listen-together/multishare/index.html?roomId=6e669bed1e5ce4e8165c63ceaf052967_1794662818264&inviterUid=1573781080&isFLT=false"
        val invite = ListenTogetherProtocol.parseInvitation(link)
        assertEquals("6e669bed1e5ce4e8165c63ceaf052967_1794662818264", invite.roomId)
        assertEquals("1573781080", invite.inviterUid)
        assertEquals(invite, ListenTogetherProtocol.parseInvitation(invite.link()))
    }

    @Test
    fun invalidAndDuplicateInvitationsAreRejected() {
        val prefix = "https://st.music.163.com/listen-together/multishare/index.html?roomId=r&inviterUid=1"
        listOf(prefix.replace("st.music.163.com", "st.music.163.com.evil.example"), "$prefix&roomId=other", "$prefix&isFLT=true", prefix.replace("https://", "http://"), prefix.replace("roomId=r", "roomId=a%2Fb")).forEach {
            assertTrue(runCatching { ListenTogetherProtocol.parseInvitation(it) }.isFailure)
        }
    }

    @Test
    fun businessFailureDoesNotBecomeSuccessfulJoinOrSongOperation() {
        assertTrue(runCatching { ListenTogetherProtocol.requireMutation(JSONObject("""{"code":200,"data":{"success":false}}"""), true) }.isFailure)
        assertTrue(runCatching { ListenTogetherProtocol.requireSongOperation(JSONObject("""{"code":200,"data":{"failedCode":10000}}""")) }.isFailure)
        assertTrue(runCatching { ListenTogetherProtocol.requireSongOperation(JSONObject("""{"code":200,"data":{"failedCode":10000,"result":true}}""")) }.isFailure)
        ListenTogetherProtocol.requireSongOperation(JSONObject("""{"code":200,"data":{"failedCode":0}}"""))
    }

    @Test
    fun snapshotUsesWireAliasesAndPreservesLargeUserIds() {
        val raw = JSONObject("""{"roomId":"r","multiLtRoomUserAgg":{"onlineNums":2,"onlineUserInfos":[{"uid":"9007199254740993","nickname":"A"}]},"multiRoomInfoDTO":{"chatRoomId":"9007199254740994","roomBizType":1},"roomPlaySongInfo":{"playSong":{"songId":"123","songBizId":"456"},"version":3,"playedTime":1000,"songDuration":3000}}""")
        val room = ListenTogetherProtocol.parseSnapshot(raw, 100)
        assertEquals(2, room.onlineCount)
        assertEquals("9007199254740993", room.members.single().uid)
        assertEquals("9007199254740994", room.chatRoomId)
        assertEquals("私密好友房", room.roomTypeLabel)
        assertEquals(1500L, room.playback!!.targetPosition(600))
        assertEquals(2900L, room.playback!!.targetPosition(6000))
    }

    @Test
    fun rejectsStalePlaybackAndConvertsHeartbeatSeconds() {
        val a = MultiRoomPlayback(null, 4, 100, 1000, 10, false, 0, emptyList(), 0)
        assertFalse(ListenTogetherProtocol.acceptPlayback(a, a.copy(version = 3, sampledAt = 20)))
        assertFalse(ListenTogetherProtocol.acceptPlayback(a, a.copy(sampledAt = 9)))
        assertTrue(ListenTogetherProtocol.acceptPlayback(a, a.copy(sampledAt = 20)))
        assertEquals(5000L, ListenTogetherProtocol.heartbeatInterval(5.0))
        assertEquals(60000L, ListenTogetherProtocol.heartbeatInterval(600.0))
    }

    @Test
    fun chatFiltersOtherRoomAndPrivateRecipientsAndDeduplicates() {
        val rows = JSONArray("""[{"roomId":"r","sendUid":"1","sendTime":10,"imChatRoomMsgBody":{"text":"A"}},{"roomId":"other","sendUid":"2","sendTime":11},{"roomId":"r","sendUid":"3","sendTime":12,"onlyCanSeeUserIds":["9"]},{"roomId":"r","sendUid":"1","sendTime":10,"imChatRoomMsgBody":{"text":"A"}}]""")
        val page = ListenTogetherProtocol.parseChat(JSONObject().put("data", JSONObject().put("records", rows)), "r", "1")
        assertEquals(1, page.messages.size)
        assertEquals("A", page.messages.single().text)
    }

    @Test
    fun queueKeepsOccurrencesAndRecommenderAndFiltersCurrent() {
        val body = JSONObject("""{"data":{"songLists":[{"songInfo":{"resourceId":"123","bizId":"9007199254740993","title":"First","artistName":["A","B"],"coverUrl":"https://example.test/c.jpg","upCnt":3,"uped":true},"rcmdUid":"77","nickname":"Listener","selfRcmd":true},{"songInfo":{"resourceId":"123","bizId":"102","title":"Again"},"rcmdUid":0}],"page":{"more":true,"cursor":"20"}}}""")
        val page = ListenTogetherProtocol.parseQueue(body)
        assertEquals(2, page.entries.size)
        assertEquals("9007199254740993", page.entries[0].song.songBizId)
        assertEquals("Listener", page.entries[0].recommender)
        assertEquals("A / B", page.entries[0].artist)
        assertEquals(3, page.entries[0].upCount)
        assertTrue(page.entries[0].uped)
        assertTrue(page.entries[0].selfRecommended)
        assertEquals("20", page.cursor)
        assertTrue(page.more)
        assertEquals(listOf("102"), ListenTogetherProtocol.waitingQueue(page.entries + page.entries, "9007199254740993").map { it.song.songBizId })
        assertTrue(runCatching { ListenTogetherProtocol.parseQueue(JSONObject("""{"data":{}}""")) }.isFailure)
    }

    @Test
    fun onlyOrdinaryNeteaseStreamingCanPushIntoRoom() {
        assertTrue(ListenTogetherProtocol.isNeteaseStream("ncm:123", "ncm://song/123"))
        assertFalse(ListenTogetherProtocol.isNeteaseStream("ncm:123", "ncm://song/123?lx=1"))
        assertFalse(ListenTogetherProtocol.isNeteaseStream("ncm:123", "file:///track.flac"))
        assertFalse(ListenTogetherProtocol.isNeteaseStream("kw:123", "kw://song/123"))
    }
}
