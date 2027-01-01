package com.olbyine.music.ui

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.AddCircle
import top.yukonga.miuix.kmp.icon.extended.AddFolder
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Background
import top.yukonga.miuix.kmp.icon.extended.Backup
import top.yukonga.miuix.kmp.icon.extended.Blocklist
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.Clear
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.CloudFill
import top.yukonga.miuix.kmp.icon.extended.Community
import top.yukonga.miuix.kmp.icon.extended.Contacts
import top.yukonga.miuix.kmp.icon.extended.Copy
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.icon.extended.Edit
import top.yukonga.miuix.kmp.icon.extended.Email
import top.yukonga.miuix.kmp.icon.extended.ExpandMore
import top.yukonga.miuix.kmp.icon.extended.Favorites
import top.yukonga.miuix.kmp.icon.extended.FavoritesFill
import top.yukonga.miuix.kmp.icon.extended.File
import top.yukonga.miuix.kmp.icon.extended.FileDownloads
import top.yukonga.miuix.kmp.icon.extended.Filter
import top.yukonga.miuix.kmp.icon.extended.Folder
import top.yukonga.miuix.kmp.icon.extended.Forward
import top.yukonga.miuix.kmp.icon.extended.GridView
import top.yukonga.miuix.kmp.icon.extended.Help
import top.yukonga.miuix.kmp.icon.extended.Hide
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Image
import top.yukonga.miuix.kmp.icon.extended.Import
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Link
import top.yukonga.miuix.kmp.icon.extended.ListView
import top.yukonga.miuix.kmp.icon.extended.Lock
import top.yukonga.miuix.kmp.icon.extended.Merge
import top.yukonga.miuix.kmp.icon.extended.Mic
import top.yukonga.miuix.kmp.icon.extended.More
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Pin
import top.yukonga.miuix.kmp.icon.extended.Playlist
import top.yukonga.miuix.kmp.icon.extended.Recent
import top.yukonga.miuix.kmp.icon.extended.Redo
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Remove
import top.yukonga.miuix.kmp.icon.extended.Rename
import top.yukonga.miuix.kmp.icon.extended.Replace
import top.yukonga.miuix.kmp.icon.extended.ReplyAll
import top.yukonga.miuix.kmp.icon.extended.Report
import top.yukonga.miuix.kmp.icon.extended.Reset
import top.yukonga.miuix.kmp.icon.extended.ScreenMirroring
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.icon.extended.SearchDevice
import top.yukonga.miuix.kmp.icon.extended.SelectAll
import top.yukonga.miuix.kmp.icon.extended.Send
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Share
import top.yukonga.miuix.kmp.icon.extended.Show
import top.yukonga.miuix.kmp.icon.extended.Sort
import top.yukonga.miuix.kmp.icon.extended.Stopwatch
import top.yukonga.miuix.kmp.icon.extended.Store
import top.yukonga.miuix.kmp.icon.extended.Translate
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.icon.extended.Undo
import top.yukonga.miuix.kmp.icon.extended.Unlock
import top.yukonga.miuix.kmp.icon.extended.UploadCloud
import top.yukonga.miuix.kmp.icon.extended.VolumeOff
import top.yukonga.miuix.kmp.icon.extended.VolumeUp
import top.yukonga.miuix.kmp.icon.extended.WorldClock

/**
 * 澎湃 OS 风格的图标，直接用 miuix 的图标库，按 Material 图标名对应。
 * 播放、暂停、上一首、下一首不在这里：库里没有切歌图标，它的播放和暂停又是细线，
 * 四个键要放在一排，所以继续用同一套实心图形。
 */
internal object MiuixGlyphs {
    // 库里的图形几乎顶满画布，和软件里其他图标放在一起会偏大，按原有图标的留白补边。
    private const val LINE = 1.36f
    private const val FULL = 1.14f

    fun of(name: String, outlined: Boolean): ImageVector? {
        val set = MiuixIcons.Regular
        val (icon, room) = when (name) {
            "Add" -> set.Add to LINE
            "Close" -> set.Close to LINE
            "ArrowBack" -> set.Back to 1.2f
            "KeyboardArrowLeft", "ChevronLeft", "ArrowBackIosNew" -> set.ChevronBackward to LINE
            "KeyboardArrowRight", "ChevronRight", "ArrowForwardIos" -> set.ChevronForward to LINE
            "Check", "Done" -> set.Ok to 1.24f
            "MoreVert", "MoreHoriz" -> set.More to LINE
            "Remove" -> set.Remove to LINE
            "Search", "TravelExplore" -> set.Search to FULL
            "AddCircleOutline" -> set.AddCircle to FULL
            "Share", "IosShare" -> set.Share to FULL
            "QueueMusic" -> set.Playlist to FULL
            "Tune" -> set.Tune to FULL
            "Refresh", "Sync", "CloudSync" -> set.Refresh to FULL
            "Delete", "DeleteOutline", "PlaylistRemove", "BookmarkRemove" -> set.Delete to FULL
            "DoneAll", "SelectAll" -> set.SelectAll to FULL
            "Favorite" -> set.FavoritesFill to FULL
            "FavoriteBorder" -> set.Favorites to FULL
            "Person" -> set.Contacts to FULL
            "ChatBubbleOutline" -> set.Community to FULL
            "Forum" -> set.ReplyAll to FULL
            "Edit", "EditNote" -> set.Edit to FULL
            "DriveFileRenameOutline" -> set.Rename to FULL
            "Send" -> set.Send to FULL
            "OpenInNew" -> set.Forward to FULL
            "Folder", "FolderOpen" -> set.Folder to FULL
            "CreateNewFolder" -> set.AddFolder to FULL
            "Image", "Wallpaper" -> set.Image to FULL
            "MusicNote", "Audiotrack", "AudioFile", "LibraryMusic" -> set.Music to FULL
            "Download", "FileDownload", "SaveAlt", "CloudDownload" -> set.Download to FULL
            "FileDownloadDone" -> set.FileDownloads to FULL
            "UploadFile" -> set.Import to FULL
            "CloudUpload", "Backup" -> set.UploadCloud to FULL
            "ContentCopy" -> set.Copy to FULL
            "Link" -> set.Link to FULL
            "Mail", "MailOutline" -> set.Email to FULL
            "SwapHoriz", "SwapVert" -> set.Replace to FULL
            "Lock", "ScreenLockPortrait" -> set.Lock to FULL
            "LockOpen" -> set.Unlock to FULL
            "Timer" -> set.Stopwatch to FULL
            "History" -> set.Recent to FULL
            "Schedule" -> set.WorldClock to FULL
            "Visibility" -> set.Show to FULL
            "VisibilityOff" -> set.Hide to FULL
            "Mic" -> set.Mic to FULL
            "VolumeUp" -> set.VolumeUp to FULL
            "VolumeOff" -> set.VolumeOff to FULL
            "Info", "ErrorOutline" -> set.Info to FULL
            "HelpOutline" -> set.Help to FULL
            "Report", "WarningAmber" -> set.Report to FULL
            "Home" -> set.Home to FULL
            "Translate" -> set.Translate to FULL
            "Palette" -> set.Background to FULL
            "GridView", "Widgets", "Apps", "Dashboard" -> set.GridView to FULL
            "Layers" -> set.Backup to FULL
            "ViewList" -> set.ListView to FULL
            "Sort" -> set.Sort to FULL
            "FilterList" -> set.Filter to FULL
            "Speed" -> set.SearchDevice to FULL
            // 库里只有实心的云，未选中时继续用线条的那枚，底栏才看得出选中状态
            "Cloud" -> if (outlined) return null else set.CloudFill to FULL
            "Settings" -> set.Settings to FULL
            "Fullscreen" -> set.ExpandMore to FULL
            "Undo" -> set.Undo to FULL
            "Redo" -> set.Redo to FULL
            "Restore", "RestartAlt" -> set.Reset to FULL
            "PushPin" -> set.Pin to FULL
            "Storefront" -> set.Store to FULL
            "Block" -> set.Blocklist to FULL
            "Description", "InsertDriveFile", "FileOpen" -> set.File to FULL
            "Cast", "CastConnected" -> set.ScreenMirroring to FULL
            "CleaningServices" -> set.Clear to FULL
            "MergeType" -> set.Merge to FULL
            else -> return null
        }
        return padded(icon, room, "Glyph.MIUIX.$name")
    }

    private fun padded(source: ImageVector, room: Float, name: String): ImageVector {
        val width = source.viewportWidth
        val height = source.viewportHeight
        val side = maxOf(width, height) * room
        return ImageVector.Builder(name, 24.dp, 24.dp, side, side, autoMirror = source.autoMirror).apply {
            addGroup(translationX = (side - width) / 2f, translationY = (side - height) / 2f)
            copy(source.root)
            clearGroup()
        }.build()
    }

    private fun ImageVector.Builder.copy(group: VectorGroup) {
        for (i in 0 until group.size) {
            when (val node = group[i]) {
                is VectorGroup -> {
                    addGroup(
                        "", node.rotation, node.pivotX, node.pivotY, node.scaleX, node.scaleY,
                        node.translationX, node.translationY, node.clipPathData,
                    )
                    copy(node)
                    clearGroup()
                }
                is VectorPath -> addPath(
                    node.pathData, node.pathFillType, "f$i", node.fill, node.fillAlpha, node.stroke, node.strokeAlpha,
                    node.strokeLineWidth, node.strokeLineCap, node.strokeLineJoin, node.strokeLineMiter,
                    node.trimPathStart, node.trimPathEnd, node.trimPathOffset,
                )
            }
        }
    }
}
