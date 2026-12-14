package com.olbyine.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.ArtistAvatars
import kotlinx.coroutines.CancellationException

@Composable
internal fun ArtistSelectionDialog(
    artists: List<Pair<Long?, String>>,
    onDismissRequest: () -> Unit,
    onSelect: (Long?, String) -> Unit,
    title: String = "选择作曲人",
) {
    LaunchedEffect(artists) {
        try {
            ArtistAvatars.resolve?.invoke(artists.map { it.second })
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
        }
    }
    OlbyineDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismissRequest) { Text("取消") } },
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()).padding(top = 2.dp)) {
            artists.forEach { (id, name) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                        onDismissRequest()
                        onSelect(id, name)
                    }.padding(horizontal = 10.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val avatar = ArtistAvatars.get(name)
                    if (avatar != null) {
                        UrlImage("$avatar?param=100y100", Modifier.size(38.dp).clip(CircleShape))
                    } else {
                        Box(
                            Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = .14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(name.trim().take(1).ifBlank { "音" }, style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        Text("点击进入主页", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .8f))
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f))
                }
            }
        }
    }
}
