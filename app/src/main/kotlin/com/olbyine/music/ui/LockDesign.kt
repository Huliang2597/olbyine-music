package com.olbyine.music.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/*
 * 锁屏设计器的数据：一个设计 = 画布（390×844 设计单位，和常见手机的 dp 尺寸一致）+ 一组图层。
 * 每个图层是“类型 + 属性表”，属性按键存取、按类型给默认值，方便序列化、撤销和以后加新属性。
 * 坐标：x、y 是图层中心，w、h 是宽高，单位都是设计单位（画布宽 390）。
 */

internal const val CanvasW = 390f
internal const val CanvasH = 844f

internal enum class LayerKind(val id: String, val label: String) {
    TEXT("text", "文字"),
    IMAGE("image", "图片"),
    RECT("rect", "矩形"),
    ELLIPSE("ellipse", "椭圆"),
    COVER("cover", "封面"),
    LYRICS("lyrics", "逐字歌词"),
    PROGRESS("progress", "进度条"),
    CONTROLS("controls", "播放按钮"),
    SPECTRUM("spectrum", "音乐频谱"),
    BACKDROP("backdrop", "动态背景"),
    CLOCK("clock", "表盘"),
    VINYL("vinyl", "唱片"),
    GLOW("glow", "光斑"),
    LINE("line", "线条"),
    POLY("poly", "多边形"),
    ANIME("anime", "二次元场景"),
    ;

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: RECT
    }
}

@Immutable
internal data class DesignLayer(val id: String, val kind: LayerKind, val props: Map<String, Any>) {
    private fun raw(key: String): Any? = props[key] ?: kindDefaults(kind)[key] ?: CommonDefaults[key]
    fun f(key: String): Float = (raw(key) as? Number)?.toFloat() ?: 0f
    fun i(key: String): Int = (raw(key) as? Number)?.toInt() ?: 0
    fun s(key: String): String = raw(key)?.toString() ?: ""
    fun b(key: String): Boolean = raw(key) as? Boolean ?: false
    /** 颜色存成 ARGB 长整数。 */
    fun color(key: String): Long = (raw(key) as? Number)?.toLong() ?: 0xFFFFFFFFL
    val name: String get() = s("name").ifBlank { kind.label }
    val visible: Boolean get() = b("visible")
    val locked: Boolean get() = b("locked")

    fun with(key: String, value: Any): DesignLayer = copy(props = props + (key to value))
    fun with(vararg pairs: Pair<String, Any>): DesignLayer = copy(props = props + pairs)

    fun toJson(): JSONObject {
        val p = JSONObject()
        for ((k, v) in props) p.put(k, v)
        return JSONObject().put("id", id).put("kind", kind.id).put("props", p)
    }

    companion object {
        fun create(kind: LayerKind, vararg pairs: Pair<String, Any>): DesignLayer =
            DesignLayer(newId(), kind, mapOf("name" to kind.label) + pairs)

        fun fromJson(json: JSONObject): DesignLayer {
            val p = json.optJSONObject("props") ?: JSONObject()
            val map = LinkedHashMap<String, Any>()
            for (key in p.keys()) {
                when (val v = p.get(key)) {
                    is Int -> map[key] = v.toLong()
                    is Long, is Double, is Boolean, is String -> map[key] = v
                    is Number -> map[key] = v.toDouble()
                }
            }
            return DesignLayer(json.optString("id").ifBlank { newId() }, LayerKind.of(json.optString("kind")), map)
        }
    }
}

@Immutable
internal data class LockDesign(
    val id: String,
    val name: String,
    val background: Long = 0xFF000000L,
    val layers: List<DesignLayer>,
    /** 用途：lock 锁屏、player 播放页、theme 主题背景。三者共用同一个设计器和文件格式。 */
    val purpose: String = PURPOSE_LOCK,
    /** 主题用：界面强调色（ARGB），0 表示跟随封面。 */
    val accent: Long = 0L,
) {
    fun layer(id: String?): DesignLayer? = layers.firstOrNull { it.id == id }
    fun replace(layer: DesignLayer): LockDesign = copy(layers = layers.map { if (it.id == layer.id) layer else it })

    fun toJson(): JSONObject = JSONObject()
        .put("format", "olbyine-lock")
        .put("version", 1)
        .put("id", id)
        .put("name", name)
        .put("purpose", purpose)
        .put("accent", accent)
        .put("background", background)
        .put("width", CanvasW.toDouble())
        .put("height", CanvasH.toDouble())
        .put("layers", JSONArray().apply { layers.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(json: JSONObject, id: String = json.optString("id")): LockDesign {
            val array = json.optJSONArray("layers") ?: JSONArray()
            return LockDesign(
                id = id.ifBlank { newId() },
                name = json.optString("name").ifBlank { "我的锁屏" },
                background = json.optLong("background", 0xFF000000L),
                layers = (0 until array.length()).mapNotNull { runCatching { DesignLayer.fromJson(array.getJSONObject(it)) }.getOrNull() },
                purpose = json.optString("purpose").ifBlank { PURPOSE_LOCK },
                accent = json.optLong("accent", 0L),
            )
        }
    }
}

internal const val PURPOSE_LOCK = "lock"
internal const val PURPOSE_PLAYER = "player"
internal const val PURPOSE_THEME = "theme"

internal fun purposeLabel(purpose: String) = when (purpose) {
    PURPOSE_PLAYER -> "播放页"
    PURPOSE_THEME -> "主题"
    else -> "锁屏"
}

internal fun purposeExtension(purpose: String) = when (purpose) {
    PURPOSE_PLAYER -> "olbyplayer"
    PURPOSE_THEME -> "olbytheme"
    else -> "olbylock"
}

internal fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

private val CommonDefaults: Map<String, Any> = mapOf(
    "x" to CanvasW / 2, "y" to CanvasH / 2, "w" to 200f, "h" to 120f, "rot" to 0f, "opacity" to 1f,
    "blend" to "normal", "visible" to true, "locked" to false,
    "fill" to 0xFFFFFFFFL, "fill2" to 0L, "gradAngle" to 90f, "radius" to 0f, "stroke" to 0f, "strokeColor" to 0xFFFFFFFFL,
    "shadow" to 0L, "shadowBlur" to 12f, "shadowX" to 0f, "shadowY" to 4f,
    "blur" to 0f, "bright" to 0f, "contrast" to 1f, "sat" to 1f, "hue" to 0f,
    "anim" to "none", "animSpeed" to 1f, "animAmount" to .5f,
    "react" to "none", "reactBand" to "bass", "reactAmount" to .5f,
    "intro" to "none", "introDelay" to 0f, "introDur" to .7f,
    "mask" to "none", "maskFade" to "none", "maskAmount" to .45f,
)

private fun kindDefaults(kind: LayerKind): Map<String, Any> = when (kind) {
    LayerKind.TEXT -> mapOf(
        "text" to "文字", "font" to "sans", "size" to 32f, "weight" to 600L, "italic" to false, "align" to "center",
        "tracking" to 0f, "lineHeight" to 1.15f, "fill" to 0xFFFFFFFFL, "h" to 60f, "w" to 300f,
        "textStroke" to 0f, "textStrokeColor" to 0xFF000000L, "vertical" to false, "upper" to false, "bgColor" to 0L, "bgPad" to 8f,
    )
    LayerKind.IMAGE -> mapOf("fit" to "crop", "w" to 240f, "h" to 240f)
    LayerKind.RECT -> mapOf("fill" to 0x33FFFFFFL, "radius" to 24f)
    LayerKind.ELLIPSE -> mapOf("fill" to 0x55FFFFFFL, "w" to 160f, "h" to 160f)
    LayerKind.COVER -> mapOf("w" to 260f, "h" to 260f, "radius" to 20f, "stroke" to 0f)
    LayerKind.LYRICS -> mapOf("w" to 350f, "h" to 220f, "lyricSize" to 26f, "lyricAlign" to .45f, "fade" to 40f, "tintOn" to false, "fill" to 0xFFFFFFFFL, "glow" to false)
    LayerKind.PROGRESS -> mapOf("w" to 330f, "h" to 24f, "pstyle" to "line", "fill" to 0xFFFFFFFFL, "fill2" to 0x33FFFFFFL, "thickness" to 4f, "times" to true)
    LayerKind.CONTROLS -> mapOf("w" to 300f, "h" to 80f, "cstyle" to "filled", "fill" to 0xFFFFFFFFL, "iconColor" to 0xFF111114L)
    LayerKind.SPECTRUM -> mapOf("w" to 380f, "h" to 380f, "shape" to "circle", "bars" to 72L, "specColor" to "cover", "showCover" to true, "specShake" to 0f, "specPulse" to 1f)
    LayerKind.BACKDROP -> mapOf("x" to CanvasW / 2, "y" to CanvasH / 2, "w" to CanvasW, "h" to CanvasH, "mode" to "flow", "dim" to .3f)
    LayerKind.CLOCK -> mapOf("w" to 220f, "h" to 220f, "face" to "ticks", "fill" to 0xFFFFFFFFL, "fill2" to 0xFFFF5A5AL, "seconds" to true, "thickness" to 4f)
    LayerKind.VINYL -> mapOf("w" to 300f, "h" to 300f, "spin" to true, "label" to .38f, "fill" to 0xFF0C0C0EL)
    LayerKind.GLOW -> mapOf("w" to 320f, "h" to 320f, "fill" to 0xCC7C9CFFL, "softness" to .7f, "coverTint" to true)
    LayerKind.LINE -> mapOf("w" to 300f, "h" to 12f, "thickness" to 2f, "dash" to false, "fill" to 0xFFFFFFFFL)
    LayerKind.POLY -> mapOf("w" to 160f, "h" to 160f, "sides" to 6L, "star" to false, "inner" to .5f, "fill" to 0x55FFFFFFL)
    LayerKind.ANIME -> mapOf("x" to CanvasW / 2, "y" to CanvasH / 2, "w" to CanvasW, "h" to CanvasH, "scene" to "sakura", "night" to false, "motion" to true)
}

/** 设计文件：filesDir/lock_designs/<id>/design.json，导入的图片放在同一目录。 */
internal object LockDesignStore {
    private val _revision = MutableStateFlow(0)
    /** 每次保存、删除、导入都会加一，界面据此刷新。 */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun root(context: Context) = File(context.filesDir, "lock_designs").apply { mkdirs() }
    fun dir(context: Context, id: String) = File(root(context), safeName(id)).apply { mkdirs() }

    fun list(context: Context, purpose: String = PURPOSE_LOCK): List<LockDesign> =
        root(context).listFiles().orEmpty()
            .filter { File(it, "design.json").exists() }
            .sortedByDescending { File(it, "design.json").lastModified() }
            .mapNotNull { load(context, it.name) }
            .filter { it.purpose == purpose }

    fun load(context: Context, id: String): LockDesign? = runCatching {
        val file = File(File(root(context), safeName(id)), "design.json")
        if (!file.exists()) return null
        LockDesign.fromJson(JSONObject(file.readText()), id)
    }.getOrNull()

    fun save(context: Context, design: LockDesign) {
        val dir = dir(context, design.id)
        val temp = File(dir, "design.json.tmp")
        temp.writeText(design.toJson().toString(2))
        temp.renameTo(File(dir, "design.json"))
        // 清掉不再被引用的图片
        val used = design.layers.mapNotNull { it.props["image"] as? String }.toSet()
        dir.listFiles().orEmpty().filter { it.name.startsWith("img_") && it.name !in used }.forEach { it.delete() }
        _revision.value++
    }

    fun delete(context: Context, id: String) {
        File(root(context), safeName(id)).deleteRecursively()
        _revision.value++
    }

    fun duplicate(context: Context, design: LockDesign): LockDesign {
        val copy = design.copy(id = newId(), name = design.name + " 副本")
        dir(context, design.id).listFiles().orEmpty().filter { it.name.startsWith("img_") }
            .forEach { it.copyTo(File(dir(context, copy.id), it.name), overwrite = true) }
        save(context, copy)
        return copy
    }

    fun imageFile(context: Context, designId: String, name: String): File = File(dir(context, designId), safeName(name))

    /** 把选中的图片复制进设计目录，返回文件名和宽高比（宽/高）。 */
    fun importImage(context: Context, designId: String, uri: Uri): Pair<String, Float>? = runCatching {
        val name = "img_" + newId() + ".img"
        val file = File(dir(context, designId), name)
        context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) {
            file.delete()
            return null
        }
        name to bounds.outWidth.toFloat() / bounds.outHeight.coerceAtLeast(1)
    }.getOrNull()

    /** 导出成 .olbylock（zip：design.json + 图片）。 */
    fun export(context: Context, design: LockDesign, target: Uri): Boolean = runCatching {
        context.contentResolver.openOutputStream(target)?.use { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("design.json"))
                zip.write(design.toJson().toString(2).toByteArray())
                zip.closeEntry()
                val used = design.layers.mapNotNull { it.props["image"] as? String }.toSet()
                for (name in used) {
                    val file = imageFile(context, design.id, name)
                    if (!file.exists()) continue
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } ?: return false
        true
    }.getOrDefault(false)

    /** 导入别人分享的模板，换一个新 id 保存，返回导入后的设计。 */
    fun import(context: Context, source: Uri, purpose: String? = null): LockDesign? = runCatching {
        val id = newId()
        val dir = dir(context, id)
        var json: JSONObject? = null
        var total = 0L
        context.contentResolver.openInputStream(source)?.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    // 只接受平铺的文件名，防止路径穿越；单个模板最多 60 MB
                    val name = entry.name.substringAfterLast('/')
                    when {
                        name == "design.json" -> json = JSONObject(zip.readBytes().toString(Charsets.UTF_8))
                        name.startsWith("img_") && safeName(name) == name -> {
                            val file = File(dir, name)
                            file.outputStream().use { out ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read < 0) break
                                    total += read
                                    if (total > 60L * 1024 * 1024) error("模板太大")
                                    out.write(buffer, 0, read)
                                }
                            }
                        }
                    }
                }
            }
        }
        val parsed = json ?: run {
            dir.deleteRecursively()
            return null
        }
        if (parsed.optString("format") != "olbyine-lock") {
            dir.deleteRecursively()
            return null
        }
        // 按入口归类：从主题页导入的就当主题用，文件里写的用途只作默认
        val design = LockDesign.fromJson(parsed, id).let { if (purpose != null) it.copy(purpose = purpose) else it }
        save(context, design)
        design
    }.getOrNull()

    private fun safeName(name: String) = name.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(80)

    // ------------------------------------------------------------ 模板

    /** 内置模板：id 到名称。新建设计时从这里挑。 */
    val Templates = listOf(
        "starter" to "环形律动", "magazine" to "杂志封面", "bigtype" to "极简大字", "vinyl" to "唱片机",
        "film" to "宽银幕", "dial" to "表盘", "poem" to "诗笺", "blank" to "空白",
    )

    fun templates(purpose: String): List<Pair<String, String>> = when (purpose) {
        PURPOSE_THEME -> ThemeTemplates
        PURPOSE_PLAYER -> PlayerTemplates + Templates
        else -> Templates
    }

    val ThemeTemplates = listOf(
        "t_mocha" to "Catppuccin Mocha", "t_latte" to "Catppuccin Latte", "t_rosepine" to "Rosé Pine", "t_dawn" to "Rosé Pine Dawn",
        "t_tokyo" to "Tokyo Night", "t_kanagawa" to "Kanagawa", "t_nord" to "Nord", "t_dracula" to "Dracula", "t_everforest" to "Everforest",
        "t_sakura" to "樱时", "t_starry" to "星夜", "t_summer" to "夏空", "t_dusk" to "樱夜", "t_blank" to "纯色",
    )
    val PlayerTemplates = listOf("p_sakura" to "樱花舞台", "p_starry" to "星夜唱片", "p_summer" to "夏日歌词")

    fun template(id: String?, purpose: String): LockDesign = template(id).copy(purpose = purpose)

    fun template(id: String?): LockDesign = when (id) {
        // 配色取自 GitHub 上的开源主题项目（均为 MIT 许可），做成缓慢流动的网格渐变
        "t_mocha" -> mesh("Catppuccin Mocha", 0xFF1E1E2EL, 0xFF11111BL, 0xFFCBA6F7L,
            0xFFCBA6F7L, 0xFFF5C2E7L, 0xFF89B4FAL, 0xFF94E2D5L, dark = true)
        "t_latte" -> mesh("Catppuccin Latte", 0xFFEFF1F5L, 0xFFDCE0E8L, 0xFF8839EFL,
            0xFFCBA6F7L, 0xFFEA76CBL, 0xFF7287FDL, 0xFF04A5E5L, dark = false)
        "t_rosepine" -> mesh("Rosé Pine", 0xFF191724L, 0xFF0F0E17L, 0xFFEBBCBAL,
            0xFFC4A7E7L, 0xFFEBBCBAL, 0xFF31748FL, 0xFFF6C177L, dark = true)
        "t_dawn" -> mesh("Rosé Pine Dawn", 0xFFFAF4EDL, 0xFFF2E9E1L, 0xFFD7827EL,
            0xFFEBBCBAL, 0xFFF6C177L, 0xFF907AA9L, 0xFF56949FL, dark = false)
        "t_tokyo" -> mesh("Tokyo Night", 0xFF1A1B26L, 0xFF16161EL, 0xFF7AA2F7L,
            0xFF7AA2F7L, 0xFFBB9AF7L, 0xFF7DCFFFL, 0xFFFF9E64L, dark = true)
        "t_kanagawa" -> mesh("Kanagawa", 0xFF1F1F28L, 0xFF16161DL, 0xFF7E9CD8L,
            0xFF7E9CD8L, 0xFFD27E99L, 0xFF957FB8L, 0xFFE6C384L, dark = true)
        "t_nord" -> mesh("Nord", 0xFF2E3440L, 0xFF242933L, 0xFF88C0D0L,
            0xFF88C0D0L, 0xFF5E81ACL, 0xFFB48EADL, 0xFFA3BE8CL, dark = true)
        "t_dracula" -> mesh("Dracula", 0xFF282A36L, 0xFF1E1F29L, 0xFFBD93F9L,
            0xFFBD93F9L, 0xFFFF79C6L, 0xFF8BE9FDL, 0xFF50FA7BL, dark = true)
        "t_everforest" -> mesh("Everforest", 0xFF2D353BL, 0xFF232A2EL, 0xFFA7C080L,
            0xFFA7C080L, 0xFF83C092L, 0xFFDBBC7FL, 0xFFE67E80L, dark = true)
        "t_sakura" -> themeScene("樱时", "sakura", false, 0xFFEC7FA3L)
        "t_starry" -> themeScene("星夜", "starry", true, 0xFF7A72E6L)
        "t_summer" -> themeScene("夏空", "summer", false, 0xFF2E9FD8L)
        "t_dusk" -> themeScene("樱夜", "sakura", true, 0xFFD7709CL)
        "t_aurora_old" -> design(
            "极光渐变", 0xFF0B1030L,
            l(LayerKind.RECT, "name" to "渐变底", "w" to CanvasW, "h" to CanvasH, "radius" to 0f, "fill" to 0xFF1B1F5EL, "fill2" to 0xFF0E4D5CL, "gradAngle" to 120f),
            l(LayerKind.GLOW, "name" to "绿光", "x" to 120f, "y" to 220f, "w" to 520f, "h" to 380f, "coverTint" to false, "fill" to 0xAA3CF0B0L, "softness" to .9f, "anim" to "drift", "animSpeed" to .4f),
            l(LayerKind.GLOW, "name" to "紫光", "x" to 300f, "y" to 520f, "w" to 560f, "h" to 420f, "coverTint" to false, "fill" to 0x99A66CFFL, "softness" to .9f, "anim" to "breathe", "animSpeed" to .35f),
        ).copy(accent = 0xFF3CC8B0L)
        "t_blank" -> design("纯色主题", 0xFF141418L).copy(accent = 0L)
        "p_sakura" -> playerScene("樱花舞台", "sakura", false)
        "p_starry" -> playerVinyl()
        "p_summer" -> playerScene("夏日歌词", "summer", false)
        else -> legacyTemplate(id)
    }

    private fun themeScene(name: String, scene: String, night: Boolean, accent: Long): LockDesign = design(
        name, 0xFF000000L,
        l(LayerKind.ANIME, "name" to "场景", "scene" to scene, "night" to night),
        // 底部轻压一层，列表文字和底栏在插画上也清楚
        l(LayerKind.RECT, "name" to "底部过渡", "y" to 700f, "w" to CanvasW, "h" to 300f, "radius" to 0f,
            "fill" to 0x00000000L, "fill2" to (if (night) 0x99000000L else 0x55FFFFFFL), "gradAngle" to 90f),
    ).copy(accent = accent)

    /**
     * 网格渐变主题：底色上铺四团大而柔的色光，各自缓慢漂移、呼吸，再加一层极淡的暗角。
     * 颜色 alpha 按深浅主题分别调：深色主题色光更亮，浅色主题更淡更透。
     */
    private fun mesh(name: String, base: Long, deep: Long, accent: Long, c1: Long, c2: Long, c3: Long, c4: Long, dark: Boolean): LockDesign {
        fun a(c: Long, alpha: Float) = ((alpha * 255).toLong() shl 24) or (c and 0xFFFFFFL)
        val k = if (dark) 1f else .8f
        return design(
            name, base,
            l(LayerKind.RECT, "name" to "底色", "w" to CanvasW, "h" to CanvasH, "radius" to 0f, "fill" to base, "fill2" to deep, "gradAngle" to 90f),
            l(LayerKind.GLOW, "name" to "色光 1", "x" to 70f, "y" to 150f, "w" to 520f, "h" to 460f, "coverTint" to false,
                "fill" to a(c1, .55f * k), "softness" to 1f, "anim" to "drift", "animSpeed" to .25f, "animAmount" to 2.2f),
            l(LayerKind.GLOW, "name" to "色光 2", "x" to 360f, "y" to 330f, "w" to 480f, "h" to 520f, "coverTint" to false,
                "fill" to a(c2, .42f * k), "softness" to 1f, "anim" to "float", "animSpeed" to .2f, "animAmount" to 2.5f),
            l(LayerKind.GLOW, "name" to "色光 3", "x" to 40f, "y" to 640f, "w" to 560f, "h" to 480f, "coverTint" to false,
                "fill" to a(c3, .4f * k), "softness" to 1f, "anim" to "breathe", "animSpeed" to .18f, "animAmount" to .8f),
            l(LayerKind.GLOW, "name" to "色光 4", "x" to 340f, "y" to 800f, "w" to 420f, "h" to 380f, "coverTint" to false,
                "fill" to a(c4, .28f * k), "softness" to 1f, "anim" to "drift", "animSpeed" to .15f, "animAmount" to 1.8f),
            l(LayerKind.GLOW, "name" to "高光", "x" to 300f, "y" to 90f, "w" to 260f, "h" to 220f, "coverTint" to false,
                "fill" to (if (dark) 0x22FFFFFFL else 0x66FFFFFFL), "softness" to 1f, "anim" to "breathe", "animSpeed" to .3f),
            l(LayerKind.RECT, "name" to "底部沉色", "y" to 742f, "w" to CanvasW, "h" to 204f, "radius" to 0f,
                "fill" to a(deep, 0f), "fill2" to a(deep, if (dark) .7f else .45f), "gradAngle" to 90f),
        ).copy(accent = accent)
    }

    private fun playerScene(name: String, scene: String, night: Boolean): LockDesign = design(
        name, 0xFF000000L,
        l(LayerKind.ANIME, "name" to "场景", "scene" to scene, "night" to night),
        l(LayerKind.RECT, "name" to "底部压暗", "y" to 650f, "w" to 390f, "h" to 400f, "radius" to 0f, "fill" to 0x01000000L, "fill2" to 0xCC000000L, "gradAngle" to 90f),
        l(LayerKind.COVER, "name" to "封面", "y" to 300f, "w" to 270f, "h" to 270f, "radius" to 28f, "shadow" to 0x66000000L, "shadowBlur" to 30f, "intro" to "zoom", "anim" to "float", "animSpeed" to .5f, "animAmount" to .3f),
        l(LayerKind.TEXT, "name" to "歌名", "text" to "{title}", "size" to 24f, "weight" to 800L, "y" to 482f, "w" to 340f, "h" to 34f, "shadow" to 0x88000000L, "intro" to "up", "introDelay" to .2f),
        l(LayerKind.TEXT, "name" to "歌手", "text" to "{artist}", "size" to 15f, "weight" to 500L, "y" to 512f, "w" to 340f, "h" to 22f, "opacity" to .8f, "shadow" to 0x88000000L, "intro" to "up", "introDelay" to .26f),
        l(LayerKind.LYRICS, "name" to "歌词", "y" to 616f, "w" to 350f, "h" to 120f, "lyricSize" to 21f, "lyricAlign" to .5f, "fade" to 26f, "glow" to true),
        l(LayerKind.PROGRESS, "name" to "进度", "y" to 720f, "w" to 330f, "h" to 30f),
        l(LayerKind.CONTROLS, "name" to "按钮", "y" to 776f, "w" to 290f, "h" to 68f, "cstyle" to "glass"),
    )

    private fun playerVinyl(): LockDesign = design(
        "星夜唱片", 0xFF000000L,
        l(LayerKind.ANIME, "name" to "星空", "scene" to "starry", "night" to true),
        l(LayerKind.VINYL, "name" to "唱片", "y" to 320f, "w" to 330f, "h" to 330f, "intro" to "spin"),
        l(LayerKind.SPECTRUM, "name" to "频谱", "y" to 320f, "w" to 400f, "h" to 400f, "showCover" to false, "specColor" to "white", "opacity" to .45f),
        l(LayerKind.TEXT, "name" to "歌名", "text" to "{title}", "size" to 24f, "weight" to 800L, "y" to 532f, "w" to 340f, "h" to 34f),
        l(LayerKind.TEXT, "name" to "歌手", "text" to "{artist}", "size" to 15f, "weight" to 500L, "y" to 562f, "w" to 340f, "h" to 22f, "opacity" to .75f),
        l(LayerKind.LYRICS, "name" to "歌词", "y" to 646f, "w" to 350f, "h" to 100f, "lyricSize" to 20f, "lyricAlign" to .5f, "fade" to 24f),
        l(LayerKind.PROGRESS, "name" to "进度", "y" to 724f, "w" to 330f, "h" to 28f, "pstyle" to "dots"),
        l(LayerKind.CONTROLS, "name" to "按钮", "y" to 780f, "w" to 290f, "h" to 64f, "cstyle" to "glass"),
    )

    private fun legacyTemplate(id: String?): LockDesign = when (id) {
        "blank" -> blank()
        "magazine" -> magazine()
        "bigtype" -> bigType()
        "vinyl" -> vinyl()
        "film" -> film()
        "dial" -> dial()
        "poem" -> poem()
        else -> starter()
    }

    private fun l(kind: LayerKind, vararg pairs: Pair<String, Any>) = DesignLayer.create(kind, *pairs)
    private fun design(name: String, background: Long = 0xFF000000L, vararg layers: DesignLayer) =
        LockDesign(id = newId(), name = name, background = background, layers = layers.toList())

    fun blank(): LockDesign = design(
        "空白设计", 0xFF000000L,
        l(LayerKind.BACKDROP, "name" to "动态背景"),
        l(LayerKind.TEXT, "name" to "时间", "text" to "{time}", "size" to 84f, "weight" to 700L, "y" to 150f, "h" to 100f, "w" to 340f),
    )

    fun starter(): LockDesign = design(
        "环形律动", 0xFF000000L,
        l(LayerKind.BACKDROP, "name" to "动态背景", "mode" to "blur", "dim" to .45f),
        l(LayerKind.TEXT, "name" to "日期", "text" to "{date}", "size" to 16f, "weight" to 500L, "y" to 86f, "h" to 26f, "opacity" to .8f, "intro" to "down", "introDelay" to .1f),
        l(LayerKind.TEXT, "name" to "时间", "text" to "{time}", "size" to 80f, "weight" to 700L, "y" to 140f, "h" to 92f, "w" to 340f, "shadow" to 0x66000000L, "shadowBlur" to 20f, "intro" to "down"),
        l(LayerKind.SPECTRUM, "name" to "环形频谱", "y" to 380f, "w" to 380f, "h" to 340f, "intro" to "zoom", "introDelay" to .2f),
        l(LayerKind.TEXT, "name" to "歌名", "text" to "{title}", "size" to 22f, "weight" to 700L, "y" to 572f, "h" to 30f, "w" to 330f, "intro" to "up", "introDelay" to .35f),
        l(LayerKind.TEXT, "name" to "歌手", "text" to "{artist}", "size" to 15f, "weight" to 400L, "y" to 600f, "h" to 22f, "w" to 330f, "opacity" to .7f, "intro" to "up", "introDelay" to .42f),
        l(LayerKind.LYRICS, "name" to "歌词", "y" to 668f, "w" to 350f, "h" to 96f, "lyricSize" to 20f, "lyricAlign" to .5f, "fade" to 26f, "intro" to "fade", "introDelay" to .5f),
        l(LayerKind.PROGRESS, "name" to "进度", "y" to 734f, "w" to 330f, "h" to 30f, "intro" to "wipe", "introDelay" to .6f),
        l(LayerKind.CONTROLS, "name" to "按钮", "y" to 784f, "w" to 280f, "h" to 64f, "intro" to "up", "introDelay" to .7f),
    )

    private fun magazine(): LockDesign = design(
        "杂志封面", 0xFF000000L,
        l(LayerKind.BACKDROP, "name" to "封面铺满", "mode" to "cover", "dim" to .08f, "intro" to "zoom", "introDur" to 1.2f),
        l(LayerKind.RECT, "name" to "顶部压暗", "y" to 120f, "w" to 390f, "h" to 260f, "radius" to 0f, "fill" to 0xB3000000L, "fill2" to 0x01000000L, "gradAngle" to 90f),
        l(LayerKind.RECT, "name" to "底部压暗", "y" to 640f, "w" to 390f, "h" to 420f, "radius" to 0f, "fill" to 0x01000000L, "fill2" to 0xF0000000L, "gradAngle" to 90f),
        l(LayerKind.TEXT, "name" to "刊名", "text" to "{title}", "font" to "serif", "size" to 56f, "weight" to 900L, "upper" to true, "align" to "start", "tracking" to (-.02f), "y" to 112f, "w" to 350f, "h" to 68f, "intro" to "down"),
        l(LayerKind.TEXT, "name" to "歌手", "text" to "{artist}", "size" to 13f, "weight" to 600L, "upper" to true, "align" to "start", "tracking" to .25f, "y" to 160f, "w" to 350f, "h" to 20f, "opacity" to .85f, "intro" to "fade", "introDelay" to .2f),
        l(LayerKind.LINE, "name" to "分隔线", "y" to 182f, "w" to 350f, "thickness" to 1.5f, "opacity" to .6f, "intro" to "wipe", "introDelay" to .3f),
        l(LayerKind.TEXT, "name" to "期号", "text" to "VOL.{month} · NO.{day}", "font" to "serif", "italic" to true, "size" to 13f, "weight" to 500L, "align" to "start", "y" to 204f, "w" to 350f, "h" to 20f, "opacity" to .8f),
        l(LayerKind.TEXT, "name" to "时间", "text" to "{time}", "size" to 22f, "weight" to 600L, "align" to "end", "y" to 204f, "w" to 350f, "h" to 28f),
        l(LayerKind.TEXT, "name" to "日期", "text" to "{date}", "size" to 12f, "weight" to 500L, "align" to "end", "y" to 228f, "w" to 350f, "h" to 18f, "opacity" to .7f),
        l(LayerKind.LYRICS, "name" to "歌词", "y" to 650f, "w" to 350f, "h" to 120f, "lyricSize" to 22f, "lyricAlign" to .5f, "fade" to 24f, "intro" to "up", "introDelay" to .4f),
        l(LayerKind.PROGRESS, "name" to "进度", "y" to 732f, "w" to 350f, "h" to 30f, "thickness" to 2f),
        l(LayerKind.CONTROLS, "name" to "按钮", "y" to 784f, "w" to 260f, "h" to 60f, "cstyle" to "plain"),
    )

    private fun bigType(): LockDesign = design(
        "极简大字", 0xFF101012L,
        l(LayerKind.GLOW, "name" to "光斑", "x" to 300f, "y" to 260f, "w" to 460f, "h" to 460f, "softness" to .85f, "opacity" to .55f, "anim" to "breathe", "animSpeed" to .6f),
        l(LayerKind.TEXT, "name" to "时", "text" to "{hour}", "size" to 200f, "weight" to 800L, "align" to "start", "lineHeight" to .9f, "tracking" to (-.04f), "y" to 236f, "w" to 350f, "h" to 210f, "intro" to "left"),
        l(LayerKind.TEXT, "name" to "分", "text" to "{minute}", "size" to 200f, "weight" to 200L, "align" to "start", "lineHeight" to .9f, "tracking" to (-.04f), "y" to 420f, "w" to 350f, "h" to 210f, "opacity" to .92f, "intro" to "left", "introDelay" to .12f),
        l(LayerKind.TEXT, "name" to "日期", "text" to "{date}", "size" to 14f, "weight" to 500L, "align" to "start", "tracking" to .1f, "y" to 548f, "w" to 350f, "h" to 22f, "opacity" to .7f),
        l(LayerKind.LINE, "name" to "强调线", "x" to 50f, "y" to 576f, "w" to 60f, "thickness" to 4f, "fill" to 0xFFFF5A5AL, "intro" to "wipe", "introDelay" to .3f),
        l(LayerKind.TEXT, "name" to "歌名", "text" to "{title}", "size" to 20f, "weight" to 700L, "align" to "start", "y" to 612f, "w" to 350f, "h" to 28f),
        l(LayerKind.TEXT, "name" to "歌手", "text" to "{artist}", "size" to 14f, "weight" to 400L, "align" to "start", "y" to 638f, "w" to 350f, "h" to 22f, "opacity" to .6f),
        l(LayerKind.TEXT, "name" to "当前歌词", "text" to "{lyric}", "size" to 17f, "weight" to 500L, "align" to "start", "y" to 690f, "w" to 350f, "h" to 48f, "opacity" to .9f),
        l(LayerKind.PROGRESS, "name" to "进度", "y" to 742f, "w" to 350f, "h" to 24f, "pstyle" to "ticks", "thickness" to 2f, "times" to false),
        l(LayerKind.CONTROLS, "name" to "按钮", "y" to 792f, "w" to 220f, "h" to 56f, "cstyle" to "plain"),
    )

    private fun vinyl(): LockDesign = design(
        "唱片机", 0xFF000000L,
        l(LayerKind.BACKDROP, "name" to "模糊封面", "mode" to "blur", "dim" to .5f),
        l(LayerKind.VINYL, "name" to "唱片", "x" to 300f, "y" to 340f, "w" to 400f, "h" to 400f, "intro" to "right", "introDur" to 1f, "shadow" to 0L),
        l(LayerKind.TEXT, "name" to "时间", "text" to "{time}", "size" to 64f, "weight" to 300L, "align" to "start", "y" to 118f, "w" to 350f, "h" to 76f, "intro" to "down"),
        l(LayerKind.TEXT, "name" to "日期", "text" to "{date}", "size" to 14f, "weight" to 500L, "align" to "start", "y" to 162f, "w" to 350f, "h" to 22f, "opacity" to .7f),
        l(LayerKind.TEXT, "name" to "歌名", "text" to "{title}", "size" to 26f, "weight" to 800L, "align" to "start", "y" to 586f, "w" to 350f, "h" to 34f, "intro" to "up", "introDelay" to .3f),
        l(LayerKind.TEXT, "name" to "歌手", "text" to "{artist} — {album}", "size" to 14f, "weight" to 400L, "align" to "start", "y" to 616f, "w" to 350f, "h" to 22f, "opacity" to .65f, "intro" to "up", "introDelay" to .36f),
        l(LayerKind.LYRICS, "name" to "歌词", "y" to 684f, "w" to 350f, "h" to 96f, "lyricSize" to 20f, "lyricAlign" to .5f, "fade" to 24f),
        l(LayerKind.PROGRESS, "name" to "进度", "y" to 744f, "w" to 350f, "h" to 24f, "pstyle" to "dots", "thickness" to 3f, "times" to false),
        l(LayerKind.CONTROLS, "name" to "按钮", "y" to 794f, "w" to 280f, "h" to 60f, "cstyle" to "glass"),
    )

    private fun film(): LockDesign = design(
        "宽银幕", 0xFF000000L,
        l(LayerKind.COVER, "name" to "封面", "y" to 330f, "w" to 390f, "h" to 320f, "radius" to 0f, "maskFade" to "both", "maskAmount" to .4f, "intro" to "fade", "introDur" to 1.4f, "anim" to "breathe", "animSpeed" to .3f, "animAmount" to .3f),
        l(LayerKind.TEXT, "name" to "时间", "text" to "{time}", "font" to "serif", "size" to 44f, "weight" to 400L, "tracking" to .2f, "y" to 108f, "w" to 340f, "h" to 56f, "intro" to "fade"),
        l(LayerKind.TEXT, "name" to "日期", "text" to "{date}", "size" to 11f, "weight" to 500L, "tracking" to .4f, "y" to 146f, "w" to 340f, "h" to 18f, "opacity" to .6f),
        l(LayerKind.LINE, "name" to "短线", "y" to 508f, "w" to 40f, "thickness" to 1f, "opacity" to .5f, "intro" to "wipe", "introDelay" to .5f),
        l(LayerKind.TEXT, "name" to "歌名", "text" to "{title}", "font" to "serif", "italic" to true, "size" to 24f, "weight" to 500L, "y" to 542f, "w" to 340f, "h" to 32f, "intro" to "up", "introDelay" to .6f),
        l(LayerKind.TEXT, "name" to "歌手", "text" to "{artist}", "size" to 12f, "weight" to 500L, "upper" to true, "tracking" to .3f, "y" to 572f, "w" to 340f, "h" to 20f, "opacity" to .6f, "intro" to "up", "introDelay" to .68f),
        l(LayerKind.LYRICS, "name" to "歌词", "y" to 650f, "w" to 350f, "h" to 100f, "lyricSize" to 19f, "lyricAlign" to .5f, "fade" to 26f),
        l(LayerKind.PROGRESS, "name" to "进度", "y" to 736f, "w" to 300f, "h" to 26f, "thickness" to 1.5f),
        l(LayerKind.CONTROLS, "name" to "按钮", "y" to 786f, "w" to 220f, "h" to 52f, "cstyle" to "plain"),
    )

    private fun dial(): LockDesign = design(
        "表盘", 0xFF000000L,
        l(LayerKind.BACKDROP, "name" to "动态背景", "mode" to "flow", "dim" to .45f),
        l(LayerKind.TEXT, "name" to "日期", "text" to "{date}", "size" to 15f, "weight" to 500L, "y" to 112f, "w" to 340f, "h" to 24f, "opacity" to .8f),
        l(LayerKind.SPECTRUM, "name" to "频谱", "y" to 336f, "w" to 380f, "h" to 380f, "showCover" to false, "specColor" to "white", "opacity" to .55f),
        l(LayerKind.CLOCK, "name" to "表盘", "y" to 336f, "w" to 210f, "h" to 210f, "intro" to "spin", "introDur" to .9f),
        l(LayerKind.TEXT, "name" to "歌名", "text" to "{title}", "size" to 22f, "weight" to 700L, "y" to 566f, "w" to 340f, "h" to 30f),
        l(LayerKind.TEXT, "name" to "歌手", "text" to "{artist}", "size" to 14f, "weight" to 400L, "y" to 594f, "w" to 340f, "h" to 22f, "opacity" to .7f),
        l(LayerKind.LYRICS, "name" to "歌词", "y" to 664f, "w" to 350f, "h" to 96f, "lyricSize" to 20f, "lyricAlign" to .5f, "fade" to 24f),
        l(LayerKind.PROGRESS, "name" to "进度", "y" to 736f, "w" to 330f, "h" to 28f),
        l(LayerKind.CONTROLS, "name" to "按钮", "y" to 788f, "w" to 280f, "h" to 60f),
    )

    private fun poem(): LockDesign {
        val ink = 0xFF1E1B18L
        return design(
            "诗笺", 0xFFF1EBDDL,
            l(LayerKind.TEXT, "name" to "时间", "text" to "{time}", "font" to "serif", "size" to 40f, "weight" to 500L, "align" to "start", "fill" to ink, "y" to 110f, "w" to 330f, "h" to 50f),
            l(LayerKind.TEXT, "name" to "日期", "text" to "{date}", "font" to "serif", "size" to 13f, "weight" to 400L, "align" to "start", "fill" to ink, "y" to 146f, "w" to 330f, "h" to 20f, "opacity" to .6f),
            l(LayerKind.LINE, "name" to "细线", "x" to 160f, "y" to 176f, "w" to 260f, "thickness" to 1f, "fill" to ink, "opacity" to .4f),
            l(LayerKind.TEXT, "name" to "竖排歌词", "text" to "{lyric}", "vertical" to true, "font" to "serif", "size" to 34f, "weight" to 600L, "fill" to ink, "lineHeight" to 1.05f, "x" to 318f, "y" to 360f, "w" to 64f, "h" to 440f, "intro" to "fade"),
            l(LayerKind.TEXT, "name" to "下一句", "text" to "{next}", "vertical" to true, "font" to "serif", "size" to 20f, "weight" to 400L, "fill" to ink, "lineHeight" to 1.05f, "opacity" to .45f, "x" to 258f, "y" to 330f, "w" to 40f, "h" to 380f),
            l(LayerKind.RECT, "name" to "印章", "x" to 330f, "y" to 616f, "w" to 44f, "h" to 44f, "radius" to 4f, "fill" to 0xFFB8332AL, "rot" to -4f),
            l(LayerKind.TEXT, "name" to "印文", "text" to "聽", "font" to "serif", "size" to 26f, "weight" to 700L, "fill" to 0xFFF1EBDDL, "x" to 330f, "y" to 616f, "w" to 44f, "h" to 44f, "rot" to -4f),
            l(LayerKind.COVER, "name" to "封面", "x" to 110f, "y" to 600f, "w" to 150f, "h" to 150f, "radius" to 4f, "sat" to .25f, "contrast" to 1.08f),
            l(LayerKind.TEXT, "name" to "歌名", "text" to "{title}", "font" to "serif", "size" to 18f, "weight" to 600L, "align" to "start", "fill" to ink, "y" to 712f, "w" to 330f, "h" to 26f),
            l(LayerKind.TEXT, "name" to "歌手", "text" to "{artist}", "font" to "serif", "size" to 13f, "weight" to 400L, "align" to "start", "fill" to ink, "y" to 738f, "w" to 330f, "h" to 20f, "opacity" to .6f),
            l(LayerKind.PROGRESS, "name" to "进度", "y" to 772f, "w" to 330f, "h" to 16f, "thickness" to 2f, "fill" to ink, "fill2" to 0x331E1B18L, "times" to false),
            l(LayerKind.CONTROLS, "name" to "按钮", "y" to 806f, "w" to 200f, "h" to 48f, "cstyle" to "plain", "fill" to ink),
        )
    }
}
