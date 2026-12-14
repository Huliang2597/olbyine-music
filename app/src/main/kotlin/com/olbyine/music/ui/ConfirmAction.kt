package com.olbyine.music.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
internal fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmButton = {
            val close = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(destructive = true, onClick = {
                onConfirm()
                close()
            }) { Text(confirmLabel) }
        },
        dismissButton = {
            val close = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(onClick = close) { Text("取消") }
        },
    ) { Text(message) }
}