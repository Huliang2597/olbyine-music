package com.olbyine.music.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AlignHorizontalCenter
import androidx.compose.material.icons.rounded.AlignHorizontalLeft
import androidx.compose.material.icons.rounded.AlignHorizontalRight
import androidx.compose.material.icons.rounded.AlignVerticalBottom
import androidx.compose.material.icons.rounded.AlignVerticalCenter
import androidx.compose.material.icons.rounded.AlignVerticalTop
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.FlipToBack
import androidx.compose.material.icons.rounded.FlipToFront
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olbyine.music.OlbyineApplication
import com.olbyine.music.data.LockScreenPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import io.github.neoruaa.glasmio.ui.GlasmioColorWell
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ================================================================ 编辑状态（撤销 / 重做）

private class DesignerState(initial: LockDesign) {
    var design by mutableStateOf(initial)
        private set
    var saved by mutableStateOf(initial)
    var selected by mutableStateOf<String?>(null)
    /** 改它就从头重播一遍入场动画。 */
    var introKey by mutableIntStateOf(0)
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    private val undoStack = ArrayDeque<LockDesign>()
    private val redoStack = ArrayDeque<LockDesign>()
    private var editStart: LockDesign? = null

    val dirty get() = design != saved
    val layer: DesignLayer? get() = design.layer(selected)

    fun commit(next: LockDesign, from: LockDesign = design) {
        design = next
        if (next == from) return
        undoStack.addLast(from)
        if (undoStack.size > 120) undoStack.removeFirst()
        redoStack.clear()
        refresh()
    }

    /** 拖动、滑杆过程中实时改，不进历史；结束时 [end] 一次记一步。 */
    fun live(next: LockDesign) {
        if (editStart == null) editStart = design
        design = next
    }

    fun end() {
        val start = editStart ?: return
        editStart = null
        commit(design, start)
    }

    fun update(layer: DesignLayer) = commit(design.replace(layer))
    fun updateLive(layer: DesignLayer) = live(design.replace(layer))

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(design)
        design = previous
        if (design.layer(selected) == null) selected = null
        refresh()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(design)
        design = next
        refresh()
    }

    private fun refresh() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }
}

private enum class Panel(val label: String, val icon: ImageVector) {
    ADD("添加", Icons.Rounded.AutoAwesome),
    LAYERS("图层", Icons.Rounded.Layers),
    PROPS("属性", Icons.Rounded.Tune),
    MOTION("动画", Icons.Rounded.PlayCircle),
    FILTER("效果", Icons.Rounded.Tonality),
}

private val EditorBg = Color(0xFF0E0E11)
private val PanelBg = Color(0xFF18181C)
/** 设计器自己的强调色；iOS 风格时和别的控件一样用系统蓝 */
private val Accent: Color
    @Composable get() = if (iosLook()) IosBlue else Color(0xFF7C9CFF)
private val Muted = Color.White.copy(alpha = .55f)

private fun kindIcon(kind: LayerKind): ImageVector = when (kind) {
    LayerKind.TEXT -> Icons.Rounded.TextFields
    LayerKind.IMAGE -> Icons.Rounded.Image
    LayerKind.RECT -> Icons.Rounded.CropSquare
    LayerKind.ELLIPSE -> Icons.Rounded.RadioButtonUnchecked
    LayerKind.COVER -> Icons.Rounded.Album
    LayerKind.LYRICS -> Icons.Rounded.Lyrics
    LayerKind.PROGRESS -> Icons.Rounded.LinearScale
    LayerKind.CONTROLS -> Icons.Rounded.PlayCircle
    LayerKind.SPECTRUM -> Icons.Rounded.GraphicEq
    LayerKind.BACKDROP -> Icons.Rounded.Gradient
    LayerKind.CLOCK -> Icons.Rounded.Schedule
    LayerKind.VINYL -> Icons.Rounded.Adjust
    LayerKind.GLOW -> Icons.Rounded.BlurOn
    LayerKind.LINE -> Icons.Rounded.HorizontalRule
    LayerKind.POLY -> Icons.Rounded.StarOutline
    LayerKind.ANIME -> Icons.Rounded.Landscape
}

// ================================================================ 设计器主界面

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LockDesigner(initial: LockDesign, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as OlbyineApplication
    val scope = rememberCoroutineScope()
    val state = remember { DesignerState(initial) }
    val model = rememberLockModel()
    var panel by remember { mutableStateOf(Panel.ADD) }
    var playing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    /** 底部面板：0 收起，1 普通，2 拉高。 */
    var panelSize by remember { mutableIntStateOf(1) }
    var renameLayer by remember { mutableStateOf<String?>(null) }
    var applyTemplate by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun save(toast: Boolean = true) {
        LockDesignStore.save(context, state.design)
        state.saved = state.design
        if (toast) notice(context, "已保存")
    }

    fun addLayer(layer: DesignLayer) {
        state.commit(state.design.copy(layers = state.design.layers + layer))
        state.selected = layer.id
        panel = Panel.PROPS
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) { LockDesignStore.importImage(context, state.design.id, uri) }
            if (result == null) {
                notice(context, "这张图片读不出来")
                return@launch
            }
            val (name, ratio) = result
            val target = state.layer
            if (target != null && target.kind == LayerKind.IMAGE && target.s("image").isBlank()) {
                state.update(target.with("image" to name, "h" to target.f("w") / ratio))
            } else {
                val w = if (ratio >= 1f) 300f else 300f * ratio
                addLayer(DesignLayer.create(LayerKind.IMAGE, "name" to "图片", "image" to name, "w" to w, "h" to w / ratio))
            }
        }
    }
    val exportTemplate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        save(toast = false)
        scope.launch {
            val ok = withContext(Dispatchers.IO) { LockDesignStore.export(context, state.design, uri) }
            if (!ok) {
                notice(context, "导出失败")
                return@launch
            }
            notice(context, "模板已导出")
            runCatching {
                context.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        "分享${purposeLabel(state.design.purpose)}模板",
                    ),
                )
            }
        }
    }

    BackHandler {
        when {
            playing -> playing = false
            state.dirty -> confirmExit = true
            else -> onClose()
        }
    }

    Column(Modifier.fillMaxSize().background(EditorBg)) {
        // ---------------- 顶栏
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorButton(Icons.Rounded.Close, "关闭") { if (state.dirty) confirmExit = true else onClose() }
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { renaming = true }.padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(state.design.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (state.dirty) Text(" ·", color = Accent, fontSize = 16.sp)
                StyledIcon(Icons.Rounded.Edit, "改名", tint = Muted, modifier = Modifier.padding(start = 4.dp).size(14.dp))
            }
            ButtonGroup(0.dp, Modifier.padding(horizontal = if (LocalGlasmio.current) 3.dp else 0.dp)) {
            EditorButton(Icons.AutoMirrored.Rounded.Undo, "撤销", state.canUndo, onClick = state::undo)
            EditorButton(Icons.AutoMirrored.Rounded.Redo, "重做", state.canRedo, onClick = state::redo)
            EditorButton(if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, if (playing) "停止预览" else "实机预览", tint = if (playing) Accent else Color.White) {
                playing = !playing
                state.introKey++
            }
            Box {
                EditorButton(Icons.Rounded.MoreVert, "更多") { menu = true }
                OlbyineDropdownMenu(menu, onDismissRequest = { menu = false }) {
                    GlassMenuItem("保存", onClick = { menu = false; save() })
                    GlassMenuItem("保存并设为锁屏", onClick = {
                        menu = false
                        save(toast = false)
                        LockScreenPrefs.get(context).setCustomDesign(state.design.id)
                        app.settings.setLockScreenStyle(LockStyle.CUSTOM.id)
                        app.settings.setLockScreenPlayer(true)
                        notice(context, "已设为锁屏样式")
                    })
                    GlassMenuItem("导出模板（可分享）", onClick = {
                        menu = false
                        exportTemplate.launch(state.design.name.replace(Regex("[\\\\/:*?\"<>|]"), "_") + "." + purposeExtension(state.design.purpose))
                    })
                    GlassMenuItem("另存为副本", onClick = {
                        menu = false
                        save(toast = false)
                        val copy = LockDesignStore.duplicate(context, state.design)
                        notice(context, "已另存为“${copy.name}”")
                    })
                }
            }
            }
            GlassTextButton(onClick = { save() }) { Text("保存", color = Accent, fontWeight = FontWeight.SemiBold) }
        }

        // ---------------- 画布
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            val scale = min(maxWidth.value / CanvasW, maxHeight.value / CanvasH)
            Box(
                Modifier.size((CanvasW * scale).dp, (CanvasH * scale).dp)
                    .clip(RoundedCornerShape((22 * scale).dp))
                    .border(1.dp, Color.White.copy(alpha = .12f), RoundedCornerShape((22 * scale).dp)),
            ) {
                LockDesignCanvas(state.design, model, Modifier.fillMaxSize(), interactive = playing, introKey = state.introKey)
                if (!playing) SelectionOverlay(state, Modifier.fillMaxSize()) { panel = Panel.PROPS }
            }
        }

        // ---------------- 底部面板
        AnimatedVisibility(!playing) {
            Column(Modifier.fillMaxWidth().background(PanelBg).navigationBarsPadding().animateContentSize()) {
                // 拖动条：上拉变高、下拉收起，点一下在普通和拉高之间切换
                Box(
                    Modifier.fillMaxWidth().height(18.dp)
                        .pointerInput(Unit) {
                            var acc = 0f
                            detectVerticalDragGestures(onDragEnd = { acc = 0f }) { change, amount ->
                                change.consume()
                                acc += amount
                                if (acc < -40f) { panelSize = (panelSize + 1).coerceAtMost(2); acc = 0f }
                                if (acc > 40f) { panelSize = (panelSize - 1).coerceAtLeast(0); acc = 0f }
                            }
                        }
                        .clickable { panelSize = if (panelSize == 2) 1 else 2 },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = .25f)))
                }
                state.layer?.let { layer ->
                    QuickBar(state, layer, onRename = { renameLayer = layer.id })
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceAround) {
                    Panel.entries.forEach { tab ->
                        val on = tab == panel && panelSize > 0
                        Column(
                            Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                if (tab == panel && panelSize > 0) panelSize = 0 else {
                                    panel = tab
                                    if (panelSize == 0) panelSize = 1
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            StyledIcon(tab.icon, null, tint = if (on) Accent else Muted, modifier = Modifier.size(20.dp))
                            Text(tab.label, color = if (on) Accent else Muted, fontSize = 11.sp)
                        }
                    }
                    Column(
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable { panelSize = if (panelSize == 2) 1 else 2 }.padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        StyledIcon(if (panelSize == 2) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore, null, tint = Muted, modifier = Modifier.size(20.dp))
                        Text(if (panelSize == 2) "收小" else "拉高", color = Muted, fontSize = 11.sp)
                    }
                }
                if (panelSize > 0) {
                    Box(Modifier.fillMaxWidth().height(if (panelSize == 2) 440.dp else 250.dp)) {
                        when (panel) {
                            Panel.ADD -> AddPanel(state.design.purpose, onAdd = ::addLayer, onImage = { pickImage.launch("image/*") }, onTemplate = { applyTemplate = it })
                            Panel.LAYERS -> LayersPanel(state, onRename = { renameLayer = it })
                            Panel.PROPS -> PropsPanel(state, model.accent, onPickImage = { pickImage.launch("image/*") })
                            Panel.MOTION -> MotionPanel(state)
                            Panel.FILTER -> FilterPanel(state)
                        }
                    }
                }
            }
        }
    }

    renameLayer?.let { id ->
        val layer = state.design.layer(id)
        if (layer == null) {
            renameLayer = null
        } else {
            var text by remember(id) { mutableStateOf(layer.name) }
            OlbyineDialog(
                onDismissRequest = { renameLayer = null },
                title = "图层名称",
                text = { GlassTextField(text, { text = it.take(30) }, "图层名称") },
                confirmButton = {
                    GlassTextButton(onClick = {
                        renameLayer = null
                        if (text.isNotBlank()) state.update(layer.with("name" to text.trim()))
                    }) { Text("确定") }
                },
                dismissButton = { GlassTextButton(onClick = { renameLayer = null }) { Text("取消") } },
            )
        }
    }
    applyTemplate?.let { (id, name) ->
        OlbyineDialog(
            onDismissRequest = { applyTemplate = null },
            title = "套用“$name”？",
            text = { Text("会用模板替换当前画布上的所有图层，可以撤销。") },
            confirmButton = {
                GlassTextButton(onClick = {
                    applyTemplate = null
                    val t = LockDesignStore.template(id)
                    state.selected = null
                    state.commit(state.design.copy(background = t.background, layers = t.layers, accent = if (t.accent != 0L) t.accent else state.design.accent))
                    state.introKey++
                }) { Text("套用") }
            },
            dismissButton = { GlassTextButton(onClick = { applyTemplate = null }) { Text("取消") } },
        )
    }
    if (renaming) {
        var text by remember { mutableStateOf(state.design.name) }
        OlbyineDialog(
            onDismissRequest = { renaming = false },
            title = "设计名称",
            text = { GlassTextField(text, { text = it.take(40) }, "设计名称") },
            confirmButton = {
                GlassTextButton(onClick = {
                    renaming = false
                    if (text.isNotBlank()) state.commit(state.design.copy(name = text.trim()))
                }) { Text("确定") }
            },
            dismissButton = { GlassTextButton(onClick = { renaming = false }) { Text("取消") } },
        )
    }
    if (confirmExit) {
        OlbyineDialog(
            onDismissRequest = { confirmExit = false },
            title = "保存修改？",
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("这个设计有没保存的修改。")
                    PillButton("继续编辑", { confirmExit = false }, Modifier.padding(top = 14.dp), style = PillStyle.TONAL)
                }
            },
            confirmButton = { GlassTextButton(onClick = { confirmExit = false; save(toast = false); onClose() }) { Text("保存并退出") } },
            dismissButton = {
                GlassTextButton(onClick = { confirmExit = false; onClose() }) { Text("不保存") }
            },
        )
    }
}

// ================================================================ 画布上的选择框和手势

private enum class Drag { NONE, MOVE, RESIZE, ROTATE, PINCH }

private fun local(point: Offset, layer: DesignLayer): Offset {
    val a = Math.toRadians(-layer.f("rot").toDouble())
    val d = point - Offset(layer.f("x"), layer.f("y"))
    return Offset((d.x * cos(a) - d.y * sin(a)).toFloat(), (d.x * sin(a) + d.y * cos(a)).toFloat())
}

private fun world(localPoint: Offset, layer: DesignLayer): Offset {
    val a = Math.toRadians(layer.f("rot").toDouble())
    return Offset(
        (localPoint.x * cos(a) - localPoint.y * sin(a)).toFloat() + layer.f("x"),
        (localPoint.x * sin(a) + localPoint.y * cos(a)).toFloat() + layer.f("y"),
    )
}

private fun hitTest(design: LockDesign, point: Offset): DesignLayer? = design.layers.asReversed().firstOrNull { layer ->
    if (!layer.visible || layer.locked || layer.kind == LayerKind.BACKDROP) return@firstOrNull false
    val p = local(point, layer)
    abs(p.x) <= layer.f("w") / 2 + 6f && abs(p.y) <= layer.f("h") / 2 + 6f
}

@Composable
private fun SelectionOverlay(state: DesignerState, modifier: Modifier, onSelected: () -> Unit) {
    var guidesX by remember { mutableStateOf(emptyList<Float>()) }
    var guidesY by remember { mutableStateOf(emptyList<Float>()) }
    val handleRadius = with(LocalDensity.current) { 26.dp.toPx() }
    val accent = Accent
    Canvas(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val k = size.width / CanvasW
                val point = down.position / k
                val selected = state.layer?.takeIf { !it.locked }
                var mode = Drag.NONE
                var target: DesignLayer? = null
                if (selected != null) {
                    val corner = world(Offset(selected.f("w") / 2, selected.f("h") / 2), selected)
                    val knob = world(Offset(0f, -selected.f("h") / 2 - 30f), selected)
                    when {
                        (corner - point).getDistance() * k < handleRadius -> { mode = Drag.RESIZE; target = selected }
                        (knob - point).getDistance() * k < handleRadius -> { mode = Drag.ROTATE; target = selected }
                    }
                }
                if (mode == Drag.NONE) {
                    target = hitTest(state.design, point)
                    if (target != null) {
                        mode = Drag.MOVE
                        if (state.selected != target.id) {
                            state.selected = target.id
                            onSelected()
                        }
                    }
                }
                var moved = false
                var accX = target?.f("x") ?: 0f
                var accY = target?.f("y") ?: 0f
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    val current = target?.let { t -> state.design.layer(t.id) } ?: continue
                    if (pressed.size >= 2) {
                        // 双指：缩放 + 旋转 + 平移
                        mode = Drag.PINCH
                        val zoom = event.calculateZoom()
                        val rotation = event.calculateRotation()
                        val pan = event.calculatePan() / k
                        state.updateLive(
                            current.with(
                                "w" to (current.f("w") * zoom).coerceIn(8f, 3_000f),
                                "h" to (current.f("h") * zoom).coerceIn(8f, 3_000f),
                                "rot" to normalizeAngle(current.f("rot") + rotation),
                                "x" to current.f("x") + pan.x,
                                "y" to current.f("y") + pan.y,
                            ),
                        )
                        accX = current.f("x") + pan.x
                        accY = current.f("y") + pan.y
                        moved = true
                        event.changes.forEach { it.consume() }
                        continue
                    }
                    val change = pressed.first()
                    val delta = change.positionChange() / k
                    if (delta == Offset.Zero) continue
                    val p = change.position / k
                    when (mode) {
                        Drag.MOVE -> {
                            accX += delta.x
                            accY += delta.y
                            // 智能参考线：吸附画布边缘、安全边距、中线，以及其他图层的边和中心
                            val others = state.design.layers.filter { it.id != current.id && it.visible && it.kind != LayerKind.BACKDROP }
                            val targetsX = listOf(0f, SafeMargin, CanvasW / 2, CanvasW - SafeMargin, CanvasW) +
                                others.flatMap { listOf(it.f("x") - it.f("w") / 2, it.f("x"), it.f("x") + it.f("w") / 2) }
                            val targetsY = listOf(0f, CanvasH / 2, CanvasH) +
                                others.flatMap { listOf(it.f("y") - it.f("h") / 2, it.f("y"), it.f("y") + it.f("h") / 2) }
                            val (nx, gx) = snapAxis(accX, current.f("w") / 2, targetsX, 5f / (k / 2.5f).coerceAtLeast(.5f))
                            val (ny, gy) = snapAxis(accY, current.f("h") / 2, targetsY, 5f / (k / 2.5f).coerceAtLeast(.5f))
                            guidesX = listOfNotNull(gx)
                            guidesY = listOfNotNull(gy)
                            state.updateLive(current.with("x" to nx, "y" to ny))
                        }
                        Drag.RESIZE -> {
                            val l = local(p, current)
                            state.updateLive(current.with("w" to (abs(l.x) * 2).coerceIn(8f, 3_000f), "h" to (abs(l.y) * 2).coerceIn(8f, 3_000f)))
                        }
                        Drag.ROTATE -> {
                            val c = Offset(current.f("x"), current.f("y"))
                            var angle = Math.toDegrees(atan2((p.y - c.y).toDouble(), (p.x - c.x).toDouble())).toFloat() + 90f
                            angle = normalizeAngle(angle)
                            // 吸附到 0 / 90 / 180 / 270 度
                            val snapped = (angle / 90f).roundToInt() * 90f
                            if (abs(angle - snapped) < 4f) angle = normalizeAngle(snapped)
                            state.updateLive(current.with("rot" to angle))
                        }
                        else -> {}
                    }
                    moved = true
                    change.consume()
                }
                guidesX = emptyList()
                guidesY = emptyList()
                if (moved) state.end() else if (mode == Drag.NONE) state.selected = null
            }
        },
    ) {
        val k = size.width / CanvasW
        val line = Color(0xFFFF4FA3)
        guidesX.forEach { x -> drawLine(line, Offset(x * k, 0f), Offset(x * k, size.height), 1.dp.toPx()) }
        guidesY.forEach { y -> drawLine(line, Offset(0f, y * k), Offset(size.width, y * k), 1.dp.toPx()) }
        val layer = state.layer ?: return@Canvas
        val c = Offset(layer.f("x") * k, layer.f("y") * k)
        val w = layer.f("w") * k
        val h = layer.f("h") * k
        rotate(layer.f("rot"), c) {
            val tl = Offset(c.x - w / 2, c.y - h / 2)
            drawRect(Color.Black.copy(alpha = .5f), tl, Size(w, h), style = Stroke(3.dp.toPx()))
            drawRect(accent, tl, Size(w, h), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
            if (!layer.locked) {
                val corner = Offset(c.x + w / 2, c.y + h / 2)
                drawCircle(Color.White, 8.dp.toPx(), corner)
                drawCircle(accent, 6.dp.toPx(), corner)
                val knob = Offset(c.x, c.y - h / 2 - 30f * k)
                drawLine(accent, Offset(c.x, c.y - h / 2), knob, 1.5.dp.toPx())
                drawCircle(Color.White, 8.dp.toPx(), knob)
                drawCircle(accent, 3.dp.toPx(), knob)
            }
        }
    }
}

private const val SafeMargin = 20f

/** 把中心或两条边吸到最近的参考线上，返回新中心和要画的参考线。 */
private fun snapAxis(center: Float, half: Float, targets: List<Float>, threshold: Float): Pair<Float, Float?> {
    var best = threshold
    var result = center
    var guide: Float? = null
    for (t in targets) {
        for (edge in floatArrayOf(-half, 0f, half)) {
            val d = abs(center + edge - t)
            if (d < best) {
                best = d
                result = t - edge
                guide = t
            }
        }
    }
    return result to guide
}

/** 选中图层后在面板上方出现的快捷工具条：改名、复制、删除、层级、锁定、对齐到画布。 */
@Composable
private fun QuickBar(state: DesignerState, layer: DesignLayer, onRename: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onRename).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StyledIcon(kindIcon(layer.kind), null, tint = Accent, modifier = Modifier.size(16.dp))
            Text(layer.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp).width(84.dp))
        }
        BarDivider()
        SmallIcon(Icons.Rounded.ContentCopy, "复制") { duplicateLayer(state, layer) }
        SmallIcon(Icons.Rounded.Delete, "删除") {
            state.commit(state.design.copy(layers = state.design.layers.filter { it.id != layer.id }))
            state.selected = null
        }
        SmallIcon(Icons.Rounded.FlipToFront, "上移一层") { state.commit(moveLayer(state.design, layer.id, +1)) }
        SmallIcon(Icons.Rounded.FlipToBack, "下移一层") { state.commit(moveLayer(state.design, layer.id, -1)) }
        SmallIcon(if (layer.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, "锁定") { state.update(layer.with("locked" to !layer.locked)) }
        BarDivider()
        val hw = layer.f("w") / 2
        val hh = layer.f("h") / 2
        SmallIcon(Icons.Rounded.AlignHorizontalLeft, "靠左") { state.update(layer.with("x" to SafeMargin + hw)) }
        SmallIcon(Icons.Rounded.AlignHorizontalCenter, "水平居中") { state.update(layer.with("x" to CanvasW / 2)) }
        SmallIcon(Icons.Rounded.AlignHorizontalRight, "靠右") { state.update(layer.with("x" to CanvasW - SafeMargin - hw)) }
        SmallIcon(Icons.Rounded.AlignVerticalTop, "靠上") { state.update(layer.with("y" to 60f + hh)) }
        SmallIcon(Icons.Rounded.AlignVerticalCenter, "垂直居中") { state.update(layer.with("y" to CanvasH / 2)) }
        SmallIcon(Icons.Rounded.AlignVerticalBottom, "靠下") { state.update(layer.with("y" to CanvasH - 30f - hh)) }
        BarDivider()
        NudgeButton("←") { state.update(layer.with("x" to layer.f("x") - 1f)) }
        NudgeButton("→") { state.update(layer.with("x" to layer.f("x") + 1f)) }
        NudgeButton("↑") { state.update(layer.with("y" to layer.f("y") - 1f)) }
        NudgeButton("↓") { state.update(layer.with("y" to layer.f("y") + 1f)) }
    }
}

@Composable
private fun BarDivider() {
    Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(20.dp).background(Color.White.copy(alpha = .12f)))
}

@Composable
private fun NudgeButton(label: String, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White.copy(alpha = .8f), fontSize = 15.sp)
    }
}

private fun duplicateLayer(state: DesignerState, layer: DesignLayer) {
    val copy = layer.copy(id = newId(), props = layer.props + mapOf("name" to layer.name + " 副本", "x" to layer.f("x") + 12f, "y" to layer.f("y") + 12f))
    val at = state.design.layers.indexOfFirst { it.id == layer.id } + 1
    state.commit(state.design.copy(layers = state.design.layers.toMutableList().apply { add(at, copy) }))
    state.selected = copy.id
}

private fun normalizeAngle(value: Float): Float {
    var a = value % 360f
    if (a > 180f) a -= 360f
    if (a < -180f) a += 360f
    return a
}

// ================================================================ 添加

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddPanel(purpose: String, onAdd: (DesignLayer) -> Unit, onImage: () -> Unit, onTemplate: (Pair<String, String>) -> Unit) {
    Column(Modifier.fillMaxSize().pageVerticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp)) {
        SectionLabel("套用模板")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LockDesignStore.templates(purpose).forEach { template -> Chip(template.second, false) { onTemplate(template) } }
        }
        SectionLabel("图层")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LayerKind.entries.forEach { kind ->
                AddTile(kindIcon(kind), kind.label) {
                    if (kind == LayerKind.IMAGE) onImage() else onAdd(DesignLayer.create(kind))
                }
            }
        }
        SectionLabel("文字预设")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val presets = listOf(
                Triple("大时钟", "{time}", 84f), Triple("日期", "{date}", 16f), Triple("歌名", "{title}", 24f),
                Triple("歌手", "{artist}", 16f), Triple("当前歌词", "{lyric}", 22f), Triple("歌词翻译", "{translation}", 15f),
                Triple("播放时间", "{position} / {duration}", 13f), Triple("大号时", "{hour}", 160f), Triple("大号分", "{minute}", 160f),
                Triple("星期", "{weekday}", 15f), Triple("电量", "电量 {battery}", 13f),
            )
            presets.forEach { (label, text, size) ->
                Chip(label, false) {
                    onAdd(
                        DesignLayer.create(
                            LayerKind.TEXT, "name" to label, "text" to text, "size" to size,
                            "h" to size * 1.4f, "w" to 340f, "weight" to (if (size > 40f) 700L else 500L),
                        ),
                    )
                }
            }
            Chip("竖排歌词", false) {
                onAdd(
                    DesignLayer.create(
                        LayerKind.TEXT, "name" to "竖排歌词", "text" to "{lyric}", "vertical" to true, "font" to "serif",
                        "size" to 30f, "weight" to 600L, "lineHeight" to 1.05f, "w" to 60f, "h" to 420f,
                    ),
                )
            }
        }
    }
}

@Composable
private fun AddTile(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.width(76.dp).glassPlate(Color.White.copy(alpha = .06f), shape = RoundedCornerShape(12.dp), live = false).clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StyledIcon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White.copy(alpha = .85f), fontSize = 11.sp, maxLines = 1)
    }
}

// ================================================================ 图层

@Composable
private fun LayersPanel(state: DesignerState, onRename: (String) -> Unit) {
    val layers = state.design.layers
    if (layers.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("还没有图层，去“添加”里加一个", color = Muted) }
        return
    }
    LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        val reversed = layers.asReversed()
        itemsIndexed(reversed, key = { _, layer -> layer.id }) { index, layer ->
            val selected = layer.id == state.selected
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (selected) Accent.copy(alpha = .18f) else Color.Transparent)
                    .clickable { if (selected) onRename(layer.id) else state.selected = layer.id }.padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StyledIcon(kindIcon(layer.kind), null, tint = if (selected) Accent else Muted, modifier = Modifier.size(18.dp))
                Text(
                    layer.name, color = if (layer.visible) Color.White else Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                )
                SmallIcon(if (layer.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, "显示") { state.update(layer.with("visible" to !layer.visible)) }
                SmallIcon(if (layer.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, "锁定") { state.update(layer.with("locked" to !layer.locked)) }
                SmallIcon(Icons.Rounded.KeyboardArrowUp, "上移", enabled = index > 0) { state.commit(moveLayer(state.design, layer.id, +1)) }
                SmallIcon(Icons.Rounded.KeyboardArrowDown, "下移", enabled = index < reversed.lastIndex) { state.commit(moveLayer(state.design, layer.id, -1)) }
                SmallIcon(Icons.Rounded.ContentCopy, "复制") { duplicateLayer(state, layer) }
                SmallIcon(Icons.Rounded.Delete, "删除") {
                    state.commit(state.design.copy(layers = state.design.layers.filter { it.id != layer.id }))
                    if (state.selected == layer.id) state.selected = null
                }
            }
        }
    }
}

/** 往上（前）或往下（后）挪一层；列表里越靠后越在上面。 */
private fun moveLayer(design: LockDesign, id: String, direction: Int): LockDesign {
    val list = design.layers.toMutableList()
    val from = list.indexOfFirst { it.id == id }
    val to = (from + direction).coerceIn(0, list.lastIndex)
    if (from < 0 || from == to) return design
    list.add(to, list.removeAt(from))
    return design.copy(layers = list)
}

/** 设计器顶栏的按钮 */
@Composable
private fun EditorButton(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = Color.White, onClick: () -> Unit) {
    // 合成一组时间距由组来排
    val grouped = io.github.neoruaa.glasmio.glass.LocalIosToolbarActionGroup.current != null
    GhostIconButton(icon, label, onClick, Modifier.padding(horizontal = if (grouped) 0.dp else 3.dp), size = 40.dp, iconSize = 20.dp, tint = tint, enabled = enabled, glass = true)
}

@Composable
private fun SmallIcon(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    GhostIconButton(icon, label, onClick, size = 36.dp, iconSize = 18.dp, tint = Color.White.copy(alpha = .8f), enabled = enabled)
}

// ================================================================ 属性

@Composable
private fun PropsPanel(state: DesignerState, accent: Color, onPickImage: () -> Unit) {
    val layer = state.layer
    Column(Modifier.fillMaxSize().pageVerticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp)) {
        if (layer == null) {
            SectionLabel("画布")
            ColorRow("背景色", state.design.background, accent) { state.commit(state.design.copy(background = it)) }
            if (state.design.purpose == PURPOSE_THEME) {
                ColorRow("界面强调色（透明=跟随封面）", state.design.accent, accent, allowNone = true) { state.commit(state.design.copy(accent = it)) }
            }
            Text("点画布上的元素选中它；拖动移动，拖右下角圆点缩放，拖上方圆点旋转，双指同时缩放和旋转。", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(layer.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Chip("铺满", false) { state.update(layer.with("x" to CanvasW / 2, "y" to CanvasH / 2, "w" to CanvasW, "h" to CanvasH, "rot" to 0f)) }
        }
        when (layer.kind) {
            LayerKind.TEXT -> {
                SectionLabel("文字")
                TextRow(layer.s("text")) { state.update(layer.with("text" to it)) }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextTokens.forEach { (token, label) -> Chip("+$label", false) { state.update(layer.with("text" to layer.s("text") + token)) } }
                }
                ChoiceRow("字体", FontChoices, layer.s("font")) { state.update(layer.with("font" to it)) }
                SliderRow(state, layer, "size", "字号", 6f..240f)
                SliderRow(state, layer, "weight", "字重", 100f..900f, step = 100f) { it.roundToInt().toString() }
                ChoiceRow("对齐", listOf("start" to "靠左", "center" to "居中", "end" to "靠右"), layer.s("align")) { state.update(layer.with("align" to it)) }
                SliderRow(state, layer, "tracking", "字距", -.2f..1f) { "%.2f em".format(it) }
                SliderRow(state, layer, "lineHeight", "行高", .7f..2.5f) { "%.2f".format(it) }
                SwitchRow("斜体", layer.b("italic")) { state.update(layer.with("italic" to it)) }
                SwitchRow("竖排（每个字一行）", layer.b("vertical")) { state.update(layer.with("vertical" to it)) }
                SwitchRow("英文全大写", layer.b("upper")) { state.update(layer.with("upper" to it)) }
                ColorRow("颜色", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                ColorRow("渐变到", layer.color("fill2"), accent, allowNone = true) { state.update(layer.with("fill2" to it)) }
                SectionLabel("描边与底色")
                SliderRow(state, layer, "textStroke", "描边粗细", 0f..8f)
                if (layer.f("textStroke") > 0f) ColorRow("描边颜色", layer.color("textStrokeColor"), accent) { state.update(layer.with("textStrokeColor" to it)) }
                ColorRow("文字底色", layer.color("bgColor"), accent, allowNone = true) { state.update(layer.with("bgColor" to it)) }
                if (layer.color("bgColor") != 0L) SliderRow(state, layer, "bgPad", "底色边距", 0f..40f)
                SectionLabel("投影")
                ColorRow("投影颜色", layer.color("shadow"), accent, allowNone = true) { state.update(layer.with("shadow" to it)) }
                SliderRow(state, layer, "shadowBlur", "投影模糊", 0f..60f)
                SliderRow(state, layer, "shadowX", "投影 X", -30f..30f)
                SliderRow(state, layer, "shadowY", "投影 Y", -30f..30f)
            }
            LayerKind.RECT, LayerKind.ELLIPSE -> {
                SectionLabel("填充")
                ColorRow("颜色", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                ColorRow("渐变到", layer.color("fill2"), accent, allowNone = true) { state.update(layer.with("fill2" to it)) }
                if (layer.color("fill2") != 0L) SliderRow(state, layer, "gradAngle", "渐变角度", 0f..360f) { "${it.roundToInt()}°" }
                if (layer.kind == LayerKind.RECT) SliderRow(state, layer, "radius", "圆角", 0f..200f)
                SectionLabel("描边")
                SliderRow(state, layer, "stroke", "粗细", 0f..20f)
                ColorRow("描边颜色", layer.color("strokeColor"), accent) { state.update(layer.with("strokeColor" to it)) }
            }
            LayerKind.IMAGE -> {
                SectionLabel("图片")
                Chip("换一张图片", false, onClick = onPickImage)
                ChoiceRow("填充方式", listOf("crop" to "裁切铺满", "fit" to "完整显示"), layer.s("fit")) { state.update(layer.with("fit" to it)) }
                SliderRow(state, layer, "radius", "圆角", 0f..400f)
                SliderRow(state, layer, "stroke", "描边", 0f..20f)
                ColorRow("描边颜色", layer.color("strokeColor"), accent) { state.update(layer.with("strokeColor" to it)) }
            }
            LayerKind.COVER -> {
                SectionLabel("封面")
                SliderRow(state, layer, "radius", "圆角（拉满变圆形）", 0f..400f)
                SliderRow(state, layer, "stroke", "描边", 0f..20f)
                ColorRow("描边颜色", layer.color("strokeColor"), accent) { state.update(layer.with("strokeColor" to it)) }
            }
            LayerKind.LYRICS -> {
                SectionLabel("歌词（LyricKt 逐字）")
                SliderRow(state, layer, "lyricSize", "字号", 10f..60f)
                SliderRow(state, layer, "lyricAlign", "当前句位置", .15f..(.85f)) { "${(it * 100).roundToInt()}%" }
                SliderRow(state, layer, "fade", "边缘模糊淡出", 0f..120f)
                SwitchRow("自定义颜色", layer.b("tintOn")) { state.update(layer.with("tintOn" to it)) }
                if (layer.b("tintOn")) {
                    ColorRow("歌词颜色", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                    SwitchRow("发光", layer.b("glow")) { state.update(layer.with("glow" to it)) }
                }
            }
            LayerKind.PROGRESS -> {
                SectionLabel("进度条")
                ChoiceRow("样式", listOf("line" to "线条", "ticks" to "刻度", "dots" to "圆点", "ring" to "圆环"), layer.s("pstyle")) { state.update(layer.with("pstyle" to it)) }
                SliderRow(state, layer, "thickness", "粗细", 1f..20f)
                ColorRow("已播放", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                ColorRow("未播放", layer.color("fill2"), accent) { state.update(layer.with("fill2" to it)) }
                SwitchRow("显示时间", layer.b("times")) { state.update(layer.with("times" to it)) }
            }
            LayerKind.CONTROLS -> {
                SectionLabel("播放按钮")
                ChoiceRow("样式", listOf("filled" to "实心", "outline" to "描边", "glass" to "玻璃", "plain" to "纯图标"), layer.s("cstyle")) { state.update(layer.with("cstyle" to it)) }
                ColorRow("主色", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                ColorRow("图标色（实心时）", layer.color("iconColor"), accent) { state.update(layer.with("iconColor" to it)) }
            }
            LayerKind.SPECTRUM -> {
                SectionLabel("频谱")
                ChoiceRow("形状", SpectrumShapes, layer.s("shape")) { state.update(layer.with("shape" to it)) }
                SliderRow(state, layer, "bars", "条数", 16f..160f, step = 4f) { it.roundToInt().toString() }
                ChoiceRow("颜色", listOf("cover" to "封面取色", "rainbow" to "彩虹", "white" to "白色", "custom" to "自定义"), layer.s("specColor")) { state.update(layer.with("specColor" to it)) }
                if (layer.s("specColor") == "custom") ColorRow("频谱颜色", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                if (layer.s("shape") == "circle") {
                    SwitchRow("中间显示封面", layer.b("showCover")) { state.update(layer.with("showCover" to it)) }
                    SwitchRow("封面跟着低音跳", layer.f("specPulse") > 0f) { state.update(layer.with("specPulse" to if (it) 1f else 0f)) }
                }
                SwitchRow("画面震动（震屏）", layer.f("specShake") > 0f) { state.update(layer.with("specShake" to if (it) 1f else 0f)) }
                if (layer.f("specShake") > 0f) SliderRow(state, layer, "specShake", "震动幅度", .1f..3f) { "${(it * 100).roundToInt()}%" }
                Text("频率范围、灵敏度在设置 › 锁屏播放 › 律动频谱里统一调。", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
            LayerKind.BACKDROP -> {
                SectionLabel("背景")
                ChoiceRow("类型", listOf("flow" to "流动光", "blur" to "模糊封面", "cover" to "封面原图", "color" to "纯色"), layer.s("mode")) { state.update(layer.with("mode" to it)) }
                if (layer.s("mode") == "color") ColorRow("颜色", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                SliderRow(state, layer, "dim", "压暗", 0f..1f) { "${(it * 100).roundToInt()}%" }
            }
            LayerKind.CLOCK -> {
                SectionLabel("表盘")
                ChoiceRow("表盘样式", ClockFaces, layer.s("face")) { state.update(layer.with("face" to it)) }
                SwitchRow("秒针（平滑走动）", layer.b("seconds")) { state.update(layer.with("seconds" to it)) }
                SliderRow(state, layer, "thickness", "指针粗细", 1f..12f)
                ColorRow("指针和刻度", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                if (layer.b("seconds")) ColorRow("秒针", layer.color("fill2"), accent) { state.update(layer.with("fill2" to it)) }
            }
            LayerKind.VINYL -> {
                SectionLabel("唱片")
                SwitchRow("播放时转动", layer.b("spin")) { state.update(layer.with("spin" to it)) }
                SliderRow(state, layer, "label", "中间封面大小", .15f..(.8f)) { "${(it * 100).roundToInt()}%" }
                ColorRow("盘面颜色", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
            }
            LayerKind.GLOW -> {
                SectionLabel("光斑")
                SwitchRow("用封面主色", layer.b("coverTint")) { state.update(layer.with("coverTint" to it)) }
                ColorRow(if (layer.b("coverTint")) "颜色（只取透明度）" else "颜色", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                SliderRow(state, layer, "softness", "柔和度", .05f..1f) { "${(it * 100).roundToInt()}%" }
            }
            LayerKind.LINE -> {
                SectionLabel("线条")
                SliderRow(state, layer, "thickness", "粗细", .5f..20f)
                SwitchRow("虚线", layer.b("dash")) { state.update(layer.with("dash" to it)) }
                ColorRow("颜色", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
            }
            LayerKind.ANIME -> {
                SectionLabel("二次元场景")
                ChoiceRow("场景", AnimeThemes.options.map { it.id to it.label }, layer.s("scene")) { state.update(layer.with("scene" to it)) }
                SwitchRow("夜晚版本", layer.b("night")) { state.update(layer.with("night" to it)) }
                SwitchRow("动态效果（花瓣、星光、云）", layer.b("motion")) { state.update(layer.with("motion" to it)) }
            }
            LayerKind.POLY -> {
                SectionLabel("多边形")
                SliderRow(state, layer, "sides", "边数 / 角数", 3f..12f, step = 1f) { it.roundToInt().toString() }
                SwitchRow("星形", layer.b("star")) { state.update(layer.with("star" to it)) }
                if (layer.b("star")) SliderRow(state, layer, "inner", "内角深度", .1f..(.95f)) { "${(it * 100).roundToInt()}%" }
                ColorRow("填充", layer.color("fill"), accent) { state.update(layer.with("fill" to it)) }
                ColorRow("渐变到", layer.color("fill2"), accent, allowNone = true) { state.update(layer.with("fill2" to it)) }
                if (layer.color("fill2") != 0L) SliderRow(state, layer, "gradAngle", "渐变角度", 0f..360f) { "${it.roundToInt()}°" }
                SliderRow(state, layer, "stroke", "描边", 0f..20f)
                ColorRow("描边颜色", layer.color("strokeColor"), accent) { state.update(layer.with("strokeColor" to it)) }
            }
        }
        SectionLabel("变换")
        SliderRow(state, layer, "x", "X", -CanvasW / 2..CanvasW * 1.5f)
        SliderRow(state, layer, "y", "Y", -CanvasH / 4..CanvasH * 1.25f)
        SliderRow(state, layer, "w", "宽", 8f..1200f)
        SliderRow(state, layer, "h", "高", 8f..1600f)
        SliderRow(state, layer, "rot", "旋转", -180f..180f) { "${it.roundToInt()}°" }
        SliderRow(state, layer, "opacity", "不透明度", 0f..1f) { "${(it * 100).roundToInt()}%" }
        ChoiceRow("混合模式", BlendChoices, layer.s("blend")) { state.update(layer.with("blend" to it)) }
        Spacer(Modifier.height(16.dp))
    }
}

private val IntroChoices = listOf(
    "none" to "无", "fade" to "淡入", "up" to "上浮", "down" to "下落", "left" to "左侧滑入", "right" to "右侧滑入",
    "zoom" to "放大", "pop" to "弹出", "spin" to "旋入", "blur" to "模糊变清晰", "wipe" to "擦除显现",
)

internal val SpectrumShapes = listOf("circle" to "环形", "bars" to "条形", "mirror" to "镜像", "wave" to "波形", "dots" to "点阵")

// ================================================================ 动画（类 AE 的预设 + 音频驱动）

@Composable
private fun MotionPanel(state: DesignerState) {
    val layer = state.layer
    Column(Modifier.fillMaxSize().pageVerticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp)) {
        if (layer == null) {
            Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) { Text("先在画布上选中一个元素", color = Muted) }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("入场动画（亮屏时播一次）", Modifier.weight(1f))
            Chip("重播", false) { state.introKey++ }
        }
        ChoiceRow("效果", IntroChoices, layer.s("intro")) { state.update(layer.with("intro" to it)); state.introKey++ }
        if (layer.s("intro") != "none") {
            SliderRow(state, layer, "introDelay", "延迟", 0f..3f) { "%.2f 秒".format(it) }
            SliderRow(state, layer, "introDur", "时长", .1f..2.5f) { "%.2f 秒".format(it) }
        }
        Chip("所有图层从上到下依次入场", false) {
            val order = state.design.layers.filter { it.kind != LayerKind.BACKDROP }.sortedBy { it.f("y") }.map { it.id }
            state.commit(
                state.design.copy(
                    layers = state.design.layers.map { l ->
                        val i = order.indexOf(l.id)
                        if (i < 0) l else l.with("intro" to (if (l.s("intro") == "none") "up" else l.s("intro")), "introDelay" to i * .08f)
                    },
                ),
            )
            state.introKey++
        }
        SectionLabel("循环动画")
        ChoiceRow(
            "效果",
            listOf(
                "none" to "无", "spin" to "旋转", "pulse" to "脉冲", "breathe" to "呼吸", "float" to "漂浮", "swing" to "摇摆",
                "bounce" to "弹跳", "drift" to "平移", "fade" to "闪烁", "shake" to "抖动",
            ),
            layer.s("anim"),
        ) { state.update(layer.with("anim" to it)) }
        if (layer.s("anim") != "none") {
            SliderRow(state, layer, "animSpeed", "速度", .1f..4f) { "%.1f×".format(it) }
            SliderRow(state, layer, "animAmount", "幅度", 0f..1f) { "${(it * 100).roundToInt()}%" }
        }
        SectionLabel("跟随音乐")
        ChoiceRow(
            "反应",
            listOf("none" to "无", "scale" to "缩放", "opacity" to "明暗", "y" to "跳起", "rotate" to "转动", "shake" to "震动"),
            layer.s("react"),
        ) { state.update(layer.with("react" to it)) }
        if (layer.s("react") != "none") {
            ChoiceRow("听哪一段", listOf("bass" to "低音", "mid" to "中音", "high" to "高音", "level" to "整体音量", "beat" to "鼓点"), layer.s("reactBand")) {
                state.update(layer.with("reactBand" to it))
            }
            SliderRow(state, layer, "reactAmount", "强度", 0f..2f) { "${(it * 100).roundToInt()}%" }
        }
        Text("点顶栏 ▶ 实机预览，跟着正在播放的歌看效果。", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

// ================================================================ 滤镜（类 PS 的调整）

@Composable
private fun FilterPanel(state: DesignerState) {
    val layer = state.layer
    Column(Modifier.fillMaxSize().pageVerticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp)) {
        if (layer == null) {
            Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) { Text("先在画布上选中一个元素", color = Muted) }
            return@Column
        }
        SectionLabel("蒙版")
        ChoiceRow("形状蒙版", MaskChoices, layer.s("mask")) { state.update(layer.with("mask" to it)) }
        ChoiceRow("渐隐蒙版", FadeChoices, layer.s("maskFade")) { state.update(layer.with("maskFade" to it)) }
        if (layer.s("maskFade") != "none") SliderRow(state, layer, "maskAmount", "渐隐范围", .05f..(.95f)) { "${(it * 100).roundToInt()}%" }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("滤镜调整（Android 12 及以上生效）", Modifier.weight(1f))
            Chip("复位", false) {
                state.update(layer.with("blur" to 0f, "bright" to 0f, "contrast" to 1f, "sat" to 1f, "hue" to 0f))
            }
        }
        SliderRow(state, layer, "blur", "高斯模糊", 0f..80f)
        SliderRow(state, layer, "bright", "亮度", -1f..1f) { "%+.0f".format(it * 100) }
        SliderRow(state, layer, "contrast", "对比度", 0f..2.5f) { "${(it * 100).roundToInt()}%" }
        SliderRow(state, layer, "sat", "饱和度", 0f..3f) { "${(it * 100).roundToInt()}%" }
        SliderRow(state, layer, "hue", "色相", -180f..180f) { "${it.roundToInt()}°" }
        SectionLabel("快捷滤镜")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val looks = listOf(
                "黑白" to listOf("sat" to 0f, "contrast" to 1.15f),
                "复古" to listOf("sat" to .6f, "hue" to 12f, "contrast" to .9f, "bright" to .05f),
                "冷调" to listOf("hue" to -18f, "sat" to 1.1f),
                "暖调" to listOf("hue" to 14f, "sat" to 1.2f),
                "高对比" to listOf("contrast" to 1.6f, "sat" to 1.3f),
                "褪色" to listOf("contrast" to .7f, "bright" to .12f, "sat" to .7f),
                "梦幻" to listOf("blur" to 6f, "bright" to .1f, "sat" to 1.3f),
            )
            looks.forEach { (label, values) ->
                Chip(label, false) {
                    state.update(layer.with("blur" to 0f, "bright" to 0f, "contrast" to 1f, "sat" to 1f, "hue" to 0f).with(*values.map { it.first to (it.second as Any) }.toTypedArray()))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ================================================================ 小部件

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    if (miuixStyle() || couiStyle()) {
        VendorChip(label, selected, onClick = onClick)
        return
    }
    Text(
        label, color = if (selected && !iosLook()) Color.Black else Color.White, fontSize = 13.sp,
        modifier = Modifier.glassPlate(if (selected) Accent else Color.White.copy(alpha = .09f), shape = RoundedCornerShape(50), live = false)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun ChoiceRow(label: String, options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    if (iosLook()) return IosOptionRow(
        label, options, value, onPick, padding = androidx.compose.foundation.layout.PaddingValues(top = 8.dp, bottom = 4.dp),
        titleStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp), titleColor = Color.White.copy(alpha = .8f),
    )
    Column(Modifier.padding(top = 6.dp)) {
        Text(label, color = Color.White.copy(alpha = .8f), fontSize = 13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (key, text) -> Chip(text, key == value) { onPick(key) } }
        }
    }
}

@Composable
private fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(alpha = .8f), fontSize = 13.sp, modifier = Modifier.weight(1f))
        OlbyineSwitch(value, onChange)
    }
}

@Composable
private fun TextRow(value: String, onChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    GlassTextField(text, { text = it; onChange(it) }, "输入文字，可以插入下面的动态内容", maxLines = 6)
}

/** 带数值显示的滑杆：拖动时实时更新画布，松手才记一步撤销。 */
@Composable
private fun SliderRow(
    state: DesignerState,
    layer: DesignLayer,
    key: String,
    label: String,
    range: ClosedFloatingPointRange<Float>,
    step: Float = 0f,
    format: (Float) -> String = { if (abs(it) >= 10f) it.roundToInt().toString() else "%.1f".format(it) },
) {
    val value = layer.f(key).coerceIn(range.start, range.endInclusive)
    Column(Modifier.padding(top = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White.copy(alpha = .8f), fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(format(layer.f(key)), color = if (iosLook()) Muted else Accent, fontSize = 12.sp)
        }
        OlbyineSlider(
            value = value,
            onValueChange = { raw ->
                val v = if (step > 0f) (raw / step).roundToInt() * step else raw
                val stored: Any = if (key == "weight" || key == "bars" || key == "sides") v.roundToInt().toLong() else v
                state.design.layer(layer.id)?.let { state.updateLive(it.with(key to stored)) }
            },
            onValueChangeFinished = { state.end() },
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ColorRow(label: String, color: Long, accent: Color, allowNone: Boolean = false, onPick: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val glasmio = LocalGlasmio.current
    // 打开过就留着，收起的动画才放得完
    var opened by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { open = true; opened = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(alpha = .8f), fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (color == 0L && allowNone) {
            Text("无", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp))
        } else {
            if (glasmio && allowNone) Text(
                "清除", color = accent, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onPick(0L) }.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Text("#%08X".format(color and 0xFFFFFFFFL), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
        }
        if (glasmio) GlasmioColorWell(Color(color), { open = true; opened = true }, "选择颜色：$label", Modifier.size(30.dp))
        else Box(Modifier.size(26.dp).clip(CircleShape).checker().background(Color(color)).border(1.dp, Color.White.copy(alpha = .3f), CircleShape))
    }
    if (glasmio) {
        if (opened) ColorSheet(
            visible = open,
            title = label,
            color = Color(if (color == 0L) 0xFFFFFFFFL else color),
            onPick = { onPick(it.toArgb().toLong() and 0xFFFFFFFFL) },
            onDismiss = { open = false },
        )
        return
    }
    if (open) ColorPickerDialog(color, accent, allowNone, onDismiss = { open = false }) {
        open = false
        onPick(it)
    }
}

private fun Modifier.checker(): Modifier = this.then(
    Modifier.background(Brush.linearGradient(listOf(Color(0xFF888888), Color(0xFFCCCCCC), Color(0xFF888888)))),
)

/** HSV 取色器：饱和度 / 明度面板 + 色相条 + 透明度 + 十六进制输入 + 常用色。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorPickerDialog(initial: Long, accent: Color, allowNone: Boolean, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val start = Color(if (initial == 0L) 0xFFFFFFFFL else initial)
    val hsv = remember {
        FloatArray(3).also { android.graphics.Color.colorToHSV(start.toArgb(), it) }
    }
    var hue by remember { mutableStateOf(hsv[0]) }
    var sat by remember { mutableStateOf(hsv[1]) }
    var value by remember { mutableStateOf(hsv[2]) }
    var alpha by remember { mutableStateOf(start.alpha) }
    val current = Color.hsv(hue, sat, value, alpha)
    var hex by remember(current) { mutableStateOf("%08X".format(current.toArgb())) }
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = "选择颜色",
        confirmButton = { GlassTextButton(onClick = { onPick(current.toArgb().toLong() and 0xFFFFFFFFL) }) { Text("确定") } },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(12.dp))
                    .pointerInput(Unit) {
                        detectDragGestures(onDragStart = { o ->
                            sat = (o.x / size.width).coerceIn(0f, 1f); value = 1f - (o.y / size.height).coerceIn(0f, 1f)
                        }) { change, _ ->
                            sat = (change.position.x / size.width).coerceIn(0f, 1f)
                            value = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val p = Offset(sat * size.width, (1f - value) * size.height)
                    drawCircle(Color.White, 9.dp.toPx(), p, style = Stroke(2.5.dp.toPx()))
                }
            }
            Spacer(Modifier.height(12.dp))
            GradientBar(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }), hue / 360f) { hue = (it * 360f).coerceIn(0f, 359.9f) }
            Spacer(Modifier.height(10.dp))
            GradientBar(Brush.horizontalGradient(listOf(current.copy(alpha = 0f), current.copy(alpha = 1f))), alpha) { alpha = it }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).checker().background(current))
                Spacer(Modifier.width(10.dp))
                GlassTextField(
                    hex,
                    { text ->
                        hex = text.uppercase().filter { it in "0123456789ABCDEF" }.take(8)
                        val parsed = hex.toLongOrNull(16)
                        if (parsed != null && (hex.length == 6 || hex.length == 8)) {
                            val argb = if (hex.length == 6) 0xFF000000L or parsed else parsed
                            val out = FloatArray(3)
                            android.graphics.Color.colorToHSV(argb.toInt(), out)
                            hue = out[0]; sat = out[1]; value = out[2]
                            alpha = ((argb ushr 24) and 0xFF) / 255f
                        }
                    },
                    "色值 #",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val swatches = listOf(
                    accent, Color.White, Color(0xFFB0B0B5), Color(0xFF2B2B30), Color.Black, Color(0xFFFF3B30), Color(0xFFFF9500), Color(0xFFFFD60A),
                    Color(0xFF34C759), Color(0xFF30D5C8), Color(0xFF0A84FF), Color(0xFF5E5CE6), Color(0xFFBF5AF2), Color(0xFFFF2D55), Color(0xFFF1E8D8), Color(0xFF3CFF84),
                )
                swatches.forEach { swatch ->
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(swatch).border(1.dp, Color.White.copy(alpha = .25f), CircleShape).clickable {
                            val out = FloatArray(3)
                            android.graphics.Color.colorToHSV(swatch.toArgb(), out)
                            hue = out[0]; sat = out[1]; value = out[2]; alpha = 1f
                        },
                    )
                }
            }
            if (allowNone) PillButton("不用颜色", { onPick(0L) }, Modifier.padding(top = 12.dp).align(Alignment.CenterHorizontally), style = PillStyle.TONAL)
        }
    }
}

@Composable
private fun GradientBar(brush: Brush, position: Float, onChange: (Float) -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(11.dp)).checker()
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { onChange((it.x / size.width).coerceIn(0f, 1f)) }) { change, _ ->
                    onChange((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(brush)
            val x = position.coerceIn(0f, 1f) * size.width
            drawCircle(Color.White, size.height / 2 - 1.dp.toPx(), Offset(x.coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2), style = Stroke(2.5.dp.toPx()))
        }
    }
}

@Suppress("unused")
private fun distance(a: Offset, b: Offset) = hypot(a.x - b.x, a.y - b.y)
