package com.olbyine.music.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.olbyine.music.ui.headphone.Cutout
import com.olbyine.music.ui.headphone.Headphone3DView
import com.olbyine.music.ui.headphone.HeadphoneCatalog
import com.olbyine.music.ui.headphone.HeadphoneShape
import com.olbyine.music.ui.headphone.ImageHit
import com.olbyine.music.ui.headphone.ImageSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val PREF_MODEL = "headphone_model"
private const val PREF_SHAPE = "headphone_shape"
private const val CUTOUT_FILE = "headphone_cutout.png"

private fun prefs(context: Context) = context.getSharedPreferences("native_settings", Context.MODE_PRIVATE)

/**
 * “我的耳机”：
 * - 自动识别：蓝牙 / USB 耳机直接读系统里的设备名；有线耳机读不到，手动填；
 * - 型号联想：GitHub 开源项目 AutoEq 的 8000+ 款耳机标准名称；
 * - 自动搜图：后台浏览器搜必应图片，透明背景的产品图优先，自动选第一张，下面一排可以换；
 * - 自动抠图 + 轮廓膨胀建模，OpenGL 实时渲染，可 360° 拖动转动。
 */
@Composable
internal fun HeadphoneCard(dacName: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var model by remember { mutableStateOf(prefs(context).getString(PREF_MODEL, null).orEmpty()) }
    var cutoutVersion by remember { mutableIntStateOf(0) }
    var hits by remember { mutableStateOf<List<ImageHit>>(emptyList()) }
    var chosen by remember { mutableIntStateOf(-1) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var showSuggestions by remember { mutableStateOf(false) }
    var catalogReady by remember { mutableStateOf(HeadphoneCatalog.loaded()) }
    val detected = remember { HeadphoneCatalog.detectConnected(context) }
    // 模型外形：auto 时按型号自动判断（AutoEq 里的入耳 / 头戴 / 平头 + 关键词）
    var shapePref by remember { mutableStateOf(prefs(context).getString(PREF_SHAPE, "auto") ?: "auto") }
    val guessed = remember(model, catalogReady) { HeadphoneCatalog.guessShape(model) }
    val shape = HeadphoneShape.entries.firstOrNull { it.name == shapePref } ?: guessed
    // TANCHJIM BUNNY 有现成的实拍级建模：填的型号是 BUNNY（没填时看检测到的设备 / 小尾巴名字）就直接用它
    val bunny = remember(model, dacName, detected) {
        if (model.isNotBlank()) model.contains("bunny", ignoreCase = true)
        else (detected + listOfNotNull(dacName)).any { it.contains("bunny", ignoreCase = true) }
    }

    LaunchedEffect(Unit) {
        catalogReady = HeadphoneCatalog.load(context).isNotEmpty()
    }

    val cutout by produceState<Bitmap?>(null, cutoutVersion) {
        value = withContext(Dispatchers.IO) {
            File(context.filesDir, CUTOUT_FILE).takeIf { it.exists() }?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
        }
    }

    fun save(bitmap: Bitmap) {
        File(context.filesDir, CUTOUT_FILE).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 下载第 index 张（原图打不开就用缩略图），抠图，保存，换上立体模型。 */
    fun apply(index: Int) {
        val hit = hits.getOrNull(index) ?: return
        chosen = index
        job?.cancel()
        job = scope.launch {
            busy = true
            status = "正在下载并抠图…"
            val raw = ImageSearch.fetch(hit.full, 1200) ?: ImageSearch.fetch(hit.thumb, 1200)
            if (raw == null) {
                status = "这张图打不开，换一张试试"
                busy = false
                return@launch
            }
            withContext(Dispatchers.Default) { save(Cutout.process(raw)) }
            cutoutVersion++
            status = null
            busy = false
        }
    }

    fun search(query: String) {
        val name = query.trim()
        if (name.isBlank()) return
        focus.clearFocus()
        showSuggestions = false
        job?.cancel()
        job = scope.launch {
            busy = true
            hits = emptyList()
            chosen = -1
            val canonical = HeadphoneCatalog.canonical(name)
            status = "正在搜索「$canonical」的产品图…"
            val found = ImageSearch.search(context, "$canonical 耳机")
            hits = found
            busy = false
            if (found.isEmpty()) {
                status = "没有搜到图片，检查一下网络或换个型号写法"
            } else {
                status = null
                apply(0)
            }
        }
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        job?.cancel()
        job = scope.launch {
            busy = true
            status = "正在抠图…"
            val raw = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                    ?.let { ImageSearch.decode(it, 1200) }
            }
            if (raw != null) {
                withContext(Dispatchers.Default) { save(Cutout.process(raw)) }
                cutoutVersion++
                chosen = -1
            }
            status = null
            busy = false
        }
    }

    SettingsGroup("我的耳机") {
        // ---------- 立体模型
        Box(
            Modifier.fillMaxWidth().padding(14.dp).height(280.dp).clip(RoundedCornerShape(OlbyineTokens.Corner.card))
                .background(
                    Brush.radialGradient(
                        listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainerLow),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            val shown = cutout
            if (bunny) {
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).size(width = 220.dp, height = 22.dp)
                        .background(Brush.radialGradient(listOf(Color.Black.copy(alpha = .26f), Color.Transparent)), RoundedCornerShape(50)),
                )
                AndroidView(
                    factory = { com.olbyine.music.ui.headphone.BunnyModelView(it) },
                    onRelease = { it.release() },
                    modifier = Modifier.fillMaxSize(),
                )
                Text(
                    "TANCHJIM BUNNY DSP",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .8f),
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                )
            } else if (shown != null) {
                // 地面投影
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp).size(width = 170.dp, height = 20.dp)
                        .background(Brush.radialGradient(listOf(Color.Black.copy(alpha = .28f), Color.Transparent)), RoundedCornerShape(50)),
                )
                AndroidView(
                    factory = { Headphone3DView(it) },
                    update = { it.setModel(shown, shape) },
                    onRelease = { it.release() },
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (!busy) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(Icons.Rounded.Headphones, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("填写型号后点“自动找图”，会自动搜图、抠图，按耳机类型生成可转动的立体模型，并把产品图贴上去",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (busy && !bunny) {
                CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
            }
            if (!bunny) status?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp))
            }
        }

        // ---------- 模型外形
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        ) {
            item(key = "auto") {
                PickerChip("自动 · ${guessed.label}", shapePref == "auto") {
                    shapePref = "auto"
                    prefs(context).edit().putString(PREF_SHAPE, "auto").apply()
                }
            }
            itemsIndexed(HeadphoneShape.entries, key = { _, it -> it.name }) { _, entry ->
                PickerChip(entry.label, shapePref == entry.name) {
                    shapePref = entry.name
                    prefs(context).edit().putString(PREF_SHAPE, entry.name).apply()
                }
            }
        }

        // ---------- 候选图
        if (hits.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            ) {
                itemsIndexed(hits, key = { _, hit -> hit.full }) { index, hit ->
                    Thumb(hit, selected = index == chosen) { apply(index) }
                }
            }
        }

        // ---------- 自动识别到的设备
        val chips = (detected + listOfNotNull(dacName)).distinct()
        if (chips.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            ) {
                itemsIndexed(chips) { _, name ->
                    SuggestChip(
                        if (name == dacName && name !in detected) "小尾巴：$name" else "检测到：$name",
                        if (name in detected) Icons.Rounded.Bluetooth else Icons.Rounded.Headphones,
                    ) {
                        model = name
                        prefs(context).edit().putString(PREF_MODEL, name).apply()
                        search(name)
                    }
                }
            }
        }

        // ---------- 型号输入 + 联想
        OutlinedTextField(
            value = model,
            onValueChange = {
                model = it
                showSuggestions = true
                prefs(context).edit().putString(PREF_MODEL, it.trim()).apply()
            },
            singleLine = true,
            label = { Text("耳机型号") },
            placeholder = { Text("例如：bunny、aria、hd600") },
            leadingIcon = { Icon(Icons.Rounded.Headphones, null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search(model) }),
            shape = RoundedCornerShape(OlbyineTokens.Corner.control),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        )
        val suggestions = remember(model, catalogReady) { if (catalogReady) HeadphoneCatalog.suggest(model) else emptyList() }
        if (showSuggestions && suggestions.isNotEmpty() && suggestions.first() != model) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                suggestions.forEach { name ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                            model = name
                            prefs(context).edit().putString(PREF_MODEL, name).apply()
                            search(name)
                        }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Search, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("自动找图", { search(model) },
                icon = Icons.Rounded.AutoAwesome, style = PillStyle.TONAL, height = 36.dp, enabled = model.isNotBlank() && !busy)
            PillButton(if (cutout == null) "从相册选图" else "换成相册里的", { pickPhoto.launch("image/*") },
                icon = Icons.Rounded.Image, style = PillStyle.TONAL, height = 36.dp)
        }
        Text(
            "型号库来自 GitHub 开源项目 AutoEq（8000+ 款耳机）。有线耳机走模拟信号，USB 读不到型号，需要手动填写；蓝牙 / USB 耳机会自动识别。立体模型按耳机类型（包耳 / 压耳头戴、入耳、平头、真无线）生成，颜色取自产品图，耳罩或腔体面板贴上产品图；透明背景的官方渲染图效果最好，拖动可 360° 转动。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        )
    }
}

@Composable
private fun SuggestChip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1)
    }
}

@Composable
private fun Thumb(hit: ImageHit, selected: Boolean, onClick: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, hit.thumb) {
        value = ImageSearch.fetch(hit.thumb, 220)?.asImageBitmap()
    }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.size(72.dp).clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        image?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            ?: CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
}
