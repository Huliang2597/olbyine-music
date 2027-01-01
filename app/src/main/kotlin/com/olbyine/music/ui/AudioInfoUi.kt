@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.olbyine.music.ui

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olbyine.music.data.EqBands
import com.olbyine.music.data.Track
import com.olbyine.music.data.TransitionMode
import com.olbyine.music.playback.AudioChainRuntime
import com.olbyine.music.playback.AudioChainState
import com.olbyine.music.playback.AudioEffects
import com.olbyine.music.playback.AudioFormatInfo
import com.olbyine.music.playback.NowPlayingFormat
import com.olbyine.music.playback.UsbBitPerfectStatus
import com.olbyine.music.playback.usb.UsbAudioDriver
import com.olbyine.music.playback.usb.UsbDriverState
import com.olbyine.music.playback.usb.UsbDriverStatus
import com.olbyine.music.playback.usb.UsbLiveStats
import kotlinx.coroutines.delay
import java.util.Locale

/** 播放页传进来的、音频信息里要用到的播放状态 */
internal data class AudioInfoExtras(
    val isPlaying: Boolean,
    val speed: Float,
    val transition: TransitionMode,
    val crossfadeSeconds: Float,
    val usbStatus: UsbBitPerfectStatus,
)

private enum class Tone { CLEAN, NEUTRAL, WARN }

private data class ChainStage(
    val icon: ImageVector,
    val title: String,
    val headline: String,
    val facts: List<Pair<String, String>>,
    val tone: Tone,
    val tag: String? = null,
)

private data class OutDevice(
    val type: Int,
    val typeName: String,
    val name: String?,
    val rates: IntArray,
    val encodings: IntArray,
    val channels: IntArray,
)

private data class SystemAudio(
    val mixerRate: Int,
    val framesPerBuffer: Int,
    val lowLatency: Boolean,
    val proAudio: Boolean,
    val volume: Int,
    val maxVolume: Int,
    val volumeDb: Float?,
    val spatial: String?,
    val device: OutDevice?,
)

@Composable
internal fun AudioInfoDialog(track: Track, extras: AudioInfoExtras?, onDismiss: () -> Unit) {
    val format by NowPlayingFormat.format.collectAsState()
    val live = format.takeIf { it.mediaId == track.id }
    val streams by NowPlayingFormat.streams.collectAsState()
    val driver by UsbAudioDriver.state.collectAsState()
    val chain by AudioChainRuntime.state.collectAsState()
    val context = LocalContext.current
    val system by produceState<SystemAudio?>(null) {
        while (true) {
            value = runCatching { readSystemAudio(context) }.getOrNull()
            delay(1000)
        }
    }
    val streaming = driver.status == UsbDriverStatus.STREAMING
    val usbStats by produceState<UsbLiveStats?>(null, streaming) {
        while (streaming) {
            value = runCatching { UsbAudioDriver.liveStats() }.getOrNull()
            delay(500)
        }
        value = null
    }

    val ext = track.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val dsd = ext in setOf("dsf", "dff", "iso") || track.sampleRate >= 2_822_400
    val fileRate = track.sampleRate.takeIf { it > 0 } ?: live?.sampleRate ?: 0
    val pcmRate = live?.sampleRate?.takeIf { it > 0 } ?: fileRate
    val ffmpegCodec = FfmpegAudioState.codecFor(track)
    // FFmpeg 解出来的 PCM 是包成 WAV 交给播放器的，播放器那边看到的位深 / 码率 / 封装都是这层 WAV 的，不能当成文件本身的
    val bits = if (dsd) 1 else track.bitsPerSample.takeIf { it > 0 } ?: live?.bitsPerSample?.takeIf { it > 0 && ffmpegCodec == null } ?: 0
    val bitrate = track.bitrate.takeIf { it > 0 } ?: live?.bitrate?.takeIf { ffmpegCodec == null && it > 0 }
        // 裸流之类没写码率的，按文件大小和时长算平均值
        ?: (if (ffmpegCodec != null && track.cueEndMs <= 0L && track.sizeBytes > 0L && track.durationMs > 0L) (track.sizeBytes * 8_000L / track.durationMs).toInt() else 0)
    val channels = live?.channels?.takeIf { it > 0 } ?: chain.channels
    val codec = ffmpegCodec?.let { com.olbyine.music.playback.FfmpegAudio.codecLabel(it.substringAfter('/')) }
        ?: track.formatLabel() ?: live?.mime?.let(::mimeName) ?: "未知"
    val lossless = dsd || codec in setOf("FLAC", "WAV", "APE", "AIFF", "AIF", "TTA", "TAK", "WavPack", "TrueHD", "W64", "CAF", "ALAC", "Shorten", "MLP", "WMA Lossless", "PCM", "PCM 浮点") ||
        ffmpegCodec?.substringAfter('/')?.let { it in setOf("flac", "alac", "tta", "tak", "wavpack", "truehd", "mlp", "wmalossless", "ape", "shorten", "als") || (it.startsWith("pcm_") && "law" !in it) } == true ||
        // 走 FFmpeg 时播放器看到的永远是解码后的 PCM，不能拿来判断源文件是不是无损
        (ffmpegCodec == null && (live?.mime in setOf("audio/flac", "audio/alac", "audio/raw", "audio/x-ape") ||
            live?.codecs?.contains("alac", ignoreCase = true) == true))
    val tier = when {
        dsd -> "DSD"
        lossless && (bits > 16 || fileRate > 48_000) -> "Hi-Res 无损"
        lossless -> "CD 无损"
        bitrate > 0 -> "有损 ${bitrate / 1000}k"
        else -> "有损压缩"
    }
    val effects = AudioEffects.current
    val eqApplied = effects.eqActive && !streaming
    val processing = eqApplied || effects.balance != 0f || effects.mono ||
        (extras?.speed ?: 1f) != 1f || chain.softwareResampleHz > 0
    val bitPerfect = (streaming && driver.bitPerfect && !processing) ||
        (!streaming && extras?.usbStatus == UsbBitPerfectStatus.ACTIVE && !processing)
    val mixerRate = system?.mixerRate ?: 0
    val outRate = chain.sampleRate.takeIf { it > 0 } ?: pcmRate
    val playerResampled = pcmRate > 0 && chain.sampleRate > 0 && chain.sampleRate != pcmRate
    val mixerResample = !streaming && !bitPerfect && extras?.usbStatus != UsbBitPerfectStatus.NATIVE_RATE &&
        mixerRate > 0 && outRate > 0 && mixerRate != outRate &&
        system?.device?.rates?.let { it.isNotEmpty() && outRate !in it } != false

    val dsdChain = chain.dsd?.takeIf { dsd }
    val verdict: Pair<Tone, String> = when {
        dsdChain?.direct == true && streaming ->
            Tone.CLEAN to "DSD 直通（${driver.dsd ?: "DSD"}）：文件里的每一个 DSD 位原样送到 DAC，没有转成 PCM"
        dsdChain?.obstacle != null -> Tone.WARN to "DSD 已转成 PCM 输出：${dsdChain.obstacle}"
        bitPerfect -> Tone.CLEAN to "位完美：文件里的每个采样原样送到 DAC，中间没有任何改动"
        streaming -> Tone.CLEAN to "USB 独占直通：跳过系统混音器，由本应用的驱动直接把声音送给 DAC"
        extras?.usbStatus == UsbBitPerfectStatus.NATIVE_RATE -> Tone.CLEAN to "USB 原采样率输出：系统按歌曲采样率工作，不做重采样"
        playerResampled -> Tone.WARN to "播放器把 ${hz(pcmRate)} 转成了 ${hz(chain.sampleRate)} 再输出"
        mixerResample -> Tone.WARN to "系统混音器工作在 ${hz(mixerRate)}，${hz(outRate)} 的声音会被重采样"
        processing -> Tone.NEUTRAL to "正在做音效处理，输出与原始数据不同"
        !lossless -> Tone.NEUTRAL to "有损压缩源，解码后经系统混音输出"
        else -> Tone.NEUTRAL to "无损解码后经系统混音输出，采样率保持一致"
    }

    val stages = buildList {
        add(sourceStage(track, live, streams, ext, codec, fileRate, bits, bitrate, channels, dsd))
        add(decodeStage(chain, live, ext, codec, dsd, fileRate, pcmRate, ffmpegCodec))
        add(processStage(chain, extras, streaming, effects))
        add(outputStage(chain, driver, usbStats, streaming, pcmRate))
        add(mixerStage(system, streaming, bitPerfect, extras?.usbStatus, outRate, mixerResample))
        add(deviceStage(system?.device, driver, streaming))
    }

    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = "音频信息",
        confirmButton = { GlassTextButton(onClick = onDismiss) { Text("关闭") } },
    ) {
        val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.7f).dp
        Column(Modifier.fillMaxWidth().heightIn(max = maxHeight).pageVerticalScroll(rememberScrollState())) {
            Hero(track, codec, tier, lossless, dsd, fileRate, bits, verdict)
            Spacer(Modifier.height(12.dp))
            StatGrid(
                listOf(
                    "采样率" to (if (dsd && fileRate >= 2_822_400) mhz(fileRate) else fileRate.takeIf { it > 0 }?.let(::hz) ?: "—"),
                    "位深" to (bits.takeIf { it > 0 }?.let { "$it bit" } ?: "—"),
                    "码率" to (bitrate.takeIf { it > 0 }?.let(::kbps) ?: "—"),
                    "声道" to channelName(channels),
                    "时长" to (track.durationMs.takeIf { it > 0 }?.let(::clock) ?: "—"),
                    "大小" to (track.sizeBytes.takeIf { it > 0 }?.let(::megabytes) ?: "—"),
                ),
            )
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text("音频链路", style = MaterialTheme.typography.titleSmall, fontWeight = titleWeight(FontWeight.SemiBold))
                Spacer(Modifier.width(8.dp))
                Text(
                    "从文件到耳朵的每一步",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            Chain(stages, flowing = extras?.isPlaying ?: true)
        }
    }
}

// ───────────────────────────── 头部 ─────────────────────────────

@Composable
private fun Hero(track: Track, codec: String, tier: String, lossless: Boolean, dsd: Boolean, rate: Int, bits: Int, verdict: Pair<Tone, String>) {
    val colors = MaterialTheme.colorScheme
    Text(track.title, style = MaterialTheme.typography.titleSmall, fontWeight = titleWeight(FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                codec,
                style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = 1.sp),
                fontWeight = FontWeight.Bold,
            )
            val spec = listOfNotNull(
                bits.takeIf { it > 0 }?.let { "$it bit" },
                rate.takeIf { it > 0 }?.let { if (dsd && it >= 2_822_400) mhz(it) else hz(it) },
            ).joinToString(" / ")
            if (spec.isNotEmpty()) Text(spec, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        }
        val tint = when {
            dsd -> colors.tertiary
            lossless -> colors.primary
            else -> colors.onSurfaceVariant
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(tint.copy(alpha = .14f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(tier, style = MaterialTheme.typography.labelLarge, color = tint, fontWeight = FontWeight.SemiBold)
        }
    }
    Spacer(Modifier.height(12.dp))
    val tone = toneColor(verdict.first)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(softCorner(12.dp))
            .background(tone.copy(alpha = .11f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StyledIcon(
            when (verdict.first) {
                Tone.CLEAN -> Icons.Rounded.CheckCircle
                Tone.NEUTRAL -> Icons.Rounded.Info
                Tone.WARN -> Icons.Rounded.WarningAmber
            },
            null,
            Modifier.size(18.dp),
            tint = tone,
        )
        Spacer(Modifier.width(10.dp))
        Text(verdict.second, style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
    }
}

@Composable
private fun StatGrid(items: List<Pair<String, String>>) {
    // 一张卡片里逐行列出：名称靠左，数值靠右；数值再长也只是换行，不会被截掉
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(softCorner(14.dp))
            .background(colors.onSurface.copy(alpha = .05f))
            .padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        items.forEachIndexed { index, (label, value) ->
            if (index > 0) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant.copy(alpha = .5f)))
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Text(
                    value,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
        }
    }
}

// ───────────────────────────── 链路 ─────────────────────────────

@Composable
private fun Chain(stages: List<ChainStage>, flowing: Boolean) {
    val segments = (stages.size - 1).coerceAtLeast(1)
    // 一个亮点沿着链路从上往下走，表示信号在流动；暂停时停下
    val flow = if (flowing) {
        rememberInfiniteTransition(label = "chain-flow").animateFloat(
            initialValue = 0f,
            targetValue = segments.toFloat(),
            animationSpec = infiniteRepeatable(tween(segments * 620, easing = LinearEasing), RepeatMode.Restart),
            label = "chain-flow-pos",
        )
    } else null
    Column(Modifier.fillMaxWidth()) {
        stages.forEachIndexed { index, stage ->
            val appear = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                delay(60L * index)
                appear.animateTo(1f, tween(360, easing = FastOutSlowInEasing))
            }
            StageRow(stage, index, last = index == stages.lastIndex, flow = flow, appear = { appear.value })
        }
    }
}

@Composable
private fun StageRow(stage: ChainStage, index: Int, last: Boolean, flow: State<Float>?, appear: () -> Float) {
    val colors = MaterialTheme.colorScheme
    val tone = toneColor(stage.tone)
    val line = colors.outlineVariant
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val a = appear()
                alpha = a
                translationY = (1f - a) * 14.dp.toPx()
            }
            .drawBehind {
                if (last) return@drawBehind
                val x = 15.dp.toPx()
                val top = 34.dp.toPx()
                val bottom = size.height + 2.dp.toPx()
                drawLine(line, Offset(x, top), Offset(x, bottom), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
                val p = (flow?.value ?: return@drawBehind) - index
                if (p < 0f || p > 1f) return@drawBehind
                val y = top + (bottom - top) * p
                val tail = 22.dp.toPx()
                drawLine(
                    Brush.verticalGradient(listOf(tone.copy(alpha = 0f), tone.copy(alpha = .9f)), startY = y - tail, endY = y),
                    Offset(x, (y - tail).coerceAtLeast(top)),
                    Offset(x, y),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(tone.copy(alpha = .25f), radius = 5.dp.toPx(), center = Offset(x, y))
                drawCircle(tone, radius = 2.5.dp.toPx(), center = Offset(x, y))
            },
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(tone.copy(alpha = .15f)),
            contentAlignment = Alignment.Center,
        ) {
            StyledIcon(stage.icon, null, Modifier.size(16.dp), tint = tone)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, bottom = if (last) 0.dp else 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stage.title, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                stage.tag?.let {
                    Text(
                        it,
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(tone.copy(alpha = .12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = tone,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.height(1.dp))
            Text(stage.headline, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (stage.facts.isNotEmpty()) {
                Spacer(Modifier.height(7.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    stage.facts.forEach { (key, value) -> Fact(key, value) }
                }
            }
        }
    }
}

@Composable
private fun Fact(key: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(colors.onSurface.copy(alpha = .055f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(key, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Spacer(Modifier.width(5.dp))
        Text(value, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
    }
}

@Composable
private fun toneColor(tone: Tone): Color = when (tone) {
    Tone.CLEAN -> MaterialTheme.colorScheme.primary
    Tone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.WARN -> Color(0xFFE29B2D)
}

// ───────────────────────────── 各阶段 ─────────────────────────────

private fun sourceStage(
    track: Track,
    live: AudioFormatInfo?,
    streams: Map<Long, com.olbyine.music.playback.StreamQuality>,
    ext: String,
    codec: String,
    rate: Int,
    bits: Int,
    bitrate: Int,
    channels: Int,
    dsd: Boolean,
): ChainStage {
    val uri = track.uri
    val cue = track.cueEndMs > 0L || "#cue=" in uri
    val kind = when {
        uri.startsWith("ncm://") -> "网易云音乐"
        uri.startsWith("sc://") -> "SoundCloud"
        uri.startsWith("kw://") -> when (com.olbyine.music.data.LxTrackRouting.favoriteId(track.id, uri)?.let(com.olbyine.music.data.LxSongRef::sourceOf)) {
            "kg" -> "酷狗音乐"
            "tx" -> "QQ 音乐"
            "mg" -> "咪咕音乐"
            else -> "酷我音乐"
        }
        track.id.startsWith("nd:") -> "网络曲库"
        uri.startsWith("http://") || uri.startsWith("https://") -> "网络串流"
        ext == "iso" -> "SACD ISO 分轨"
        cue -> "CUE 分轨"
        else -> "本地文件"
    }
    val online = track.isOnline || uri.startsWith("http")
    val facts = mutableListOf<Pair<String, String>>()
    if (!online) facts += "文件" to track.displayName
    track.neteaseSongId?.let { streams[it] }?.let { served ->
        facts += "音质" to com.olbyine.music.data.NeteaseClient.qualityBadge(served.level)
        served.bitrate.takeIf { it > 0 }?.let { facts += "串流码率" to kbps(it) }
        served.type.takeIf { it.isNotBlank() }?.let { facts += "类型" to it.uppercase(Locale.ROOT) }
        served.sizeBytes.takeIf { it > 0 }?.let { facts += "串流大小" to megabytes(it) }
    }
    val ffmpeg = FfmpegAudioState.codecFor(track)
    if (ffmpeg != null) {
        facts += "封装" to com.olbyine.music.playback.FfmpegAudio.formatLabel(ffmpeg.substringBefore('/'))
        facts += "编码" to com.olbyine.music.playback.FfmpegAudio.codecLabel(ffmpeg.substringAfter('/'))
    } else {
        (live?.container ?: track.mimeType)?.let { facts += "封装" to mimeName(it) }
        live?.codecs?.takeIf { it.isNotBlank() }?.let { facts += "编码" to it }
    }
    if (dsd) {
        val multiple = rate / 44_100
        if (rate >= 2_822_400) facts += "DSD" to "DSD$multiple · ${mhz(rate)}"
    }
    if (cue && track.cueEndMs > track.cueStartMs) facts += "片段" to "${clock(track.cueStartMs)} – ${clock(track.cueEndMs)}"
    if (!online && !cue && !dsd && track.sizeBytes > 0 && track.durationMs > 0 && rate > 0 && bits > 0 && channels > 0) {
        val pcm = rate.toDouble() * bits * channels / 8 * track.durationMs / 1000.0
        if (pcm > 0) facts += "压缩率" to String.format(Locale.US, "%.0f%%", track.sizeBytes / pcm * 100)
    } else if (!online && cue && bitrate > 0) {
        facts += "码率" to kbps(bitrate)
    }
    if (track.year > 0) facts += "年份" to track.year.toString()
    return ChainStage(
        icon = if (online) Icons.Rounded.Cloud else Icons.Rounded.InsertDriveFile,
        title = "来源",
        headline = "$kind · $codec",
        facts = facts,
        tone = Tone.CLEAN,
        tag = if (online) "在线" else null,
    )
}

private fun decodeStage(chain: AudioChainState, live: AudioFormatInfo?, ext: String, codec: String, dsd: Boolean, fileRate: Int, pcmRate: Int, ffmpeg: String?): ChainStage {
    val name = chain.decoder
    val facts = mutableListOf<Pair<String, String>>()
    val headline: String
    var tag: String? = null
    if (ffmpeg != null) {
        val demuxer = ffmpeg.substringBefore('/')
        val decoder = ffmpeg.substringAfter('/')
        headline = "FFmpeg · ${com.olbyine.music.playback.FfmpegAudio.codecLabel(decoder)} 解码"
        tag = "软件"
        facts += "解码器" to "FFmpeg 6.1 $decoder"
        facts += "解封装" to com.olbyine.music.playback.FfmpegAudio.formatLabel(demuxer)
        live?.pcmBits?.takeIf { it > 0 }?.let { facts += "输出" to (if (it == 32 && live.mime == "audio/raw") "PCM 32 位" else "PCM $it 位") }
        if (live?.channels ?: 0 > 0 && live?.channels != null) facts += "声道" to channelName(live.channels)
        return ChainStage(Icons.Rounded.Memory, "解码", headline, facts, Tone.CLEAN, tag)
    }
    if (name != null) {
        val (vendor, hardware) = decoderVendor(name)
        val what = live?.mime?.let(::mimeName) ?: codec
        headline = "$vendor $what 解码"
        tag = if (hardware) "硬件" else "软件"
        facts += "解码器" to name
        if (chain.decoderInitMs > 0) facts += "初始化" to "${chain.decoderInitMs} ms"
    } else {
        headline = when {
            ext == "ape" -> "内置 APE 解码器"
            ext == "iso" && chain.dsd?.direct == true -> "内置 SACD 读取（DST 还原成 DSD），不转换"
            ext == "iso" -> "内置 SACD 解码（DST / DSD → PCM）"
            chain.dsd?.direct == true -> "内置 DSD 读取，不转换"
            dsd -> "内置 DSD → PCM 转换"
            live?.mime == "audio/raw" || ext in setOf("wav", "wave", "aif", "aiff") -> "PCM 直读，无需解码"
            else -> "等待解码器启动…"
        }
        tag = if (ext == "ape" || dsd) "内置" else null
        if (ext == "ape") facts += "算法" to "Monkey's Audio（移植自 FFmpeg）"
        val chainDsd = chain.dsd
        if (dsd && chainDsd?.direct == true) {
            facts += "转换" to "无，1 位数据原样送出"
            facts += "采样率" to "DSD${chainDsd.rate / 44_100} · ${mhz(chainDsd.rate)}"
        } else if (dsd) {
            facts += "转换" to "两级 FIR 抽取"
            val from = chainDsd?.rate ?: fileRate
            val to = if (chainDsd != null) com.olbyine.music.playback.DsdToPcm.OUT_RATE else pcmRate
            if (from > 0 && to > 0) facts += "采样率" to "${mhz(from)} → ${hz(to)}"
            chainDsd?.obstacle?.let { facts += "没有直通" to it }
        }
    }
    live?.pcmBits?.takeIf { it > 0 && live.mime == "audio/raw" && chain.dsd == null }?.let { facts += "解码输出" to "PCM $it 位" }
    if ((live?.encoderDelay ?: 0) > 0 || (live?.encoderPadding ?: 0) > 0) {
        facts += "无缝信息" to "前 ${live?.encoderDelay ?: 0} / 后 ${live?.encoderPadding ?: 0} 样本"
    }
    return ChainStage(Icons.Rounded.Memory, "解码", headline, facts, Tone.CLEAN, tag)
}

private fun processStage(chain: AudioChainState, extras: AudioInfoExtras?, streaming: Boolean, effects: AudioEffects.Snapshot): ChainStage {
    val facts = mutableListOf<Pair<String, String>>()
    val changes = mutableListOf<String>()
    facts += "内部精度" to if (chain.dsd?.direct == true) "1 位 DSD，不做运算" else if (chain.floatPipeline) "32 位浮点" else "16 位整数"
    if (effects.eqEnabled) {
        val shaped = effects.bands.count { it != 0f }
        when {
            streaming -> facts += "均衡器" to "USB 直通下不生效"
            effects.eqActive -> {
                changes += "均衡器"
                facts += "均衡器" to "${EqBands.size} 段 · $shaped 段有增益"
                if (effects.preampDb != 0f) facts += "前级" to String.format(Locale.US, "%+.1f dB", effects.preampDb)
            }
            else -> facts += "均衡器" to "已开 · 平直"
        }
    } else {
        facts += "均衡器" to "关闭"
    }
    if (effects.balance != 0f) {
        changes += "声道平衡"
        facts += "平衡" to String.format(Locale.US, "%s %.0f%%", if (effects.balance < 0) "偏左" else "偏右", kotlin.math.abs(effects.balance) * 100)
    }
    if (effects.mono) {
        changes += "单声道"
        facts += "单声道" to "开启"
    }
    val speed = extras?.speed ?: 1f
    if (speed != 1f) {
        changes += "变速"
        facts += "速度" to String.format(Locale.US, "%.2f×", speed).replace("0×", "×")
    }
    if (chain.softwareResampleHz > 0) {
        changes += "重采样"
        facts += "兼容重采样" to "→ ${hz(chain.softwareResampleHz)}（Sonic）"
    }
    extras?.let {
        facts += "曲间过渡" to when (it.transition) {
            TransitionMode.OFF -> "无缝衔接"
            TransitionMode.CROSSFADE -> String.format(Locale.US, "淡入淡出 %.0f 秒", it.crossfadeSeconds)
            TransitionMode.AUTOMIX -> "自动过渡"
        }
    }
    return ChainStage(
        icon = Icons.Rounded.Tune,
        title = "处理",
        headline = if (changes.isEmpty()) "原声直出，没有任何处理" else changes.joinToString(" · "),
        facts = facts,
        tone = if (changes.isEmpty()) Tone.CLEAN else Tone.NEUTRAL,
        tag = if (changes.isEmpty()) "未改动" else "已处理",
    )
}

private fun outputStage(chain: AudioChainState, driver: UsbDriverState, stats: UsbLiveStats?, streaming: Boolean, pcmRate: Int): ChainStage {
    val facts = mutableListOf<Pair<String, String>>()
    val dsdDirect = streaming && chain.dsd?.direct == true
    if (chain.sampleRate > 0) facts += "采样率" to if (dsdDirect) mhz(chain.sampleRate) else hz(chain.sampleRate)
    if (chain.channels > 0) facts += "声道" to channelName(chain.channels)
    if (streaming) {
        driver.format?.takeIf { it.isNotBlank() }?.let { facts += "传输格式" to it }
        facts += "音量" to if (driver.hardwareVolume) "DAC 硬件 ${driver.volume}/${driver.volumeSteps}" else "软件 ${driver.volume}/${driver.volumeSteps}"
        stats?.let { s ->
            facts += "缓冲" to "${s.bufferedMs} / ${s.capacityMs} ms"
            if (s.measuredRate > 0) facts += "实测速率" to String.format(Locale.US, "%.1f Hz", s.measuredRate)
            facts += "欠载" to "${s.underruns} 次"
            if (s.restarts > 0) facts += "重启" to "${s.restarts} 次"
        }
    } else {
        if (chain.bufferMs > 0) facts += "缓冲" to "${chain.bufferMs} ms · ${chain.bufferBytes / 1024} KB"
        if (chain.sessionId > 0) facts += "会话" to "#${chain.sessionId}"
        facts += "卸载播放" to if (chain.offload) "开启" else "关闭"
        if (chain.tunneling) facts += "隧道模式" to "开启"
        facts += "欠载" to "${chain.underruns} 次"
    }
    // DSD 转 PCM 时采样率当然会变，那是格式转换，不算重采样
    val resampled = chain.dsd == null && pcmRate > 0 && chain.sampleRate > 0 && chain.sampleRate != pcmRate
    val headline = when {
        dsdDirect -> "USB 独占直通 · ${driver.dsd ?: "DSD"}"
        streaming -> "USB 独占直通 · ${chain.encoding.ifBlank { "PCM" }}"
        chain.sampleRate <= 0 -> "等待输出…"
        else -> "AudioTrack · ${chain.encoding.ifBlank { "PCM" }}"
    }
    return ChainStage(
        icon = Icons.Rounded.GraphicEq,
        title = "输出",
        headline = headline,
        facts = facts,
        tone = when {
            resampled -> Tone.WARN
            streaming && driver.bitPerfect -> Tone.CLEAN
            else -> Tone.NEUTRAL
        },
        tag = when {
            dsdDirect -> driver.dsd ?: "DSD"
            streaming && driver.bitPerfect -> "BIT-PERFECT"
            resampled -> "已重采样"
            chain.underruns > 0 && !streaming -> "有卡顿"
            else -> null
        },
    )
}

private fun mixerStage(system: SystemAudio?, streaming: Boolean, bitPerfect: Boolean, usb: UsbBitPerfectStatus?, outRate: Int, resample: Boolean): ChainStage {
    val facts = mutableListOf<Pair<String, String>>()
    system?.let { s ->
        if (!streaming) {
            if (s.mixerRate > 0) facts += "混音器" to hz(s.mixerRate)
            if (s.framesPerBuffer > 0 && s.mixerRate > 0) {
                facts += "处理周期" to String.format(Locale.US, "%d 帧 · %.1f ms", s.framesPerBuffer, s.framesPerBuffer * 1000.0 / s.mixerRate)
            }
            if (s.maxVolume > 0) {
                facts += "媒体音量" to ("${s.volume}/${s.maxVolume}" + (s.volumeDb?.takeIf { it.isFinite() }?.let { String.format(Locale.US, " · %.1f dB", it) } ?: ""))
            }
            s.spatial?.let { facts += "空间音频" to it }
        }
        facts += "低延迟" to if (s.lowLatency) "支持" else "不支持"
        facts += "专业音频" to if (s.proAudio) "支持" else "不支持"
    }
    val headline = when {
        streaming -> "已绕过 Android 混音器"
        usb == UsbBitPerfectStatus.ACTIVE -> "系统 bit-perfect 混音模式"
        usb == UsbBitPerfectStatus.NATIVE_RATE -> "系统按原采样率输出"
        resample && system != null -> "混音器 ${hz(system.mixerRate)} · 会重采样 ${hz(outRate)}"
        system?.mixerRate?.let { it > 0 } == true -> "Android 混音器 · ${hz(system.mixerRate)}"
        else -> "Android 混音器"
    }
    return ChainStage(
        icon = Icons.Rounded.MergeType,
        title = "系统",
        headline = headline,
        facts = facts,
        tone = when {
            streaming || bitPerfect || usb == UsbBitPerfectStatus.NATIVE_RATE -> Tone.CLEAN
            resample -> Tone.WARN
            else -> Tone.NEUTRAL
        },
        tag = when {
            streaming -> "已绕过"
            resample -> "重采样"
            else -> null
        },
    )
}

private fun deviceStage(device: OutDevice?, driver: UsbDriverState, streaming: Boolean): ChainStage {
    val facts = mutableListOf<Pair<String, String>>()
    val info = driver.info
    val icon: ImageVector
    val headline: String
    if (streaming && info != null) {
        icon = Icons.Rounded.Usb
        headline = "USB DAC · ${driver.deviceName ?: info.product}"
        info.manufacturer?.takeIf { it.isNotBlank() }?.let { facts += "厂商" to it }
        facts += "VID:PID" to String.format(Locale.US, "%04X:%04X", info.vendorId, info.productId)
        info.chip?.takeIf { it.isNotBlank() }?.let { facts += "芯片" to it }
        if (info.uac > 0) facts += "协议" to "UAC ${info.uac}.0"
        info.usbVersion?.takeIf { it.isNotBlank() }?.let { facts += "USB" to it }
        info.speed?.takeIf { it.isNotBlank() }?.let { facts += "速度" to it }
        if (info.outputs.isNotEmpty()) facts += "输出端" to info.outputs.joinToString("、")
        driver.capabilities?.takeIf { it.isNotBlank() }?.let { facts += "能力" to it }
    } else if (device != null) {
        icon = when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> Icons.Rounded.Bluetooth
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> Icons.Rounded.Usb
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Icons.Rounded.Speaker
            else -> if (Build.VERSION.SDK_INT >= 31 && device.type in setOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)) {
                Icons.Rounded.Bluetooth
            } else Icons.Rounded.Headphones
        }
        val name = device.name?.takeIf { it.isNotBlank() && device.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        headline = listOfNotNull(device.typeName, name).joinToString(" · ")
        facts += "采样率" to rateRange(device.rates)
        pcmDepths(device.encodings)?.let { facts += "位深" to it }
        device.channels.maxOrNull()?.takeIf { it > 0 }?.let { facts += "最多" to "$it 声道" }
        val compressed = device.encodings.count { it !in PCM_ENCODINGS }
        if (compressed > 0) facts += "直通格式" to "$compressed 种"
        if (device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) facts += "蓝牙编码" to "由系统与耳机协商"
    } else {
        icon = Icons.Rounded.Headphones
        headline = "默认输出设备"
    }
    return ChainStage(icon, "设备", headline, facts, Tone.CLEAN)
}

// ───────────────────────────── 系统信息 ─────────────────────────────

private fun readSystemAudio(context: Context): SystemAudio {
    val am = context.getSystemService(AudioManager::class.java)
    val pm = context.packageManager
    val device = currentOutput(am)
    val volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
    val db = if (Build.VERSION.SDK_INT >= 28 && device != null) {
        runCatching { am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, volume, device.type) }.getOrNull()
    } else null
    val spatial = if (Build.VERSION.SDK_INT >= 32) runCatching {
        val sp = am.spatializer
        when {
            sp.immersiveAudioLevel == android.media.Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE -> "不支持"
            !sp.isAvailable -> "当前设备不可用"
            sp.isEnabled -> "开启"
            else -> "关闭"
        }
    }.getOrNull() else null
    return SystemAudio(
        mixerRate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 0,
        framesPerBuffer = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 0,
        lowLatency = pm.hasSystemFeature(PackageManager.FEATURE_AUDIO_LOW_LATENCY),
        proAudio = pm.hasSystemFeature(PackageManager.FEATURE_AUDIO_PRO),
        volume = volume,
        maxVolume = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
        volumeDb = db,
        spatial = spatial,
        device = device,
    )
}

private fun currentOutput(am: AudioManager): OutDevice? {
    val routed = if (Build.VERSION.SDK_INT >= 33) runCatching {
        am.getAudioDevicesForAttributes(
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        ).firstOrNull()
    }.getOrNull() else null
    val all = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    // 系统给的路由只带类型和地址，补全能力信息要回到完整列表里找同一台
    val picked = routed?.let { r -> all.firstOrNull { it.type == r.type && it.address == r.address } ?: all.firstOrNull { it.type == r.type } }
        ?: all.maxByOrNull { routePriority(it.type) }
        ?: return null
    return OutDevice(
        type = picked.type,
        typeName = deviceTypeName(picked.type),
        name = picked.productName?.toString(),
        rates = picked.sampleRates,
        encodings = picked.encodings,
        channels = picked.channelCounts,
    )
}

private fun routePriority(type: Int): Int = when (type) {
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> 9
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> 8
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 7
    AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL -> 6
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 1
    else -> if (Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)) 7 else 0
}

private fun deviceTypeName(type: Int): String = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "手机扬声器"
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "听筒"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "有线耳机"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有线耳机（带麦）"
    AudioDeviceInfo.TYPE_USB_DEVICE -> "USB 音频设备"
    AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 耳机"
    AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB 配件"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙 A2DP"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "蓝牙通话"
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    AudioDeviceInfo.TYPE_LINE_ANALOG -> "模拟线路输出"
    AudioDeviceInfo.TYPE_LINE_DIGITAL -> "数字线路输出"
    AudioDeviceInfo.TYPE_DOCK -> "底座"
    AudioDeviceInfo.TYPE_HEARING_AID -> "助听器"
    AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> "投屏"
    else -> when {
        Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET -> "蓝牙 LE Audio 耳机"
        Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_SPEAKER -> "蓝牙 LE Audio 音箱"
        Build.VERSION.SDK_INT >= 33 && type == AudioDeviceInfo.TYPE_BLE_BROADCAST -> "蓝牙广播"
        else -> "音频设备"
    }
}

private val PCM_ENCODINGS: Set<Int> = buildSet {
    add(AudioFormat.ENCODING_PCM_8BIT)
    add(AudioFormat.ENCODING_PCM_16BIT)
    add(AudioFormat.ENCODING_PCM_FLOAT)
    if (Build.VERSION.SDK_INT >= 31) {
        add(AudioFormat.ENCODING_PCM_24BIT_PACKED)
        add(AudioFormat.ENCODING_PCM_32BIT)
    }
}

private fun pcmDepths(encodings: IntArray): String? {
    if (encodings.isEmpty()) return "不限"
    val names = buildList {
        if (AudioFormat.ENCODING_PCM_16BIT in encodings) add("16")
        if (Build.VERSION.SDK_INT >= 31 && AudioFormat.ENCODING_PCM_24BIT_PACKED in encodings) add("24")
        if (Build.VERSION.SDK_INT >= 31 && AudioFormat.ENCODING_PCM_32BIT in encodings) add("32")
        if (AudioFormat.ENCODING_PCM_FLOAT in encodings) add("浮点")
    }
    return names.takeIf { it.isNotEmpty() }?.joinToString(" / ")
}

private fun rateRange(rates: IntArray): String {
    if (rates.isEmpty()) return "不限"
    val sorted = rates.sorted()
    return if (sorted.size == 1) hz(sorted.first()) else "${hz(sorted.first())} – ${hz(sorted.last())}"
}

// ───────────────────────────── 文字 ─────────────────────────────

private fun decoderVendor(name: String): Pair<String, Boolean> {
    val n = name.lowercase(Locale.ROOT)
    return when {
        n.startsWith("c2.android.") || n.startsWith("omx.google.") -> "Android" to false
        n.startsWith("c2.qti") || n.startsWith("omx.qcom") || n.startsWith("c2.qcom") -> "高通" to true
        n.startsWith("c2.mtk") || n.startsWith("omx.mtk") -> "联发科" to true
        n.startsWith("c2.exynos") || n.startsWith("omx.exynos") || n.startsWith("c2.sec") || n.startsWith("omx.sec") -> "三星" to true
        n.startsWith("c2.hisi") || n.startsWith("omx.hisi") -> "海思" to true
        n.startsWith("c2.unisoc") || n.startsWith("omx.sprd") -> "紫光展锐" to true
        n.startsWith("c2.dolby") || n.startsWith("omx.dolby") -> "杜比" to true
        n.startsWith("lib") || "ffmpeg" in n -> "Media3 扩展" to false
        else -> "系统" to !n.contains(".sw.")
    }
}

private fun mimeName(mime: String): String = com.olbyine.music.playback.FfmpegAudio.formatOfMime(mime)
    ?.let(com.olbyine.music.playback.FfmpegAudio::formatLabel) ?: when (mime.lowercase(Locale.ROOT)) {
    "audio/flac", "audio/x-flac" -> "FLAC"
    "audio/mpeg", "audio/mp3" -> "MP3"
    "audio/mp4a-latm", "audio/aac" -> "AAC"
    "audio/mp4", "audio/x-m4a", "audio/m4a" -> "MP4"
    "audio/alac" -> "ALAC"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/ogg" -> "Ogg"
    "audio/raw" -> "PCM"
    "audio/wav", "audio/x-wav", "audio/wave" -> "WAV"
    "audio/x-ape", "audio/ape" -> "APE"
    "audio/aiff", "audio/x-aiff" -> "AIFF"
    "audio/webm" -> "WebM"
    "audio/eac3", "audio/ac3" -> "Dolby"
    else -> mime.substringAfter('/').uppercase(Locale.ROOT)
}

private fun hz(value: Int): String =
    String.format(Locale.US, "%.1f kHz", value / 1000.0).replace(".0 kHz", " kHz")

private fun mhz(value: Int): String =
    String.format(Locale.US, "%.4f", value / 1_000_000.0).trimEnd('0').trimEnd('.') + " MHz"

private fun kbps(value: Int): String = "${value / 1000} kbps"

private fun megabytes(value: Long): String = String.format(Locale.US, "%.1f MB", value / 1_048_576.0)

private fun clock(ms: Long): String {
    val total = ms / 1000
    return if (total >= 3600) String.format(Locale.US, "%d:%02d:%02d", total / 3600, total / 60 % 60, total % 60)
    else String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}

private fun channelName(channels: Int): String = when (channels) {
    0 -> "—"
    1 -> "单声道"
    2 -> "立体声"
    6 -> "5.1"
    8 -> "7.1"
    else -> "$channels 声道"
}

/** 当前歌曲是不是走的 FFmpeg，是的话返回 "封装/解码器" */
private object FfmpegAudioState {
    fun codecFor(track: Track): String? {
        if (!com.olbyine.music.playback.FfmpegAudio.isFfmpegName(track.displayName)) return null
        val key = android.net.Uri.parse(track.uri).let { if (it.fragment == null) it else it.buildUpon().fragment(null).build() }.toString()
        com.olbyine.music.playback.FfmpegAudio.codecs.value[key]?.let { return it }
        val codec = com.olbyine.music.playback.FfmpegAudio.codecOfMime(track.mimeType)
            ?: track.displayName.substringAfterLast('.').lowercase(Locale.ROOT)
        val format = com.olbyine.music.playback.FfmpegAudio.formatOfMime(track.mimeType) ?: "ffmpeg"
        return "$format/$codec"
    }
}
