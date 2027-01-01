package com.olbyine.music.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olbyine.music.data.LocalNetwork

/** 安卓 17：第一次要连局域网里的电视、NAS、音乐服务器时，先说明用途，再请系统授权。 */
@Composable
internal fun LocalNetworkHost() {
    if (Build.VERSION.SDK_INT < 37) return
    LifecycleStartEffect(Unit) {
        LocalNetwork.hostShown()
        onStopOrDispose { LocalNetwork.hostHidden() }
    }
    val pending by LocalNetwork.request.collectAsStateWithLifecycle()
    if (pending == null) return
    val context = LocalContext.current
    var askedAt by remember { mutableLongStateOf(0L) }
    // 系统不再弹窗时，得到应用信息里开
    var manual by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val instant = SystemClock.elapsedRealtime() - askedAt < 400
        val blocked = activityOf(context)?.shouldShowRequestPermissionRationale(LocalNetwork.PERMISSION) == false
        if (!ok && instant && blocked) manual = true else LocalNetwork.answer(ok)
    }
    LifecycleResumeEffect(pending) {
        if (LocalNetwork.allowed()) LocalNetwork.answer(true)
        onPauseOrDispose { }
    }
    GlassDialog(
        onDismissRequest = { LocalNetwork.answer(false) },
        title = "允许连接局域网设备",
        confirmButton = {
            GlassTextButton(
                onClick = {
                    if (manual) runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } else {
                        askedAt = SystemClock.elapsedRealtime()
                        launcher.launch(LocalNetwork.PERMISSION)
                    }
                },
            ) { Text(if (manual) "去设置" else "继续") }
        },
        dismissButton = { GlassTextButton(onClick = { LocalNetwork.answer(false) }) { Text("暂不") } },
        text = {
            Text(
                if (manual) "系统不再弹出询问了。请在应用信息 → 权限里允许「附近的设备」，再回到这里。"
                else "从安卓 17 起，连接家里的电视、NAS、Navidrome 和 WebDAV 服务器要先得到允许。接下来系统会询问「附近的设备」权限，Olbyine 只用它连接你添加或选中的设备。",
            )
        },
    )
}

private tailrec fun activityOf(context: Context): Activity? = when (context) {
    is Activity -> context
    is ContextWrapper -> activityOf(context.baseContext)
    else -> null
}
