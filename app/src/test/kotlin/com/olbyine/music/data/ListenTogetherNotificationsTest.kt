package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import java.security.KeyPairGenerator
import javax.crypto.Cipher
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.net.Socket
import java.net.SocketAddress
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import java.net.ServerSocket
import java.net.InetAddress
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class ListenTogetherNotificationsTest {
    @Test
    fun loopbackTcpCompletesRsaRc4LoginAndReturnsOnlyFreshReceipt() = runBlocking {
        val started = CompletableDeferred<Unit>()
        ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))).use { server ->
            server.soTimeout = 2000
            val serverTask = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    socket.soTimeout = 2000
                    val input = socket.getInputStream()
                    val output = socket.getOutputStream()
                    fun readRaw(transform: (ByteArray) -> ByteArray = { it }): ByteArray {
                        val reader = MiniNotificationCodec.FrameReader()
                        while (true) {
                            val byte = input.read()
                            if (byte < 0) throw IOException("unexpected EOF")
                            val frames = reader.push(transform(byteArrayOf(byte.toByte())))
                            if (frames.isNotEmpty()) return frames.single()
                        }
                    }
                    val handshake = MiniNotificationCodec.packet(readRaw())
                    val prefix = MiniNotificationCodec.properties(mapOf(0 to 6, 1 to 0, 2 to 0, 3 to 1, 4 to 1, 7 to 0, 8 to "688ebe2a6a7da3d1125936d9ee8b0966"))
                    val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(Cipher.DECRYPT_MODE, keyPair.private) }
                    val plaintext = handshake.body.drop(prefix.size).chunked(128).fold(ByteArray(0)) { bytes, block -> bytes + rsa.doFinal(block.toByteArray()) }
                    val key = plaintext.copyOfRange(3, 19)
                    val encrypt = MiniNotificationCodec.StreamCipher(key)
                    val decrypt = MiniNotificationCodec.StreamCipher(key)
                    val greeting = encrypt.transform(MiniNotificationCodec.frame(1, 5, 1))
                    for (byte in greeting) { output.write(byte.toInt() and 255); output.flush() }
                    val login = MiniNotificationCodec.packet(readRaw(decrypt::transform))
                    assertEquals("test-token", MiniNotificationCodec.readProperties(login.body)[1000])
                    output.write(encrypt.transform(MiniNotificationCodec.frame(2, 2, 2)))
                    started.await()
                    val id = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(77).array()
                    val content = MiniNotificationCodec.properties(mapOf(0 to 1000, 5 to notice("loopback-room")))
                    val raw = id + byteArrayOf(0, 7, 3, 0, 0, 0) + content
                    output.write(encrypt.transform(MiniNotificationCodec.frame(4, 1, 3, raw)))
                    output.flush()
                    val receipt = MiniNotificationCodec.packet(readRaw(decrypt::transform))
                    assertEquals(4 to 3, receipt.service to receipt.command)
                    assertArrayEquals(id + byteArrayOf(0, 7, 3, 1, 0, 0), receipt.body)
                    assertEquals(-1, input.read())
                }
            }
            val x = ListenTogetherNotifications(MiniNotificationSettings(
                addressFactory = { InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), server.localPort) },
                publicKey = keyPair.public,
                loginTimeoutMillis = 1500,
                totalTimeoutMillis = 3000,
            ))
            try {
                assertEquals("loopback-room", withTimeout(3000) { x.match("account", "test-token") { started.complete(Unit); 1000L } })
                serverTask.await()
            } finally { x.close(); serverTask.cancel() }
        }
    }

    @Test
    fun cancellationDuringSuspendedStartClosesImmediately() = runBlocking {
        val socket = ScriptedSocket().apply { loginAutomatically() }
        val began = CompletableDeferred<Unit>()
        val pending = async { connection(socket).match("account", "test-token") { began.complete(Unit); delay(5000); 1000L } }
        withTimeout(2000) { began.await() }
        pending.cancelAndJoin()
        assertTrue(socket.isClosed)
    }

    @Test
    fun malformedAuthenticatedFrameClosesConnection() = runBlocking {
        val socket = ScriptedSocket().apply { loginAutomatically() }
        val error = try { connection(socket).match("account", "token") { socket.send(7, 3, byteArrayOf(1, 5, 127)); 1000L }; null } catch (error: IllegalArgumentException) { error }
        assertTrue(error?.message.orEmpty().contains("字段"))
        assertTrue(socket.isClosed)
    }

    @Test
    fun cacheEvictsOldestDeliveryAndRetainsMostRecent128Ids() {
        val x = fixture()
        x.login()
        for (id in 1L..129L) x.notify(id, notice())
        x.notify(129, notice())
        assertEquals(129, x.notices.size)
        x.notify(1, notice())
        assertEquals(130, x.notices.size)
        assertEquals(132, x.writes.size)
    }

    private class ScriptedSocket : Socket() {
        private val inbound = LinkedBlockingQueue<Int>()
        private var remaining = ByteArray(0)
        private val closed = AtomicBoolean(false)
        private val serverCipher = MiniNotificationCodec.StreamCipher(ByteArray(16) { 42 })
        val writes = CopyOnWriteArrayList<ByteArray>()
        val connected = CompletableDeferred<Unit>()
        private val closedLatch = CountDownLatch(1)
        var stallConnect = false
        var endpoint: SocketAddress? = null
        var noDelay = false
        var onWrite: (Int) -> Unit = {}

        override fun connect(endpoint: SocketAddress, timeout: Int) {
            if (closed.get()) throw IOException("closed")
            this.endpoint = endpoint
            connected.complete(Unit)
            if (stallConnect) {
                if (!closedLatch.await(3, TimeUnit.SECONDS)) throw IOException("test connect stalled")
                throw IOException("closed")
            }
        }

        override fun setTcpNoDelay(on: Boolean) { noDelay = on }

        override fun getInputStream(): InputStream = object : InputStream() {
            override fun read(): Int {
                val next = inbound.poll(3, TimeUnit.SECONDS) ?: throw IOException("test socket stalled")
                return next
            }
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (remaining.isEmpty()) {
                    val first = read()
                    if (first < 0) return -1
                    val chunk = ArrayList<Byte>()
                    chunk += first.toByte()
                    while (chunk.size < length) {
                        val next = inbound.poll() ?: break
                        if (next < 0) { inbound.offer(next); break }
                        chunk += next.toByte()
                    }
                    remaining = chunk.toByteArray()
                }
                val count = minOf(length, remaining.size)
                remaining.copyInto(bytes, offset, 0, count)
                remaining = remaining.copyOfRange(count, remaining.size)
                return count
            }
        }

        override fun getOutputStream(): OutputStream = object : OutputStream() {
            override fun write(value: Int) { write(byteArrayOf(value.toByte())) }
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                if (closed.get()) throw IOException("closed")
                writes += bytes.copyOfRange(offset, offset + length)
                onWrite(writes.size)
            }
        }

        fun send(service: Int, command: Int, body: ByteArray = ByteArray(0)) {
            synchronized(serverCipher) {
                serverCipher.transform(MiniNotificationCodec.frame(service, command, 1, body)).forEach { inbound.offer(it.toInt() and 255) }
            }
        }

        fun loginAutomatically() {
            onWrite = { count -> if (count == 1) send(1, 5) else if (count == 2) send(2, 2) }
        }

        fun notify(content: String, timestamp: Long) { send(7, 3, MiniNotificationCodec.properties(mapOf(0 to timestamp, 5 to content))) }
        fun disconnect() { inbound.offer(-1) }
        override fun isClosed(): Boolean = closed.get()
        override fun close() {
            if (closed.compareAndSet(false, true)) {
                inbound.offer(-1)
                closedLatch.countDown()
            }
        }
    }

    private fun connection(socket: ScriptedSocket, loginMillis: Long = 1000, totalMillis: Long = 3000, heartbeatMillis: Long = 10000): ListenTogetherNotifications = ListenTogetherNotifications(MiniNotificationSettings(
        socketFactory = { socket },
        addressFactory = { InetSocketAddress.createUnresolved("link-music-main.netease.im", 8080) },
        publicKey = keyPair.public,
        keyFactory = { sessionKey.copyOf() },
        loginTimeoutMillis = loginMillis,
        totalTimeoutMillis = totalMillis,
        heartbeatMillis = heartbeatMillis,
    ))

    @Test
    fun matchStartsOnlyAfterLoginAndWaitsForFreshOfficialAck() = runBlocking {
        val socket = ScriptedSocket()
        val started = AtomicBoolean(false)
        socket.onWrite = { count ->
            if (count == 1) { assertTrue(!started.get()); socket.send(1, 5) }
            if (count == 2) { assertTrue(!started.get()); socket.send(2, 2) }
        }
        val match = connection(socket)
        val room = withTimeout(2000) { match.match("account", "test-token") {
            started.set(true)
            socket.notify(notice("old-room"), 999)
            socket.notify(notice("other-room", "other-business"), 1001)
            socket.notify("""{"status":"MATCH_SUCCESS","roomId":"status-room"}""", 1001)
            socket.notify(notice("fresh-room"), 1000)
            delay(20)
            1000L
        } }
        assertEquals("fresh-room", room)
        assertEquals("link-music-main.netease.im", (socket.endpoint as InetSocketAddress).hostString)
        assertEquals(8080, (socket.endpoint as InetSocketAddress).port)
        assertTrue(socket.noDelay)
        assertTrue(socket.isClosed)
    }

    @Test
    fun closeInterruptsBlockedConnectAndCancelsSuspendedStart() = runBlocking {
        val connecting = ScriptedSocket().apply { stallConnect = true }
        val first = connection(connecting)
        val opening = async { first.match("account", "token") { throw AssertionError("unexpected login") } }
        withTimeout(2000) { connecting.connected.await() }
        first.close()
        assertTrue(try { withTimeout(500) { opening.await() }; false } catch (_: CancellationException) { true })
        assertTrue(connecting.isClosed)
        val waiting = ScriptedSocket().apply { loginAutomatically() }
        val second = connection(waiting)
        val began = CompletableDeferred<Unit>()
        val starting = async { second.match("account", "token") { began.complete(Unit); delay(5000); 1000L } }
        withTimeout(2000) { began.await() }
        second.close()
        assertTrue(try { withTimeout(500) { starting.await() }; false } catch (_: CancellationException) { true })
        assertTrue(waiting.isClosed)
    }

    @Test
    fun loginDeadlineDoesNotWaitForBlockedDnsResolution() = runBlocking {
        val socket = ScriptedSocket()
        val resolving = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val x = ListenTogetherNotifications(MiniNotificationSettings(
            socketFactory = { socket },
            addressFactory = {
                resolving.complete(Unit)
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                while (release.count > 0 && System.nanoTime() < deadline) {
                    try { release.await(20, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
                }
                InetSocketAddress.createUnresolved("link-music-main.netease.im", 8080)
            },
            publicKey = keyPair.public,
            keyFactory = { sessionKey.copyOf() },
            loginTimeoutMillis = 50,
            totalTimeoutMillis = 2000,
        ))
        val finished = CompletableDeferred<IOException?>()
        val pending = async {
            val error = try { x.match("account", "token") { throw AssertionError("unexpected login") }; null } catch (error: IOException) { error }
            finished.complete(error)
        }
        try {
            withTimeout(2000) { resolving.await() }
            val error = withTimeout(500) { finished.await() }
            assertTrue(error?.message.orEmpty().contains("连接匹配通知服务超时"))
            assertTrue(socket.isClosed)
        } finally { release.countDown(); x.close(); pending.cancelAndJoin() }
    }

    @Test
    fun startFailureAndInvalidStartTimeAlwaysCloseSocket() = runBlocking {
        val failed = ScriptedSocket().apply { loginAutomatically() }
        val error = try { connection(failed).match("account", "token") { throw IOException("start failed") }; null } catch (error: IOException) { error }
        assertEquals("start failed", error?.message)
        assertTrue(failed.isClosed)
        val invalid = ScriptedSocket().apply { loginAutomatically() }
        val invalidError = try { connection(invalid).match("account", "token") { 0L }; null } catch (error: IllegalArgumentException) { error }
        assertEquals("匹配启动时间无效", invalidError?.message)
        assertTrue(invalid.isClosed)
    }

    @Test
    fun defaultPublicKeyDecodesAndDefaultSessionUsesOfficialHandshake() = runBlocking {
        val socket = ScriptedSocket().apply { loginAutomatically() }
        val x = ListenTogetherNotifications(MiniNotificationSettings(
            socketFactory = { socket },
            addressFactory = { InetSocketAddress.createUnresolved("link-music-main.netease.im", 8080) },
            keyFactory = { sessionKey.copyOf() },
        ))
        assertEquals("public-key-room", x.match("account", "test-token") { socket.notify(notice("public-key-room"), 1000); 1000L })
        val handshake = MiniNotificationCodec.packet(MiniNotificationCodec.FrameReader().push(socket.writes.first()).single())
        assertEquals(1 to 5, handshake.service to handshake.command)
        assertTrue(socket.isClosed)
    }

    @Test
    fun currentFailedNoticeProducesExplicitErrorInsteadOfRoom() = runBlocking {
        val socket = ScriptedSocket().apply { loginAutomatically() }
        val failure = try {
            connection(socket).match("account", "test-token") {
                socket.notify("""{"msgType":132,"bizType":"music_listenTogether_multi_match_song","serverExt":{"subType":"STRANGER_MULTI_MATCH_FAILED","data":{"failedType":"NOT_SATISFIED"}}}""", 1000)
                1000L
            }
            null
        } catch (error: IOException) { error }
        assertTrue(failure?.message.orEmpty().contains("NOT_SATISFIED"))
        assertTrue(socket.isClosed)
    }

    @Test
    fun closeCancelsPendingLoginAndPreventsStart() = runBlocking {
        val socket = ScriptedSocket()
        val x = connection(socket)
        val started = AtomicBoolean(false)
        val pending = async { x.match("account", "test-token") { started.set(true); 1000L } }
        withTimeout(2000) { socket.connected.await() }
        x.close()
        x.close()
        assertTrue(try { withTimeout(500) { pending.await() }; false } catch (_: CancellationException) { true })
        assertTrue(socket.isClosed)
        assertTrue(!started.get())
    }

    @Test
    fun coroutineCancellationClosesBlockedSocket() = runBlocking {
        val socket = ScriptedSocket().apply { loginAutomatically() }
        val began = CompletableDeferred<Unit>()
        val pending = async { connection(socket).match("account", "test-token") { began.complete(Unit); 1000L } }
        withTimeout(2000) { began.await() }
        pending.cancelAndJoin()
        assertTrue(socket.isClosed)
    }

    @Test
    fun loginAndTotalDeadlinesCloseSocketIncludingSuspendedStart() = runBlocking {
        val waiting = ScriptedSocket()
        val loginError = try { connection(waiting, loginMillis = 50).match("account", "test-token") { throw AssertionError("start before login") }; null } catch (error: IOException) { error }
        assertTrue(loginError?.message.orEmpty().contains("连接匹配通知服务超时"))
        assertTrue(waiting.isClosed)
        val started = ScriptedSocket().apply { loginAutomatically() }
        val totalError = try { connection(started, totalMillis = 150).match("account", "test-token") { delay(5000); 1000L }; null } catch (error: IOException) { error }
        assertTrue(totalError?.message.orEmpty().contains("匹配超时"))
        assertTrue(started.isClosed)
    }

    @Test
    fun heartbeatRunsWhileMatchingAndStopsOnClose() = runBlocking {
        val socket = ScriptedSocket().apply { loginAutomatically() }
        val began = CompletableDeferred<Unit>()
        val x = connection(socket, heartbeatMillis = 20)
        val pending = async { x.match("account", "test-token") { began.complete(Unit); 1000L } }
        withTimeout(2000) { began.await(); while (socket.writes.size < 4) delay(5) }
        x.close()
        try { pending.await() } catch (_: CancellationException) {}
        val writes = socket.writes.size
        delay(60)
        assertEquals(writes, socket.writes.size)
        val cipher = MiniNotificationCodec.StreamCipher(sessionKey)
        val packets = socket.writes.drop(1).map { MiniNotificationCodec.packet(MiniNotificationCodec.FrameReader().push(cipher.transform(it)).single()) }
        assertTrue(packets.drop(1).all { it.service == 1 && it.command == 2 })
        assertTrue(socket.isClosed)
    }

    @Test
    fun disconnectDuringStartCancelsStartAndPreservesConnectionFailure() = runBlocking {
        val socket = ScriptedSocket().apply { loginAutomatically() }
        val error = try {
            withTimeout(1500) { connection(socket).match("account", "test-token") { socket.disconnect(); delay(5000); 1000L } }
            null
        } catch (error: IOException) { error }
        assertTrue(error?.message.orEmpty().contains("断开"))
        assertTrue(socket.isClosed)
    }

    @Test
    fun invalidCredentialsAndClosedConnectionsNeverOpenSocket() = runBlocking {
        val count = AtomicInteger(0)
        val x = ListenTogetherNotifications(MiniNotificationSettings(socketFactory = { count.incrementAndGet(); ScriptedSocket() }, publicKey = keyPair.public))
        for ((account, token) in listOf("" to "token", "account" to "", "account" to "x".repeat(4097))) {
            val error = try { x.match(account, token) { 1000L }; null } catch (error: IllegalArgumentException) { error }
            assertTrue(error?.message.orEmpty().contains("通知凭据"))
        }
        x.close()
        assertTrue(try { x.match("account", "token") { 1000L }; false } catch (_: IllegalStateException) { true })
        assertEquals(0, count.get())
    }

    private val sessionKey = ByteArray(16) { 42 }
    private val keyPair by lazy { KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair() }

    private class ProtocolFixture(val protocol: MiniNotificationProtocol, val writes: MutableList<ByteArray>, val notices: MutableList<MiniTimedNotice>, val serverCipher: MiniNotificationCodec.StreamCipher, val authenticated: () -> Boolean) {
        fun receive(service: Int, command: Int, body: ByteArray = ByteArray(0), status: Int? = null) {
            val raw = MiniNotificationCodec.FrameReader().push(MiniNotificationCodec.frame(service, command, 1, body)).single()
            val packet = if (status == null) raw else raw.copyOfRange(0, 5).also { it[4] = 2 } + byteArrayOf(status.toByte(), (status ushr 8).toByte()) + body
            protocol.receive(serverCipher.transform(MiniNotificationCodec.varint(packet.size) + packet))
        }

        fun login() {
            receive(1, 5)
            receive(2, 2)
        }

        fun notify(id: Long, body: String, timestamp: String = "123", command: Int = 1) {
            val delivery = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(id).array()
            receive(4, command, delivery + MiniNotificationCodec.frame(7, 3, 0, MiniNotificationCodec.properties(mapOf(0 to timestamp, 5 to body))))
        }
    }

    private fun fixture(): ProtocolFixture {
        val writes = mutableListOf<ByteArray>()
        val notices = mutableListOf<MiniTimedNotice>()
        var authenticated = false
        val protocol = MiniNotificationProtocol("ACCOUNT", "test-token", sessionKey.copyOf(), keyPair.public, "test-installation", { writes += it }, { authenticated = true }, { notices += it })
        return ProtocolFixture(protocol, writes, notices, MiniNotificationCodec.StreamCipher(sessionKey), { authenticated })
    }

    private fun notice(room: String = "test-room", business: String = "music_listenTogether_multi_match_song"): String = """{"msgType":133,"bizType":"$business","serverExt":{"subType":"STRANGER_MULTI_MATCH_WAIT_ACK","data":{"roomId":"$room"}}}"""

    @Test
    fun rsaHandshakeContainsOfficialCredentialsAndReplaysLoginWithRc4() {
        val x = fixture()
        val handshake = MiniNotificationCodec.packet(MiniNotificationCodec.FrameReader().push(x.protocol.handshake).single())
        assertEquals(1 to 5, handshake.service to handshake.command)
        val expectedProperties = MiniNotificationCodec.properties(mapOf(0 to 6, 1 to 0, 2 to 0, 3 to 1, 4 to 1, 7 to 0, 8 to "688ebe2a6a7da3d1125936d9ee8b0966"))
        assertArrayEquals(expectedProperties, handshake.body.copyOfRange(0, expectedProperties.size))
        val encrypted = handshake.body.copyOfRange(expectedProperties.size, handshake.body.size)
        val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(Cipher.DECRYPT_MODE, keyPair.private) }
        val plaintext = encrypted.toList().chunked(128).fold(ByteArray(0)) { bytes, block -> bytes + rsa.doFinal(block.toByteArray()) }
        assertArrayEquals(byteArrayOf(1, 0, 16) + sessionKey, plaintext.copyOfRange(0, 19))
        val login = plaintext.copyOfRange(19, plaintext.size)
        val fields = MiniNotificationCodec.readProperties(MiniNotificationCodec.packet(MiniNotificationCodec.FrameReader().push(login).single()).body)
        assertEquals(mapOf(3 to "64", 6 to "6", 8 to "0", 9 to "1", 18 to "688ebe2a6a7da3d1125936d9ee8b0966", 19 to "account", 25 to "music-party", 26 to "test-installation", 1000 to "test-token"), fields)
        x.receive(1, 5)
        assertArrayEquals(login, MiniNotificationCodec.StreamCipher(sessionKey).transform(x.writes.single()))
        assertTrue(!x.authenticated())
        x.receive(2, 2)
        assertTrue(x.authenticated())
    }

    @Test
    fun duplicatePositiveDeliveriesAlwaysReceiveAckButDispatchOnce() {
        val x = fixture()
        x.login()
        x.notify(1, notice(business = "other-business"))
        x.notify(2, notice())
        x.notify(2, notice())
        assertEquals(listOf(MiniTimedNotice(123.0, MiniMatchNotice.Ready("test-room"))), x.notices)
        val cipher = MiniNotificationCodec.StreamCipher(sessionKey)
        val packets = x.writes.flatMap { MiniNotificationCodec.FrameReader().push(cipher.transform(it)) }.map { MiniNotificationCodec.packet(it) }
        assertEquals(listOf(2 to 2, 4 to 3, 4 to 3, 4 to 3), packets.map { it.service to it.command })
        assertArrayEquals(byteArrayOf(2, 0, 0, 0, 0, 0, 0, 0), packets.last().body.copyOfRange(0, 8))
        assertEquals(1, packets.last().body[(8 until packets.last().body.size).first { packets.last().body[it].toInt() and 128 == 0 } + 3].toInt())
    }

    @Test
    fun timestampsFollowJavaScriptNumberConversionWithoutJavaSuffixes() {
        val x = fixture()
        x.login()
        for (time in listOf(" 123.0 ", "0x7b", "0o173", "0b1111011", ".123e3")) x.notify(0, notice(), time)
        assertEquals(5, x.notices.size)
        assertTrue(x.notices.all { it.timestamp == 123.0 })
    }

    @Test
    fun zeroAndNegativeDeliveryIdsNeverDeduplicateOrAck() {
        val x = fixture()
        x.login()
        for (id in listOf(0L, -1L)) {
            x.notify(id, notice("room_a"))
            x.notify(id, notice("room_b"))
        }
        assertEquals(listOf("room_a", "room_b", "room_a", "room_b"), x.notices.map { (it.notice as MiniMatchNotice.Ready).roomId })
        assertEquals(1, x.writes.size)
    }

    @Test
    fun embeddedAckSerialMatchesEnvelopeCommandAndNestingIsBounded() {
        val x = fixture()
        x.login()
        x.notify(12, notice(), command = 2)
        val cipher = MiniNotificationCodec.StreamCipher(sessionKey)
        cipher.transform(x.writes.first())
        val ack = MiniNotificationCodec.packet(MiniNotificationCodec.FrameReader().push(cipher.transform(x.writes.last())).single())
        assertEquals(0, ack.body[(8 until ack.body.size).first { ack.body[it].toInt() and 128 == 0 } + 3].toInt())
        var nested = MiniNotificationCodec.frame(7, 3, 0, MiniNotificationCodec.properties(mapOf(0 to 123, 5 to notice())))
        repeat(3) { nested = MiniNotificationCodec.frame(4, 10, 0, ByteArray(8) + nested) }
        val raw = MiniNotificationCodec.packet(MiniNotificationCodec.FrameReader().push(nested).single())
        x.receive(raw.service, raw.command, raw.body)
        assertEquals(2, x.notices.size)
        nested = MiniNotificationCodec.frame(4, 11, 0, ByteArray(8) + nested)
        val tooDeep = MiniNotificationCodec.packet(MiniNotificationCodec.FrameReader().push(nested).single())
        assertThrows(IllegalArgumentException::class.java) { x.receive(tooDeep.service, tooDeep.command, tooDeep.body) }
    }

    @Test
    fun rejectsAuthenticationFailuresAndIgnoresUnauthenticatedOrInvalidTimestampNotices() {
        val x = fixture()
        x.receive(7, 3, MiniNotificationCodec.properties(mapOf(0 to 123, 5 to notice())))
        assertTrue(x.notices.isEmpty())
        assertThrows(java.io.IOException::class.java) { fixture().receive(1, 5, status = 403) }
        val failedLogin = fixture()
        failedLogin.receive(1, 5)
        assertThrows(java.io.IOException::class.java) { failedLogin.receive(2, 2, status = 401) }
        x.login()
        for (time in listOf("", "0", "-1", "NaN", "Infinity", "123f", "123D")) x.notify(0, notice(), time)
        assertTrue(x.notices.isEmpty())
        x.receive(7, 3, MiniNotificationCodec.properties(mapOf(0 to 123, 5 to "{")))
        x.notify(0, notice())
        assertEquals(1, x.notices.size)
        assertThrows(java.io.IOException::class.java) { x.receive(2, 5) }
    }

    private fun envelope(type: Any = 133, business: String = "music_listenTogether_multi_match_song", subtype: String = "STRANGER_MULTI_MATCH_WAIT_ACK", data: Any = mapOf("roomId" to "room-1")): Map<String, Any> = mapOf("msgType" to type, "bizType" to business, "serverExt" to mapOf("subType" to subtype, "data" to data))

    @Test
    fun officialWaitAckSupportsObjectAndNestedJsonStrings() {
        assertEquals(MiniMatchNotice.Ready("room-1"), parseMiniMatchNotice(envelope()))
        assertEquals(MiniMatchNotice.Ready("room_2"), parseMiniMatchNotice("""{"msgType":132,"bizType":"music_listenTogether_multi_match_song","serverExt":"{\"subType\":\"STRANGER_MULTI_MATCH_WAIT_ACK\",\"data\":\"{\\\"roomId\\\":\\\"room_2\\\"}\"}"}"""))
        assertEquals(MiniMatchNotice.Ready("room-1"), parseMiniMatchNotice(envelope(type = 132.0)))
    }

    @Test
    fun unrelatedBusinessAndUnconfirmedStatusNeverAuthorizeRoom() {
        for (type in listOf<Any>("133", 131, true)) assertNull(parseMiniMatchNotice(envelope(type = type)))
        assertNull(parseMiniMatchNotice(envelope(business = "other-business")))
        for (subtype in listOf("MATCH_SUCCESS", "STRANGER_MULTI_MATCH_READY", "RECONNECT_SUCCESS")) assertNull(parseMiniMatchNotice(envelope(subtype = subtype)))
        assertNull(parseMiniMatchNotice(mapOf("status" to "SUCCESS", "roomId" to "room-1")))
        assertNull(parseMiniMatchNotice("[]"))
        assertNull(parseMiniMatchNotice("{"))
        assertNull(parseMiniMatchNotice("""{'msgType':133,'bizType':'music_listenTogether_multi_match_song','serverExt':{'subType':'STRANGER_MULTI_MATCH_WAIT_ACK','data':{'roomId':'room-1'}}}"""))
    }

    @Test
    fun roomIdRequiresBoundedAsciiIdentifier() {
        for (room in listOf<Any>(1, "", "room 1", "a/b", "../room", "房间", "a".repeat(129), "room\n")) assertNull(parseMiniMatchNotice(envelope(data = mapOf("roomId" to room))))
        assertNull(parseMiniMatchNotice(envelope(data = emptyList<String>())))
        assertEquals(MiniMatchNotice.Ready("a".repeat(128)), parseMiniMatchNotice(envelope(data = mapOf("roomId" to "a".repeat(128)))))
    }

    @Test
    fun explicitFailureKeepsOnlyBoundedReason() {
        assertEquals(MiniMatchNotice.Failed("NOT_SATISFIED"), parseMiniMatchNotice(envelope(subtype = "STRANGER_MULTI_MATCH_FAILED", data = mapOf("failedType" to "NOT_SATISFIED"))))
        assertEquals(MiniMatchNotice.Failed("x".repeat(100)), parseMiniMatchNotice(envelope(subtype = "STRANGER_MULTI_MATCH_FAILED", data = mapOf("failedType" to "x".repeat(120)))))
        assertEquals(MiniMatchNotice.Failed("MATCH_FAILED"), parseMiniMatchNotice(envelope(subtype = "STRANGER_MULTI_MATCH_FAILED", data = emptyMap<String, String>())))
        assertNull(parseMiniMatchNotice(mapOf("msgType" to 133, "bizType" to "music_listenTogether_multi_match_song", "serverExt" to mapOf("subType" to "STRANGER_MULTI_MATCH_FAILED"))))
    }
}
