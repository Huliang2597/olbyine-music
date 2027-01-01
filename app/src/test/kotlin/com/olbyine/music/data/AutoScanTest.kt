package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AutoScanTest {
    @get:Rule val temp = TemporaryFolder()

    private val music = "content://docs/tree/primary%3AMusic"
    private val downloads = "content://docs/tree/primary%3ADownload"
    private fun part(tree: String, id: String) = AutoScanScope.Pick(tree, id, "名字/$id")

    @Test fun unscannedFolderIsReadWhole() {
        assertEquals(listOf(null), AutoScanScope.targets(music, emptySet(), emptySet()).map { it.documentId })
    }

    @Test fun onlyPickedSubfoldersAreReadAgain() {
        val first = AutoScanScope.remember(emptySet(), emptySet(), listOf(part(music, "a"), part(downloads, "x")))
        val second = AutoScanScope.remember(first.wholes, first.parts, listOf(part(music, "b")))
        assertEquals(setOf("a", "b"), AutoScanScope.targets(music, second.wholes, second.parts).mapTo(HashSet()) { it.documentId })
        assertEquals("名字/x", AutoScanScope.targets(downloads, second.wholes, second.parts).single().name)
    }

    @Test fun wholeScanCoversSubfoldersForGood() {
        val parts = AutoScanScope.remember(emptySet(), emptySet(), listOf(part(music, "a"), part(downloads, "x")))
        val whole = AutoScanScope.remember(parts.wholes, parts.parts, listOf(AutoScanScope.Pick(music, null, "Music")))
        val later = AutoScanScope.remember(whole.wholes, whole.parts, listOf(part(music, "b")))
        assertEquals(listOf(null), AutoScanScope.targets(music, later.wholes, later.parts).map { it.documentId })
        assertEquals(listOf("x"), AutoScanScope.targets(downloads, later.wholes, later.parts).map { it.documentId })
    }

    @Test fun handledFilesStayKnownAfterRestart() {
        val file = temp.root.resolve("seen.bin")
        ScanMemory(file).apply {
            add(listOf("$music/document/1", "$music/document/2", "$music/document/1"))
            add(listOf("$music/document/2", "$music/document/disc#cue=3"))
        }
        assertEquals(3 * 8L, file.length())
        val again = ScanMemory(file)
        assertTrue(again.has("$music/document/1"))
        assertTrue(again.has("$music/document/disc#cue=3"))
        assertFalse(again.has("$music/document/disc#cue=4"))
    }

    @Test fun brokenTailDoesNotShiftLaterRecords() {
        val file = temp.root.resolve("seen.bin")
        ScanMemory(file).add(listOf("one"))
        file.appendBytes(byteArrayOf(1, 2, 3))
        ScanMemory(file).add(listOf("two"))
        val again = ScanMemory(file)
        assertEquals(2 * 8L, file.length())
        assertTrue(again.has("one"))
        assertTrue(again.has("two"))
    }
}
