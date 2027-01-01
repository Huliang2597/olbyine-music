package com.olbyine.music.ui

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** 弹窗正在消失时不再接触摸，点按直接落到底下的页面 */
internal fun Window.passTouches(pass: Boolean) {
    val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    if (pass == (attributes.flags and flag != 0)) return
    if (pass) addFlags(flag) else clearFlags(flag)
}

/** 配合 [DialogStage]：窗口铺满屏幕，安全区和键盘由里面自己避让 */
internal val StageDialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

/**
 * 对话框的舞台：窗口铺满屏幕，压暗画在窗口里面。
 * 不能用窗口自带的压暗做渐变：每改一次压暗值，系统都要重新协商一遍窗口，还得停下来等渲染线程，
 * 动画期间每帧都来一次，处理器和显卡都闲着也会卡。
 * [onReady] 在窗口真正画出第一帧之后才来。建窗口、排内容要花几十毫秒，入场动画先跑起来的话，开头一段就被跳过去了。
 */
@Composable
internal fun DialogStage(
    hostView: View,
    blur: Boolean,
    bottom: Boolean,
    dim: Float? = null,
    /** 已经开始关了：触摸放给底下的页面，不用等动画播完才能点 */
    leaving: Boolean = false,
    onDismiss: () -> Unit,
    onReady: () -> Unit,
    progress: () -> Float,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window
    val maxDim = dim ?: if (blur) .22f else .42f
    val latest by rememberUpdatedState(progress)
    val dismiss by rememberUpdatedState(onDismiss)
    DisposableEffect(window, hostView) {
        window?.coverScreen(view, hostView)
        onDispose { }
    }
    DisposableEffect(window, leaving) {
        if (leaving) window?.passTouches(true)
        onDispose { if (leaving) window?.passTouches(false) }
    }
    LaunchedEffect(view) {
        repeat(2) { withFrameNanos { } }
        onReady()
    }
    if (blur) WindowBlurBehind(36.dp, progress)
    Box(Modifier.fillMaxSize()) {
        Spacer(
            Modifier.matchParentSize()
                .graphicsLayer {
                    alpha = latest().coerceIn(0f, 1f) * maxDim
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawBehind { drawRect(Color.Black) }
                .pointerInput(Unit) { detectTapGestures { dismiss() } },
        )
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = if (bottom) Alignment.BottomCenter else Alignment.Center,
        ) { content() }
    }
}

/** 最淡也留 1/255：肉眼看不见，但显卡在动画开始前就把面板完整画过一遍，要编译、要上传的都先做完 */
internal fun stageAlpha(progress: Float): Float = progress.coerceIn(1f / 255f, 1f)

/** 面板自己占的地方不算「点空白处」 */
internal fun Modifier.blockStageTaps(): Modifier = pointerInput(Unit) { }

/** 在窗口显示之前一次设好，之后整个动画不再动窗口 */
@Suppress("DEPRECATION")
private fun Window.coverScreen(view: View, hostView: View) {
    setWindowAnimations(0)
    setDimAmount(0f)
    clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    decorView.setPadding(0, 0, 0, 0)
    addFlags(
        WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR,
    )
    statusBarColor = android.graphics.Color.TRANSPARENT
    navigationBarColor = android.graphics.Color.TRANSPARENT
    isStatusBarContrastEnforced = false
    isNavigationBarContrastEnforced = false
    setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
    attributes = attributes.apply {
        width = WindowManager.LayoutParams.MATCH_PARENT
        height = WindowManager.LayoutParams.MATCH_PARENT
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        hostView.activityWindow()?.let { followRefresh(it.attributes) }
    }
    // 铺满屏幕的窗口会接管状态栏，图标颜色和显隐都照着下面那个窗口来
    val bars = WindowCompat.getInsetsController(this, view)
    hostView.hostWindow()?.let { host ->
        val below = WindowCompat.getInsetsController(host, hostView)
        bars.isAppearanceLightStatusBars = below.isAppearanceLightStatusBars
        bars.isAppearanceLightNavigationBars = below.isAppearanceLightNavigationBars
        bars.systemBarsBehavior = below.systemBarsBehavior
    }
    ViewCompat.getRootWindowInsets(hostView)?.let { insets ->
        for (type in intArrayOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars())) {
            if (!insets.isVisible(type)) bars.hide(type)
        }
    }
}

/** 这个视图所在的窗口：对话框、底部面板用它们自己的，其它是页面的 */
internal fun View.hostWindow(): Window? {
    var above = parent
    while (above != null) {
        if (above is DialogWindowProvider) return above.window
        above = above.parent
    }
    return activityWindow()
}

internal fun View.activityWindow(): Window? {
    var base = context
    while (base is ContextWrapper) {
        if (base is Activity) return base.window
        base = base.baseContext
    }
    return null
}
