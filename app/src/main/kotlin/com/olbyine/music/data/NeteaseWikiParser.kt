package com.olbyine.music.data

import org.json.JSONArray
import org.json.JSONObject

private fun JSONArray?.objects(): List<JSONObject> = this?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it) } }.orEmpty()

private fun String?.https(): String? = this?.takeIf { it.isNotBlank() && it != "null" }?.replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://")

internal object NeteaseWikiParser {
    private val link = Regex("""(?:orpheus://|/)?(song|playlist|album|artist|mv|user)(?:\?id=|/)(\d{2,20})""", RegexOption.IGNORE_CASE)
    private val sheetLink = Regex("""musicSheetId=(\d+)""", RegexOption.IGNORE_CASE)
    private val sheetSong = Regex("""songId=(\d+)""", RegexOption.IGNORE_CASE)

    fun section(block: JSONObject): NeteaseWikiSection? {
        val ui = block.optJSONObject("uiElement")
        val title = ui?.optJSONObject("mainTitle")?.optString("title")?.takeIf { it.isNotBlank() && it != "null" }
            ?: block.optString("blockTitle").takeIf { it.isNotBlank() && it != "null" } ?: ""
        val entries = block.optJSONArray("creatives").objects().flatMap(::entries)
        return if (entries.isEmpty()) null else NeteaseWikiSection(title, entries)
    }

    /** 「语种」那一格里的文字，比如「韩语、英语」分成两个 */
    fun languages(node: Any?, depth: Int = 0): List<String> = when {
        depth > 8 -> emptyList()
        node is JSONObject && node.optString("creativeType") == "language" ->
            node.optJSONObject("uiElement")?.optJSONArray("textLinks").objects()
                .flatMap { it.optString("text").split('、', '/', ',', '，') }
                .map(String::trim).filter { it.isNotEmpty() && it != "null" }
        node is JSONObject -> node.keys().asSequence().map { languages(node.opt(it), depth + 1) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        node is JSONArray -> (0 until node.length()).asSequence().map { languages(node.opt(it), depth + 1) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        else -> emptyList()
    }

    private fun entries(creative: JSONObject): List<NeteaseWikiEntry> {
        val ui = creative.optJSONObject("uiElement")
        if (creative.optString("creativeType").equals("sheet", true) && target(creative) !is NeteaseTarget.Sheet) return emptyList()
        val headline = title(ui)
        val resources = creative.optJSONArray("resources").objects()
        if (headline == null && resources.count { title(it.optJSONObject("uiElement")) != null } > 1) {
            return resources.mapNotNull { resource ->
                val element = resource.optJSONObject("uiElement") ?: return@mapNotNull null
                val name = title(element) ?: return@mapNotNull null
                NeteaseWikiEntry(name, text(element, name), picture(element), targetOf(resource))
            }
        }
        val headlineName = headline ?: ""
        val resourceTitle = resources.mapNotNull { title(it.optJSONObject("uiElement")) }.firstOrNull { it.isNotBlank() }.orEmpty()
        val name = if (headlineName.isNotBlank() && resourceTitle.startsWith(headlineName) && resourceTitle.length > headlineName.length) {
            resourceTitle
        } else {
            headlineName
        }
        val resourceText = resources.mapNotNull { resource ->
            val element = resource.optJSONObject("uiElement") ?: return@mapNotNull null
            element.optJSONArray("descriptions").objects()
                .mapNotNull { it.optString("description").takeIf { value -> value.isNotBlank() && value != "null" } }
                .joinToString("")
                .takeIf { it.isNotBlank() }
        }.firstOrNull().orEmpty()
        val text = text(ui, name).ifBlank { resourceText }
            .ifBlank { resources.mapNotNull { title(it.optJSONObject("uiElement")) }.joinToString("、") }
        val image = picture(ui) ?: resources.firstNotNullOfOrNull { picture(it.optJSONObject("uiElement")) }
        return if (name.isBlank() && text.isBlank()) emptyList() else listOf(NeteaseWikiEntry(name, text, image, target(creative)))
    }

    private fun title(ui: JSONObject?): String? =
        ui?.optJSONObject("mainTitle")?.optString("title")?.takeIf { it.isNotBlank() && it != "null" }?.trim()

    private fun text(ui: JSONObject?, name: String): String {
        val texts = LinkedHashSet<String>()
        ui?.optJSONArray("textLinks").objects().forEach { texts += it.optString("text") }
        ui?.optJSONArray("descriptions").objects().forEach { texts += it.optString("description") }
        ui?.optJSONObject("subTitle")?.optString("title")?.let { texts += it }
        ui?.optJSONArray("subTitles").objects().forEach { texts += it.optString("title") }
        ui?.optJSONArray("labels").objects().forEach { texts += it.optString("title") }
        return texts.map(String::trim).filter { it.isNotBlank() && it != "null" && it != name }.joinToString("、")
    }

    private fun picture(ui: JSONObject?): String? =
        ui?.optJSONArray("images").objects().firstNotNullOfOrNull { it.optString("imageUrl").https() }
            ?: ui?.optJSONObject("image")?.optString("imageUrl")?.https()

    private fun targetOf(resource: JSONObject): NeteaseTarget? {
        val id = resource.optString("resourceId").toLongOrNull()?.takeIf { it > 0 }
        if (id != null) {
            when (resource.optString("resourceType").uppercase()) {
                "SONG" -> return NeteaseTarget.Song(id)
                "PLAYLIST" -> return NeteaseTarget.Playlist(id)
                "ALBUM" -> return NeteaseTarget.Album(id)
                "ARTIST" -> return NeteaseTarget.Artist(id)
                "MV" -> return NeteaseTarget.Mv(id)
                "USER" -> return NeteaseTarget.User(id)
            }
        }
        return target(resource)
    }

    private fun target(node: Any?): NeteaseTarget? {
        val found = ArrayList<String>()
        fun walk(value: Any?, depth: Int) {
            if (depth > 8 || found.size > 40) return
            when (value) {
                is String -> if (value.length in 4..300) found += value
                is JSONObject -> value.keys().forEach { walk(value.opt(it), depth + 1) }
                is JSONArray -> for (i in 0 until value.length()) walk(value.opt(i), depth + 1)
            }
        }
        walk(node, 0)
        for (text in found) {
            val sheet = sheetLink.find(text)
            if (sheet != null) {
                val sheetId = sheet.groupValues[1].toLongOrNull() ?: continue
                if (sheetId > 0L) return NeteaseTarget.Sheet(sheetId, sheetSong.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L)
            }
            val match = link.find(text) ?: continue
            val id = match.groupValues[2].toLongOrNull() ?: continue
            if (id <= 0L) continue
            return when (match.groupValues[1].lowercase()) {
                "song" -> NeteaseTarget.Song(id)
                "playlist" -> NeteaseTarget.Playlist(id)
                "album" -> NeteaseTarget.Album(id)
                "artist" -> NeteaseTarget.Artist(id)
                "mv" -> NeteaseTarget.Mv(id)
                "user" -> NeteaseTarget.User(id)
                else -> null
            }
        }
        return null
    }
}
