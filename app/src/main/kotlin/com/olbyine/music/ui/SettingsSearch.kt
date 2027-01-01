package com.olbyine.music.ui

/**
 * 设置搜索索引：每一项设置的标题、说明、所在分组，以及点开要走的页面路径（SettingsPage 名）。
 * 由设置页源码里的 SettingSwitch / LinkRow / ChoiceRow / SliderRow 整理而来；
 * 新增或改名设置项时记得同步这里，否则搜不到。页面本身（锁屏播放、均衡器等）在 SettingsUi 里另外加入。
 */
internal data class SettingsSearchEntry(
    val title: String,
    val description: String,
    /** 所在分组标题；null 表示不在带标题的分组里 */
    val group: String?,
    val path: List<String>,
)

/** 跳转后要高亮的那一项；token 让同一项被再次点到时也会重新闪一下 */
internal data class SettingsHighlight(val title: String, val group: String?, val token: Long)

internal val LocalSettingsHighlight = androidx.compose.runtime.compositionLocalOf<SettingsHighlight?> { null }
internal val LocalSettingsGroupTitle = androidx.compose.runtime.compositionLocalOf<String?> { null }

internal const val LegacyGlassTitle = "使用老版玻璃和控件"
internal const val LegacyGlassDescription = "液态玻璃卡顿时可开启。所有风格一起切换，关闭即恢复新版。"

internal const val GlassPageTitle = "玻璃效果"
internal const val GlassPageDescription = "一边看实时预览，一边调不透明度、模糊、折射和高光"
internal const val TopBarEffectTitle = "顶栏效果"
internal const val TopBarEffectDescription = "内容滑到顶栏后面时的样子。滚动边缘：iOS 27 的薄层模糊，到栏的下沿为止；渐进模糊：越往上越糊，没有边界。只对 iOS 风格的新版玻璃起作用"
internal const val HdrHighlightsTitle = "HDR 高光"
internal const val HdrHighlightsDescription = "玻璃边缘的高光用屏幕的 HDR 亮度显示，比白色更亮。需要 iOS 风格的新版玻璃、Android 13 及以上和 HDR 屏幕；会更耗电，掉帧时请关掉"
internal const val StatusBarLyricsDescription = "在 ColorOS 流体云、小米超级岛和 Android 16 起的实况通知胶囊里显示当前歌词，长句按唱到的位置分段换；同时兼容魅族 Flyme 状态栏歌词与 StatusBarLyric 等模块"
internal const val UsbVolumeStepsTitle = "音量级数"
internal const val UsbVolumeStepsDescription = "级数越多，每一级越细，夜里小声听更好调；实际能分多细还要看 DAC"
internal const val UsbVolumeKeyStepTitle = "音量键每次调"
internal const val UsbVolumeKeyStepDescription = "按一下手机或耳机线上的音量键变化多少级"
internal const val LockIslandLyricsTitle = "锁屏岛歌词"
internal const val LockIslandLyricsDescription = "把整首歌词交给 ColorOS 16、17，在锁屏岛、锁屏歌词页和息屏上显示，系统自带的歌词页按行滚动。系统只给名单里的播放器显示：没有 Root 就装「锁屏歌词助手」，有 Root 或 LSPosed 可以在「锁屏播放」页里打开"
internal const val LockCardTitle = "锁屏歌词助手（免 Root）"
internal const val LockCardDescription = "系统只给名单里的播放器显示锁屏歌词，没有 Root 改不了名单。另外装一个小助手，它借用名单里的包名，把 Olbyine 的歌词、进度和爱心转给系统锁屏，不联网"
internal const val DockMinimizeTitle = "滑动时收缩底栏"
internal const val DockMinimizeDescription = "往下滑动时底栏收成左下角的圆钮，迷你播放器移到同一行；滑回顶部、点圆钮或换页时展开。只对 iOS 风格的悬浮底栏起作用"

/** 多个关键词都要命中（空格分隔），不区分大小写；标题命中的排在前面。 */
internal fun settingsMatchScore(query: String, title: String, vararg rest: String): Int? {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotEmpty)
    if (words.isEmpty()) return null
    val t = title.lowercase()
    val all = (listOf(t) + rest.map(String::lowercase)).joinToString("\n")
    if (words.any { it !in all }) return null
    return when {
        t == words.joinToString(" ") -> 0
        t.startsWith(words.first()) -> 1
        words.all { it in t } -> 2
        else -> 3
    }
}

internal val SettingsSearchIndex: List<SettingsSearchEntry> = listOf(
    SettingsSearchEntry(LegacyGlassTitle, LegacyGlassDescription, "界面风格", listOf("DISPLAY")),
    SettingsSearchEntry("Material 3 Expressive（Beta）", "按 Android 17 的 Material 3 Expressive 规范重新绘制界面：分层的容器色、更粗的标题字重、更大的圆角、更舒展的动效，锁屏界面也可随屏幕旋转。仍在测试中，较低版本系统如出现显示异常，关掉即可恢复原样", "实验功能", listOf("DISPLAY")),
    SettingsSearchEntry("默认启动页", "打开应用时先进入的页面", "启动", listOf("PLAYBACK")),
    SettingsSearchEntry("默认分类", "进入音乐库时默认显示的分类", "启动", listOf("PLAYBACK")),
    SettingsSearchEntry("默认流媒体", "启动时自动打开哪个流媒体来源", "启动", listOf("PLAYBACK")),
    SettingsSearchEntry("启动软件时自动播放", "打开软件后，接着上次的歌和进度继续播放", "启动", listOf("PLAYBACK")),
    SettingsSearchEntry("布局模式", "平板：iPad 式侧边栏导航，横屏时播放页左边控制、右边歌词；手机竖屏也可开启（侧边栏收为图标栏）。自动：窗口够宽（平板、手机横屏）时用平板布局", "布局", listOf("DISPLAY")),
    SettingsSearchEntry("专辑样式", "网格；Cover Flow：封面叠成一摞放在毛玻璃上，滑动翻页；球形：专辑铺在一个可以拖着转的球面上，点正对你的封面打开。单曲列表的「磁贴墙」视图在音乐库右上角的分类与排序菜单里", "布局", listOf("DISPLAY")),
    SettingsSearchEntry(DockMinimizeTitle, DockMinimizeDescription, "布局", listOf("DISPLAY")),
    SettingsSearchEntry(TopBarEffectTitle, TopBarEffectDescription, "布局", listOf("DISPLAY")),
    SettingsSearchEntry(HdrHighlightsTitle, HdrHighlightsDescription, "材质", listOf("DISPLAY")),
    SettingsSearchEntry("不透明度", "玻璃是通透还是偏实", null, listOf("DISPLAY", "GLASS")),
    SettingsSearchEntry("模糊", "玻璃背后内容的模糊程度", null, listOf("DISPLAY", "GLASS")),
    SettingsSearchEntry("折射强度", "玻璃边缘弯折背后内容的程度", null, listOf("DISPLAY", "GLASS")),
    SettingsSearchEntry("高光", "玻璃边缘亮边的强度", null, listOf("DISPLAY", "GLASS")),
    SettingsSearchEntry("液态玻璃", "底栏与迷你播放器使用透镜折射、色散和高光；关闭时为毛玻璃", "材质", listOf("DISPLAY")),
    SettingsSearchEntry("液态玻璃小弹窗", "菜单与小弹窗使用液态玻璃；关闭时为毛玻璃", "材质", listOf("DISPLAY")),
    SettingsSearchEntry("弹窗背景模糊", "在 Android 12 及以上使用 GPU 虚化菜单、弹窗和底部面板背后的内容", "材质", listOf("DISPLAY")),
    SettingsSearchEntry("封面毛玻璃背景", "音乐库、网易云和设置的背景使用正在播放歌曲封面的高斯模糊，卡片半透明", "材质", listOf("DISPLAY")),
    SettingsSearchEntry("用于播放页", "以这张图代替播放页的流动封面背景", "自定义背景", listOf("PERSONAL")),
    SettingsSearchEntry("播放单曲直接打开播放页", "点击单曲、搜索结果或歌单里的歌时自动跳到播放页；关闭后只播放，停留在当前页面", "播放", listOf("PLAYBACK")),
    SettingsSearchEntry("进入播放页时全屏", "隐藏状态栏和底部手势横条；仅在对应屏幕方向下生效", "全屏", listOf("DISPLAY")),
    SettingsSearchEntry("播放页常亮", "停留在播放页时不自动息屏；离开播放页或暂停播放后恢复正常息屏", "屏幕", listOf("PLAYBACK")),
    SettingsSearchEntry("与其他应用同时播放", "不再申请音频焦点：其他应用播放时本应用不暂停也不降低音量，多个应用的声音由系统混合输出", "多应用播放", listOf("PLAYBACK")),
    SettingsSearchEntry("其他应用停止后自动继续", "听歌时切去别的应用看视频、听音频，这边会暂停；那边停止播放后自动接着放（90 分钟内有效）", "多应用播放", listOf("PLAYBACK")),
    SettingsSearchEntry("背景样式", BACKGROUND_STYLE_HINT, "封面与背景", listOf("DISPLAY")),
    SettingsSearchEntry("动态封面", "有 Apple Music 动态封面的专辑，封面会动起来（需要联网，首次加载后缓存）", "封面与背景", listOf("DISPLAY")),
    SettingsSearchEntry("动态背景", "用 Apple Music 的竖版动态封面铺满播放页背景（更耗电）", "封面与背景", listOf("DISPLAY")),
    SettingsSearchEntry("背景随节奏律动", "流动背景跟着低音轻微起伏、加速，像 Apple Music 一样", "封面与背景", listOf("DISPLAY")),
    SettingsSearchEntry("全屏封面", "封面铺满播放页上半部分并向下渐隐融入背景；平板横屏时封面铺满左侧，和右边的歌词融成一片", "控件", listOf("DISPLAY")),
    SettingsSearchEntry("播放页歌词预览", "封面下方显示逐字滚动的当前歌词，点按进入全屏歌词", "控件", listOf("DISPLAY")),
    SettingsSearchEntry("玻璃按钮", "播放、切歌与模式按钮下方加一层液态玻璃", "控件", listOf("DISPLAY")),
    SettingsSearchEntry("本地 / 监听切换", "播放页底部的切换；播放网易云 / SoundCloud 歌曲时会自动隐藏", "播放页按钮", listOf("PERSONAL", "PLAYER_BUTTONS")),
    SettingsSearchEntry("歌词景深模糊", "非当前行逐渐模糊，像 Apple Music 一样（更耗电，逐字歌词可能更卡）", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("逐字歌词", "唱到哪个字就高亮到哪个字；关闭后整行渐变高亮，低性能设备更流畅", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("显示翻译", "歌词带有翻译时，在每行下方显示", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("显示罗马音", "歌词带有罗马音（读音）时，在每行下方显示", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("双击歌词跳转", "开启后需连续点按同一行两次才会跳到该行，避免滑动时误触；关闭则单击即跳转", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("自动匹配在线歌词", "导入歌曲后在后台自动查找逐字歌词（QQ 音乐、网易云、酷狗、Apple Music、AMLL 等同时搜索）", "在线歌词", listOf("LYRIC_HUB")),
    SettingsSearchEntry("通知栏歌词", "媒体通知和锁屏卡片的副标题显示当前歌词", "通知与状态栏", listOf("LYRIC_HUB")),
    SettingsSearchEntry("状态栏歌词", StatusBarLyricsDescription, "通知与状态栏", listOf("LYRIC_HUB")),
    SettingsSearchEntry(LockIslandLyricsTitle, LockIslandLyricsDescription, "通知与状态栏", listOf("LYRIC_HUB")),
    SettingsSearchEntry(LockCardTitle, LockCardDescription, "通知与状态栏", listOf("LYRIC_HUB")),
    SettingsSearchEntry("允许实况通知", "如果状态栏没有出现歌词胶囊，请在这里打开 Olbyine 的「实况通知」权限", "通知与状态栏", listOf("LYRIC_HUB")),
    SettingsSearchEntry("音乐和音频权限", "红魔魔力岛、控制中心没有显示 Olbyine 的播放时，在这里允许，让系统把它认作音乐应用", "通知与状态栏", listOf("LYRIC_HUB")),
    SettingsSearchEntry("词幕（Lyricon）", "把整首歌词和进度交给 LSPosed 模块「词幕」，由它显示在系统状态栏，支持逐字、翻译和罗马音", "通知与状态栏", listOf("LYRIC_HUB")),
    SettingsSearchEntry("车载 / 蓝牙歌词", "把当前歌词作为歌曲标题发送给车机和蓝牙设备（这些设备通常只显示标题）", "通知与状态栏", listOf("LYRIC_HUB")),
    SettingsSearchEntry("桌面歌词", "在其他应用上方显示悬浮歌词：可拖动、双指缩放、拖角改宽度，点按显示播放控制；回到 Olbyine 时自动隐藏", "桌面歌词", listOf("LYRIC_HUB")),
    SettingsSearchEntry("锁定桌面歌词", "锁定后不响应触摸，点击会直接穿透到下面的应用；在这里关闭即可解锁", "桌面歌词", listOf("LYRIC_HUB")),
    SettingsSearchEntry("添加歌词小组件", "LyricKt 逐字歌词、翻译、上下句和播放控制；长按桌面空白处也能在小组件列表里找到「Olbyine 歌词」", "桌面小组件", listOf("LYRIC_HUB")),
    SettingsSearchEntry("添加播放中小组件", "4×1 横条：封面、当前歌词、进度条和播放控制", "桌面小组件", listOf("LYRIC_HUB")),
    SettingsSearchEntry("添加播放队列小组件", "当前歌曲和接下来要播放的歌，点一首直接播放；拉高能显示更多", "桌面小组件", listOf("LYRIC_HUB")),
    SettingsSearchEntry("添加歌单小组件", "「我喜欢」和你的歌单封面墙，点一个直接播放；拉高能显示两排", "桌面小组件", listOf("LYRIC_HUB")),
    SettingsSearchEntry("输出位深", "DAC 支持的位深中优先使用；自动 = 能用的最高位深", "高级", listOf("SOUND")),
    SettingsSearchEntry("降位深抖动", "需要把 24/32 位音源降到更低位深时加入 TPDF 抖动，避免细节失真", "高级", listOf("SOUND")),
    SettingsSearchEntry("DSD 输出", "自动 = DAC 支持原生 DSD 就用原生，否则用 DoP；播 DSD 只有沙沙声时，说明 DAC 不认 DoP，改成转 PCM", "高级", listOf("SOUND")),
    SettingsSearchEntry("音量控制", "固定满音量时由耳放 / DAC 自身旋钮控制音量，数据完全位完美", "高级", listOf("SOUND")),
    SettingsSearchEntry("缓冲预设", "越长越不容易断音，越短拖动和暂停越跟手", "高级", listOf("SOUND")),
    SettingsSearchEntry("USB 位完美（系统）", "Android 14+ 的系统级 USB 独占：插入 DAC 时按歌曲原始采样率与位深输出（不使用 Olbyine 驱动时）", "系统 USB 输出", listOf("SOUND")),
    SettingsSearchEntry("均衡器", "对所有输出生效（不包括 USB 独占驱动）；关闭时完全不处理音频", "", listOf("SOUND", "EQUALIZER")),
    SettingsSearchEntry("单声道", "左右声道混合为一路，适合单耳佩戴", "声道", listOf("SOUND", "EQUALIZER")),
    SettingsSearchEntry("跳过短音频", "导入时不收录比这更短的音频（铃声、提示音、语音）。视频文件始终会被跳过", "导入", listOf("MUSIC")),
    SettingsSearchEntry("跳过重复歌曲", "同一个文件，或歌名、歌手和时长都相同的歌曲只导入一次", "导入", listOf("MUSIC")),
    SettingsSearchEntry("自动补全封面与信息", "导入后为缺少封面、歌手或专辑信息的歌曲在线补全，并获取歌手照片与简介（优先网易云，其次 Apple Music）", "导入", listOf("MUSIC")),
    SettingsSearchEntry("重新扫描曲目信息", "重新读取曲目号、碟号、年份、专辑艺人、作曲人与音频格式，并补上缺少的内嵌歌词", "维护", listOf("MUSIC")),
    SettingsSearchEntry("补全全部封面与信息", "为整个曲库中缺少封面或信息的歌曲在线补全", "维护", listOf("MUSIC")),
    SettingsSearchEntry("缓存上限", "封面、歌单列表与动态封面加起来最多占用这么多，超出后自动删掉最久没用过的。下载的歌曲不受影响", "存储", listOf("MUSIC")),
    SettingsSearchEntry("哪些内容会增加缓存", "封面、图片、动态封面视频等各占多少；在线播放的音频不会存进缓存", "存储", listOf("MUSIC")),
    SettingsSearchEntry("登录网易云音乐", "扫码、手机号或粘贴凭据登录，收听你的歌单、收藏和我喜欢的音乐", "网易云音乐", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("在线播放", "曲库里没有的歌从网易云在线播放；关闭时只播放本地已有的歌曲", "网易云音乐", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("Wi-Fi 音质", "连 Wi-Fi 在线播放时使用；高于账号权益会自动降级", "网易云音乐", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("移动数据音质", "用移动数据在线播放时使用，可单独压低以省流量", "网易云音乐", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("首页顶栏", "始终显示；滑动时显示（停下约 1.5 秒后自动收起，回到顶部时一直显示）；上滑隐藏、下滑显示", "网易云页面", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("Wi-Fi 音质", "连 Wi-Fi 播放时使用；高于曲目可用码率会自动降级；无损与 Hi-Res 需要自定义源支持，内置直链最高 320k", "洛雪音乐", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("移动数据音质", "用移动数据播放时使用，可单独压低以省流量；高于曲目可用码率会自动降级", "洛雪音乐", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("播放音源", "自动：先用自定义源，取不到再用内置源。放出来是提示音或别的歌时，可以固定只用其中一种；播放和下载都按这里来", "洛雪音乐", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("默认下载音质", "点下载时会在选择框里预先选中这一项，仍可临时改", "下载", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("同时下载数量", "超出的会排队，下完一首自动接着下一首。选择无限制可能会导致设备卡顿", "下载", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("同时保存歌词", "下载时把 .lrc 歌词放在同一目录（有翻译时一并写入）", "下载", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("同时保存封面", "下载时把专辑封面另存为 .jpg，和音频放在一起（封面本身也会内嵌到音频文件里）", "下载", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("跳过重复下载", "下载过、文件还在的歌不再下载；删掉文件后可以重新下载", "下载", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("重复下载前询问", "下载过的歌再次下载时弹窗询问是否跳过；关闭后直接重新下载", "下载", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("下载位置", "选择保存下载的文件夹，内部存储或 SD 卡都可以", "下载", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("监听模式", "网易云音乐、Spotify、QQ 音乐等播放时，在 Olbyine 里同步显示封面、进度与逐字歌词", "其他播放器", listOf("MUSIC", "ONLINE")),
    SettingsSearchEntry("触感反馈", "使用手机马达的清脆短振（遵循系统的触摸振动强度）", "", listOf("SYSTEM", "HAPTICS")),
    SettingsSearchEntry("开源许可", "歌词引擎来自 LyricKt（AMLL 的原生移植），整体以 AGPL-3.0 提供", "", listOf("SYSTEM", "ABOUT")),
    SettingsSearchEntry("自动检测更新", "每次启动时检查 GitHub Releases 是否有新版本", "更新", listOf("SYSTEM", "ABOUT")),
    SettingsSearchEntry("高光随手机倾斜移动", "边缘高光跟随陀螺仪（重力感应），像真实玻璃一样随角度流动", null, listOf("DISPLAY", "GLASS")),
    SettingsSearchEntry("模糊", "", "自定义背景", listOf("PERSONAL")),
    SettingsSearchEntry("压暗", "", "自定义背景", listOf("PERSONAL")),
    SettingsSearchEntry("封面顶部渐隐", "", "控件", listOf("DISPLAY")),
    SettingsSearchEntry("封面底部渐隐", "", "控件", listOf("DISPLAY")),
    SettingsSearchEntry("歌词字号", "", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("歌词字重", "", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("歌词行距", "", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("未播放行透明度", "", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("已播放行透明度", "", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("翻译与罗马音字号", "", "显示", listOf("LYRIC_HUB")),
    SettingsSearchEntry("歌词刷新帧率", "", "桌面小组件", listOf("LYRIC_HUB")),
    SettingsSearchEntry("过渡时长", "", "淡入淡出", listOf("PLAYBACK")),
    SettingsSearchEntry(UsbVolumeStepsTitle, UsbVolumeStepsDescription, "高级", listOf("SOUND")),
    SettingsSearchEntry(UsbVolumeKeyStepTitle, UsbVolumeKeyStepDescription, "高级", listOf("SOUND")),
    SettingsSearchEntry("音量上限", "", "高级", listOf("SOUND")),
    SettingsSearchEntry("缓冲长度", "", "高级", listOf("SOUND")),
    SettingsSearchEntry("前级增益", "", "频段", listOf("SOUND", "EQUALIZER")),
    SettingsSearchEntry("左右平衡", "", "声道", listOf("SOUND", "EQUALIZER")),
    SettingsSearchEntry("锁屏播放界面", "播放时熄屏，再亮屏会先看到 Olbyine 的锁屏：逐字歌词、动态背景和播放控制；上滑或解锁离开，双击空白处换样式", "", listOf("PERSONAL", "LOCKSCREEN")),
    SettingsSearchEntry("息屏显示", "手机自带的息屏显示开着时优先用系统的（样式照常生效）；系统息屏关着时，播放中熄屏由 Olbyine 以纯黑低亮度显示时间、歌曲、歌词和播放控制，长按弹出歌单和播放列表，双击空白处亮屏，再按一次电源键真正熄屏", "", listOf("PERSONAL", "LOCKSCREEN")),
    SettingsSearchEntry("播放时盖过系统息屏", "ColorOS 等系统的息屏只给白名单里的音乐 App 显示播放控件，Olbyine 不在名单里。打开后播放中熄屏改用 Olbyine 的息屏（带控件和歌词），不放歌时仍是系统息屏和你选的样式", "", listOf("PERSONAL", "LOCKSCREEN")),
    SettingsSearchEntry("背景随节奏律动", "锁屏和播放页的流动背景跟着低音轻微起伏（两边共用这个开关）；只想要静止的背景就关掉", "", listOf("PERSONAL", "LOCKSCREEN")),
    SettingsSearchEntry("没有出现？打开应用权限", "需要「显示在其他应用上层」；小米、OPPO、vivo 等还要打开「锁屏显示」和「后台弹出界面」", "", listOf("PERSONAL", "LOCKSCREEN")),
    SettingsSearchEntry("导出为 JSON 文件", "把配置、登录信息、WebDAV 音乐账号、洛雪歌单等保存到手机任意位置", "导出与恢复", listOf("SYSTEM", "BACKUP")),
    SettingsSearchEntry("从 JSON 文件恢复", "选择之前导出的备份文件，覆盖当前数据", "导出与恢复", listOf("SYSTEM", "BACKUP")),
    SettingsSearchEntry("从 WebDAV 恢复", "下载  并覆盖当前数据", "WebDAV", listOf("SYSTEM", "BACKUP")),
    SettingsSearchEntry("启用日志记录", "重新开启会替换上一轮记录", "", listOf("SYSTEM", "DIAGNOSTICS")),
    SettingsSearchEntry("详细字段", "记录歌名、歌手、专辑、文件路径、链接与异常原文", "", listOf("SYSTEM", "DIAGNOSTICS")),
)
