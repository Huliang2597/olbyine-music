package com.olbyine.music.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.HapticArea
import com.olbyine.music.data.LyricLine
import com.olbyine.music.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricSelectionSheet(
    track: Track,
    lines: List<LyricLine>,
    activeIndex: Int,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    val prefs = remember(context) { context.getSharedPreferences("lyric_select", Context.MODE_PRIVATE) }
    var withTranslation by remember { mutableStateOf(prefs.getBoolean("with_translation", true)) }
    var withWatermark by remember { mutableStateOf(prefs.getBoolean("with_watermark", true)) }
    var lyricScale by remember { mutableFloatStateOf(prefs.getFloat("lyric_scale", 1f).coerceIn(0.7f, 1.6f)) }
    var sliderScale by remember { mutableFloatStateOf(lyricScale) }
    var pictureChoice by remember { mutableStateOf(false) }
    var cardPreview by remember { mutableStateOf<Pair<LyricCardInput, Bitmap>?>(null) }
    val entries = remember(lines) {
        lines.mapIndexedNotNull { index, line ->
            val text = line.text.trim()
            if (text.isEmpty() || creditLine.containsMatchIn(text) || (text.startsWith("『") && text.endsWith("』"))) null
            else index to line
        }
    }
    val hasTranslation = remember(entries) { entries.any { !it.second.translation.isNullOrBlank() } }
    val initial = remember(entries, activeIndex) {
        if (entries.any { it.first == activeIndex }) activeIndex else entries.firstOrNull()?.first
    }
    var selected by remember(entries) { mutableStateOf(initial?.let { setOf(it) } ?: emptySet()) }
    val listState = rememberLazyListState()
    LaunchedEffect(entries, initial) {
        val position = entries.indexOfFirst { it.first == initial }
        if (position > 0) listState.scrollToItem((position - 2).coerceAtLeast(0))
    }
    val ordered = entries.filter { it.first in selected }.map { it.second }
    val allSelected = entries.isNotEmpty() && selected.size == entries.size
    fun composed(line: LyricLine): String {
        val translation = line.translation?.takeIf { it.isNotBlank() }
        return if (withTranslation && translation != null) line.text + "\n" + translation else line.text
    }
    val lyricText = ordered.joinToString("\n") { composed(it) }
    val excerpt = "「" + lyricText + "」\n—— " + track.artist + "《" + track.title + "》"
    val suffix = if (withTranslation && hasTranslation) "（含翻译）" else ""
    val cardInput = LyricCardInput(track, ordered.map { composed(it) }, withTranslation, withWatermark, lyricScale)
    LaunchedEffect(pictureChoice, cardInput) {
        cardPreview = null
        if (!pictureChoice) return@LaunchedEffect
        val input = cardInput
        val bitmap = withContext(Dispatchers.IO) {
            runCatching { input.render(context) }.getOrNull()
        }
        currentCoroutineContext().ensureActive()
        cardPreview = bitmap?.let { input to it }
    }
    fun copy(text: String, notice: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("歌词", text))
        haptics.light(HapticArea.LYRICS)
        notice(context, notice)
    }
    fun exportCard(share: Boolean) {
        if (ordered.isEmpty()) return
        val input = LyricCardInput(track, ordered.map { composed(it) }, withTranslation, withWatermark, lyricScale)
        val cachedBitmap = cardPreview?.takeIf { it.first == input }?.second
        scope.launch {
            val bitmap = cachedBitmap ?: withContext(Dispatchers.IO) {
                runCatching { input.render(context) }.getOrNull()
            }
            val uri = bitmap?.let { withContext(Dispatchers.IO) { runCatching { ShareCard.save(context, it, input.track.title) }.getOrNull() } }
            if (uri == null) {
                notice(context, "歌词图片生成失败")
                return@launch
            }
            if (!share) {
                haptics.light(HapticArea.LYRICS)
                notice(context, "已保存到 图片/Olbyine")
                return@launch
            }
            runCatching {
                context.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        "分享歌词",
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
    GlassBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("选择歌词", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
                    Text(
                        track.title + " · " + track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (ordered.isEmpty()) "点选要复制或分享的歌词" else "已选 " + ordered.size + " 行",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (ordered.isEmpty()) colors.onSurfaceVariant else controlAccent(),
                    modifier = Modifier.weight(1f),
                )
                if (vendorSettings()) GlassTextButton(onClick = {
                    haptics.light(HapticArea.LYRICS)
                    selected = if (allSelected) emptySet() else entries.map { it.first }.toSet()
                }) { Text(if (allSelected) "取消全选" else "全选") }
                else Text(
                    if (allSelected) "取消全选" else "全选",
                    style = MaterialTheme.typography.labelMedium,
                    color = controlAccent(),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            haptics.light(HapticArea.LYRICS)
                            selected = if (allSelected) emptySet() else entries.map { it.first }.toSet()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
                if (hasTranslation) {
                    Spacer(Modifier.width(2.dp))
                    Text(
                        "同时复制翻译",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(8.dp))
                    LiquidSwitch(
                        checked = withTranslation,
                        onCheckedChange = { value ->
                            cardPreview = null
                            withTranslation = value
                            prefs.edit().putBoolean("with_translation", value).apply()
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                overscrollEffect = pageOverscroll(),
                state = listState,
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
            ) {
                items(entries.size, key = { entries[it].first }) { position ->
                    val (index, line) = entries[position]
                    val on = index in selected
                    LibraryListRow(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (on) controlAccent().copy(alpha = .10f) else Color.Transparent)
                            .clickable {
                                haptics.light(HapticArea.LYRICS)
                                selected = if (on) selected - index else selected + index
                            },
                        PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                line.text,
                                style = libraryTitleStyle(),
                                fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                color = if (on) colors.onSurface else colors.onSurfaceVariant,
                            )
                            line.translation?.takeIf { it.isNotBlank() }?.let { translation ->
                                Text(
                                    translation,
                                    style = librarySummaryStyle(),
                                    color = colors.onSurfaceVariant.copy(alpha = if (on) .9f else .6f),
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        AnimatedTick(on, controlAccent(), size = 22.dp, tint = onControlAccent())
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton(
                    "复制歌词",
                    { copy(lyricText, "已复制 " + ordered.size + " 行歌词" + suffix) },
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.ContentCopy,
                    enabled = ordered.isNotEmpty(),
                    height = 44.dp,
                )
                PillButton(
                    "图片分享",
                    { pictureChoice = true },
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Share,
                    style = PillStyle.TONAL,
                    enabled = ordered.isNotEmpty(),
                    height = 44.dp,
                )
            }
            if (vendorSettings()) GlassTextButton(
                onClick = { copy(excerpt, "已复制摘录") }, modifier = Modifier.align(Alignment.CenterHorizontally), enabled = ordered.isNotEmpty(),
            ) { Text("摘录并复制出处") }
            else Text(
                "摘录并复制出处",
                style = MaterialTheme.typography.labelMedium,
                color = if (ordered.isEmpty()) colors.onSurfaceVariant.copy(alpha = .5f) else colors.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = ordered.isNotEmpty()) { copy(excerpt, "已复制摘录") }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Spacer(Modifier.height(10.dp))
        }
    }
    if (pictureChoice) {
        OlbyineDialog(
            onDismissRequest = { pictureChoice = false },
            title = "图片分享",
            confirmButton = { GlassTextButton(onClick = { pictureChoice = false }) { Text("取消") } },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("添加水印", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    LiquidSwitch(
                        checked = withWatermark,
                        onCheckedChange = { value ->
                            cardPreview = null
                            withWatermark = value
                            prefs.edit().putBoolean("with_watermark", value).apply()
                        },
                    )
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("歌词字号", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(
                            (sliderScale * 100f).roundToInt().toString() + "%",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (iosLook()) colors.onSurfaceVariant else colors.primary,
                        )
                    }
                    OlbyineSlider(
                        value = sliderScale,
                        onValueChange = { sliderScale = it },
                        onValueChangeFinished = {
                            if (lyricScale != sliderScale) {
                                lyricScale = sliderScale
                                prefs.edit().putFloat("lyric_scale", lyricScale).apply()
                            }
                        },
                        valueRange = 0.7f..1.6f,
                        steps = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(
                    Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val preview = cardPreview?.takeIf { it.first == cardInput }?.second
                    if (preview == null) {
                        Box(
                            Modifier.fillMaxWidth(.46f).aspectRatio(.72f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) { OlbyineSpinner(Modifier.size(22.dp), strokeWidth = 2.dp) }
                    } else {
                        val ratio = preview.width / preview.height.toFloat()
                        Image(
                            preview.asImageBitmap(),
                            "歌词卡片预览",
                            Modifier.fillMaxWidth(.52f)
                                .heightIn(max = 300.dp)
                                .aspectRatio(ratio, matchHeightConstraintsFirst = true)
                                .clip(RoundedCornerShape(14.dp)),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                ChoiceRow(Icons.Rounded.Download, "保存到相册", "存到 图片/Olbyine") {
                    pictureChoice = false
                    exportCard(false)
                }
                ChoiceRow(Icons.Rounded.Share, "分享到其他应用", "调起系统分享面板") {
                    pictureChoice = false
                    exportCard(true)
                }
            }
        }
    }
}

private data class LyricCardInput(
    val track: Track,
    val lyricLines: List<String>,
    val withTranslation: Boolean,
    val withWatermark: Boolean,
    val lyricScale: Float,
) {
    fun render(context: Context): Bitmap = ShareCard.render(
        context, track, lyricLines, null, withWatermark = withWatermark, lyricScale = lyricScale,
    )
}

@Composable
private fun ChoiceRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    LibraryListRow(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        PaddingValues(horizontal = 10.dp, vertical = 12.dp),
    ) {
        StyledIcon(icon, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = libraryTitleStyle(), color = colors.onSurface)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

private val creditLine = Regex("""^(作词|作曲|编曲|制作人|出品人|出品|监制|录音|混音|母带|和声|统筹|发行|词|曲)\s*[:：]""")
