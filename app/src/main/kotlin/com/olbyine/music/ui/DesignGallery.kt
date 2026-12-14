package com.olbyine.music.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.graphics.Brush as GBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olbyine.music.LockDesignerActivity
import com.olbyine.music.MainUiState
import com.olbyine.music.MainViewModel
import com.olbyine.music.data.LockScreenPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ------------------------------------------------------------ 应用设计

private fun applyDesign(context: android.content.Context, viewModel: MainViewModel, design: LockDesign) {
    when (design.purpose) {
        PURPOSE_PLAYER -> viewModel.setPlayerDesign(design.id)
        PURPOSE_THEME -> viewModel.setThemeDesign(design.id, design.accent)
        else -> {
            LockScreenPrefs.get(context).setCustomDesign(design.id)
            viewModel.setLockScreenStyle(LockStyle.CUSTOM.id)
        }
    }
}

private fun inUseId(context: android.content.Context, state: MainUiState, purpose: String): String? = when (purpose) {
    PURPOSE_PLAYER -> state.settings.playerDesignId.takeIf { it.isNotBlank() }
    PURPOSE_THEME -> state.settings.themeDesignId.takeIf { it.isNotBlank() }
    else -> LockScreenPrefs.get(context).customDesign.value.takeIf { LockStyle.of(state.settings.lockScreenStyle) == LockStyle.CUSTOM }
}

// ------------------------------------------------------------ 主题 / 播放页设计页

/** 自定义播放页、自定义主题共用的管理页：和锁屏设计一样的列表、新建、导入、编辑、导出。 */
@Composable
internal fun ColumnScope.CustomDesignPage(state: MainUiState, viewModel: MainViewModel, purpose: String, onWorkshop: () -> Unit) {
    val context = LocalContext.current
    val revision by LockDesignStore.revision.collectAsState()
    val designs by produceState(emptyList<LockDesign>(), revision, purpose) {
        value = withContext(Dispatchers.IO) { LockDesignStore.list(context, purpose) }
    }
    val model = rememberLockModel()
    val scope = rememberCoroutineScope()
    var pickTemplate by remember { mutableStateOf(false) }
    val label = purposeLabel(purpose)
    val current = inUseId(context, state, purpose)?.takeIf { id -> designs.any { it.id == id } }
    val importTemplate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val design = withContext(Dispatchers.IO) { LockDesignStore.import(context, uri, purpose) }
            Toast.makeText(context, if (design != null) "已导入“${design.name}”" else "不是有效的模板文件", Toast.LENGTH_SHORT).show()
        }
    }
    if (pickTemplate) {
        TemplatePicker(model, onDismiss = { pickTemplate = false }, purpose = purpose) { id ->
            pickTemplate = false
            LockDesignerActivity.open(context, template = id, purpose = purpose)
        }
    }

    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val shown = designs.firstOrNull { it.id == current }
        PhoneFrame(Modifier.width(150.dp)) {
            if (shown != null) DesignThumb(shown, model, static = false)
            else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                Text("默认", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text("正在使用", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(shown?.name ?: "默认$label", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                if (purpose == PURPOSE_THEME) "整个应用的背景和强调色都由设计决定，可放图片、渐变、光斑、二次元场景和随音乐律动的图层"
                else "整页播放界面由图层拼成：封面、歌词、进度、按钮、频谱、唱片、文字……每一层都能拖、能调、能加动画",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            GalleryPill(Icons.Rounded.Brush, "打开设计器") {
                LockDesignerActivity.open(context, current, template = if (current == null) LockDesignStore.templates(purpose).first().first else null, purpose = purpose)
            }
            if (current != null) {
                Spacer(Modifier.height(8.dp))
                GalleryPill(Icons.Rounded.Storefront, "恢复默认$label") {
                    if (purpose == PURPOSE_PLAYER) viewModel.setPlayerDesign("") else viewModel.setThemeDesign("", 0L)
                }
            }
        }
    }

    SettingsGroup("我的${label}设计") {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GalleryPill(Icons.Rounded.Add, "新建设计") { pickTemplate = true }
            GalleryPill(Icons.Rounded.FileOpen, "导入模板") { importTemplate.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }
            GalleryPill(Icons.Rounded.Storefront, "创意工坊", onWorkshop)
        }
        if (designs.isEmpty()) {
            Text(
                "还没有自己的${label}设计。设计器和锁屏设计器完全相同：图层、导入图片、文字和动态内容、混合模式、滤镜、动画、跟随音乐的效果，做好后可导出成 .${purposeExtension(purpose)} 文件分享。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
            )
        }
        designs.forEachIndexed { index, design ->
            if (index > 0) GroupDivider()
            DesignRow(
                design, model, inUse = current == design.id,
                onUse = { applyDesign(context, viewModel, design) },
                onEdit = { LockDesignerActivity.open(context, design.id, purpose = purpose) },
                onDelete = {
                    LockDesignStore.delete(context, design.id)
                    if (current == design.id) {
                        if (purpose == PURPOSE_PLAYER) viewModel.setPlayerDesign("") else viewModel.setThemeDesign("", 0L)
                    }
                },
            )
        }
    }
}

@Composable
private fun GalleryPill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary.copy(alpha = .14f)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

// ------------------------------------------------------------ 背景与播放页挂载

/** 主题设计当作全应用背景画出来，强调色跟着设计同步。 */
@Composable
internal fun ThemeDesignBackdrop(id: String, storedAccent: Long, viewModel: MainViewModel, scrim: Color, dark: Boolean) {
    val context = LocalContext.current
    val revision by LockDesignStore.revision.collectAsState()
    val design by produceState<LockDesign?>(null, id, revision) {
        value = withContext(Dispatchers.IO) { LockDesignStore.load(context, id) }
    }
    val shown = design ?: run {
        Box(Modifier.fillMaxSize().background(scrim))
        return
    }
    LaunchedEffect(shown.accent) { if (shown.accent != storedAccent) viewModel.setThemeDesign(id, shown.accent) }
    val model = rememberLockModel()
    Box(Modifier.fillMaxSize()) {
        androidx.compose.runtime.CompositionLocalProvider(LocalLockPreview provides true) {
            ScaledDesign(shown, model, interactive = false, ambient = true)
        }
        // 盖一层界面底色，列表文字在图上也清楚
        Box(Modifier.fillMaxSize().background(scrim.copy(alpha = if (dark) .34f else .26f)))
        Box(Modifier.fillMaxWidth().height(180.dp).background(GBrush.verticalGradient(listOf(scrim.copy(alpha = .45f), Color.Transparent))))
    }
}

/** 按 390×844 的设计画布等比铺满（裁掉多余部分），任何屏幕比例都不变形。 */
@Composable
internal fun ScaledDesign(design: LockDesign, model: LockModel, interactive: Boolean, ambient: Boolean = false) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        if (maxWidth > maxHeight * 1.15f) {
            if (ambient) StretchedDesign(design, model) else LandscapeDesign(design, model, interactive)
            return@BoxWithConstraints
        }
        val scale = maxOf(maxWidth / PreviewWidth, maxHeight / PreviewHeight)
        Box(
            Modifier.requiredSize(PreviewWidth, PreviewHeight).graphicsLayer { scaleX = scale; scaleY = scale },
        ) {
            LockDesignCanvas(design, model, Modifier.fillMaxSize(), interactive = interactive)
        }
    }
}


/** 播放页用了自定义设计时，整页换成设计画布；返回 false 表示没有可用设计，照常显示默认播放页。 */
@Composable
internal fun CustomPlayerPage(id: String, paused: Boolean = false): Boolean {
    val context = LocalContext.current
    val revision by LockDesignStore.revision.collectAsState()
    val design by produceState<LockDesign?>(null, id, revision) {
        value = withContext(Dispatchers.IO) { LockDesignStore.load(context, id) }
    }
    val shown = design ?: return false
    val model = rememberLockModel()
    // 滑到歌词页等看不见播放页时，画布的逐帧动画停在当前帧，回来时接着动
    androidx.compose.runtime.CompositionLocalProvider(LocalMotionPaused provides paused) {
        Box(Modifier.fillMaxSize().background(Color.Black)) { ScaledDesign(shown, model, interactive = true) }
    }
    return true
}

// ------------------------------------------------------------ 创意工坊

private class WorkshopItem(val id: String, val name: String, val purpose: String, val author: String, val likes: Int, val downloads: Int, val tags: List<String>)

private fun workshopItems(): List<WorkshopItem> {
    val out = ArrayList<WorkshopItem>()
    var seed = 7
    fun n(base: Int): Int { seed = (seed * 1103515245 + 12345) and 0x7fffffff; return base + seed % base }
    LockDesignStore.ThemeTemplates.forEach { (id, name) ->
        val anime = id in setOf("t_sakura", "t_starry", "t_summer", "t_dusk")
        val palette = !anime && id != "t_blank"
        out += WorkshopItem(id, name, PURPOSE_THEME, if (palette) "配色来自 ${name.substringBefore(' ')}" else "Olbyine 官方", n(800), n(3000),
            listOf("主题", if (anime) "二次元" else if (palette) "开源配色" else "简约"))
    }
    LockDesignStore.PlayerTemplates.forEach { (id, name) -> out += WorkshopItem(id, name, PURPOSE_PLAYER, "Olbyine 官方", n(600), n(2000), listOf("播放页", "二次元")) }
    LockDesignStore.Templates.forEach { (id, name) -> out += WorkshopItem(id, name, PURPOSE_LOCK, "Olbyine 官方", n(500), n(1800), listOf("锁屏")) }
    LockDesignStore.Templates.filter { it.first != "blank" }.forEach { (id, name) -> out += WorkshopItem(id, name, PURPOSE_PLAYER, "Olbyine 官方", n(300), n(900), listOf("播放页")) }
    return out
}

@Composable
internal fun ColumnScope.WorkshopPage(state: MainUiState, viewModel: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = rememberLockModel()
    val all = remember { workshopItems() }
    var tab by remember { mutableStateOf("all") }
    var sort by remember { mutableStateOf("hot") }
    var query by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<WorkshopItem?>(null) }
    val liked = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val importAny = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val design = withContext(Dispatchers.IO) { LockDesignStore.import(context, uri) }
            Toast.makeText(context, if (design != null) "已导入${purposeLabel(design.purpose)}“${design.name}”" else "不是有效的模板文件", Toast.LENGTH_SHORT).show()
        }
    }

    fun obtain(item: WorkshopItem, use: Boolean) {
        scope.launch {
            val design = withContext(Dispatchers.IO) {
                LockDesignStore.template(item.id, item.purpose).copy(name = item.name).also { LockDesignStore.save(context, it) }
            }
            if (use) applyDesign(context, viewModel, design)
            Toast.makeText(context, if (use) "已应用“${item.name}”" else "已加入我的${purposeLabel(item.purpose)}设计", Toast.LENGTH_SHORT).show()
        }
    }

    // 顶部横幅
    Box(
        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(GBrush.linearGradient(listOf(Color(0xFFEC7FA3), Color(0xFF7A72E6), Color(0xFF2E9FD8)))),
    ) {
        Column(Modifier.padding(18.dp)) {
            Text("创意工坊", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
            Text("发现、下载、分享主题 / 播放页 / 锁屏设计", color = Color.White.copy(alpha = .9f), fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .22f)).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFFD25A)))
                Spacer(Modifier.width(6.dp))
                Text("社区服务器即将接入 · 目前展示官方精选", color = Color.White, fontSize = 11.sp)
            }
        }
    }

    OutlinedTextField(
        value = query, onValueChange = { query = it }, singleLine = true,
        leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text("搜索作品、作者、标签") },
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("all" to "全部", PURPOSE_THEME to "主题", PURPOSE_PLAYER to "播放页", PURPOSE_LOCK to "锁屏").forEach { (id, label) ->
            WorkshopChip(label, tab == id) { tab = id }
        }
        Spacer(Modifier.width(8.dp))
        listOf("hot" to "最热", "new" to "最新", "down" to "下载最多").forEach { (id, label) ->
            WorkshopChip(label, sort == id, subtle = true) { sort = id }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GalleryPill(Icons.Rounded.FileOpen, "导入文件") { importAny.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }
        GalleryPill(Icons.Rounded.CloudUpload, "发布我的作品") {
            Toast.makeText(context, "发布功能会在社区服务器接入后开放；现在可以在设计器里导出文件分享", Toast.LENGTH_LONG).show()
        }
    }

    val shown = all.filter { (tab == "all" || it.purpose == tab) && (query.isBlank() || it.name.contains(query, true) || it.author.contains(query, true) || it.tags.any { t -> t.contains(query, true) }) }
        .let { list -> when (sort) { "down" -> list.sortedByDescending { it.downloads }; "new" -> list.reversed(); else -> list.sortedByDescending { it.likes } } }

    if (shown.isEmpty()) {
        Text("没有找到相关作品", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
    }
    // 两列卡片
    shown.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { item ->
                WorkshopCard(item, model, liked[item.id + item.purpose] == true, Modifier.weight(1f),
                    onLike = { liked[item.id + item.purpose] = liked[item.id + item.purpose] != true },
                    onOpen = { preview = item })
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(24.dp))

    preview?.let { item ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { preview = null }) {
            Column(Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface).padding(18.dp)) {
                val design = remember(item) { LockDesignStore.template(item.id, item.purpose) }
                PhoneFrame(Modifier.width(220.dp).align(Alignment.CenterHorizontally)) { DesignThumb(design, model) }
                Spacer(Modifier.height(12.dp))
                Text(item.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("${purposeLabel(item.purpose)} · ${item.author} · ${design.layers.size} 个图层", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconStat(Icons.Rounded.Favorite, "${item.likes}", MaterialTheme.colorScheme.onSurfaceVariant)
                    IconStat(Icons.Rounded.Download, "${item.downloads}", MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(item.tags.joinToString(" ") { "#$it" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { preview = null }) { Text("关闭") }
                    TextButton(onClick = { preview = null; obtain(item, use = false) }) { Text("下载到我的设计") }
                    TextButton(onClick = { preview = null; obtain(item, use = true) }) { Text("立即使用", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun WorkshopChip(label: String, selected: Boolean, subtle: Boolean = false, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) primary.copy(alpha = if (subtle) .16f else 1f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .6f))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = when { selected && !subtle -> MaterialTheme.colorScheme.onPrimary; selected -> primary; else -> MaterialTheme.colorScheme.onSurfaceVariant },
        )
    }
}

@Composable
private fun WorkshopCard(item: WorkshopItem, model: LockModel, liked: Boolean, modifier: Modifier, onLike: () -> Unit, onOpen: () -> Unit) {
    val design = remember(item) { LockDesignStore.template(item.id, item.purpose) }
    // 滚到屏幕里才画预览，屏幕外的卡片只是个占位
    var seen by remember { mutableStateOf(false) }
    Column(
        modifier.onGloballyPositioned { if (!seen && it.boundsInWindowNonEmpty()) seen = true }.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f), RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen).padding(8.dp),
    ) {
        Box {
            PhoneFrame(Modifier.fillMaxWidth()) {
                if (seen) DesignThumb(design, model)
                else Box(Modifier.fillMaxSize().background(Color(design.background)))
            }
            Box(
                Modifier.padding(6.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .5f)).padding(horizontal = 8.dp, vertical = 3.dp),
            ) { Text(purposeLabel(item.purpose), color = Color.White, fontSize = 10.sp) }
        }
        Text(item.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp, start = 2.dp))
        Row(Modifier.fillMaxWidth().padding(start = 2.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1)
            Icon(Icons.Rounded.Favorite, "点赞", tint = if (liked) Color(0xFFFF5A7A) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f),
                modifier = Modifier.size(16.dp).clickable(onClick = onLike))
            Text(" ${item.likes + if (liked) 1 else 0}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Rounded.Download, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f), modifier = Modifier.size(14.dp))
            Text(" ${item.downloads}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun androidx.compose.ui.layout.LayoutCoordinates.boundsInWindowNonEmpty(): Boolean {
    val b = boundsInWindow()
    return b.width > 0f && b.height > 0f
}


// ------------------------------------------------------------ 横屏自适应排版

/** 横屏画布的逻辑高度（设计单位）。竖屏设计里封面 270、歌词按钮一组约 350，放进这个高度刚好。 */
private const val LandscapeUnitsH = 430f

private val DecorKinds = setOf(LayerKind.RECT, LayerKind.ELLIPSE, LayerKind.GLOW, LayerKind.POLY, LayerKind.LINE)

private fun isBackdropLayer(layer: DesignLayer): Boolean =
    layer.kind == LayerKind.ANIME || layer.kind == LayerKind.BACKDROP ||
        (layer.f("w") >= CanvasW * .9f && layer.f("h") >= CanvasH * .8f)

/** 横贯整个画面宽度的装饰条带（比如底部压暗的渐变、大片光斑），横屏时拉满宽度、按比例保持上下位置。 */
private fun isBandLayer(layer: DesignLayer): Boolean =
    !isBackdropLayer(layer) && (layer.f("w") >= CanvasW * .9f && layer.kind in DecorKinds || layer.kind == LayerKind.GLOW)

/** 主题背景横屏：整张设计按横屏比例重新铺开（色块、光斑、场景按位置等比例摊开），没有“主体”可言，不分栏。 */
@Composable
private fun StretchedDesign(design: LockDesign, model: LockModel) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val unitsW = LandscapeUnitsH * wPx / hPx
        val rx = unitsW / CanvasW
        val ry = LandscapeUnitsH / CanvasH
        val layers = remember(design.layers, unitsW) {
            design.layers.map { layer ->
                layer.with("x" to layer.f("x") * rx, "y" to layer.f("y") * ry, "w" to layer.f("w") * rx, "h" to layer.f("h") * ry)
            }
        }
        LockDesignCanvas(design.copy(layers = layers), model, Modifier.fillMaxSize(), interactive = false, canvasW = unitsW, canvasH = LandscapeUnitsH)
    }
}

private class LayerGroup(val layers: List<DesignLayer>) {
    val left = layers.minOf { it.f("x") - it.f("w") / 2 }
    val right = layers.maxOf { it.f("x") + it.f("w") / 2 }
    val top = layers.minOf { it.f("y") - it.f("h") / 2 }
    val bottom = layers.maxOf { it.f("y") + it.f("h") / 2 }
}

/**
 * 竖屏设计在横屏下的排版：背景铺满整个屏幕（场景按横屏尺寸重画，不是把竖图放大裁切），
 * 封面 / 唱片这类主视觉放左半边，歌名、歌词、进度和按钮放右半边，各自按可用空间等比缩放。
 * 每个图层本身怎么画、怎么动都不变，动效全部保留。
 */
@Composable
private fun LandscapeDesign(design: LockDesign, model: LockModel, interactive: Boolean) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val unitsW = LandscapeUnitsH * wPx / hPx
        val visible = design.layers.filter { it.visible }
        val backgroundLayers = remember(visible, unitsW) {
            visible.filter { isBackdropLayer(it) || isBandLayer(it) }.map { layer ->
                if (isBackdropLayer(layer)) {
                    layer.with("x" to unitsW / 2, "y" to LandscapeUnitsH / 2, "w" to unitsW, "h" to LandscapeUnitsH)
                } else if (layer.kind == LayerKind.GLOW) {
                    layer.with(
                        "x" to layer.f("x") / CanvasW * unitsW, "y" to layer.f("y") / CanvasH * LandscapeUnitsH,
                        "w" to layer.f("w") * unitsW / CanvasW, "h" to layer.f("h") * LandscapeUnitsH / CanvasH,
                    )
                } else if (layer.f("y") > CanvasH / 2) {
                    // 竖屏底部压暗是给下半屏的歌名、歌词垫底的；横屏这些文字在右半边，压暗改成从中间往右渐深
                    layer.with(
                        "x" to unitsW * .69f, "w" to unitsW * .62f,
                        "y" to LandscapeUnitsH / 2, "h" to LandscapeUnitsH, "gradAngle" to 0f,
                    )
                } else {
                    layer.with(
                        "x" to unitsW / 2, "w" to unitsW,
                        "y" to layer.f("y") / CanvasH * LandscapeUnitsH, "h" to layer.f("h") * LandscapeUnitsH / CanvasH,
                    )
                }
            }
        }
        val groups = remember(visible) {
            val content = visible.filterNot { isBackdropLayer(it) || isBandLayer(it) }
            if (content.isEmpty()) return@remember emptyList()
            val heroKinds = setOf(LayerKind.COVER, LayerKind.VINYL, LayerKind.IMAGE, LayerKind.SPECTRUM, LayerKind.CLOCK)
            val hero = content.filter { it.kind in heroKinds }.maxByOrNull { it.f("w") * it.f("h") }
            if (hero == null) return@remember listOf(LayerGroup(content))
            val split = hero.f("y") + hero.f("h") / 2
            val (first, second) = content.partition { it.f("y") <= split }
            listOf(first, second).filter { it.isNotEmpty() }.map { LayerGroup(it) }
        }
        // 背景：按横屏尺寸重新排的全屏画布
        LockDesignCanvas(
            design.copy(layers = backgroundLayers),
            model, Modifier.fillMaxSize(), interactive = interactive,
            canvasW = unitsW, canvasH = LandscapeUnitsH,
        )
        if (groups.isEmpty()) return@BoxWithConstraints
        val safe = androidx.compose.foundation.layout.WindowInsets.safeDrawing
        val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
        val insetL = safe.getLeft(density, layoutDirection).toFloat()
        val insetR = safe.getRight(density, layoutDirection).toFloat()
        val pad = with(density) { 20.dp.toPx() }
        // 右上角有歌词 / 队列 / 菜单图标，右栏顶部让开
        val iconBar = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(density) + with(density) { 64.dp.toPx() }
        val unitPx = with(density) { PreviewWidth.toPx() } / CanvasW
        val left = insetL + pad
        val right = wPx - insetR - pad
        val mid = (left + right) / 2
        groups.forEachIndexed { index, group ->
            val single = groups.size == 1
            val regionL = if (single || index == 0) left else mid + pad / 2
            val regionR = if (single || index == 1) right else mid - pad / 2
            val regionT = if (single || index == 1) iconBar else pad
            val regionB = hPx - pad
            val bw = (group.right - group.left).coerceAtLeast(1f) * unitPx
            val bh = (group.bottom - group.top).coerceAtLeast(1f) * unitPx
            val g = minOf((regionR - regionL) / bw, (regionB - regionT) / bh)
            val tx = (regionL + regionR) / 2 - (group.left + group.right) / 2 * unitPx * g
            val ty = (regionT + regionB) / 2 - (group.top + group.bottom) / 2 * unitPx * g
            val part = remember(design, group) { design.copy(background = 0L, layers = group.layers) }
            Box(
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .requiredSize(PreviewWidth, PreviewHeight)
                    .graphicsLayer {
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                        scaleX = g
                        scaleY = g
                        translationX = tx
                        translationY = ty
                    },
            ) {
                LockDesignCanvas(part, model, Modifier.fillMaxSize(), interactive = interactive)
            }
        }
    }
}
