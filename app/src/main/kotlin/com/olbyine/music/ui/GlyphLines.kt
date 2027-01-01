package com.olbyine.music.ui

/**
 * ColorOS 和澎湃 OS 的补充线条图标，按 Material 图标名查找。图形取自 Lucide（ISC），
 * 和 ColorOS 原有的那套是同一套；澎湃 OS 只在 miuix 图标库里没有对应图形时才用。
 * 每条路径默认描边，开头带「!」的同时填充。
 */
internal object GlyphLines {
    private const val CIRCLE = "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z"
    private val rotateBack = listOf("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5")
    private val file = listOf("M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z", "M14 2v4a2 2 0 0 0 2 2h4")
    private val cloudUpload = listOf("M12 13v8", "M4 14.899A7 7 0 1 1 15.71 8h1.79a4.5 4.5 0 0 1 2.5 8.242", "m8 17 4-4 4 4")
    private val phone = listOf(box(5f, 2f, 14f, 20f), "M12 18h.01")
    private val letters = listOf("m2 16 4.039-9.69a.5.5 0 0 1 .923 0L11 16", "M22 9v7", "M3.304 13h6.392", ring(18.5f, 12.5f, 3.5f))
    private val type = listOf("M12 4v16", "M4 7V5a1 1 0 0 1 1-1h14a1 1 0 0 1 1 1v2", "M9 20h6")
    private const val STAR = "M11.525 2.295a.53.53 0 0 1 .95 0l2.31 4.679a2.123 2.123 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.123 2.123 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.122 2.122 0 0 0-1.973 0L6.396 21.01a.53.53 0 0 1-.77-.56l.881-5.139a2.122 2.122 0 0 0-.611-1.879L2.16 9.795a.53.53 0 0 1 .294-.906l5.165-.755a2.122 2.122 0 0 0 1.597-1.16z"

    private fun box(x: Float, y: Float, w: Float, h: Float, r: Float = 2f): String {
        val a = "a$r $r 0 0 1"
        return "M${x + r} ${y}h${w - 2 * r}$a $r ${r}v${h - 2 * r}$a -$r ${r}h-${w - 2 * r}$a -$r -${r}v-${h - 2 * r}$a $r -${r}z"
    }

    private fun ring(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 -${2 * r} 0z"

    /** 已有图标里意思相同的，直接用那一枚 */
    fun alias(name: String): GlyphKey? = when (name) {
        "FileDownload", "SaveAlt" -> GlyphKey.DOWNLOAD
        "ScreenLockPortrait" -> GlyphKey.LOCK
        "EditNote", "DriveFileRenameOutline" -> GlyphKey.EDIT
        "MailOutline" -> GlyphKey.MAIL
        "Group", "People" -> GlyphKey.GROUPS
        "IosShare" -> GlyphKey.SHARE
        "Audiotrack" -> GlyphKey.NOTE
        else -> null
    }

    fun of(name: String): List<String>? = when (name) {
        "Usb" -> listOf(ring(10f, 7f, 1f), ring(4f, 20f, 1f), "M4.7 19.3 19 5", "m21 3-3 1 2 2Z", "M9.26 7.68 5 12l2 5", "m10 14 5 2 3.5-3.5", "m18 12 1-1 1 1-1 1Z")
        "FileDownloadDone" -> listOf("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "m7 9.5 3.5 3.5L17.5 5")
        "HighQuality" -> listOf("M10.5 3 8 9l4 13 4-13-2.5-6", "M17 3a2 2 0 0 1 1.6.8l3 4a2 2 0 0 1 .013 2.382l-7.99 10.986a2 2 0 0 1-3.247 0l-7.99-10.986A2 2 0 0 1 2.4 7.8l2.998-3.997A2 2 0 0 1 7 3z", "M2 9h20")
        "Brush" -> listOf("m11 10 3 3", "M6.5 21A3.5 3.5 0 1 0 3 17.5a2.62 2.62 0 0 1-.708 1.792A1 1 0 0 0 3 21z", "M9.969 17.031 21.378 5.624a1 1 0 0 0-3.002-3.002L6.967 14.031")
        "Restore", "RestartAlt" -> rotateBack
        "History" -> rotateBack + "M12 7v5l4 2"
        "Bedtime" -> listOf("M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401")
        "FilterList" -> listOf("M2 5h20", "M6 12h12", "M9 19h6")
        "ViewInAr" -> listOf("M21 8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16Z", "m3.3 7 8.7 5 8.7-5", "M12 22V12")
        "Storefront" -> listOf("M15 21v-5a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v5", "M17.774 10.31a1.12 1.12 0 0 0-1.549 0 2.5 2.5 0 0 1-3.451 0 1.12 1.12 0 0 0-1.548 0 2.5 2.5 0 0 1-3.452 0 1.12 1.12 0 0 0-1.549 0 2.5 2.5 0 0 1-3.77-3.248l2.889-4.184A2 2 0 0 1 7 2h10a2 2 0 0 1 1.653.873l2.895 4.192a2.5 2.5 0 0 1-3.774 3.244", "M4 10.95V19a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8.05")
        "Fullscreen" -> listOf("M8 3H5a2 2 0 0 0-2 2v3", "M21 8V5a2 2 0 0 0-2-2h-3", "M3 16v3a2 2 0 0 0 2 2h3", "M16 21h3a2 2 0 0 0 2-2v-3")
        "RadioButtonUnchecked" -> listOf(CIRCLE)
        "Bluetooth" -> listOf("m7 7 10 10-5 5V2l5 5L7 17")
        "Block" -> listOf(CIRCLE, "M4.929 4.929 19.07 19.071")
        "EmojiEmotions" -> listOf(CIRCLE, "M8 14s1.5 2 4 2 4-2 4-2", "M9 9h.01", "M15 9h.01")
        "AddReaction" -> listOf("M22 11v1a10 10 0 1 1-9-10", "M8 14s1.5 2 4 2 4-2 4-2", "M9 9h.01", "M15 9h.01", "M16 5h6", "M19 2v6")
        "FileOpen" -> listOf("m6 14 1.5-2.9A2 2 0 0 1 9.24 10H20a2 2 0 0 1 1.94 2.5l-1.54 6a2 2 0 0 1-1.95 1.5H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h3.9a2 2 0 0 1 1.69.9l.81 1.2a2 2 0 0 0 1.67.9H18a2 2 0 0 1 2 2v2")
        "InsertDriveFile" -> file
        "Description" -> file + listOf("M10 9H8", "M16 13H8", "M16 17H8")
        "Cast" -> listOf("M2 8V6a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-6", "M2 12a9 9 0 0 1 8 8", "M2 16a5 5 0 0 1 4 4", "M2 20h.01")
        "CastConnected" -> listOf("M2 8V6a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-6", "M2 12a9 9 0 0 1 8 8", "M2 16a5 5 0 0 1 4 4", "M2 20h.01", "M8 8h10v8h-4")
        "CloudUpload", "Backup" -> cloudUpload
        "CloudOff" -> listOf("m2 2 20 20", "M5.782 5.782A7 7 0 0 0 9 19h8.5a4.5 4.5 0 0 0 1.307-.193", "M21.532 16.5A4.5 4.5 0 0 0 17.5 10h-1.79A7.008 7.008 0 0 0 10 5.07")
        "Vibration" -> listOf("m2 8 2 2-2 2 2 2-2 2", "m22 8-2 2 2 2-2 2 2 2", box(8f, 5f, 8f, 14f, 1f))
        "BugReport" -> listOf("m8 2 1.88 1.88", "M14.12 3.88 16 2", "M9 7.13v-1a3.003 3.003 0 1 1 6 0v1", "M12 20c-3.3 0-6-2.7-6-6v-3a4 4 0 0 1 4-4h4a4 4 0 0 1 4 4v3c0 3.3-2.7 6-6 6", "M12 20v-9", "M6.53 9C4.6 8.8 3 7.1 3 5", "M6 13H2", "M3 21c0-2.1 1.7-3.9 3.8-4", "M20.97 5c0 2.1-1.6 3.8-3.5 4", "M22 13h-4", "M17.2 17c2.1.1 3.8 1.9 3.8 4")
        "DataUsage" -> listOf("M21 12c.552 0 1.005-.449.95-.998a10 10 0 0 0-8.953-8.951c-.55-.055-.998.398-.998.95v8a1 1 0 0 0 1 1z", "M21.21 15.89A10 10 0 1 1 8 2.83")
        "Remove", "HorizontalRule" -> listOf("M5 12h14")
        "FontDownload", "Abc" -> letters
        "TextFields" -> type
        "SelectAll" -> listOf("M13 5h8", "M13 12h8", "M13 19h8", "m3 17 2 2 4-4", "m3 7 2 2 4-4")
        "DoneAll" -> listOf("M18 6 7 17l-5-5", "m22 10-7.5 7.5L13 16")
        "Keyboard" -> listOf("M10 8h.01", "M12 12h.01", "M14 8h.01", "M16 12h.01", "M18 8h.01", "M6 8h.01", "M7 16h10", "M8 12h.01", box(2f, 4f, 20f, 16f))
        "MyLocation" -> listOf("M2 12h3", "M19 12h3", "M12 2v3", "M12 19v3", ring(12f, 12f, 7f), ring(12f, 12f, 3f))
        "Smartphone", "PhoneAndroid" -> phone
        "TabletAndroid" -> listOf(box(4f, 2f, 16f, 20f), "M12 18h.01")
        "DragHandle" -> listOf("M5 9h14", "M5 15h14")
        "Report" -> listOf("M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z", "M12 8v4", "M12 16h.01")
        "DynamicFeed" -> listOf("M7 2h10", "M5 6h14", box(3f, 10f, 18f, 12f))
        "LockOpen" -> listOf(box(3f, 11f, 18f, 11f), "M7 11V7a5 5 0 0 1 9.9-1")
        "Memory" -> listOf(box(4f, 4f, 16f, 16f), box(9f, 9f, 6f, 6f, 1f), "M15 2v2", "M15 20v2", "M2 15h2", "M2 9h2", "M20 15h2", "M20 9h2", "M9 2v2", "M9 20v2")
        "PushPin" -> listOf("M12 17v5", "M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z")
        "VerticalAlignTop" -> listOf("M5 3h14", "m18 13-6-6-6 6", "M12 7v14")
        "ArrowUpward" -> listOf("m5 12 7-7 7 7", "M12 19V5")
        "ArrowDownward" -> listOf("M12 5v14", "m19 12-7 7-7-7")
        "SwapVert" -> listOf("m21 16-4 4-4-4", "M17 20V4", "m3 8 4-4 4 4", "M7 4v16")
        "VolumeDown" -> listOf("M11 4.702a.705.705 0 0 0-1.203-.498L6.413 7.587A1.4 1.4 0 0 1 5.416 8H3a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h2.416a1.4 1.4 0 0 1 .997.413l3.383 3.384A.705.705 0 0 0 11 19.298z", "M16 9a5 5 0 0 1 0 6")
        "Speaker" -> listOf(box(4f, 2f, 16f, 20f), "M12 6h.01", ring(12f, 14f, 4f), "M12 14h.01")
        "LinkOff" -> listOf("M9 17H7A5 5 0 0 1 7 7", "M15 7h2a5 5 0 0 1 4 8", "M8 12h4", "m2 2 20 20")
        "Tv" -> listOf("m17 2-5 5-5-5", box(2f, 7f, 20f, 15f))
        "Science" -> listOf("M14 2v6a2 2 0 0 0 .245.96l5.51 10.08A2 2 0 0 1 18 22H6a2 2 0 0 1-1.755-2.96l5.51-10.08A2 2 0 0 0 10 8V2", "M6.453 15h11.094", "M8.5 2h7")
        "BlurOff" -> listOf("M18.715 13.186C18.29 11.858 17.384 10.607 16 9.5c-2-1.6-3.5-4-4-6.5a10.7 10.7 0 0 1-.884 2.586", "m2 2 20 20", "M8.795 8.797A11 11 0 0 1 8 9.5C6 11.1 5 13 5 15a7 7 0 0 0 13.222 3.208")
        "LightMode" -> listOf(ring(12f, 12f, 4f), "M12 2v2", "M12 20v2", "m4.93 4.93 1.41 1.41", "m17.66 17.66 1.41 1.41", "M2 12h2", "M20 12h2", "m6.34 17.66-1.41 1.41", "m19.07 4.93-1.41 1.41")
        "TouchApp" -> listOf("M22 14a8 8 0 0 1-8 8", "M18 11v-1a2 2 0 0 0-2-2a2 2 0 0 0-2 2", "M14 10V9a2 2 0 0 0-2-2a2 2 0 0 0-2 2v1", "M10 9.5V4a2 2 0 0 0-2-2a2 2 0 0 0-2 2v10", "M18 11a2 2 0 1 1 4 0v3a8 8 0 0 1-8 8h-2c-2.8 0-4.5-.86-5.99-2.34l-3.6-3.6a2 2 0 0 1 2.83-2.82L7 15")
        "Subtitles" -> listOf(box(3f, 5f, 18f, 14f), "M7 15h4", "M15 15h2", "M7 11h2", "M13 11h4")
        "PictureInPicture" -> listOf("M21 9V6a2 2 0 0 0-2-2H4a2 2 0 0 0-2 2v10c0 1.1.9 2 2 2h4", box(12f, 13f, 10f, 7f))
        "CleaningServices" -> listOf("M21 21H8a2 2 0 0 1-1.42-.587l-3.994-3.999a2 2 0 0 1 0-2.828l10-10a2 2 0 0 1 2.829 0l5.999 6a2 2 0 0 1 0 2.828L12.834 21", "m5.082 11.09 8.828 8.828")
        "HelpOutline" -> listOf(CIRCLE, "M9.09 9a3 3 0 0 1 5.83 1c0 2-3 3-3 3", "M12 17h.01")
        "Gavel" -> listOf("m16 16 3-8 3 8c-.87.65-1.92 1-3 1s-2.13-.35-3-1Z", "m2 16 3-8 3 8c-.87.65-1.92 1-3 1s-2.13-.35-3-1Z", "M7 21h10", "M12 3v18", "M3 7h2c2 0 5-1 7-2 2 1 5 2 7 2h2")
        "Forum" -> listOf("M14 9a2 2 0 0 1-2 2H6l-4 4V4a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2z", "M18 9h2a2 2 0 0 1 2 2v11l-4-4h-6a2 2 0 0 1-2-2v-1")
        "PhotoCamera" -> listOf("M14.5 4h-5L7 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3l-2.5-3z", ring(12f, 13f, 3f))
        "AddPhotoAlternate" -> listOf("M16 5h6", "M19 2v6", "M21 11.5V19a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h7.5", "m21 15-3.086-3.086a2 2 0 0 0-2.828 0L6 21", ring(9f, 9f, 2f))
        "Sell" -> listOf("M12.586 2.586A2 2 0 0 0 11.172 2H4a2 2 0 0 0-2 2v7.172a2 2 0 0 0 .586 1.414l8.704 8.704a2.426 2.426 0 0 0 3.42 0l6.58-6.58a2.426 2.426 0 0 0 0-3.42z", "M7.5 7.5h.01")
        "Explore" -> listOf(CIRCLE, "m16.24 7.76-1.804 5.411a2 2 0 0 1-1.265 1.265L7.76 16.24l1.804-5.411a2 2 0 0 1 1.265-1.265z")
        "WarningAmber" -> listOf("m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3", "M12 9v4", "M12 17h.01")
        "MergeType" -> listOf("m8 6 4-4 4 4", "M12 2v10.3a4 4 0 0 1-1.172 2.872L4 22", "m20 22-5-5")
        "Code" -> listOf("m16 18 6-6-6-6", "m8 6-6 6 6 6")
        "Layers" -> listOf("M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83z", "M2 12a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 12", "M2 17a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 17")
        "Translate" -> listOf("m5 8 6 6", "m4 14 6-6 2-3", "M2 5h12", "M7 2h1", "m22 22-5-10-5 10", "M14 18h6")
        "CreateNewFolder" -> listOf("M12 10v6", "M9 13h6", "M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z")
        "ViewCarousel" -> listOf("M2 3v18", box(6f, 3f, 12f, 18f), "M22 3v18")
        "FastForward" -> listOf("!M12 6a2 2 0 0 1 3.414-1.414l6 6a2 2 0 0 1 0 2.828l-6 6A2 2 0 0 1 12 18z", "!M2 6a2 2 0 0 1 3.414-1.414l6 6a2 2 0 0 1 0 2.828l-6 6A2 2 0 0 1 2 18z")
        "FastRewind" -> listOf("!M12 6a2 2 0 0 0-3.414-1.414l-6 6a2 2 0 0 0 0 2.828l6 6A2 2 0 0 0 12 18z", "!M22 6a2 2 0 0 0-3.414-1.414l-6 6a2 2 0 0 0 0 2.828l6 6A2 2 0 0 0 22 18z")
        "Tonality" -> listOf(CIRCLE, "!M12 18a6 6 0 0 0 0-12v12z")
        "CropSquare" -> listOf(box(3f, 3f, 18f, 18f))
        "LinearScale" -> listOf(ring(12f, 12f, 3f), "M3 12h6", "M15 12h6")
        "Gradient" -> listOf(ring(9f, 9f, 7f), ring(15f, 15f, 7f))
        "Schedule" -> listOf(CIRCLE, "M12 6v6l4 2")
        "Adjust" -> listOf(CIRCLE, ring(12f, 12f, 1f))
        "StarOutline", "StarBorder" -> listOf(STAR)
        "Star" -> listOf("!$STAR")
        "Landscape" -> listOf("m8 3 4 8 5-5 5 15H2L8 3z")
        "Undo" -> listOf("M9 14 4 9l5-5", "M4 9h10.5a5.5 5.5 0 0 1 5.5 5.5a5.5 5.5 0 0 1-5.5 5.5H11")
        "Redo" -> listOf("m15 14 5-5-5-5", "M20 9H9.5A5.5 5.5 0 0 0 4 14.5A5.5 5.5 0 0 0 9.5 20H13")
        "Stop" -> listOf("!" + box(5f, 5f, 14f, 14f))
        "UnfoldLess" -> listOf("m7 20 5-5 5 5", "m7 4 5 5 5-5")
        "UnfoldMore" -> listOf("m7 15 5 5 5-5", "m7 9 5-5 5 5")
        "FlipToFront" -> listOf(box(8f, 8f, 8f, 8f), "M4 10a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2", "M14 20a2 2 0 0 0 2 2h4a2 2 0 0 0 2-2v-4a2 2 0 0 0-2-2")
        "FlipToBack" -> listOf(box(14f, 14f, 8f, 8f), box(2f, 2f, 8f, 8f), "M7 14v1a2 2 0 0 0 2 2h1", "M14 7h1a2 2 0 0 1 2 2v1")
        "AlignHorizontalLeft" -> listOf(box(6f, 14f, 9f, 6f), box(6f, 4f, 16f, 6f), "M2 2v20")
        "AlignHorizontalRight" -> listOf(box(2f, 4f, 16f, 6f), box(9f, 14f, 9f, 6f), "M22 22V2")
        "AlignHorizontalCenter" -> listOf("M12 2v20", "M8 10H4a2 2 0 0 1-2-2V6c0-1.1.9-2 2-2h4", "M16 10h4a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2h-4", "M8 20H7a2 2 0 0 1-2-2v-2c0-1.1.9-2 2-2h1", "M16 14h1a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2h-1")
        "AlignVerticalTop" -> listOf(box(4f, 6f, 6f, 16f), box(14f, 6f, 6f, 9f), "M22 2H2")
        "AlignVerticalBottom" -> listOf(box(4f, 2f, 6f, 16f), box(14f, 9f, 6f, 9f), "M22 22H2")
        "AlignVerticalCenter" -> listOf("M2 12h20", "M10 16v4a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-4", "M10 8V4a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v4", "M20 16v1a2 2 0 0 1-2 2h-2a2 2 0 0 1-2-2v-1", "M14 8V7c0-1.1.9-2 2-2h2a2 2 0 0 1 2 2v1")
        else -> null
    }
}
