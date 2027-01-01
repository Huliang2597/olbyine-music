package com.olbyine.music.ui

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.itos.coui.segmentbutton.CouiSegmentedControlDefaults
import com.itos.coui.effect.couiButtonFeedback
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.Album
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** 专辑分组：默认分组之外用户自建的分组，以及每张专辑属于哪个分组。 */
internal data class AlbumGroup(val id: String, val name: String)

internal object AlbumGroupStore {
    const val DEFAULT = ""
    const val DEFAULT_NAME = "默认分组"
    const val MAX_NAME = 6
    private const val PREFS = "album_groups"
    private const val KEY = "data"

    var groups by mutableStateOf<List<AlbumGroup>>(emptyList())
        private set
    var assignment by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var loaded = false
    private var prefs: android.content.SharedPreferences? = null

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        runCatching {
            val root = JSONObject(p.getString(KEY, null) ?: return)
            val list = root.optJSONArray("groups") ?: JSONArray()
            groups = (0 until list.length()).mapNotNull { i ->
                list.optJSONObject(i)?.let { AlbumGroup(it.optString("id"), it.optString("name")) }
            }.filter { it.id.isNotEmpty() && it.name.isNotBlank() }
            val map = root.optJSONObject("albums") ?: JSONObject()
            val ids = groups.mapTo(HashSet()) { it.id }
            assignment = map.keys().asSequence().mapNotNull { key -> map.optString(key).takeIf { it in ids }?.let { key to it } }.toMap()
        }
    }

    private fun save() {
        val root = JSONObject()
        root.put("groups", JSONArray().apply { groups.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } })
        root.put("albums", JSONObject().apply { assignment.forEach { (k, v) -> put(k, v) } })
        prefs?.edit()?.putString(KEY, root.toString())?.apply()
    }

    fun groupOf(albumKey: String): String = assignment[albumKey] ?: DEFAULT

    fun create(name: String): AlbumGroup {
        val group = AlbumGroup("g" + System.currentTimeMillis().toString(36), name.trim().take(MAX_NAME))
        groups = groups + group
        save()
        return group
    }

    fun rename(id: String, name: String) {
        groups = groups.map { if (it.id == id) it.copy(name = name.trim().take(MAX_NAME)) else it }
        save()
    }

    fun delete(id: String) {
        groups = groups.filterNot { it.id == id }
        assignment = assignment.filterValues { it != id }
        save()
    }

    fun move(albumKey: String, groupId: String) {
        assignment = if (groupId == DEFAULT) assignment - albumKey else assignment + (albumKey to groupId)
        save()
    }

    fun nameOf(id: String): String = if (id == DEFAULT) DEFAULT_NAME else groups.firstOrNull { it.id == id }?.name ?: DEFAULT_NAME
}

@Composable
internal fun rememberAlbumGroups(): AlbumGroupStore {
    val context = LocalContext.current
    remember(context) { AlbumGroupStore.load(context.applicationContext) }
    return AlbumGroupStore
}

/**
 * 把专辑拖进顶部分组按钮的共享状态：网格负责跟手和判定，顶栏的按钮报告自己的位置，
 * 拖动中的专辑画在最上层的浮层里（否则会被毛玻璃顶栏挡住）。
 */
internal class AlbumGroupDrag {
    /** 各分组按钮在屏幕上的位置 */
    val buttons = mutableStateMapOf<String, Rect>()
    /** 正在拖（或正在丢进分组）的专辑 */
    var album by mutableStateOf<Album?>(null)
    var cardSize by mutableStateOf(IntSize.Zero)
    /** 按住的位置，相对卡片左上角 */
    var grab by mutableStateOf(Offset.Zero)
    /** 卡片左上角在屏幕上的位置 */
    var topLeft: () -> Offset = { Offset.Zero }
    /** 手指正悬停在哪个分组按钮上 */
    var hover by mutableStateOf<String?>(null)
    /** 丢进去动画：0..1 */
    val drop = Animatable(0f)
    var dropDelta by mutableStateOf(Offset.Zero)
    /** 已经丢进别的分组、但网格还没刷新掉的专辑：一直藏着，免得在原位置闪一下 */
    val gone = androidx.compose.runtime.mutableStateListOf<String>()
    /** 最近一次收到专辑的分组和次数，按钮据此弹一下 */
    var landedGroup by mutableStateOf<String?>(null)
    var landedCount by mutableIntStateOf(0)

    /** 分组按钮那一行（可见部分）在屏幕上的位置 */
    var rowBounds = Rect.Zero
    /** 拖动开始时所在的分组：拖到它自己的按钮上不算 */
    var currentGroup = AlbumGroupStore.DEFAULT
    var slop = 0f
    /** 手指是否在分组按钮行上：网格据此暂停换位 */
    var onOverTabs: (Boolean) -> Unit = {}

    fun finger(): Offset = topLeft() + grab

    /** 重新判定手指悬停在哪个按钮上：手指移动、或按钮行自己滚动时都要调 */
    fun refreshHover() {
        if (album == null || drop.isRunning) return
        val f = finger()
        hover = hitTest(f, currentGroup, slop)
        onOverTabs(hover != null || rowBounds.inflate(slop * 4).contains(f))
    }

    fun hitTest(finger: Offset, current: String, slop: Float): String? =
        buttons.entries.firstOrNull { (id, rect) ->
            id != current && id != ADD && rect.inflate(slop).contains(finger)
        }?.key

    companion object {
        const val ADD = "+add"
    }
}

/** 专辑页顶部的分组按钮：默认分组、自建分组，最右边一个加号。 */
@Composable
internal fun AlbumGroupTabs(
    groups: List<AlbumGroup>,
    selected: String,
    drag: AlbumGroupDrag,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onManage: (AlbumGroup) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = OlbyineTokens.Spacing.page),
) {
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val reduce = LocalReduceMotion.current
    val items = listOf(AlbumGroup(AlbumGroupStore.DEFAULT, AlbumGroupStore.DEFAULT_NAME)) + groups
    val bounds = remember { mutableStateMapOf<String, Pair<Float, Float>>() }
    val indicatorX = remember { Animatable(0f) }
    val indicatorW = remember { Animatable(0f) }
    var settled by remember { mutableStateOf(false) }
    val target = bounds[selected]
    val edge = with(LocalDensity.current) { 24.dp.toPx() }
    LaunchedEffect(selected, target) {
        val (x, width) = target ?: return@LaunchedEffect
        if (!settled || reduce) {
            indicatorX.snapTo(x)
            indicatorW.snapTo(width)
            settled = true
        } else {
            launch { indicatorX.animateTo(x, OlbyineMotion.glide) }
            launch { indicatorW.animateTo(width, OlbyineMotion.glide) }
        }
        val viewport = scroll.viewportSize.toFloat()
        if (viewport > 0f) {
            val start = x - edge
            val end = x + width + edge - viewport
            when {
                start < scroll.value -> scroll.animateScrollTo(start.toInt().coerceAtLeast(0))
                end > scroll.value -> scroll.animateScrollTo(end.toInt().coerceAtMost(scroll.maxValue))
            }
        }
    }
    // 拖着专辑贴近按钮行的左右边缘时，按钮行自己往那边滚，越靠边滚得越快
    val density = LocalDensity.current
    val edgeZone = with(density) { 64.dp.toPx() }
    val maxStep = with(density) { 14.dp.toPx() }
    val band = with(density) { 28.dp.toPx() }
    val dragging = drag.album != null
    LaunchedEffect(dragging) {
        if (!dragging) return@LaunchedEffect
        while (drag.album != null) {
            androidx.compose.runtime.withFrameNanos { }
            if (drag.drop.isRunning) continue
            val f = drag.finger()
            val r = drag.rowBounds
            if (r.width <= 0f || f.y < r.top - band || f.y > r.bottom + band) continue
            val left = ((r.left + edgeZone - f.x) / edgeZone).coerceIn(0f, 1f)
            val right = ((f.x - (r.right - edgeZone)) / edgeZone).coerceIn(0f, 1f)
            val delta = when {
                left > 0f -> -maxStep * (.25f + .75f * left)
                right > 0f -> maxStep * (.25f + .75f * right)
                else -> 0f
            }
            if (delta != 0f) scroll.dispatchRawDelta(delta)
            // 按钮跟着滚走了，手指不动也要重新判定悬停在哪个按钮上（按钮位置下一帧才更新，所以每帧都判）
            drag.refreshHover()
        }
    }
    val track = colors.surfaceContainerHigh
    // 液态玻璃、miuix、COUI：整条是一块底板，选中的那格是里面滑动的亮块
    val miuix = miuixStyle()
    val coui = couiStyle()
    val dark = colors.background.luminance() < .5f
    val liquid = LocalGlasmio.current || miuix || coui
    // 专辑拖入分组和长按管理需要每一项的实测位置，保留自定义布局与落点动画。
    val plate = if (coui) CouiSegmentedControlDefaults.containerColor(dark) else track
    val textStyle = when {
        coui -> CouiSegmentedControlDefaults.textStyle()
        miuix -> top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles.body2
        else -> MaterialTheme.typography.labelLarge
    }
    val tabHeight = when {
        coui -> CouiSegmentedControlDefaults.smallHeight
        miuix -> TabRowDefaults.TabRowWithContourHeight - 10.dp
        liquid -> 32.dp
        else -> 36.dp
    }
    val tabShape = when {
        miuix -> SquircleShape(TabRowDefaults.TabRowWithContourCornerRadius)
        coui -> com.itos.coui.shape.CouiCapsuleShape
        else -> CircleShape
    }
    val ink = when {
        miuix -> if (dark) Color.White.copy(alpha = .17f) else colors.surfaceContainerLowest
        coui -> CouiSegmentedControlDefaults.indicatorColor(dark)
        liquid -> colors.onBackground.copy(alpha = if (dark) .20f else .12f)
        else -> colors.onBackground
    }
    Row(
        modifier
            .onGloballyPositioned { drag.rowBounds = it.boundsInRoot() }
            .then(
                if (liquid) Modifier.padding(contentPadding).glassPlate(plate).horizontalScroll(scroll).padding(4.dp)
                else Modifier.horizontalScroll(scroll).padding(contentPadding),
            )
            .drawBehind {
                val radius = CornerRadius(if (miuix) TabRowDefaults.TabRowWithContourCornerRadius.toPx() else size.height / 2f)
                if (!liquid) for (item in items) {
                    val (x, width) = bounds[item.id] ?: continue
                    drawRoundRect(track, topLeft = Offset(x, 0f), size = Size(width, size.height), cornerRadius = radius)
                }
                val shown = if (settled) indicatorX.value to indicatorW.value else target
                if (shown != null) {
                    drawRoundRect(ink, topLeft = Offset(shown.first, 0f), size = Size(shown.second, size.height), cornerRadius = radius)
                }
            },
        horizontalArrangement = Arrangement.spacedBy(if (liquid) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { group ->
            val isSelected = group.id == selected
            val hovered = drag.hover == group.id
            val foreground by animateColorAsState(
                if (isSelected) (if (liquid) colors.onBackground else colors.background) else if (hovered) colors.primary else colors.onSurfaceVariant,
                tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut),
                label = "group-fg",
            )
            val hoverScale by animateFloatAsState(
                if (hovered) 1.12f else 1f,
                spring(dampingRatio = .55f, stiffness = 520f),
                label = "group-hover",
            )
            val pulse = remember { Animatable(0f) }
            LaunchedEffect(drag.landedCount) {
                if (drag.landedCount > 0 && drag.landedGroup == group.id) {
                    pulse.snapTo(1f)
                    pulse.animateTo(0f, spring(dampingRatio = .38f, stiffness = 260f))
                }
            }
            val interaction = if (coui) remember { androidx.compose.foundation.interaction.MutableInteractionSource() } else null
            Box(
                Modifier
                    .height(tabHeight)
                    .semantics { this.selected = isSelected }
                    .onPlaced { bounds[group.id] = it.positionInParent().x to it.size.width.toFloat() }
                    .onGloballyPositioned { drag.buttons[group.id] = it.boundsInRoot() }
                    .graphicsLayer {
                        val s = hoverScale + .16f * pulse.value
                        scaleX = s
                        scaleY = s
                    }
                    .clip(tabShape)
                    .then(if (interaction != null) Modifier.couiButtonFeedback(dark, interaction) else Modifier)
                    .background(if (hovered && !isSelected) colors.primary.copy(alpha = .22f) else androidx.compose.ui.graphics.Color.Transparent)
                    .combinedClickable(
                        interactionSource = interaction,
                        indication = if (coui) null else androidx.compose.foundation.LocalIndication.current,
                        role = Role.Tab,
                        onLongClick = if (group.id == AlbumGroupStore.DEFAULT) null else ({ onManage(group) }),
                        onClick = { onSelect(group.id) },
                    )
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(group.name, style = textStyle, color = foreground, maxLines = 1)
            }
        }
        Box(
            Modifier
                .size(tabHeight)
                .onGloballyPositioned { drag.buttons[AlbumGroupDrag.ADD] = it.boundsInRoot() }
                .clip(CircleShape)
                .background(if (liquid) androidx.compose.ui.graphics.Color.Transparent else track)
                .combinedClickable(role = Role.Button, onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) {
            StyledIcon(Icons.Rounded.Add, contentDescription = "新建分组", tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
    // 分组被删掉后，别让旧按钮的位置留着参与判定
    LaunchedEffect(groups) {
        val alive = items.mapTo(HashSet()) { it.id } + AlbumGroupDrag.ADD
        drag.buttons.keys.filterNot(alive::contains).forEach(drag.buttons::remove)
        bounds.keys.filterNot(alive::contains).forEach(bounds::remove)
    }
}

/** 拖动中的专辑：画在整个音乐库页面最上层，悬停在分组按钮上时缩小并顺时针转一下，松手后被丢进按钮。 */
@Composable
internal fun AlbumDragGhost(drag: AlbumGroupDrag, modifier: Modifier = Modifier) {
    val album = drag.album ?: return
    var origin by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val hover by animateFloatAsState(
        if (drag.hover != null) 1f else 0f,
        spring(dampingRatio = .62f, stiffness = 380f),
        label = "ghost-hover",
    )
    val lift = remember { Animatable(0f) }
    LaunchedEffect(album.key) { lift.animateTo(1f, spring(dampingRatio = .78f, stiffness = 520f)) }
    val arc = with(density) { 56.dp.toPx() }
    Box(modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val size = drag.cardSize
        if (size.width <= 0) return@Box
        Column(
            Modifier
                .offset {
                    val at = drag.topLeft() - origin
                    IntOffset(at.x.roundToInt(), at.y.roundToInt())
                }
                .size(with(density) { size.width.toDp() }, with(density) { size.height.toDp() })
                .graphicsLayer {
                    val d = drag.drop.value
                    // 先轻轻上扬，再加速落进按钮
                    val travel = d * d
                    translationX = drag.dropDelta.x * travel
                    translationY = drag.dropDelta.y * travel - arc * sin(PI * d).toFloat() * .5f
                    transformOrigin = TransformOrigin(
                        (drag.grab.x / size.width).coerceIn(0f, 1f),
                        (drag.grab.y / size.height).coerceIn(0f, 1f),
                    )
                    val scale = (1f + .06f * lift.value) * (1f - .58f * hover) * (1f - d)
                    scaleX = scale
                    scaleY = scale
                    rotationZ = 14f * hover + 200f * d
                    alpha = (1f - ((d - .7f) / .3f).coerceIn(0f, 1f))
                }
                .padding(6.dp),
        ) {
            // 和网格里的卡片一样不垫底色，只给封面一点投影
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer {
                    shadowElevation = 10.dp.toPx() * lift.value * (1f - drag.drop.value)
                    shape = RoundedCornerShape(16.dp)
                    clip = false
                    ambientShadowColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = .35f)
                    spotShadowColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = .35f)
                },
            ) {
                TrackArtwork(album.cover, Modifier.fillMaxSize(), 16.dp, decodeEdge = 512)
            }
            Text(album.title, Modifier.padding(start = 2.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(album.artist, album.year.takeIf { it > 0 }?.toString()).joinToString(" · "),
                Modifier.padding(start = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 新建 / 重命名分组：名字最多 6 个字。 */
@Composable
internal fun AlbumGroupNameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember(initial) { mutableStateOf(initial) }
    val taken = AlbumGroupStore.groups.any { it.name == name.trim() && it.name != initial } || name.trim() == AlbumGroupStore.DEFAULT_NAME
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmButton = {
            GlassTextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank() && !taken) { Text("保存") }
        },
        dismissButton = {
            val close = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(onClick = close) { Text("取消") }
        },
    ) {
        Column {
            OlbyineTextField(name, { name = it.replace("\n", "").take(AlbumGroupStore.MAX_NAME) }, "分组名称")
            Spacer(Modifier.height(8.dp))
            Text(
                if (taken) "已经有同名的分组了" else "${name.length} / ${AlbumGroupStore.MAX_NAME} 个字",
                style = MaterialTheme.typography.bodySmall,
                color = if (taken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 长按分组按钮：重命名或删除（专辑回到默认分组）。 */
@Composable
internal fun AlbumGroupManageDialog(group: AlbumGroup, albumCount: Int, onDismiss: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = group.name,
        confirmButton = {
            GlassTextButton(destructive = true, onClick = onDelete) { Text("删除分组") }
        },
        dismissButton = {
            GlassTextButton(onClick = onRename) { Text("重命名") }
        },
    ) {
        Text(
            if (albumCount > 0) "分组里有 $albumCount 张专辑，删除分组后它们会回到默认分组。" else "这个分组里还没有专辑。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
