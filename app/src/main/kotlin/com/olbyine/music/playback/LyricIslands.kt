package com.olbyine.music.playback

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject

/** 正在显示的这一句，和它所属的歌 */
internal class IslandLyric(val line: String, val below: String?, val title: String, val artist: String) {
    val song: String get() = listOf(title, artist).filter(String::isNotBlank).joinToString(" · ")
}

/** 一种岛的左右两侧各能放多宽的字。[left] 为 0 表示左侧只有图标 */
internal enum class LyricIsland(val left: Int, val right: Int) {
    /**
     * 系统标准的实况通知胶囊：左侧固定是图标，文字（shortCriticalText）只能在右侧。
     * ColorOS 16、HyperOS 3.0.300 以上没有焦点通知权限时、原生安卓都是它
     */
    STANDARD(0, 12),

    /** ColorOS 17 的流体云：通知里带上模板，左右两侧都能放字 */
    FLUID_CLOUD(10, 12),

    /** HyperOS 的超级岛（焦点通知） */
    SUPER_ISLAND(12, 14);

    companion object {
        private val isXiaomi = Build.MANUFACTURER.lowercase().let { it == "xiaomi" || it == "redmi" || it == "poco" }

        /** 要跨进程问系统，别在主线程反复调 */
        fun current(context: Context): LyricIsland = when {
            isXiaomi && focusAllowed(context) -> SUPER_ISLAND
            Build.VERSION.SDK_INT >= 37 && ColorOsMediaWhitelist.isColorOs() -> FLUID_CLOUD
            else -> STANDARD
        }

        /**
         * 系统让不让 Olbyine 用焦点通知。不让的时候，能显示标准实况通知的新系统改走标准胶囊，
         * 两样都带上反而可能两样都不显示；老系统没有别的路，照旧带上
         */
        private fun focusAllowed(context: Context): Boolean {
            val answer = runCatching {
                context.contentResolver.call(
                    "content://miui.statusbar.notification.public".toUri(), "canShowFocus", null,
                    Bundle().apply { putString("package", context.packageName) },
                )?.getBoolean("canShowFocus", false)
            }.getOrNull()
            if (answer == true) return true
            val standard = Build.VERSION.SDK_INT >= 36 &&
                context.getSystemService(android.app.NotificationManager::class.java)?.canPostPromotedNotifications() == true
            return !standard
        }
    }
}

/**
 * ColorOS 17 的流体云模板，写在通知的两个附加字段里，由系统的流体云插件读取。没有这两个字段时系统按标准实况通知画：
 * 左边图标、右边文字，歌词就只占了右半边。模板解析不了时系统会自己退回标准样子，所以标准字段照样要填。
 * 字段名和结构参考 ByteJuno/HuaweiPods-ColorOS、SANWU5/c17-statusbar、axiom-fn/FacePass。
 */
internal object FluidCloudTemplate {
    private const val CAPSULE = "oplus.livealert.capsule"
    private const val CARD = "oplus.livealert.card"
    private const val COVER = "olbyine_island_cover"

    fun attach(builder: Notification.Builder, lyric: IslandLyric, piece: IslandPiece, cover: Icon) {
        builder.extras.apply {
            putString(CAPSULE, capsule(piece).toString())
            putString(CARD, card(lyric).toString())
            putParcelable(COVER, cover)
        }
    }

    /** t_sym：两侧对称的胶囊。first 在摄像头左边，last 在右边 */
    private fun capsule(piece: IslandPiece): JSONObject {
        val data = JSONObject().put("type", "t_sym").put("firstIcon", icon("CIRCLE", "SMALL"))
        if (piece.left.isNotEmpty()) data.put("firstTitle", text(piece.left))
        if (piece.right.isNotEmpty()) data.put("lastTitle", text(piece.right).put("position", 4))
        return JSONObject().put("capsuleData", data)
    }

    /** 点开后的卡片和锁屏、息屏上的小卡。只有胶囊没有卡片时，整份模板会被系统拒绝 */
    private fun card(lyric: IslandLyric): JSONObject {
        val labels = JSONArray()
        for (row in listOfNotNull(lyric.below, lyric.song)) if (row.isNotBlank()) labels.put(JSONArray().put(text(row)))
        return JSONObject()
            .put(
                "primaryData",
                JSONObject().put("type", "t_standard").put("icon", icon("SQUARE", null)).put("title", text(lyric.line)).put("labels", labels),
            )
            .put(
                "criticalData",
                JSONObject().put("type", "t_sym_action").put("firstIcon", icon(null, "SMALL"))
                    .put("firstTitle", text(lyric.line)).put("firstContent", text(lyric.song)),
            )
    }

    private fun icon(shape: String?, size: String?): JSONObject =
        JSONObject().put("Icon", JSONObject().put("icon", "icon/$COVER").putOpt("shape", shape).putOpt("size", size))

    private fun text(value: String): JSONObject = JSONObject().put("text", value).put("desc", value)
}

/**
 * HyperOS 的超级岛（焦点通知）。大岛左边是封面和前半句，右边是后半句；小岛只有封面。
 * 字段名参考 D4vidDf/HyperIsland-ToolKit 和 FrancoGiudans/Capsulyric。
 */
internal object SuperIslandTemplate {
    private const val PARAM = "miui.focus.param"
    private const val PICS = "miui.focus.pics"
    private const val COVER = "miui.focus.pic_cover"

    fun attach(builder: Notification.Builder, lyric: IslandLyric, piece: IslandPiece, cover: Bitmap?) {
        val pic = cover?.let { JSONObject().put("type", 1).put("pic", COVER) }
        val left = JSONObject().put("type", 1).putOpt("picInfo", pic)
        if (piece.left.isNotEmpty()) left.put("textInfo", text(piece.left))
        val big = JSONObject().put("imageTextInfoLeft", left)
        if (piece.right.isNotEmpty()) big.put("textInfo", text(piece.right))
        val island = JSONObject()
            .put("islandProperty", 1)
            .put("bigIslandArea", big)
            .put("smallIslandArea", JSONObject().putOpt("picInfo", pic))
            .putOpt("shareData", cover?.let {
                JSONObject().put("pic", COVER).put("title", lyric.title).put("content", lyric.line)
                    .put("shareContent", lyric.line + "\n—— " + lyric.song)
            })
        val params = JSONObject()
            .put("protocol", 1)
            .put("business", "music")
            .put("enableFloat", false)
            .put("islandFirstFloat", false)
            .put("updatable", true)
            .put("ticker", lyric.line)
            .put("aodTitle", lyric.line)
            .put(
                "baseInfo",
                JSONObject().put("type", 2).put("title", lyric.line).put("content", lyric.below ?: lyric.song)
                    .putOpt("subContent", lyric.song.takeIf { lyric.below != null }),
            )
            .put("param_island", island)
        if (pic != null) {
            params.put("tickerPic", COVER).put("aodPic", COVER).put("picInfo", pic)
            builder.extras.putBundle(PICS, Bundle().apply { putParcelable(COVER, Icon.createWithBitmap(cover)) })
        }
        builder.extras.putString(PARAM, JSONObject().put("param_v2", params).toString())
    }

    private fun text(value: String): JSONObject = JSONObject().put("title", value).put("showHighlightColor", false).put("narrowFont", false)
}
