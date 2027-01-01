package com.olbyine.music.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.Track
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import kotlinx.coroutines.delay

/**
 * 玻璃调整页顶上的实时预览：底下是能上下滑的封面和文字，上面浮着和底栏、按钮同一种材质的玻璃。
 * [tuning] 是滑块正拖到的值，只作用在这张卡片里，松手才写进设置，拖的时候整个应用不用跟着重排。
 */
@Composable
internal fun GlassPreview(tuning: GlassTuning, tracks: List<Track>, liquid: Boolean, modifier: Modifier = Modifier) {
    val source = rememberBackdropSource()
    val scroll = rememberScrollState()
    val covers = remember(tracks) {
        tracks.asSequence().filter { it.coverPath != null || it.artworkUrl != null }.distinctBy { it.coverPath ?: it.artworkUrl }.take(7).toList()
    }
    val touched = remember { booleanArrayOf(false) }
    val reduce = LocalReduceMotion.current
    val peek = with(LocalDensity.current) { 120.dp.roundToPx() }
    // 进来时自己往下滑一点再回去，让人看到玻璃透出来的内容在动；手一碰就不再动它
    LaunchedEffect(Unit) {
        if (reduce) return@LaunchedEffect
        delay(1_100)
        val ease = CubicBezierEasing(.33f, 0f, .2f, 1f)
        if (!touched[0]) scroll.animateScrollTo(peek.coerceAtMost(scroll.maxValue), tween(720, easing = ease))
        delay(700)
        if (!touched[0]) scroll.animateScrollTo(0, tween(720, easing = ease))
    }
    CompositionLocalProvider(
        LocalGlassTuning provides tuning,
        LocalGlassAppearance provides remember(tuning.opacity) { glasmioAppearance(tuning) },
    ) {
        Box(
            modifier
                .fillMaxWidth()
                .height(340.dp)
                .clip(RoundedCornerShape(28.dp))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        touched[0] = true
                    }
                }
                .clearAndSetSemantics { contentDescription = "玻璃效果预览" },
        ) {
            Box(Modifier.fillMaxSize().headerContentSource(source).background(MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) { PreviewPage(covers) }
            }
            CompositionLocalProvider(LocalOnGlass provides true) {
                PreviewPlate(source, liquid, Modifier.align(Alignment.TopEnd).padding(14.dp).size(44.dp)) {
                    StyledIcon(Icons.Rounded.Tune, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PreviewPlate(source, liquid, Modifier.size(MiniHeight)) {
                        StyledIcon(Icons.Rounded.LibraryMusic, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    PreviewPlate(source, liquid, Modifier.weight(1f).height(MiniHeight)) { PreviewMini(covers.firstOrNull()) }
                }
            }
        }
    }
}

@Composable
private fun PreviewPlate(source: BackdropSource, liquid: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.glass(source, dockGlass(liquid, MiniHeight / 2)), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun PreviewMini(track: Track?) {
    Row(Modifier.fillMaxSize().padding(start = MiniArtInset, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (track != null) TrackArtwork(track, Modifier.size(MiniArtSize), corner = MiniArtSize / 2)
        else Box(Modifier.size(MiniArtSize).clip(RoundedCornerShape(50)).then(sampleArt(0)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track?.title ?: "正在播放",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                track?.artist ?: "Olbyine",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        StyledIcon(Icons.Rounded.PlayArrow, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(10.dp))
        StyledIcon(Icons.Rounded.SkipNext, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

/** 曲库里还没有封面时用程序画的图案，颜色和线条都要够明显，才看得出折射和模糊 */
@Composable
private fun PreviewPage(covers: List<Track>) {
    val hero = covers.firstOrNull()
    if (hero != null) TrackArtwork(hero, Modifier.fillMaxWidth().aspectRatio(1.12f), corner = 0.dp, decodeEdge = LARGE_COVER_EDGE)
    else Box(Modifier.fillMaxWidth().aspectRatio(1.12f).then(sampleArt(0)))
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(18.dp))
        Text(
            hero?.album?.takeIf(String::isNotBlank) ?: "玻璃效果预览",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            hero?.artist ?: "上下滑动，看看底下的内容怎样透过玻璃",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(18.dp))
        val rest = if (covers.size > 1) covers.drop(1) else emptyList()
        repeat(if (rest.isEmpty()) 2 else (rest.size + 1) / 2) { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(2) { column ->
                    val index = row * 2 + column
                    Column(Modifier.weight(1f)) {
                        val track = rest.getOrNull(index)
                        if (track != null) {
                            TrackArtwork(track, Modifier.fillMaxWidth().aspectRatio(1f), corner = 12.dp, decodeEdge = PreviewCoverEdge)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                track.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else if (rest.isEmpty()) Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).then(sampleArt(index + 1)))
                    }
                }
            }
        }
        // 最后一行能滑到玻璃上面去
        Spacer(Modifier.height(MiniHeight + 20.dp))
    }
}

private const val PreviewCoverEdge = 512

private val SampleColors = listOf(
    listOf(Color(0xFF2B5CFF), Color(0xFF9A4DFF), Color(0xFFFF6A8B)),
    listOf(Color(0xFFFF8A3D), Color(0xFFFFC94D), Color(0xFFF25C5C)),
    listOf(Color(0xFF12B5A6), Color(0xFF3DDC97), Color(0xFF2274E0)),
    listOf(Color(0xFF5B3DE0), Color(0xFFE04FB0), Color(0xFFFFA86B)),
    listOf(Color(0xFF1F2A44), Color(0xFF4E7AC7), Color(0xFFBFD9FF)),
)

private fun sampleArt(index: Int): Modifier = Modifier.drawBehind {
    val colors = SampleColors[index % SampleColors.size]
    drawRect(Brush.linearGradient(colors, Offset.Zero, Offset(size.width, size.height)))
    val center = Offset(size.width * .62f, size.height * .44f)
    repeat(7) { ring ->
        drawCircle(
            Color.White.copy(alpha = .5f - ring * .05f),
            radius = size.minDimension * (.1f + ring * .085f),
            center = center,
            style = Stroke(size.minDimension * .012f),
        )
    }
}
