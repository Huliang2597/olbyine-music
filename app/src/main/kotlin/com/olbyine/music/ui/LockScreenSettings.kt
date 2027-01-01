package com.olbyine.music.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.olbyine.music.playback.LockCard
import com.olbyine.music.playback.ColorOsMediaWhitelist.Status as WlStatus
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olbyine.music.LockDesignerActivity
import com.olbyine.music.LockScreenActivity
import com.olbyine.music.MainUiState
import com.olbyine.music.MainViewModel
import com.olbyine.music.data.LockScreenPrefs
import com.olbyine.music.data.SpectrumConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ln
import kotlin.math.roundToInt

/** 设置 › 锁屏播放：开关、带实时动态预览的样式选择、律动频谱参数、自定义设计管理。 */
@Composable
internal fun ColumnScope.LockScreenSettingsPage(state: MainUiState, viewModel: MainViewModel) {
    val settings = state.settings
    val context = LocalContext.current
    val prefs = remember { LockScreenPrefs.get(context) }
    val spectrum by prefs.spectrum.collectAsState()
    val customId by prefs.customDesign.collectAsState()
    val revision by LockDesignStore.revision.collectAsState()
    val designs by produceState(emptyList<LockDesign>(), revision) {
        value = withContext(Dispatchers.IO) { LockDesignStore.list(context) }
    }
    val model = rememberLockModel()
    val current = LockStyle.of(settings.lockScreenStyle)
    val scope = rememberCoroutineScope()
    var pickTemplate by remember { mutableStateOf(false) }
    val importTemplate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val design = withContext(Dispatchers.IO) { LockDesignStore.import(context, uri) }
            notice(context, if (design != null) "已导入“${design.name}”" else "不是有效的锁屏模板")
        }
    }

    if (pickTemplate) {
        TemplatePicker(model, onDismiss = { pickTemplate = false }) { id ->
            pickTemplate = false
            LockDesignerActivity.open(context, template = id)
        }
    }

    // ---------------- 顶部：当前样式的大预览
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PhoneFrame(Modifier.width(150.dp)) { LockStylePreview(current, model, Modifier.fillMaxSize()) }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text("正在使用", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(current.title, style = MaterialTheme.typography.headlineSmall, fontWeight = titleWeight(FontWeight.Bold))
            Text(current.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            PillButton(Icons.Rounded.Fullscreen, "全屏预览") { context.startActivity(LockScreenActivity.intent(context)) }
            Spacer(Modifier.height(8.dp))
            PillButton(Icons.Rounded.Brush, "打开设计器") {
                LockDesignerActivity.open(context, customId?.takeIf { id -> designs.any { it.id == id } })
            }
        }
    }

    SettingsGroup("") {
        SettingSwitch(
            Icons.Rounded.ScreenLockPortrait, "锁屏播放界面",
            "播放时熄屏，再亮屏会先看到 Olbyine 的锁屏：逐字歌词、动态背景和播放控制；上滑或解锁离开，双击空白处换样式",
            settings.lockScreenPlayer,
        ) { on ->
            viewModel.setLockScreenPlayer(on)
            if (on && !com.olbyine.music.playback.FloatingLyrics.canDraw(context)) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }
        GroupDivider()
        SettingSwitch(
            Icons.Rounded.ScreenLockPortrait, "息屏显示",
            "手机自带的息屏显示开着时优先用系统的（样式照常生效）；系统息屏关着时，播放中熄屏由 Olbyine 以纯黑低亮度显示时间、歌曲、歌词和播放控制，长按弹出歌单和播放列表，双击空白处亮屏，再按一次电源键真正熄屏",
            settings.aodPlayer,
        ) { on ->
            viewModel.setAodPlayer(on)
            if (on && !com.olbyine.music.playback.FloatingLyrics.canDraw(context)) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }
        if (com.olbyine.music.playback.ColorOsMediaWhitelist.isColorOs()) {
            if (remember { com.olbyine.music.playback.LyricOutputs.lockScreenLyricsSupported() }) {
                GroupDivider()
                LockCardRow(settings.lockScreenLyrics) { viewModel.setLockScreenLyrics(true) }
            }
            GroupDivider()
            LsposedHookRow()
            GroupDivider()
            ColorOsWhitelistRow()
        }
        if (settings.aodPlayer) {
            GroupDivider()
            SettingSwitch(
                Icons.Rounded.ScreenLockPortrait, "播放时盖过系统息屏",
                "ColorOS 等系统的息屏只给白名单里的音乐 App 显示播放控件，Olbyine 不在名单里。打开后播放中熄屏改用 Olbyine 的息屏（带控件和歌词），不放歌时仍是系统息屏和你选的样式",
                settings.aodOverSystem, viewModel::setAodOverSystem,
            )
        }
        GroupDivider()
        SettingSwitch(
            Icons.Rounded.GraphicEq, "背景随节奏律动",
            "锁屏和播放页的流动背景跟着低音轻微起伏（两边共用这个开关）；只想要静止的背景就关掉",
            settings.beatPulse, viewModel::setBeatPulse,
        )
        GroupDivider()
        LinkRow(Icons.Rounded.Tune, "没有出现？打开应用权限", "需要「显示在其他应用上层」；小米、OPPO、vivo 等还要打开「锁屏显示」和「后台弹出界面」") {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    // ---------------- 样式：横向滑动的实时预览卡片
    Text(
        "样式", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold),
        modifier = Modifier.padding(start = 24.dp, top = 22.dp, bottom = 2.dp),
    )
    Text(
        "每张卡片都是真实在动的预览，跟着正在播放的歌", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 24.dp, bottom = 10.dp),
    )
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(LockStyle.entries, key = { it.id }) { style ->
            val hasCustom = customId != null && designs.any { it.id == customId }
            StyleCard(
                style, selected = style == current, model = model,
                placeholder = style == LockStyle.CUSTOM && !hasCustom,
            ) {
                if (style == LockStyle.CUSTOM && !hasCustom) {
                    pickTemplate = true
                } else {
                    viewModel.setLockScreenStyle(style.id)
                }
            }
        }
    }

    // ---------------- 律动频谱
    SettingsGroup("律动频谱") {
        Box(
            Modifier.fillMaxWidth().padding(14.dp).height(210.dp).clip(softCorner(16.dp)).background(Color(0xFF07070B)),
        ) {
            AveeSpectrum(
                spectrum, model.accent, model.cover, model.playback.isPlaying,
                Modifier.fillMaxSize().padding(if (spectrum.shape == "circle") 0.dp else 14.dp),
            )
            if (!model.playback.isPlaying) {
                Text("播放一首歌看效果", color = Color.White.copy(alpha = .6f), fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp))
            }
        }
        ChipRow("形状", SpectrumShapes, spectrum.shape) { v -> prefs.updateSpectrum { it.copy(shape = v) } }
        ChipRow("颜色", listOf("cover" to "封面取色", "rainbow" to "彩虹", "white" to "白色"), spectrum.color) { v -> prefs.updateSpectrum { it.copy(color = v) } }
        SpectrumSlider("条数", spectrum.bars.toFloat(), 16f..160f, { it.roundToInt().toString() }) { v -> prefs.updateSpectrum { it.copy(bars = (v / 4).roundToInt() * 4) } }
        // 频率用对数刻度拖动，低频那头更好调
        SpectrumSlider("最低频率", hzToSlider(spectrum.minHz), 0f..1f, { formatHz(sliderToHz(it)) }) { v ->
            prefs.updateSpectrum { it.copy(minHz = sliderToHz(v).coerceAtMost(it.maxHz / 2)) }
        }
        SpectrumSlider("最高频率", hzToSlider(spectrum.maxHz), 0f..1f, { formatHz(sliderToHz(it)) }) { v ->
            prefs.updateSpectrum { it.copy(maxHz = sliderToHz(v).coerceAtLeast(it.minHz * 2).coerceAtLeast(500f)) }
        }
        SpectrumSlider("灵敏度", spectrum.sensitivity, .3f..3f, { "${(it * 100).roundToInt()}%" }) { v -> prefs.updateSpectrum { it.copy(sensitivity = v) } }
        SpectrumSlider("回落平滑", spectrum.smoothing, 0f..0.95f, { "${(it * 100).roundToInt()}%" }) { v -> prefs.updateSpectrum { it.copy(smoothing = v) } }
        SmallSwitch("封面跟着低音跳", spectrum.pulse > 0f) { on -> prefs.updateSpectrum { it.copy(pulse = if (on) 1f else 0f) } }
        if (spectrum.pulse > 0f) {
            SpectrumSlider("跳动幅度", spectrum.pulse, .1f..3f, { "${(it * 100).roundToInt()}%" }) { v -> prefs.updateSpectrum { it.copy(pulse = v) } }
        }
        SmallSwitch("画面震动（震屏）", spectrum.shake > 0f) { on -> prefs.updateSpectrum { it.copy(shake = if (on) 1f else 0f) } }
        if (spectrum.shake > 0f) {
            SpectrumSlider("震动幅度", spectrum.shake, .1f..3f, { "${(it * 100).roundToInt()}%" }) { v -> prefs.updateSpectrum { it.copy(shake = v) } }
        }
        SpectrumSlider("低音范围（以下算低音）", spectrum.bassHz, 40f..400f, { "${it.roundToInt()} Hz" }) { v -> prefs.updateSpectrum { it.copy(bassHz = v) } }
        SmallSwitch("粒子迸发", spectrum.particles) { v -> prefs.updateSpectrum { it.copy(particles = v) } }
        SmallSwitch("峰值帽", spectrum.peaks) { v -> prefs.updateSpectrum { it.copy(peaks = v) } }
        SmallSwitch("封面跟着转", spectrum.rotate) { v -> prefs.updateSpectrum { it.copy(rotate = v) } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.End) {
            GlassTextButton(onClick = { prefs.setSpectrum(SpectrumConfig()) }) { Text("恢复默认") }
        }
    }

    // ---------------- 自定义设计
    SettingsGroup("我的设计") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(Icons.Rounded.Add, "新建设计") { pickTemplate = true }
            PillButton(Icons.Rounded.FileOpen, "导入模板") { importTemplate.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }
        }
        if (designs.isEmpty()) {
            Text(
                "还没有自己的设计。设计器支持图层、导入图片、文字和动态内容、混合模式、滤镜、动画和跟随音乐的效果，做好后可以导出成 .olbylock 文件分享给别人。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
            )
        }
        designs.forEachIndexed { index, design ->
            if (index > 0) GroupDivider()
            DesignRow(
                design, model,
                inUse = current == LockStyle.CUSTOM && customId == design.id,
                onUse = {
                    prefs.setCustomDesign(design.id)
                    viewModel.setLockScreenStyle(LockStyle.CUSTOM.id)
                },
                onEdit = { LockDesignerActivity.open(context, design.id) },
                onDelete = {
                    LockDesignStore.delete(context, design.id)
                    if (customId == design.id) {
                        prefs.setCustomDesign(null)
                        if (current == LockStyle.CUSTOM) viewModel.setLockScreenStyle(LockStyle.CLASSIC.id)
                    }
                },
            )
        }
    }
}

// ------------------------------------------------------------ 部件

/** 模板画廊：每个模板都是实时在动的缩略预览，点一下用它新建设计。 */
@Composable
internal fun TemplatePicker(model: LockModel, onDismiss: () -> Unit, purpose: String = PURPOSE_LOCK, onPick: (String) -> Unit) {
    val templates = remember(purpose) { LockDesignStore.templates(purpose).map { (id, name) -> Triple(id, name, LockDesignStore.template(id, purpose)) } }
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = "选一个模板开始",
        confirmButton = { GlassTextButton(onDismiss) { Text("取消") } },
    ) {
        Column {
            Text(
                "进设计器后还能随时换模板、改任何一层", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(templates, key = { it.first }) { (id, name, design) ->
                    Column(Modifier.width(112.dp).clip(RoundedCornerShape(14.dp)).clickable { onPick(id) }.padding(4.dp)) {
                        PhoneFrame(Modifier.fillMaxWidth()) { DesignThumb(design, model) }
                        Text(name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun PhoneFrame(modifier: Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        val height = maxWidth * (PreviewHeight / PreviewWidth)
        Box(
            Modifier.width(maxWidth).height(height).clip(RoundedCornerShape(maxWidth * .11f)).background(Color.Black)
                .border(2.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(maxWidth * .11f)),
        ) { content() }
    }
}

@Composable
private fun StyleCard(style: LockStyle, selected: Boolean, model: LockModel, placeholder: Boolean, onClick: () -> Unit) {
    val ring by animateColorAsState(if (selected) controlAccent() else Color.Transparent, label = "ring")
    val lift by animateDpAsState(if (selected) 0.dp else 4.dp, label = "lift")
    Column(Modifier.width(140.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(top = lift)) {
        Box(Modifier.border(2.5.dp, ring, RoundedCornerShape(18.dp)).padding(4.dp)) {
            PhoneFrame(Modifier.fillMaxWidth()) {
                if (placeholder) {
                    Column(Modifier.fillMaxSize().background(Color(0xFF16161A)), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        StyledIcon(Icons.Rounded.Brush, null, tint = Color.White.copy(alpha = .7f), modifier = Modifier.size(28.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("新建设计", color = Color.White.copy(alpha = .8f), fontSize = 12.sp)
                    }
                } else {
                    LockStylePreview(style, model, Modifier.fillMaxSize())
                }
            }
        }
        Text(
            style.title, style = MaterialTheme.typography.titleSmall,
            color = if (selected) controlAccent() else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 6.dp, top = 6.dp),
        )
        Text(
            style.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp).padding(bottom = 6.dp),
        )
    }
}

@Composable
internal fun DesignRow(design: LockDesign, model: LockModel, inUse: Boolean, onUse: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    LibraryListRow(Modifier.fillMaxWidth().clickable(onClick = onUse), PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        PhoneFrame(Modifier.width(54.dp)) { DesignThumb(design, model) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(design.name, style = libraryTitleStyle(), color = if (inUse) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(
                if (inUse) "正在使用 · ${design.layers.size} 个图层" else "${design.layers.size} 个图层 · 点按使用",
                style = librarySummaryStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        GhostIconButton(Icons.Rounded.Edit, "编辑", onEdit)
        GhostIconButton(Icons.Rounded.Delete, "删除", { confirm = true })
    }
    if (confirm) {
        OlbyineDialog(
            onDismissRequest = { confirm = false },
            title = "删除“${design.name}”？",
            text = { Text("设计和里面导入的图片都会删掉，不能恢复。已经导出的模板文件不受影响。") },
            confirmButton = { GlassTextButton({ confirm = false; onDelete() }, destructive = true) { Text("删除") } },
            dismissButton = { GlassTextButton(onClick = { confirm = false }) { Text("取消") } },
        )
    }
}

/** 设计缩略图：按画布尺寸渲染再缩小，和锁屏上一模一样。 */
@Composable
internal fun DesignThumb(design: LockDesign, model: LockModel, static: Boolean = true) {
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val scale = maxWidth / PreviewWidth
        Box(Modifier.requiredSize(PreviewWidth, PreviewHeight).graphicsLayer { scaleX = scale; scaleY = scale }) {
            CompositionLocalProvider(LocalLockPreview provides true, LocalStaticDesign provides static) {
                LockDesignCanvas(design, model, Modifier.fillMaxSize(), interactive = false)
            }
        }
    }
}

@Composable
private fun PillButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    if (miuixStyle() || couiStyle()) {
        VendorChip(label, true, icon = icon, subtle = true, onClick = onClick)
        return
    }
    Row(
        Modifier.glassPlate(MaterialTheme.colorScheme.primary.copy(alpha = .14f), shape = RoundedCornerShape(50)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StyledIcon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ChipRow(label: String, options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    if (iosLook()) return IosOptionRow(label, options, value, onPick, padding = PaddingValues(horizontal = 18.dp, vertical = 9.dp))
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (key, text) ->
                val on = key == value
                if (vendorSettings()) VendorChip(text, on) { onPick(key) }
                else Text(
                    text,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.glassPlate(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .08f), shape = RoundedCornerShape(50), live = false)
                        .clickable { onPick(key) }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SpectrumSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String, onValue: (Float) -> Unit) {
    var shown by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(format(shown), style = MaterialTheme.typography.labelLarge, color = if (iosLook()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
        }
        // 拖动时就写入，预览立刻跟着变
        OlbyineSlider(value = shown, onValueChange = { shown = it; onValue(it) }, valueRange = range, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SmallSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    if (vendorSettings()) return VendorSetting(
        label, onClick = { onChange(!value) }, role = androidx.compose.ui.semantics.Role.Switch,
        end = { OlbyineSwitch(value, onChange) },
    )
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        OlbyineSwitch(value, onChange)
    }
}

private const val MinHz = 20f
private const val MaxHz = 20_000f
private fun hzToSlider(hz: Float): Float = (ln(hz / MinHz) / ln(MaxHz / MinHz)).coerceIn(0f, 1f)
private fun sliderToHz(v: Float): Float = MinHz * Math.pow((MaxHz / MinHz).toDouble(), v.toDouble()).toFloat()
private fun formatHz(hz: Float): String = if (hz >= 1000f) "%.1f kHz".format(hz / 1000f) else "${hz.roundToInt()} Hz"


/** ColorOS 16、17 不用 Root 的锁屏歌词：另外装的助手有没有装、连没连上。歌词设置页和锁屏播放页都放了一行 */
@Composable
internal fun LockCardRow(enabled: Boolean, onEnable: () -> Unit) {
    val context = LocalContext.current
    val state by LockCard.state.collectAsState()
    var helper by remember { mutableStateOf(LockCard.helper(context)) }
    var taken by remember { mutableStateOf(LockCard.taken(context)) }
    // 装完助手、改完权限回来时重新看一遍
    LifecycleResumeEffect(Unit) {
        helper = LockCard.helper(context)
        taken = LockCard.taken(context)
        LockCard.retry?.invoke()
        onPauseOrDispose { }
    }
    val installed = helper
    val description = when {
        installed == null -> LockCardDescription + "。助手有酷狗音乐、QQ 音乐、网易云音乐三个版本，装一个就行" +
            if (taken.isEmpty()) "" else "；这台手机装着${taken.joinToString("、") { it.title }}，要选别的版本"
        !enabled -> "助手已装好（${installed.title}版）。点这里打开「锁屏岛歌词」就能用"
        else -> when (state) {
            LockCard.State.IDLE -> "助手已装好（${installed.title}版）。放首歌就会连上"
            LockCard.State.CONNECTING -> "正在连接助手…"
            LockCard.State.BLOCKED -> "系统没让助手启动。点这里打开助手，给它允许自启动、关联启动和后台运行，再切到下一首"
            LockCard.State.NO_NOTIFICATIONS -> "助手没有通知权限，锁屏卡片发不出来。点这里打开助手，允许通知"
            LockCard.State.SHOWING -> "已连上（${installed.title}版），锁屏卡片由助手显示。锁屏后点卡片上的歌词按钮。状态栏出现两个歌词胶囊时，关掉「状态栏歌词」"
        }
    }
    LinkRow(Icons.Rounded.ScreenLockPortrait, LockCardTitle, description) {
        when {
            installed == null -> notice(context, "先安装助手的安装包，再回到这里", long = true)
            !enabled -> onEnable()
            else -> runCatching { context.startActivity(LockCard.setup(installed)) }
        }
    }
}

/** ColorOS：用 Root 把 Olbyine 加进系统媒体白名单，系统自带息屏 / 锁屏媒体卡 / 流体云就会显示 Olbyine 的播放控件。 */
@Composable
private fun ColorOsWhitelistRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<com.olbyine.music.playback.ColorOsMediaWhitelist.Status?>(null) }
    var detail by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (com.olbyine.music.playback.ColorOsMediaWhitelist.wanted(context)) status = com.olbyine.music.playback.ColorOsMediaWhitelist.status(context)
    }
    val description = when (val s = status) {
        null -> if (busy) "正在处理…" else "系统息屏、锁屏媒体卡、流体云和锁屏岛歌词只给白名单里的播放器显示。有 Root 时点这里把 Olbyine 加进去（会刷新一次系统界面，屏幕闪一下属正常）。以前加过的，更新后再点一次才有锁屏岛歌词"
        WlStatus.Listed -> "已在白名单里。重启一次手机后，放首歌熄屏看看系统息屏"
        is WlStatus.Added -> "已加入白名单（名单里现在共 ${s.total} 个 App）并重启了系统界面。重启一次手机后，放首歌熄屏看看"
        WlStatus.NotListed -> "还不在白名单里，点这里加入（需要 Root）"
        WlStatus.NoRoot -> "没有拿到 Root 权限：请在 Magisk / KernelSU / APatch 里允许 Olbyine 使用超级用户，再点一次"
        WlStatus.NotColorOs -> "这台手机不是 ColorOS，用不到"
        is WlStatus.Failed -> "没有成功：${s.reason}"
    }
    LinkRow(Icons.Rounded.ScreenLockPortrait, "加入系统息屏音乐白名单（Root）", if (detail.isBlank()) description else description + "\n\n" + detail) {
        if (busy) return@LinkRow
        busy = true
        status = null
        scope.launch {
            detail = ""
            val result = com.olbyine.music.playback.ColorOsMediaWhitelist.add(context)
            val rooted = result !is WlStatus.NoRoot && result !is WlStatus.NotColorOs
            // 歌词名单和媒体卡名单是两份，一份没加上不影响另一份
            val lyrics = if (rooted) com.olbyine.music.playback.ColorOsMediaWhitelist.openLyrics(context) else null
            val module = if (result is WlStatus.Listed || result is WlStatus.Added || lyrics?.opened == true) com.olbyine.music.playback.ColorOsMediaWhitelist.installModule(context) else ""
            val diag = if (rooted) com.olbyine.music.playback.ColorOsMediaWhitelist.diagnose(context) else ""
            detail = listOf(lyrics?.note.orEmpty(), module, diag).filter { it.isNotBlank() }.joinToString("\n")
            status = result
            busy = false
        }
    }
}


/** ColorOS 16、17 的息屏音乐名单写死在系统界面代码里，只能靠 Olbyine 自带的 LSPosed 模块在运行时加进去。锁屏岛的歌词入口也由它打开。 */
@Composable
private fun LsposedHookRow() {
    val scope = rememberCoroutineScope()
    val active = remember { com.olbyine.music.xposed.XposedStatus.active() }
    var note by remember { mutableStateOf("") }
    val description = if (active) {
        "已激活。ColorOS 16、17 的系统息屏另有一份写死在代码里的音乐名单（默认只有 Spotify），锁屏岛歌词也只给名单里的播放器，这个模块会在系统界面里把 Olbyine 加进去。刚勾选作用域或刚更新 Olbyine 后，点这里重启一次系统界面"
    } else {
        "未激活。ColorOS 16、17 的系统息屏只认代码里写死的名单，改文件没用，需要 LSPosed（锁屏岛歌词也能用它打开）：打开 LSPosed → 模块 → 启用 Olbyine，作用域勾选「系统界面」和「媒体控制服务」（还有 Olbyine 自己，用来显示激活状态），然后回来点这里重启系统界面"
    }
    LinkRow(Icons.Rounded.ScreenLockPortrait, "息屏与锁屏岛模块（LSPosed）", if (note.isBlank()) description else "$description\n\n$note") {
        note = "正在重启系统界面…"
        scope.launch {
            note = if (com.olbyine.music.playback.ColorOsMediaWhitelist.restartSystemUiNow()) "系统界面已重启。放首歌熄屏看看" else "重启失败：需要 Root 权限"
        }
    }
}
