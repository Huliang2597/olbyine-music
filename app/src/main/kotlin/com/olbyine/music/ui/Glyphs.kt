package com.olbyine.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.UiStyle
import java.util.IdentityHashMap

private fun defOf(key: GlyphKey, style: UiStyle): GlyphDef? = when (style) {
    UiStyle.IOS -> GlyphsIos.of(key)
    UiStyle.COLOROS -> GlyphsColoros.of(key)
    UiStyle.HYPEROS -> GlyphsHyperos.of(key)
    UiStyle.MATERIAL -> null
}

private val built = HashMap<Pair<GlyphKey, UiStyle>, ImageVector>()
private val keys = IdentityHashMap<ImageVector, Pair<GlyphKey, UiStyle>>()
private val missing = HashSet<Pair<GlyphKey, UiStyle>>()

internal fun glyphVector(key: GlyphKey, style: UiStyle): ImageVector? {
    val id = key to style
    built[id]?.let { return it }
    if (id in missing) return null
    val def = defOf(key, style)
    if (def == null) {
        missing += id
        return null
    }
    val black = SolidColor(Color.Black)
    val width = def.size / 24f * 1.75f
    val vector = ImageVector.Builder("Glyph.${style.name}.${key.name}", 24.dp, 24.dp, def.size, def.size).apply {
        def.paths.forEachIndexed { index, path ->
            val nodes = addPathNodes(path.d)
            when (path.mode) {
                'e' -> addPath(nodes, name = "f$index", fill = black, pathFillType = PathFillType.EvenOdd)
                's' -> addPath(nodes, name = "s$index", stroke = black, strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
                'w' -> addPath(nodes, name = "s$index", stroke = black, strokeLineWidth = width * 1.35f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
                'b' -> addPath(nodes, name = "b$index", fill = black, stroke = black, strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
                else -> addPath(nodes, name = "f$index", fill = black)
            }
        }
    }.build()
    built[id] = vector
    keys[vector] = id
    return vector
}

internal fun glyphOf(vector: ImageVector): Pair<GlyphKey, UiStyle>? = keys[vector]

/** 描边图标出现时从头画到尾，只认自己这几套图标里的描边路径 */
internal fun strokePathNames(vector: ImageVector): List<String> {
    if (!vector.name.startsWith("Glyph.")) return emptyList()
    val names = ArrayList<String>()
    fun walk(group: VectorGroup) {
        for (i in 0 until group.size) {
            when (val node = group[i]) {
                is VectorGroup -> walk(node)
                is VectorPath -> if (node.name.startsWith("s")) names += node.name
            }
        }
    }
    walk(vector.root)
    return names
}

private val byFullName = mapOf(
    "Outlined.LibraryMusic" to GlyphKey.LIBRARY,
    "Rounded.LibraryMusic" to GlyphKey.LIBRARY_ON,
    "Filled.LibraryMusic" to GlyphKey.LIBRARY_ON,
    "Outlined.Cloud" to GlyphKey.STREAM,
    "Rounded.Cloud" to GlyphKey.STREAM_ON,
    "Filled.Cloud" to GlyphKey.STREAM_ON,
    "Outlined.Settings" to GlyphKey.SETTINGS,
    "Rounded.Settings" to GlyphKey.SETTINGS_ON,
    "Filled.Settings" to GlyphKey.SETTINGS_ON,
)

private fun keyFor(name: String): GlyphKey? {
    val family = name.removePrefix("AutoMirrored.")
    return byFullName[family] ?: GlyphMaterialNames[family.substringAfterLast('.')]
}

private val lines = HashMap<String, ImageVector?>()

private fun lineVector(name: String): ImageVector? = lines.getOrPut(name) {
    val paths = GlyphLines.of(name) ?: return@getOrPut null
    val black = SolidColor(Color.Black)
    ImageVector.Builder("Glyph.LINE.$name", 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEachIndexed { index, path ->
            val filled = path.startsWith("!")
            addPath(
                addPathNodes(path.removePrefix("!")), name = if (filled) "b$index" else "s$index", fill = if (filled) black else null,
                stroke = black, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}

private fun resolveGlyph(icon: ImageVector, style: UiStyle, legacy: Boolean): ImageVector {
    val full = icon.name
    val key = keyFor(full)
    // 老版界面保持 1.5.1 的图标
    if (!legacy && (style == UiStyle.HYPEROS || style == UiStyle.COLOROS)) {
        val name = full.substringAfterLast('.')
        if (style == UiStyle.HYPEROS) MiuixGlyphs.of(name, full.contains("Outlined."))?.let { vector ->
            if (key != null) keys[vector] = key to style
            return vector
        }
        lineVector(name)?.let { return it }
        GlyphLines.alias(name)?.let { same -> glyphVector(same, style)?.let { return it } }
    }
    return key?.let { glyphVector(it, style) } ?: icon
}

private val resolved = HashMap<Pair<UiStyle, Boolean>, IdentityHashMap<ImageVector, ImageVector>>()

internal fun styledVector(icon: ImageVector, style: UiStyle, legacy: Boolean): ImageVector {
    if (style == UiStyle.MATERIAL || icon.name.startsWith("Glyph.")) return icon
    return resolved.getOrPut(style to legacy) { IdentityHashMap() }.getOrPut(icon) { resolveGlyph(icon, style, legacy) }
}

@Composable
internal fun styledVector(icon: ImageVector): ImageVector {
    val spec = LocalStyleSpec.current
    return styledVector(icon, spec.style, spec.legacy)
}

@Composable
internal fun StyledIcon(icon: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = androidx.compose.material3.LocalContentColor.current) {
    val vector = styledVector(icon)
    Icon(vector, contentDescription, modifier, tint = tint)
}

@Composable
internal fun StyledCenteredIcon(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = androidx.compose.material3.LocalContentColor.current,
    opticalCenterInset: androidx.compose.ui.unit.Dp? = null,
) {
    val style = LocalStyleSpec.current.style
    val vector = styledVector(icon)
    if (style == UiStyle.MATERIAL) {
        Icon(vector, contentDescription, modifier, tint = tint)
        return
    }
    Box(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val side = minOf(maxWidth, maxHeight)
            val nudgeRatio = if (opticalCenterInset != null) 0f else if (style == UiStyle.IOS) 0.045f else 0f
            Icon(
                vector,
                contentDescription,
                Modifier
                    .size(side, side)
                    .align(androidx.compose.ui.Alignment.Center)
                    .graphicsLayer {
                        translationX = if (opticalCenterInset != null) 0f else -side.toPx() * nudgeRatio
                        translationY = 0f
                    },
                tint = tint,
            )
        }
    }
}
