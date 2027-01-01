package com.olbyine.music.ui

import android.graphics.Paint
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olbyine.music.ui.lyricfx.FxBackgroundStyle
import com.olbyine.music.ui.lyricfx.FxGlyph
import com.olbyine.music.ui.lyricfx.FxGlyphs
import com.olbyine.music.ui.lyricfx.FxIntensity
import com.olbyine.music.ui.lyricfx.FxRegistry
import com.olbyine.music.ui.lyricfx.FxSetting
import com.olbyine.music.ui.lyricfx.FxSettingGroup
import com.olbyine.music.ui.lyricfx.FxSettings
import com.olbyine.music.ui.lyricfx.FxStyle
import com.olbyine.music.ui.lyricfx.FxStylePreview
import com.olbyine.music.ui.lyricfx.FxSubtitleMode
import com.olbyine.music.ui.lyricfx.FxTuning
import com.olbyine.music.ui.lyricfx.fxThemeFrom
import kotlin.math.roundToInt

/*
 * 歌词页的「控制」面板，移植自 folia-major 的 panelTab/controls/AppearanceSection 与各样式的设置页：
 *  - 歌词样式行：‹ 图标 名称 ›，旁边是动画强度（平静 / 标准 / 混乱），下面是这个样式的快捷控件；
 *  - 样式网格：每个样式一张预览卡片（选中的那张实时播放示例歌词），外加「普通歌词」；
 *  - 背景类型行：‹ 图标 名称 ›，下面是「仅封面取色」和这个背景的快捷控件；
 *  - 副字幕与字号；
 *  - 更多设置：按样式 / 背景的 schema 生成的完整设置页，可恢复默认。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun LyricFxPanel(
    current: MvStyle?,
    onSelect: (MvStyle?) -> Unit,
    artworkColors: List<Int>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    remember { FxSettings.init(context) }
    var settingsPage by remember { mutableStateOf(false) }
    GlassBottomSheet(onDismissRequest = onDismiss) {
        val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.82f).dp
        AnimatedContent(
            targetState = settingsPage,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "lyric-fx-page",
        ) { settings ->
            Column(
                Modifier.fillMaxWidth().heightIn(max = maxHeight).pageVerticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
            ) {
                if (settings) FxSettingsPage(current?.fx, onBack = { settingsPage = false })
                else FxControlPage(current, onSelect, artworkColors, onMore = { settingsPage = true })
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 主页

@Composable
private fun FxControlPage(
    current: MvStyle?,
    onSelect: (MvStyle?) -> Unit,
    artworkColors: List<Int>,
    onMore: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val styles = MvStyle.ordered
    val options: List<MvStyle?> = listOf(null) + styles
    PanelTitle("控制")

    SectionLabel("歌词样式")
    val currentIndex = options.indexOf(current).coerceAtLeast(0)
    StepperRow(
        glyph = current?.fx?.glyph ?: FxGlyphs.PLAIN,
        name = current?.fx?.label ?: "普通歌词",
        caption = current?.fx?.description ?: "逐行滚动的普通歌词",
        onPrevious = { onSelect(options[(currentIndex - 1 + options.size) % options.size]) },
        onNext = { onSelect(options[(currentIndex + 1) % options.size]) },
    )
    FlowRow8 {
        val intensity = FxSettings.intensity
        Chip("动画强度 · ${intensity.label}", selected = intensity != FxIntensity.NORMAL) {
            val all = FxIntensity.entries
            FxSettings.selectIntensity(all[(all.indexOf(intensity) + 1) % all.size])
        }
        current?.fx?.let { style -> QuickControls(style.settings, style.quickControls, FxSettings.tuning(style)) { k, v -> FxSettings.setStyleValue(style, k, v) } }
    }

    Spacer(Modifier.height(14.dp))
    val theme = remember(artworkColors, FxSettings.intensity, FxSettings.coverOnly, colors.primary) {
        fxThemeFrom(artworkColors, colors.primary.toArgb(), FxSettings.intensity, FxSettings.coverOnly)
    }
    val background = FxRegistry.background(FxSettings.background)
    options.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { option ->
                StyleCard(
                    style = option?.fx,
                    selected = option == current,
                    modifier = Modifier.weight(1f),
                    preview = { live ->
                        val fx = option?.fx
                        if (fx != null) FxStylePreview(fx, theme, live, Modifier.fillMaxSize(), background.takeIf { it.create != null })
                        else PlainPreview(Color(theme.background), Color(theme.primary))
                    },
                    onClick = { onSelect(option) },
                )
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }

    Spacer(Modifier.height(8.dp))
    SectionLabel("背景类型")
    val backgrounds = FxRegistry.backgrounds
    val bgIndex = backgrounds.indexOf(background).coerceAtLeast(0)
    StepperRow(
        glyph = background.glyph ?: FxGlyphs.BG_DEFAULT,
        name = background.label,
        caption = if (current?.fx?.let { it.backdropOf(FxSettings.tuning(it)) } == com.olbyine.music.ui.lyricfx.FxBackdrop.NONE) "「${current.fx.label}」自带背景，这里的设置暂不生效" else if (background.create == null) "沿用播放器自己的背景" else null,
        onPrevious = { FxSettings.selectBackground(backgrounds[(bgIndex - 1 + backgrounds.size) % backgrounds.size].id) },
        onNext = { FxSettings.selectBackground(backgrounds[(bgIndex + 1) % backgrounds.size].id) },
    )
    FlowRow8 {
        Chip("仅封面取色", selected = FxSettings.coverOnly) { FxSettings.selectCoverOnly(!FxSettings.coverOnly) }
        QuickControls(background.settings, background.quickControls, FxSettings.tuning(background)) { k, v -> FxSettings.setBackgroundValue(background, k, v) }
    }

    Spacer(Modifier.height(14.dp))
    SectionLabel("副字幕")
    FlowRow8 {
        listOf(
            FxSubtitleMode.TRANSLATION to "翻译",
            FxSubtitleMode.ROMANIZATION to "罗马音",
            FxSubtitleMode.BOTH to "翻译 + 罗马音",
            FxSubtitleMode.NONE to "关闭",
        ).forEach { (mode, label) -> Chip(label, selected = FxSettings.subtitleMode == mode) { FxSettings.selectSubtitleMode(mode) } }
    }
    Spacer(Modifier.height(10.dp))
    SliderRow("字号", FxSettings.fontScale, 0.6f, 1.6f, 0.05f, { "${(it * 100).roundToInt()}%" }) { FxSettings.selectFontScale(it) }

    Spacer(Modifier.height(16.dp))
    PillButton("更多设置", onMore, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.Tune, style = PillStyle.TONAL)
}

@Composable
private fun PlainPreview(background: Color, text: Color) {
    Column(
        Modifier.fillMaxSize().background(background).padding(10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        listOf(0.35f, 1f, 0.35f, 0.2f).forEachIndexed { i, a ->
            Box(Modifier.padding(vertical = 3.dp).fillMaxWidth(if (i == 1) .9f else .7f).height(if (i == 1) 7.dp else 5.dp).clip(RoundedCornerShape(3.dp)).background(text.copy(alpha = a)))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 更多设置

@Composable
private fun FxSettingsPage(style: FxStyle?, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (vendorSettings()) GhostIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 22.dp)
        else Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
            StyledIcon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = colors.onSurface)
        }
        Text("更多设置", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold), color = colors.onSurface)
    }
    if (style != null) {
        SettingsSection("歌词样式 · ${style.label}", style.settings, FxSettings.tuning(style),
            onChange = { k, v -> FxSettings.setStyleValue(style, k, v) }, onReset = { FxSettings.resetStyle(style) })
    } else {
        Text("当前是普通歌词，没有样式设置。", color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
    }
    val background: FxBackgroundStyle = FxRegistry.background(FxSettings.background)
    SettingsSection("背景 · ${background.label}", background.settings, FxSettings.tuning(background),
        onChange = { k, v -> FxSettings.setBackgroundValue(background, k, v) }, onReset = { FxSettings.resetBackground(background) })
}

@Composable
private fun SettingsSection(
    title: String,
    groups: List<FxSettingGroup>,
    tuning: FxTuning,
    onChange: (String, Any?) -> Unit,
    onReset: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold), color = colors.onSurface, modifier = Modifier.weight(1f))
        if (groups.isNotEmpty()) {
            if (vendorSettings()) GlassTextButton(onClick = onReset) { Text("恢复默认") }
            else Row(
                Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onReset).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StyledIcon(Icons.Rounded.RestartAlt, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("恢复默认", color = colors.primary, fontSize = 13.sp)
            }
        }
    }
    if (groups.isEmpty()) {
        Text("没有可调的设置。", color = colors.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
        return
    }
    groups.forEach { group ->
        SectionLabel(group.title)
        Column(
            Modifier.fillMaxWidth().clip(softCorner(if (iosLook()) 24.dp else 16.dp)).background(colors.onSurface.copy(alpha = if (iosLook()) .07f else .05f))
                .then(if (vendorSettings()) Modifier else Modifier.padding(horizontal = 14.dp, vertical = 6.dp)),
        ) {
            group.items.forEachIndexed { index, setting ->
                if (index > 0 && iosLook()) androidx.compose.material3.HorizontalDivider(thickness = .5.dp, color = colors.outlineVariant)
                SettingRow(setting, tuning, onChange)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SettingRow(setting: FxSetting, tuning: FxTuning, onChange: (String, Any?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (vendorSettings()) return when (setting) {
        is FxSetting.Toggle -> {
            val on = tuning.bool(setting.key)
            VendorSetting(
                setting.label, setting.hint.orEmpty(), onClick = { onChange(setting.key, !on) }, role = Role.Switch,
                end = { OlbyineSwitch(on) { onChange(setting.key, it) } },
            )
        }
        is FxSetting.Choice -> {
            val value = tuning.string(setting.key)
            VendorSetting(setting.label, setting.hint.orEmpty(), below = {
                FlowRow8 { setting.options.forEach { (v, label) -> Chip(label, selected = v == value) { onChange(setting.key, v) } } }
            })
        }
        is FxSetting.Slider -> VendorSetting(
            setting.label, setting.hint.orEmpty(),
            end = { VendorSettingValue(setting.format(tuning.float(setting.key))) },
            below = { FxSlider(tuning.float(setting.key), setting.min, setting.max, setting.step) { onChange(setting.key, it) } },
        )
    }
    when (setting) {
        is FxSetting.Toggle -> Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(setting.label, color = colors.onSurface)
                setting.hint?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp) }
            }
            OlbyineSwitch(tuning.bool(setting.key)) { onChange(setting.key, it) }
        }
        is FxSetting.Choice -> if (iosLook()) IosOptionRow(
            setting.label, setting.options, tuning.string(setting.key), { onChange(setting.key, it) },
            description = setting.hint.orEmpty(), padding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
            titleStyle = androidx.compose.material3.LocalTextStyle.current,
        ) else Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text(setting.label, color = colors.onSurface)
            setting.hint?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp) }
            Spacer(Modifier.height(6.dp))
            val value = tuning.string(setting.key)
            FlowRow8 { setting.options.forEach { (v, label) -> Chip(label, selected = v == value) { onChange(setting.key, v) } } }
        }
        is FxSetting.Slider -> Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            SliderRow(setting.label, tuning.float(setting.key), setting.min, setting.max, setting.step, setting.format) { onChange(setting.key, it) }
            setting.hint?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 小部件

@Composable
private fun PanelTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
    )
}

@Composable
private fun SectionLabel(text: String) {
    if (vendorSettings() || iosLook()) return Overline(text, Modifier.padding(top = 6.dp, bottom = 6.dp))
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
    )
}

@Composable
private fun GlyphIcon(glyph: FxGlyph, tint: Color, size: Dp = 20.dp) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(Modifier.size(size)) {
        paint.color = tint.toArgb()
        val c = drawContext.canvas.nativeCanvas
        c.save()
        c.scale(this.size.width / 24f, this.size.height / 24f)
        glyph.draw(c, paint)
        c.restore()
    }
}

@Composable
private fun StepperRow(glyph: FxGlyph, name: String, caption: String?, onPrevious: () -> Unit, onNext: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(softCorner(18.dp)).background(colors.onSurface.copy(alpha = .06f)).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton(Icons.Rounded.ChevronLeft, "上一个", onPrevious)
        Row(Modifier.weight(1f).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(glyph, colors.onSurface)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = colors.onSurface, fontWeight = FontWeight.SemiBold, maxLines = 1)
                caption?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        StepButton(Icons.Rounded.ChevronRight, "下一个", onNext)
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    if (vendorSettings()) return GhostIconButton(icon, label, onClick, size = 40.dp, iconSize = 24.dp)
    if (iosLook()) return Box(Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        IosRoundGray(32.dp) { StyledIcon(icon, contentDescription = label, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface) }
    }
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        StyledIcon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRow8(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    if (miuixStyle() || couiStyle()) {
        VendorChip(text, selected, subtle = true, onClick = onClick)
        return
    }
    val colors = MaterialTheme.colorScheme
    val accent = controlAccent()
    Box(
        Modifier.glassPlate(if (selected) accent.copy(alpha = .18f) else colors.onSurface.copy(alpha = .06f), shape = RoundedCornerShape(50), live = false)
            .border(1.dp, if (selected) accent.copy(alpha = .55f) else Color.Transparent, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, color = if (selected) accent else colors.onSurface, fontSize = 13.sp, maxLines = 1)
    }
}

/** 快捷控件：Toggle 画成开关胶囊，Choice 画成「名称 · 当前值」的轮换胶囊。 */
@Composable
private fun QuickControls(groups: List<FxSettingGroup>, keys: List<String>, tuning: FxTuning, onChange: (String, Any?) -> Unit) {
    val all = groups.flatMap { it.items }.associateBy { it.key }
    keys.mapNotNull { all[it] }.forEach { setting ->
        when (setting) {
            is FxSetting.Toggle -> {
                val on = tuning.bool(setting.key)
                Chip(setting.label, selected = on) { onChange(setting.key, !on) }
            }
            is FxSetting.Choice -> {
                val value = tuning.string(setting.key)
                val i = setting.options.indexOfFirst { it.first == value }.coerceAtLeast(0)
                Chip("${setting.label} · ${setting.labelOf(value)}", selected = value != setting.default) {
                    onChange(setting.key, setting.options[(i + 1) % setting.options.size].first)
                }
            }
            is FxSetting.Slider -> Unit
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, min: Float, max: Float, step: Float, format: (Float) -> String, onChange: (Float) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = colors.onSurface, modifier = Modifier.weight(1f))
        Text(format(value), color = colors.onSurfaceVariant, fontSize = 13.sp)
    }
    FxSlider(value, min, max, step, onChange)
}

@Composable
private fun FxSlider(value: Float, min: Float, max: Float, step: Float, onChange: (Float) -> Unit) {
    val steps = if (step > 0f) (((max - min) / step).roundToInt() - 1).coerceIn(0, 200) else 0
    OlbyineSlider(
        value = value.coerceIn(min, max),
        onValueChange = { v -> onChange(if (step > 0f) (min + ((v - min) / step).roundToInt() * step).coerceIn(min, max) else v) },
        valueRange = min..max,
        steps = steps,
        quiet = !iosLook(),
    )
}

@Composable
private fun StyleCard(
    style: FxStyle?,
    selected: Boolean,
    modifier: Modifier,
    preview: @Composable (live: Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.clip(softCorner(14.dp)).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.78f).clip(softCorner(14.dp))
                .border(if (selected) 2.dp else 1.dp, if (selected) controlAccent() else colors.onSurface.copy(alpha = .1f), softCorner(14.dp)),
        ) { preview(selected) }
        Row(Modifier.padding(top = 6.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(style?.glyph ?: FxGlyphs.PLAIN, if (selected) controlAccent() else colors.onSurfaceVariant, 14.dp)
            Spacer(Modifier.width(5.dp))
            Text(
                style?.label ?: "普通歌词",
                fontSize = 13.sp,
                color = if (selected) controlAccent() else colors.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
        }
    }
}
