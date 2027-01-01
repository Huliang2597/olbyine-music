package com.olbyine.music.data.tags

import com.olbyine.music.playback.RandomReader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Random

/** 改标签时声音数据、歌词和没提到的标签都不能变 */
class SourceTagEditorTest {
    private val audio = ByteArray(200_000).also { Random(7).nextBytes(it) }.also { it[0] = 0xFF.toByte(); it[1] = 0xFB.toByte() }
    private val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(30_000).also { Random(1).nextBytes(it) }
    private val oldCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(5_000).also { Random(2).nextBytes(it) }
    private val change = TagChange("新歌名 Ω", "歌手甲 / 歌手乙", "专辑《名》", cover)

    private fun reader(bytes: ByteArray) = RandomReader(bytes.size.toLong()) { buffer, at ->
        if (at >= bytes.size) -1 else minOf(buffer.remaining().toLong(), bytes.size - at).toInt().also { buffer.put(bytes, at.toInt(), it) }
    }

    private fun edit(bytes: ByteArray, name: String, change: TagChange = this.change): ByteArray {
        val source = reader(bytes)
        val pieces = SourceTagEditor.plan(source, name, change) ?: return bytes
        val result = pieces.over(source)
        assertTrue("$name 的声音数据变了", SourceTagEditor.sameAudio(source, result, name, whole = true))
        return result.read(0, result.length.toInt())
    }

    /** 改一遍、核对，再改短一点，再用同样内容改一次应该什么都不用做 */
    private fun roundTrip(bytes: ByteArray, name: String): ByteArray {
        val once = edit(bytes, name)
        check(once, name, change)
        val shorter = TagChange("短", "歌手丙", "", oldCover)
        val twice = edit(once, name, shorter)
        check(twice, name, shorter)
        assertNull(SourceTagEditor.plan(reader(twice), name, shorter))
        return once
    }

    private fun check(bytes: ByteArray, name: String, change: TagChange) {
        val tags = SourceTagEditor.read(reader(bytes), name)
        for (field in TagField.entries) assertEquals(listOfNotNull(change[field]?.ifEmpty { null }), tags[field])
        assertArrayEquals(change.cover, tags.cover)
    }

    private fun join(vararg parts: ByteArray) = joinBytes(parts.toList())
    private fun le16(value: Int) = le32Bytes(value).copyOf(2)
    private fun ByteArray.has(text: ByteArray) = (0..size - text.size).any { at -> text.indices.all { this[at + it] == text[it] } }
    private fun utf16(text: String) = byteArrayOf(1, -1, -2) + text.toByteArray(Charsets.UTF_16LE)
    private fun safe(value: Int) = byteArrayOf((value shr 21 and 127).toByte(), (value shr 14 and 127).toByte(), (value shr 7 and 127).toByte(), (value and 127).toByte())

    private fun frame3(id: String, body: ByteArray) = join(id.toByteArray(), be32Bytes(body.size), ByteArray(2), body)
    private fun id3(version: Int, flags: Int, body: ByteArray) = join("ID3".toByteArray(), byteArrayOf(version.toByte(), 0, flags.toByte()), safe(body.size), body)
    private val lyrics = frame3("USLT", join(byteArrayOf(1), "chi".toByteArray(), byteArrayOf(-1, -2, 0, 0), utf16("[00:01.00]你好").drop(1).toByteArray()))
    private val replayGain = frame3("TXXX", "\u0000REPLAYGAIN_TRACK_GAIN\u0000-7.1 dB".toByteArray(Charsets.ISO_8859_1))
    private fun apic(type: Int, data: ByteArray) = frame3("APIC", join(byteArrayOf(0), "image/jpeg".toByteArray(), byteArrayOf(0, type.toByte(), 0), data))

    @Test
    fun mp3KeepsEverythingElse() {
        val back = byteArrayOf(1, 2, 3, 4, 5, 6, 7)
        val tag = id3(3, 0, join(frame3("TIT2", utf16("旧歌名")), frame3("TCOM", utf16("久石让")), lyrics, replayGain, apic(4, back), apic(3, oldCover), ByteArray(300)))
        val once = roundTrip(tag + audio, "a.mp3")
        assertTrue(once.has(lyrics) && once.has(replayGain) && once.has(frame3("TCOM", utf16("久石让"))) && once.has(apic(4, back)))
        assertFalse(once.has(oldCover))
        // 封面放得下时文件大小不变，声音数据不用挪
        val small = edit(tag + audio, "a.mp3", TagChange(title = "换个名字"))
        assertEquals(tag.size + audio.size, small.size)
        assertArrayEquals(oldCover, SourceTagEditor.read(reader(small), "a.mp3").cover)
    }

    @Test
    fun mp3WithoutAnyTagGetsOne() {
        roundTrip(audio, "a.mp3")
    }

    @Test
    fun oldAndUnusualId3VersionsSurvive() {
        fun frame2(id: String, body: ByteArray) = join(id.toByteArray(), be32Bytes(body.size).copyOfRange(1, 4), body)
        val ult = frame2("ULT", byteArrayOf(0) + "eng\u0000words".toByteArray())
        val pic = frame2("PIC", join(byteArrayOf(0), "JPG".toByteArray(), byteArrayOf(3, 0), oldCover))
        assertTrue(roundTrip(join(id3(2, 0, join(frame2("TT2", byteArrayOf(0) + "Old".toByteArray()), ult, pic)), audio), "a.mp3").has(ult))

        // 2.3 整体做过「不同步」处理，FF 后面都多了一个 00
        val url = frame3("WXXX", byteArrayOf(0, 0, 0x41, 0xFF.toByte(), 0xE0.toByte(), 0x42))
        val plain = join(frame3("TIT2", byteArrayOf(0) + "Old".toByteArray()), url)
        val unsynced = ByteArrayOutputStream().apply { plain.forEach { write(it.toInt()); if (it == 0xFF.toByte()) write(0) } }.toByteArray()
        assertTrue(roundTrip(id3(3, 0x80, unsynced) + audio, "a.mp3").has(url))

        fun frame4(id: String, body: ByteArray, size: ByteArray = safe(body.size)) = join(id.toByteArray(), size, ByteArray(2), body)
        val composer = byteArrayOf(3) + "久石让".toByteArray()
        assertTrue(roundTrip(id3(4, 0, join(frame4("TIT2", byteArrayOf(3) + "旧".toByteArray()), frame4("TCOM", composer))) + audio, "a.mp3").has(composer))
        // iTunes 把 2.4 的帧大小按普通整数写
        val itunes = id3(4, 0, join(frame4("APIC", join(byteArrayOf(0), "image/jpeg".toByteArray(), byteArrayOf(0, 3, 0), oldCover), be32Bytes(14 + oldCover.size)), frame4("TCOM", composer), ByteArray(50))) + audio
        assertArrayEquals(oldCover, SourceTagEditor.read(reader(itunes), "a.mp3").cover)
        assertTrue(roundTrip(itunes, "a.mp3").has(composer))
    }

    @Test
    fun trailingTagsFollowTheChange() {
        val v1 = ByteArray(128).also { "TAGOld title".toByteArray().copyInto(it); "2001".toByteArray().copyInto(it, 93) }
        val items = join(le32Bytes(3), le32Bytes(0), "Title\u0000Old".toByteArray(), le32Bytes(5), le32Bytes(0), "Genre\u0000Anime".toByteArray())
        val ape = join("APETAGEX".toByteArray(), le32Bytes(2000), le32Bytes(items.size + 32), le32Bytes(2), le32Bytes(1 shl 31 or (1 shl 29)), ByteArray(8), items,
            "APETAGEX".toByteArray(), le32Bytes(2000), le32Bytes(items.size + 32), le32Bytes(2), le32Bytes(1 shl 31), ByteArray(8))
        val once = roundTrip(join(audio, ape, v1), "a.mp3")
        assertFalse(once.has("Old".toByteArray()))
        assertTrue(once.has("Genre\u0000Anime".toByteArray()) && once.has("2001".toByteArray()))
        assertEquals("新歌名", String(once, once.size - 125, 30, charset("GBK")).substringBefore(' '))
    }

    @Test
    fun apeStyleFormatsUseTheTagAtTheEnd() {
        for ((magic, name) in listOf("MAC " to "a.ape", "wvpk" to "a.wv", "MPCK" to "a.mpc", "MP+\u0007" to "b.mpc", "tBaK" to "a.tak")) {
            val body = magic.toByteArray(Charsets.ISO_8859_1) + audio
            val once = roundTrip(body, name)
            assertArrayEquals(body, once.copyOf(body.size))
        }
        val tta = "TTA1".toByteArray() + audio
        assertArrayEquals(tta, roundTrip(tta, "a.tta").let { it.copyOfRange(it.size - tta.size, it.size) })
    }

    private fun comment(vararg entries: String) = join(le32Bytes(6), "vendor".toByteArray(), le32Bytes(entries.size), joinBytes(entries.map { it.toByteArray().let { e -> le32Bytes(e.size) + e } }))
    private fun block(type: Int, body: ByteArray, last: Boolean = false) = be32Bytes(body.size).also { it[0] = (type or if (last) 0x80 else 0).toByte() } + body

    @Test
    fun flacKeepsLyricsSeekTableAndOtherPictures() {
        val info = ByteArray(34) { it.toByte() }
        val seek = ByteArray(180) { (it * 3).toByte() }
        val back = FlacPicture.build(byteArrayOf(9, 9, 9)).also { it[3] = 4 }
        val head = join(block(0, info), block(4, comment("title=Old", "ARTIST=A", "ARTIST=B", "LYRICS=[00:01.00]你好", "REPLAYGAIN_TRACK_GAIN=-7")),
            block(3, seek), block(6, FlacPicture.build(oldCover)), block(6, back))
        for (padding in listOf(block(1, ByteArray(60_000), last = true), block(1, ByteArray(10), last = true))) {
            val file = join("fLaC".toByteArray(), head, padding, audio)
            val once = roundTrip(file, "a.flac")
            assertTrue(once.has("LYRICS=[00:01.00]你好".toByteArray()) && once.has("REPLAYGAIN_TRACK_GAIN=-7".toByteArray()) && once.has(seek) && once.has(back))
            assertFalse(once.has(oldCover))
            if (padding.size > 1000) assertEquals(file.size, once.size)
            assertArrayEquals(audio, once.copyOfRange(once.size - audio.size, once.size))
        }
        // 好几位歌手分开写的，界面上是连起来显示的：没改就别动
        val file = join("fLaC".toByteArray(), head, block(1, ByteArray(10), last = true), audio)
        val same = edit(file, "a.flac", TagChange(title = "X", artist = "A / B"))
        assertTrue(same.has("ARTIST=A".toByteArray()) && same.has("ARTIST=B".toByteArray()))
    }

    private fun page(serial: Int, sequence: Int, flags: Int, granule: Long, vararg packets: ByteArray): ByteArray {
        val lacing = packets.flatMap { packet -> List(packet.size / 255) { -1 } + (packet.size % 255) }.map(Int::toByte).toByteArray()
        return join("OggS".toByteArray(), byteArrayOf(0, flags.toByte()), le64Bytes(granule), le32Bytes(serial), le32Bytes(sequence), le32Bytes(0), byteArrayOf(lacing.size.toByte()), lacing, *packets)
    }

    @Test
    fun oggIsRepagedAndRenumbered() {
        val sound = List(20) { index -> audio.copyOfRange(index * 5000, index * 5000 + 4000) }
        fun pages(first: Int) = joinBytes(sound.mapIndexed { index, bytes -> page(77, first + index, if (index == 19) 4 else 0, index * 960L, bytes) })
        val setup = byteArrayOf(5) + "vorbis".toByteArray() + ByteArray(3000) { it.toByte() }
        val vorbis = join(page(77, 0, 2, 0, byteArrayOf(1) + "vorbis".toByteArray() + ByteArray(23)),
            page(77, 1, 0, 0, join(byteArrayOf(3), "vorbis".toByteArray(), comment("TITLE=Old", "LYRICS=啦"), byteArrayOf(1)), setup), pages(2))
        val opus = join(page(77, 0, 2, 0, "OpusHead".toByteArray() + ByteArray(11)), page(77, 1, 0, 0, "OpusTags".toByteArray() + comment("LYRICS=啦")), pages(2))
        for ((bytes, name) in listOf(vorbis to "a.ogg", opus to "a.opus")) {
            val once = roundTrip(bytes, name)
            assertTrue(once.has("LYRICS=啦".toByteArray()))
            var at = 0
            var expected = 0
            while (at < once.size) {
                assertEquals("OggS", once.ascii(at, 4))
                assertEquals(expected++, once.le32(at + 18))
                at += 27 + once.u8(at + 26) + (0 until once.u8(at + 26)).sumOf { once.u8(at + 27 + it) }
            }
            assertEquals(once.size, at)
        }
        assertTrue(edit(vorbis, "a.ogg").has(setup.copyOfRange(0, 200)))
    }

    private fun chunk(id: String, body: ByteArray, little: Boolean) =
        join(id.toByteArray(), if (little) le32Bytes(body.size) else be32Bytes(body.size), body, ByteArray(body.size and 1))

    @Test
    fun wavAndAiffKeepTheirSound() {
        val sound = audio.copyOf(99_999)
        val fmt = chunk("fmt ", join(le16(1), le16(2), le32Bytes(44100), le32Bytes(176400), le16(4), le16(16)), true)
        val info = chunk("LIST", join("INFO".toByteArray(), chunk("INAM", "旧名".toByteArray(charset("GBK")) + 0, true), chunk("ICMT", "note".toByteArray() + 0, true)), true)
        fun riff(vararg chunks: ByteArray) = join("RIFF".toByteArray(), le32Bytes(4 + chunks.sumOf { it.size }), "WAVE".toByteArray(), *chunks)
        for (file in listOf(riff(fmt, chunk("data", sound, true)), riff(fmt, info, chunk("data", sound, true)), riff(fmt, chunk("data", sound, true), info))) {
            val once = roundTrip(file, "a.wav")
            assertEquals(once.size - 8, once.le32(4))
            assertEquals(file.has("note".toByteArray()), once.has("note".toByteArray()))
        }
        // 录音软件没补上总长度的：声音一直到文件末尾
        val open = riff(fmt, chunk("data", sound.copyOf(99_998), true)).also { le32Bytes(0).copyInto(it, 4); le32Bytes(-1).copyInto(it, 40) }
        roundTrip(open, "a.wav")

        fun form(vararg chunks: ByteArray) = join("FORM".toByteArray(), be32Bytes(4 + chunks.sumOf { it.size }), "AIFF".toByteArray(), *chunks)
        val once = roundTrip(form(chunk("COMM", ByteArray(18), false), chunk("NAME", "Old".toByteArray(), false), chunk("SSND", sound, false)), "a.aiff")
        assertEquals(once.size - 8, once.be32(4))
    }

    @Test
    fun dsdFilesKeepTheirPointers() {
        val fmt = join("fmt ".toByteArray(), le64Bytes(52), ByteArray(40))
        val data = join("data".toByteArray(), le64Bytes(12L + audio.size), audio)
        fun dsf(tag: ByteArray) = join("DSD ".toByteArray(), le64Bytes(28), le64Bytes(28L + fmt.size + data.size + tag.size), le64Bytes(if (tag.isEmpty()) 0 else 28L + fmt.size + data.size), fmt, data, tag)
        for (file in listOf(dsf(ByteArray(0)), dsf(id3(3, 0, join(frame3("TIT2", utf16("旧")), lyrics))))) {
            val once = roundTrip(file, "a.dsf")
            assertEquals(once.size.toLong(), once.le64(12))
            assertEquals("ID3", once.ascii(once.le64(20).toInt(), 3))
            assertEquals(file.has(lyrics), once.has(lyrics))
        }
        fun wide(id: String, body: ByteArray) = join(id.toByteArray(), be64Bytes(body.size.toLong()), body, ByteArray(body.size and 1))
        val body = join("DSD ".toByteArray(), wide("FVER", ByteArray(4)), wide("PROP", ByteArray(60)), wide("DSD ", audio))
        val once = roundTrip(join("FRM8".toByteArray(), be64Bytes(body.size.toLong()), body), "a.dff")
        assertEquals(once.size - 12L, once.be64(4))
    }

    private fun box(type: String, vararg body: ByteArray) = join(be32Bytes(8 + body.sumOf { it.size }), type.toByteArray(Charsets.ISO_8859_1), *body)

    @Test
    fun mp4OffsetsFollowTheSound() {
        val ftyp = box("ftyp", "M4A ".toByteArray(), ByteArray(4))
        val count = 40
        fun moov(base: Int, udta: ByteArray): ByteArray = box("moov", box("mvhd", ByteArray(100)), box("trak", box("mdia", box("minf", box("stbl",
            box("stco", ByteArray(4), be32Bytes(count), joinBytes(List(count) { be32Bytes(base + it * 4000) })))))), udta)
        fun meta(vararg items: ByteArray) = box("udta", box("meta", ByteArray(4), box("hdlr", ByteArray(8), "mdirappl".toByteArray(), ByteArray(9)), box("ilst", *items)))
        fun text(type: String, value: String) = box(type, box("data", be32Bytes(1), ByteArray(4), value.toByteArray()))
        val lyric = text("\u00A9lyr", "[00:01.00]你好")
        val gain = box("----", box("mean", ByteArray(4), "com.apple.iTunes".toByteArray()), box("name", ByteArray(4), "iTunNORM".toByteArray()))
        for (udta in listOf(ByteArray(0), meta(text("\u00A9nam", "旧"), lyric, gain))) {
            val size = moov(0, udta).size
            val front = join(ftyp, moov(ftyp.size + size + 8, udta), box("mdat", audio))
            val behind = join(ftyp, box("mdat", audio), moov(ftyp.size + 8, udta))
            val spaced = join(ftyp, moov(ftyp.size + size + 8 + 60_000, udta), box("free", ByteArray(59_992)), box("mdat", audio))
            for ((name, file) in listOf("front" to front, "behind" to behind, "spaced" to spaced)) {
                val once = roundTrip(file, "$name.m4a")
                assertEquals(udta.isNotEmpty(), once.has(lyric) && once.has(gain))
                if (name == "spaced") assertEquals(file.size, once.size)
            }
        }
    }

    @Test
    fun brokenOrUnknownFilesAreLeftAlone() {
        fun refused(bytes: ByteArray, name: String) = runCatching { edit(bytes, name) }.exceptionOrNull() is TagEditException
        assertTrue(refused("fLaC".toByteArray() + block(0, ByteArray(34)) + block(4, comment("TITLE=x")), "a.flac"))
        assertTrue(refused(join("fLaC".toByteArray(), block(0, ByteArray(34)), block(4, byteArrayOf(-1, -1, -1, 127, 0), last = true), audio), "a.flac"))
        assertTrue(refused(ByteArray(5000), "a.mp3"))
        assertTrue(refused("RIFF".toByteArray() + ByteArray(4) + "WAVE".toByteArray(), "a.wav"))
        assertTrue(refused(id3(3, 0, ByteArray(9000)).copyOf(500), "a.mp3"))
        assertTrue(refused(ByteBuffer.allocate(4000).putInt(0x1A45DFA3).array(), "a.mka"))
        assertFalse(SourceTagEditor.supports("a.wma"))
        assertTrue(SourceTagEditor.supports("A.FLAC"))
    }
}
