package com.olbyine.music.ui

import android.app.Activity
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.Track
import com.olbyine.music.data.tags.SourceEdit
import com.olbyine.music.data.tags.sourceEditObstacle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 「编辑歌曲信息」要用到的操作，由 MainViewModel 提供 */
internal class TrackEditor(
    val loadCover: suspend (Uri) -> ByteArray,
    val save: (track: Track, title: String, artist: String, album: String, cover: ByteArray?) -> Unit,
    val writeSource: suspend (track: Track, title: String, artist: String, album: String, cover: ByteArray?) -> SourceEdit,
    val allowFolder: (folder: Uri, track: Track) -> Boolean,
)

private class PickedCover(val bytes: ByteArray, val preview: ImageBitmap)

@Composable
internal fun TrackEditDialog(track: Track, editor: TrackEditor, onDismiss: () -> Unit) {
    var title by remember(track.id) { mutableStateOf(track.title) }
    var artist by remember(track.id) { mutableStateOf(track.artist) }
    var album by remember(track.id) { mutableStateOf(track.album) }
    var cover by remember(track.id) { mutableStateOf<PickedCover?>(null) }
    var writing by remember(track.id) { mutableStateOf(false) }
    var problem by remember(track.id) { mutableStateOf<String?>(null) }
    var folder by remember(track.id) { mutableStateOf<SourceEdit.PickFolder?>(null) }
    var finished by remember(track.id) { mutableStateOf(false) }
    val obstacle = remember(track.uri, track.displayName) { track.sourceEditObstacle() }
    val scope = rememberCoroutineScope()

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            problem = null
            runCatching {
                val bytes = editor.loadCover(uri)
                PickedCover(bytes, withContext(Dispatchers.Default) { preview(bytes) })
            }.onSuccess { cover = it }.onFailure { problem = "这张图片用不了：${it.message ?: "读取失败"}" }
        }
    }

    // 系统问过一次之后还是不让写，就不再反复弹窗
    var ask: (SourceEdit.Ask) -> Unit = {}
    val write: (Boolean) -> Unit = { asked ->
        writing = true
        problem = null
        scope.launch {
            when (val result = editor.writeSource(track, title, artist, album, cover?.bytes)) {
                SourceEdit.Done, SourceEdit.Unchanged -> finished = true
                is SourceEdit.Ask -> if (asked) problem = "系统没有允许修改，源文件没有改动" else {
                    ask(result)
                    return@launch
                }
                is SourceEdit.PickFolder -> {
                    folder = result
                    problem = "需要你再选一次这首歌所在的文件夹，系统才允许修改里面的文件"
                }
                is SourceEdit.Failed -> problem = result.reason
            }
            writing = false
        }
    }
    val currentWrite by rememberUpdatedState(write)
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { answer ->
        if (answer.resultCode == Activity.RESULT_OK) {
            currentWrite(true)
        } else {
            writing = false
            problem = "没有允许修改，源文件没有改动"
        }
    }
    ask = { request ->
        runCatching { consent.launch(IntentSenderRequest.Builder(request.request).build()) }.onFailure {
            writing = false
            problem = "系统没有弹出修改许可，源文件没有改动"
        }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        when {
            uri == null -> Unit
            editor.allowFolder(uri, track) -> {
                folder = null
                currentWrite(true)
            }
            else -> problem = "这首歌不在刚才选的文件夹里，请选它所在的文件夹"
        }
    }

    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = "编辑歌曲信息",
        confirmButton = {
            val close = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(onClick = {
                editor.save(track, title, artist, album, cover?.bytes)
                close()
            }, enabled = title.isNotBlank() && !writing) { Text("保存") }
        },
        dismissButton = {
            val close = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(onClick = close) { Text("取消") }
        },
    ) {
        val close = LocalGlassDialogDismiss.current ?: onDismiss
        androidx.compose.runtime.LaunchedEffect(finished) { if (finished) close() }
        val colors = MaterialTheme.colorScheme
        val pickImage = {
            runCatching { imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                .onFailure { problem = "打不开系统的图片选择" }
            Unit
        }
        Column(Modifier.heightIn(max = 520.dp).pageVerticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(92.dp).clip(RoundedCornerShape(16.dp)).clickable(enabled = !writing, onClickLabel = "更换封面", onClick = pickImage)) {
                    Crossfade(cover, animationSpec = tween(OlbyineTokens.Motion.standardMs), label = "edit-cover") { picked ->
                        if (picked == null) TrackArtwork(track, Modifier.fillMaxSize(), 16.dp, decodeEdge = 512)
                        else Image(picked.preview, "新封面", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(5.dp).size(26.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)),
                        contentAlignment = Alignment.Center,
                    ) { StyledIcon(Icons.Rounded.Image, null, Modifier.size(15.dp), tint = Color.White) }
                }
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        track.displayName, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("更换封面", pickImage, style = PillStyle.TONAL, enabled = !writing, height = 34.dp, horizontalPadding = 14.dp)
                        AnimatedVisibility(cover != null) {
                            PillButton("还原", { cover = null }, style = PillStyle.TONAL, enabled = !writing, height = 34.dp, horizontalPadding = 14.dp)
                        }
                    }
                }
            }
            OlbyineTextField(title, { title = it }, "歌曲名")
            OlbyineTextField(artist, { artist = it }, "艺术家")
            OlbyineTextField(album, { album = it }, "专辑")
            val pick = folder
            PillButton(
                when {
                    writing -> "正在写入…"
                    pick != null -> "选择所在的文件夹"
                    else -> "写入源文件"
                },
                { if (pick != null) runCatching { folderPicker.launch(pick.start) }.onFailure { problem = "打不开系统的文件夹选择" } else write(false) },
                Modifier.fillMaxWidth().padding(top = 4.dp),
                icon = if (pick != null) Icons.Rounded.Folder else Icons.Rounded.AudioFile,
                style = PillStyle.TONAL,
                enabled = obstacle == null && title.isNotBlank() && !writing,
            )
            AnimatedVisibility(problem != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                val shown = remember { mutableStateOf("") }
                problem?.let { shown.value = it }
                Text(shown.value, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = colors.error, textAlign = TextAlign.Start)
            }
            Text(
                obstacle ?: "把上面的内容直接改进音频文件里，换个播放器也能看到；声音、歌词和其它信息都不变。点「保存」只改 Olbyine 里的显示。",
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Start,
            )
        }
    }
}

private fun preview(bytes: ByteArray): ImageBitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (minOf(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= 384) options.inSampleSize *= 2
    return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)) { "图片打不开" }.asImageBitmap()
}
