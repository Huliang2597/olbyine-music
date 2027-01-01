package com.olbyine.music.ui

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddReaction
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.animation.togetherWith
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * 网易云官方小表情：文字里写成 [大笑]，网易云各端都会渲染成表情。
 * 这里用系统 emoji 字形来画（网页版那套图只有二十几像素，放大会糊），发出去的仍是 [名字]。
 */
internal object NeteaseEmoji {
    val glyphs: Map<String, String> = linkedMapOf(
        "大笑" to "😃", "可爱" to "😊", "憨笑" to "😄", "色" to "😍", "亲亲" to "😙", "惊恐" to "😱", "流泪" to "😢", "亲" to "😚",
        "呆" to "😳", "哀伤" to "😔", "呲牙" to "😁", "吐舌" to "😝", "撇嘴" to "😒", "怒" to "😠", "奸笑" to "😏", "汗" to "😓",
        "痛苦" to "😣", "惶恐" to "😰", "生病" to "🤒", "口罩" to "😷", "大哭" to "😭", "晕" to "😵", "发怒" to "👿", "开心" to "😆",
        "鬼脸" to "😜", "皱眉" to "😞", "流感" to "🤧", "爱心" to "❤️", "心碎" to "💔", "钟情" to "💘", "星星" to "⭐", "生气" to "💢",
        "便便" to "💩", "强" to "👍", "弱" to "👎", "拜" to "🙏", "牵手" to "👫", "跳舞" to "💃", "禁止" to "🙅", "这边" to "💁",
        "爱意" to "💕", "示爱" to "🫶", "嘴唇" to "💋", "狗" to "🐶", "猫" to "🐱", "猪" to "🐷", "兔子" to "🐰", "小鸡" to "🐤",
        "公鸡" to "🐔", "幽灵" to "👻", "圣诞" to "🎅", "外星" to "👽", "钻石" to "💎", "礼物" to "🎁", "男孩" to "👦", "女孩" to "👧",
        "蛋糕" to "🎂", "18" to "🔞", "圈" to "⭕", "叉" to "❌",
    )

    val pattern = Regex("\\[([^\\[\\]]{1,4})]")

    fun contains(text: String) = text.indexOf('[') >= 0 && pattern.findAll(text).any { it.groupValues[1] in glyphs }

    /** 把 [名字] 换成对应的 emoji 字形，只用于显示。 */
    fun render(text: String): String =
        if (text.indexOf('[') < 0) text else pattern.replace(text) { match -> glyphs[match.groupValues[1]] ?: match.value }

    /** 常用 emoji（系统字体里画得出来的才留下）。 */
    val unicode: List<String> by lazy {
        val ranges = listOf(
            0x1F600..0x1F64F, 0x1F910..0x1F92F, 0x1F970..0x1F97A, 0x1F97C..0x1F97F, 0x1F9D0..0x1F9D6,
            0x1F440..0x1F450, 0x1F466..0x1F469, 0x1F47B..0x1F480, 0x1F48B..0x1F49F, 0x1F525..0x1F526, 0x1F4A2..0x1F4AF,
            0x1F431..0x1F43E, 0x1F400..0x1F42F, 0x1F98A..0x1F99F, 0x1F338..0x1F344, 0x1F345..0x1F37F, 0x1F950..0x1F96B,
            0x1F380..0x1F393, 0x1F3A4..0x1F3BC, 0x1F30D..0x1F320, 0x1F680..0x1F6A4,
        )
        val extras = listOf("❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "✨", "⭐", "🌟", "☀️", "🌙", "☁️", "⚡", "❄️", "☕", "✌️", "☝️", "✋", "👌", "🫶", "🫠", "🥹", "🫡", "🫣", "🥲")
        val paint = android.graphics.Paint()
        (extras + ranges.flatMap { range -> range.map { String(Character.toChars(it)) } }).distinct().filter { paint.hasGlyph(it) }
    }
}

/** 文字里的 [表情] 显示成 emoji。 */
@Composable
internal fun EmojiText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val shown = remember(text) { NeteaseEmoji.render(text) }
    Text(shown, modifier, color = color, style = style, maxLines = maxLines, overflow = overflow)
}

private enum class EmojiTab(val label: String) { OFFICIAL("网易云"), UNICODE("Emoji"), STICKER("表情包") }

/**
 * 表情面板：网易云官方表情（插入 [名字]）、全部常用 emoji（直接插入字符）、
 * 收藏的表情包（onSticker 不为空时才有，选中后作为图片使用）。
 */
@Composable
internal fun EmojiPanel(onPick: (String) -> Unit, modifier: Modifier = Modifier, onSticker: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(EmojiTab.OFFICIAL) }
    val tabs = if (onSticker != null) EmojiTab.entries else listOf(EmojiTab.OFFICIAL, EmojiTab.UNICODE)
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { item ->
                val selected = item == tab
                val fill by androidx.compose.animation.animateColorAsState(
                    if (selected) controlAccent().copy(alpha = .14f) else Color.Transparent, label = "emojiTabFill",
                )
                val ink by androidx.compose.animation.animateColorAsState(
                    if (selected) controlAccent() else MaterialTheme.colorScheme.onSurfaceVariant, label = "emojiTabInk",
                )
                if (vendorSettings()) VendorChip(item.label, selected, subtle = true) { tab = item }
                else Text(
                    item.label,
                    Modifier.glassPlate(fill, shape = RoundedCornerShape(50), live = false).clickable { tab = item }.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = ink,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        androidx.compose.animation.AnimatedContent(
            tab,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                (androidx.compose.animation.slideInHorizontally { if (forward) it / 4 else -it / 4 } + androidx.compose.animation.fadeIn()) togetherWith
                    (androidx.compose.animation.slideOutHorizontally { if (forward) -it / 4 else it / 4 } + androidx.compose.animation.fadeOut())
            },
            label = "emojiTab",
        ) { current ->
            when (current) {
                EmojiTab.OFFICIAL -> LazyVerticalGrid(
                    overscrollEffect = pageOverscroll(),
                    columns = GridCells.Adaptive(46.dp),
                    modifier = Modifier.fillMaxWidth().height(216.dp),
                ) {
                    items(NeteaseEmoji.glyphs.entries.toList(), key = { it.key }) { (name, glyph) ->
                        androidx.compose.foundation.layout.Column(
                            Modifier.clip(RoundedCornerShape(10.dp)).clickable { onPick("[$name]") }.padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(glyph, fontSize = 26.sp)
                            Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
                EmojiTab.UNICODE -> LazyVerticalGrid(
                    overscrollEffect = pageOverscroll(),
                    columns = GridCells.Adaptive(42.dp),
                    modifier = Modifier.fillMaxWidth().height(216.dp),
                ) {
                    items(NeteaseEmoji.unicode, key = { it }) { glyph ->
                        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable { onPick(glyph) }, contentAlignment = Alignment.Center) {
                            Text(glyph, fontSize = 26.sp)
                        }
                    }
                }
                EmojiTab.STICKER -> StickerGrid(context, onSticker ?: {})
            }
        }
    }
}

/** 收藏的表情包：存 https:// 或本地 file:// 地址。 */
internal object StickerStore {
    private const val PREFS = "netease_stickers"
    val revision = androidx.compose.runtime.mutableIntStateOf(0)

    fun all(context: Context): List<String> = runCatching {
        val array = org.json.JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("items", "[]"))
        (0 until array.length()).map { array.getString(it) }
    }.getOrDefault(emptyList())

    private fun save(context: Context, items: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("items", org.json.JSONArray(items.take(300)).toString()).apply()
        revision.intValue++
    }

    fun add(context: Context, uri: String): Boolean {
        val items = all(context)
        if (uri in items) return false
        save(context, listOf(uri) + items)
        return true
    }

    fun remove(context: Context, uri: String) {
        save(context, all(context) - uri)
        if (uri.startsWith("file://")) runCatching { java.io.File(android.net.Uri.parse(uri).path!!).delete() }
    }

    /** 从相册导入：复制到应用目录，原图被删也不影响。 */
    suspend fun import(context: Context, source: android.net.Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val dir = java.io.File(context.filesDir, "stickers").apply { mkdirs() }
            val file = java.io.File(dir, "s${System.currentTimeMillis()}")
            context.contentResolver.openInputStream(source)?.use { input -> file.outputStream().use { input.copyTo(it) } } ?: return@runCatching false
            withContext(Dispatchers.Main) { add(context, android.net.Uri.fromFile(file).toString()) }
        }.getOrDefault(false)
    }
}

/** 表情包缩略图：网络的走缓存，本地的直接解码，动图会动。 */
@Composable
internal fun StickerImage(uri: String, modifier: Modifier) {
    if (uri.startsWith("http")) {
        RemotePicture(uri, modifier, fit = true, maxEdge = 360)
        return
    }
    val context = LocalContext.current
    val drawable by produceState<android.graphics.drawable.Drawable?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(context.contentResolver, android.net.Uri.parse(uri))) { decoder, info, _ ->
                    val scale = (360f / maxOf(info.size.width, info.size.height).coerceAtLeast(1)).coerceAtMost(1f)
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
            }.getOrNull()
        }
    }
    Box(modifier) {
        drawable?.let { shown ->
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { android.widget.ImageView(it).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER } },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    if (view.drawable !== shown) {
                        view.setImageDrawable(shown)
                        (shown as? android.graphics.drawable.AnimatedImageDrawable)?.start()
                    }
                },
            )
        }
    }
}

@Composable
private fun StickerGrid(context: Context, onSticker: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val revision = StickerStore.revision.intValue
    val items = remember(revision) { StickerStore.all(context) }
    var editing by remember { mutableStateOf(false) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(20),
    ) { uris -> scope.launch { uris.forEach { StickerStore.import(context, it) } } }
    LazyVerticalGrid(overscrollEffect = pageOverscroll(), columns = GridCells.Adaptive(76.dp), modifier = Modifier.fillMaxWidth().height(216.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "add") {
            Box(
                Modifier.aspectRatio(1f).glassPlate(MaterialTheme.colorScheme.onSurface.copy(alpha = .06f), shape = RoundedCornerShape(12.dp), live = false)
                    .clickable { picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    StyledIcon(Icons.Rounded.Add, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("导入", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (items.isNotEmpty()) item(key = "edit") {
            Box(
                Modifier.aspectRatio(1f).glassPlate(MaterialTheme.colorScheme.onSurface.copy(alpha = .06f), shape = RoundedCornerShape(12.dp), live = false).clickable { editing = !editing },
                contentAlignment = Alignment.Center,
            ) { Text(if (editing) "完成" else "整理", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
        }
        items(items, key = { it }) { uri ->
            Box(Modifier.animateItem().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).clickable { if (editing) StickerStore.remove(context, uri) else onSticker(uri) }) {
                StickerImage(uri, Modifier.fillMaxSize().padding(4.dp))
                androidx.compose.animation.AnimatedVisibility(editing, Modifier.align(Alignment.TopEnd), enter = androidx.compose.animation.scaleIn() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.scaleOut() + androidx.compose.animation.fadeOut()) {
                    Box(Modifier.padding(3.dp).size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)), contentAlignment = Alignment.Center) {
                        StyledIcon(Icons.Rounded.Close, "移除", Modifier.size(13.dp), tint = Color.White)
                    }
                }
            }
        }
    }
    if (items.isEmpty()) Text(
        "还没有表情包：在私信或动态里长按图片 →「添加到表情包」，或点「导入」从相册选",
        Modifier.padding(top = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 远程图片（含 GIF / 动图表情），fit=true 时完整显示。 */
@Composable
internal fun RemotePicture(url: String?, modifier: Modifier, fit: Boolean = false, maxEdge: Int = 1440, onLoaded: (Boolean) -> Unit = {}) {
    val drawable by produceState<android.graphics.drawable.Drawable?>(null, url, maxEdge) {
        val target = url ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = remoteArtworkFile(target) ?: return@runCatching null
                android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(file)) { decoder, info, _ ->
                    val longest = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
                    val scale = (maxEdge.toFloat() / longest).coerceAtMost(1f)
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
            }.getOrNull()
        }
        onLoaded(value != null)
    }
    val fade = remember(url) { Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(drawable) { if (drawable != null) fade.animateTo(1f, tween(180)) }
    Box(modifier) {
        val shown = drawable
        if (shown != null) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { context ->
                    android.widget.ImageView(context).apply {
                        scaleType = if (fit) android.widget.ImageView.ScaleType.FIT_CENTER else android.widget.ImageView.ScaleType.CENTER_CROP
                    }
                },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value },
                update = { view ->
                    if (view.drawable !== shown) {
                        view.setImageDrawable(shown)
                        (shown as? android.graphics.drawable.AnimatedImageDrawable)?.start()
                    }
                },
            )
        }
    }
}

/** 保存网络图片到 图片/Olbyine，按文件头判断格式。 */
internal suspend fun saveRemoteImage(context: Context, url: String): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val file = remoteArtworkFile(url) ?: return@runCatching false
        val head = file.inputStream().use { input -> ByteArray(12).also { input.read(it) } }
        val (mime, ext) = when {
            head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() -> "image/png" to "png"
            head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte() -> "image/gif" to "gif"
            head[0] == 'R'.code.toByte() && head[8] == 'W'.code.toByte() -> "image/webp" to "webp"
            else -> "image/jpeg" to "jpg"
        }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "olbyine-netease-${System.currentTimeMillis()}.$ext")
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Olbyine")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val target = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        resolver.openOutputStream(target)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: return@runCatching false
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(target, values, null, null)
        true
    }.getOrDefault(false)
}

/**
 * 全屏看图：左右滑切换，双指 / 双击放大，下拉关闭，右上角保存。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ImageViewer(urls: List<String>, start: Int, onDismiss: () -> Unit) {
    if (urls.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appear = remember { Animatable(0f) }
    val drag = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                appear.animateTo(0f, tween(200))
                onDismiss()
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = .86f, stiffness = 420f)) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        KeepWindowSmooth()
        MarkFrameScene("图片查看")
        BackHandler(onBack = close)
        val pager = rememberPagerState(initialPage = start.coerceIn(0, urls.lastIndex)) { urls.size }
        val heightPx = with(LocalDensity.current) { 640.dp.toPx() }
        val dragFade = 1f - (abs(drag.value) / heightPx).coerceIn(0f, .7f)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) }.background(Color.Black.copy(alpha = dragFade))) {
            HorizontalPager(
                pager,
                Modifier.fillMaxSize(),
                userScrollEnabled = !zoomed,
                beyondViewportPageCount = 1,
                key = { "$it:${urls[it]}" },
            ) { page ->
                ZoomableImage(
                    url = urls[page],
                    active = page == pager.currentPage,
                    appear = appear.value,
                    dragY = drag.value,
                    onZoomed = { if (page == pager.currentPage) zoomed = it },
                    onTap = { chrome = !chrome },
                    onDrag = { dy -> scope.launch { drag.snapTo(drag.value + dy) } },
                    onDragEnd = {
                        if (abs(drag.value) > heightPx * .18f) close()
                        else scope.launch { drag.animateTo(0f, spring(dampingRatio = .8f, stiffness = Spring.StiffnessMediumLow)) }
                    },
                )
            }
            val chromeAlpha by androidx.compose.animation.core.animateFloatAsState(if (chrome && !closing) dragFade else 0f, tween(180), label = "viewerChrome")
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).graphicsLayer { alpha = chromeAlpha },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ViewerButton(Icons.Rounded.Close, "关闭", close)
                Spacer(Modifier.weight(1f))
                if (urls.size > 1) {
                    Text("${pager.currentPage + 1} / ${urls.size}", color = Color.White, style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.weight(1f))
                ViewerButton(Icons.Rounded.AddReaction, "添加到表情包", {
                    val added = StickerStore.add(context, urls[pager.currentPage])
                    notice(context, if (added) "已添加到表情包" else "表情包里已经有了")
                })
                Spacer(Modifier.width(8.dp))
                ViewerButton(Icons.Rounded.Download, "保存图片", {
                    val url = urls[pager.currentPage]
                    scope.launch {
                        val ok = saveRemoteImage(context, url)
                        notice(context, if (ok) "已保存到 图片/Olbyine" else "保存失败")
                    }
                })
            }
            if (urls.size > 1 && LocalGlasmio.current) {
                GlasmioPageDots(pager, urls.size, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().graphicsLayer { alpha = chromeAlpha })
            } else if (urls.size > 1) {
                Row(
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp).graphicsLayer { alpha = chromeAlpha },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    repeat(urls.size) { index ->
                        val selected = index == pager.currentPage
                        val width by androidx.compose.animation.core.animateDpAsState(if (selected) 16.dp else 6.dp, spring(dampingRatio = .7f, stiffness = 500f), label = "viewerDot")
                        Box(Modifier.size(width, 6.dp).clip(CircleShape).background(Color.White.copy(alpha = if (selected) .95f else .4f)))
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { StyledIcon(icon, desc, Modifier.size(20.dp), tint = Color.White) }
}

@Composable
private fun ZoomableImage(
    url: String,
    active: Boolean,
    appear: Float,
    dragY: Float,
    onZoomed: (Boolean) -> Unit,
    onTap: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val pan = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var loaded by remember { mutableStateOf<Boolean?>(null) }
    var size by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    androidx.compose.runtime.LaunchedEffect(active) {
        if (!active && scale.value != 1f) {
            launch { scale.animateTo(1f) }
            pan.animateTo(Offset.Zero)
        }
    }
    fun clamp(offset: Offset, s: Float): Offset {
        val maxX = (size.width * (s - 1f) / 2f).coerceAtLeast(0f)
        val maxY = (size.height * (s - 1f) / 2f).coerceAtLeast(0f)
        return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .pointerInput(url) {
                size = androidx.compose.ui.geometry.Size(this.size.width.toFloat(), this.size.height.toFloat())
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { at ->
                        scope.launch {
                            if (scale.value > 1.05f) {
                                launch { pan.animateTo(Offset.Zero, spring(dampingRatio = .85f, stiffness = 380f)) }
                                scale.animateTo(1f, spring(dampingRatio = .85f, stiffness = 380f))
                                onZoomed(false)
                            } else {
                                val target = 2.6f
                                val center = Offset(this@pointerInput.size.width / 2f, this@pointerInput.size.height / 2f)
                                onZoomed(true)
                                launch { pan.animateTo(clamp((center - at) * (target - 1f), target), spring(dampingRatio = .85f, stiffness = 380f)) }
                                scale.animateTo(target, spring(dampingRatio = .85f, stiffness = 380f))
                            }
                        }
                    },
                )
            }
            .pointerInput(url) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var vertical = false
                    var total = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        val pointers = event.changes.count { it.pressed }
                        if (pointers > 1 || scale.value > 1.01f) {
                            val zoom = event.calculateZoom()
                            val move = event.calculatePan()
                            val next = (scale.value * zoom).coerceIn(1f, 5f)
                            scope.launch {
                                scale.snapTo(next)
                                pan.snapTo(clamp(pan.value + move, next))
                            }
                            onZoomed(next > 1.01f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (pointers == 1) {
                            val move = event.calculatePan()
                            if (!vertical) {
                                total += move
                                if (abs(total.y) > slop && abs(total.y) > abs(total.x) * 1.4f) vertical = true
                            }
                            if (vertical) {
                                onDrag(move.y)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (vertical) onDragEnd()
                    if (scale.value < 1.02f && scale.value != 1f) {
                        scope.launch { scale.animateTo(1f) }
                        scope.launch { pan.animateTo(Offset.Zero) }
                        onZoomed(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val enter = .9f + .1f * appear
        RemotePicture(
            url,
            Modifier.fillMaxSize().graphicsLayer {
                val dragShrink = 1f - (abs(dragY) / (size.height.coerceAtLeast(1f) * 3f)).coerceIn(0f, .25f)
                scaleX = scale.value * enter * dragShrink
                scaleY = scale.value * enter * dragShrink
                translationX = pan.value.x
                translationY = pan.value.y + dragY
            },
            fit = true,
            maxEdge = 2560,
            onLoaded = { loaded = it },
        )
        when (loaded) {
            null -> OlbyineSpinner(Modifier.size(30.dp), strokeWidth = 2.5.dp)
            false -> Text("图片加载失败", color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodyMedium)
            else -> Unit
        }
    }
}
