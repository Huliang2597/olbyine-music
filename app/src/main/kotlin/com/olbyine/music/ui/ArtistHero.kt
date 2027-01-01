package com.olbyine.music.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olbyine.music.data.ArtistBrand
import com.olbyine.music.data.NeteaseArtistHome
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteasePlaylistSummary
import com.olbyine.music.data.NeteaseSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 艺人主页（竖屏）：整屏宽的大头图从状态栏下铺下来，底部居中放艺人 logo（没有就是大字名字），
 * 一排三个圆按钮（介绍 / 播放 / 关注），下面是最新发行、热门歌曲、专辑、介绍。页面底色带一点头图的颜色。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArtistHeroPage(
    client: NeteaseClient,
    artistName: String,
    artist: NeteaseArtistHome?,
    songs: List<NeteaseSong>?,
    songsLoading: Boolean,
    songsError: String?,
    albums: List<NeteasePlaylistSummary>?,
    albumsLoading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    followed: Boolean,
    onToggleFollow: () -> Unit,
    currentTrackId: String?,
    siblings: List<Pair<Long?, String>>,
    listState: LazyListState,
    screenHeight: Dp,
    onBack: () -> Unit,
    onPlay: (List<NeteaseSong>, Int) -> Unit,
    onOpenAlbum: (NeteasePlaylistSummary) -> Unit,
    onAccount: (Long) -> Unit,
    onOpenArtist: (Long?, String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val brands = remember(context) { (context.applicationContext as com.olbyine.music.OlbyineApplication).artistBrands }
    // 按路由里的名字记（稳定），别名只在查找时多试几个；等艺人资料到了（或失败了）再查，免得只用一个名字查完就记下了
    // 歌曲和专辑也到了再查：要拿它们去 Apple Music 上核对是不是同一个人
    val ready = (artist != null || error != null) && !songsLoading && !albumsLoading
    val brand by produceState(remember(artistName) { brands.cached(artistName) }, artistName, ready) {
        if (value == null) value = brands.stored(artistName)
        if (!ready) return@produceState
        val aliases = listOfNotNull(artist?.name) + artist?.alias.orEmpty().split("/", "、", ";", "；", ",").map(String::trim)
        val titles = songs.orEmpty().map { it.title } + albums.orEmpty().map { it.name }
        runCatching { brands.brand(artistName, aliases.filter(String::isNotBlank), titles) }.getOrNull()?.let { value = it }
    }
    val logoPath = brand?.logoPath
    val logo by produceState(remember(logoPath) { logoPath?.let(::cachedLogo) }, logoPath) {
        value = logoPath?.let(::cachedLogo)
        if (value != null || logoPath == null) return@produceState
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(logoPath)?.asImageBitmap() }.getOrNull() }
            ?.also { logoCache.put(logoPath, it) }
    }
    val hero = artist?.avatarUrl ?: artist?.coverUrl
    // 底色：Apple Music 给了就用，没有就从头图下半截取平均色
    val heroTint by produceState<Color?>(null, hero) {
        val url = hero ?: return@produceState
        value = withContext(Dispatchers.IO) { runCatching { averageBottom(url) }.getOrNull() }
    }
    val tint = brand?.background?.let(::Color) ?: heroTint ?: colors.background
    val page = lerp(colors.background, tint, if (colors.background.luminance() < .5f) .34f else .14f)
    val pageColor by androidx.compose.animation.animateColorAsState(page, tween(420), label = "artist-page")
    val accent = colors.primary
    var showAllSongs by rememberSaveable(artist?.id) { mutableStateOf(false) }
    val heroHeight = (screenHeight * .64f).coerceIn(420.dp, 680.dp)
    val list = songs.orEmpty()
    val latest = remember(albums) { albums.orEmpty().maxByOrNull { it.note } }
    val visible = if (showAllSongs) list else list.take(SONG_PREVIEW)
    val albumList = albums.orEmpty()
    // “介绍”按钮要滚到的位置：数一下前面有几项
    val aboutIndex = 1 + (if (artist != null) 1 else 0) + (if (error != null) 1 else 0) + (if (latest != null) 1 else 0) + 1 +
        (if (list.isEmpty()) (if (songsLoading) 6 else 1) else visible.size) + (if (list.size > SONG_PREVIEW) 1 else 0) +
        (if (albumList.isNotEmpty() || albumsLoading) 2 else 0)
    val songLead = 2 + (if (artist != null) 1 else 0) + (if (error != null) 1 else 0) + (if (latest != null) 1 else 0)
    val playingAt = visible.indexOfFirst { NeteaseSong.trackId(it.id) == currentTrackId }

    LocatableList(listState, if (playingAt < 0) -1 else playingAt + songLead, overlayBottomInset()) {
    LazyColumn(
        overscrollEffect = pageOverscroll(),
        modifier = Modifier.fillMaxSize().background(pageColor),
        state = listState,
        contentPadding = PaddingValues(bottom = 32.dp + LocalOverlayMiniInset.current),
    ) {
        item(key = "hero") {
            Box(Modifier.fillMaxWidth().height(heroHeight).clipToBounds()) {
                val heroGlass = rememberGlassLayer()
                Box(Modifier.fillMaxSize().glassLayer(heroGlass)) {
                Box(Modifier.fillMaxSize().parallaxHeader(listState)) {
                    // Apple Music 有艺人照就盖在网易云的上面（淡入，不会先空一下）；没有就是网易云的
                    // 一进来就知道要用 Apple 的照片（缓存里有）：网易云那张就不解了，省一张大图的解码和 GPU 上传
                    val appleFirst = remember(artistName) { brand?.artworkUrl != null }
                    if (!appleFirst) UrlImage(hero, Modifier.fillMaxSize().background(colors.surfaceContainerHighest), edge = 1_440)
                    brand?.artworkUrl?.let {
                        UrlImage(it, Modifier.fillMaxSize().then(if (appleFirst) Modifier.background(colors.surfaceContainerHighest) else Modifier), edge = 1_600)
                    }
                }
                // 顶上压暗一点给状态栏和按钮；中下段逐渐压暗给 logo；最底下融进页面底色
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = .32f),
                            .2f to Color.Transparent,
                            .5f to Color.Transparent,
                            .78f to Color.Black.copy(alpha = .38f),
                            .93f to pageColor.copy(alpha = .92f),
                            1f to pageColor,
                        ),
                    ),
                )
                }
                GlassFrom(heroGlass) {
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 30.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shown = logo
                    val logoAlpha by animateFloatAsState(if (shown != null) 1f else 0f, tween(360), label = "logo")
                    if (shown != null) {
                        // 保留 logo 原来的颜色；底下垫一层模糊的深色剪影，浅色头图上也看得清
                        Box(Modifier.fillMaxWidth(.8f).heightIn(max = 132.dp).graphicsLayer { alpha = logoAlpha }, contentAlignment = Alignment.Center) {
                            Image(
                                shown,
                                null,
                                Modifier.matchParentSize().padding(2.dp).blur(10.dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded).graphicsLayer { alpha = .45f },
                                contentScale = ContentScale.Fit,
                                colorFilter = ColorFilter.tint(Color.Black, BlendMode.SrcIn),
                            )
                            Image(
                                shown,
                                "${artist?.name ?: artistName} logo",
                                Modifier.fillMaxWidth(),
                                contentScale = ContentScale.Fit,
                            )
                        }
                    } else {
                        Text(
                            artist?.name ?: artistName,
                            style = MaterialTheme.typography.displaySmall.copy(
                                shadow = Shadow(Color.Black.copy(alpha = .45f), blurRadius = 18f),
                                letterSpacing = (-.5).sp,
                            ),
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val subtitle = listOfNotNull(
                        artist?.alias?.takeIf(String::isNotBlank),
                        artist?.identity?.takeIf(String::isNotBlank),
                    ).joinToString(" · ")
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White.copy(alpha = .78f),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                        GlassRound(Icons.Rounded.Info, "艺人介绍", 54.dp, tint = accent) {
                            scope.launch { listState.animateScrollToItem(aboutIndex) }
                        }
                        if (LocalGlasmio.current) GlasmioPressable(
                            onClick = { onPlay(list, 0) },
                            modifier = Modifier.size(78.dp).graphicsLayer { alpha = if (list.isNotEmpty()) 1f else .45f },
                            source = controlGlassSource(),
                            enabled = list.isNotEmpty(),
                            accent = accent,
                            fill = accent,
                            circle = true,
                            quiet = true,
                        ) {
                            StyledIcon(Icons.Rounded.PlayArrow, "播放热门歌曲", Modifier.size(42.dp), tint = colors.onPrimary)
                        } else Box(
                            Modifier.size(78.dp).pressScaleNoHaptic(enabled = list.isNotEmpty()) { onPlay(list, 0) }
                                .clip(CircleShape).background(if (list.isNotEmpty()) accent else accent.copy(alpha = .45f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            StyledIcon(Icons.Rounded.PlayArrow, "播放热门歌曲", Modifier.size(42.dp), tint = colors.onPrimary)
                        }
                        GlassRound(if (followed) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (followed) "已关注" else "关注", 54.dp, tint = accent, onClick = onToggleFollow)
                    }
                }
                Row(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassRound(Icons.AutoMirrored.Rounded.ArrowBack, "返回", 44.dp, tint = Color.White, onClick = onBack)
                    Spacer(Modifier.weight(1f))
                    val account = artist?.accountUserId ?: 0L
                    if (account > 0) GlassRound(Icons.Rounded.Person, "个人主页", 44.dp, tint = Color.White) { onAccount(account) }
                }
                }
            }
        }
        if (artist != null) {
            item(key = "stats") {
                val stats = listOfNotNull(
                    artist.songCount.takeIf { it > 0 }?.let { "单曲 $it" },
                    artist.albumCount.takeIf { it > 0 }?.let { "专辑 $it" },
                    artist.mvCount.takeIf { it > 0 }?.let { "MV $it" },
                ).joinToString(" · ")
                if (stats.isNotEmpty()) {
                    Text(
                        stats,
                        Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onBackground.copy(alpha = .6f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        if (error != null) item(key = "error") { LoadingOrError(false, error, onRetry, Modifier.padding(20.dp)) }
        if (latest != null) {
            item(key = "latest") {
                Row(
                    itemMotion().fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                        .clip(softCorner(20.dp))
                        .background(colors.onBackground.copy(alpha = .07f))
                        .border(.7.dp, colors.onBackground.copy(alpha = .09f), softCorner(20.dp))
                        .clickable { onOpenAlbum(latest) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UrlImage(latest.coverUrl, Modifier.size(104.dp).clip(softCorner(12.dp)).background(colors.surfaceContainerHighest), edge = 400)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("最新发行", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.SemiBold)
                        if (latest.note.isNotBlank()) {
                            Text(latest.note, style = MaterialTheme.typography.labelMedium, color = colors.onBackground.copy(alpha = .6f))
                        }
                        Text(latest.name, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (latest.trackCount > 0) {
                            Text("${latest.trackCount} 首歌曲", style = MaterialTheme.typography.bodySmall, color = colors.onBackground.copy(alpha = .6f))
                        }
                    }
                    Box(Modifier.size(40.dp).glassPlate(colors.onBackground.copy(alpha = .1f), shape = CircleShape, live = false), contentAlignment = Alignment.Center) {
                        StyledIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(24.dp), tint = colors.onBackground)
                    }
                }
            }
        }
        item(key = "songs-head") {
            SectionHead("热门歌曲", Modifier.padding(top = 18.dp), onClick = if (list.size > SONG_PREVIEW) ({ showAllSongs = !showAllSongs }) else null)
        }
        if (list.isEmpty() && songsLoading) skeletonRows(6)
        else if (list.isEmpty()) item(key = "songs-empty") { LoadingOrError(false, songsError, {}, itemMotion()) }
        itemsIndexed(visible, key = { index, it -> "s$index:${it.id}" }) { index, song ->
            Box(itemMotion().padding(horizontal = 10.dp)) {
                NeteaseSongRow(song, current = currentTrackId == NeteaseSong.trackId(song.id)) { onPlay(list, index) }
            }
        }
        if (list.size > SONG_PREVIEW) {
            item(key = "songs-more") {
                Text(
                    if (showAllSongs) "收起" else "显示全部 ${list.size} 首",
                    Modifier.fillMaxWidth().clickable { showAllSongs = !showAllSongs }.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = accent,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (albumList.isNotEmpty() || albumsLoading) {
            item(key = "albums-head") { SectionHead("专辑", Modifier.padding(top = 18.dp)) }
            item(key = "albums") {
                if (albumList.isEmpty()) {
                    Row(itemMotion().fillMaxWidth().padding(horizontal = 10.dp)) { SkeletonCard(Modifier.weight(1f)); SkeletonCard(Modifier.weight(1f)) }
                } else {
                    LazyRow(contentPadding = PaddingValues(horizontal = 10.dp)) {
                        items(albumList, key = { it.id }) { album ->
                            NeteaseCoverCard(album, { onOpenAlbum(album) }, Modifier.width(168.dp))
                        }
                    }
                }
            }
        }
        item(key = "about") {
            Column(itemMotion().padding(horizontal = 20.dp).padding(top = 22.dp)) {
                Text("艺人介绍", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.Bold))
                Spacer(Modifier.height(10.dp))
                if (artist == null) {
                    Text("正在读取…", style = MaterialTheme.typography.bodyMedium, color = colors.onBackground.copy(alpha = .6f))
                } else {
                    val body = buildString {
                        if (artist.briefDesc.isNotBlank()) append(artist.briefDesc.trim())
                        artist.sections.forEach { (heading, text) ->
                            if (isNotEmpty()) append("\n\n")
                            if (heading.isNotBlank()) append(heading.trim()).append('\n')
                            append(text.trim())
                        }
                    }
                    Box(
                        Modifier.fillMaxWidth().clip(softCorner(20.dp))
                            .background(colors.onBackground.copy(alpha = .06f))
                            .padding(16.dp),
                    ) {
                        ExpandableText(body.ifBlank { "网易云上还没有这位艺人的介绍" }, collapsedLines = 5, muted = body.isBlank())
                    }
                }
                if (siblings.isNotEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    Text("合作艺人", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        siblings.forEach { entry ->
                            if (vendorSettings()) VendorChip(entry.second, false) { onOpenArtist(entry.first, entry.second) }
                            else Box(
                                Modifier.glassPlate(colors.onBackground.copy(alpha = .08f), shape = RoundedCornerShape(50), live = false)
                                    .clickable { onOpenArtist(entry.first, entry.second) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(entry.second, style = MaterialTheme.typography.labelLarge, color = colors.onBackground)
                            }
                        }
                    }
                }
            }
        }
        item(key = "bottom") { Spacer(Modifier.navigationBarsPadding()) }
    }
    }
}

private const val SONG_PREVIEW = 10

/** 解好的 logo（返回艺人页时直接有，不再淡入一次）。 */
private val logoCache = android.util.LruCache<String, ImageBitmap>(12)

private fun cachedLogo(path: String): ImageBitmap? = logoCache[path]

@Composable
private fun SectionHead(title: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.Bold))
        if (onClick != null) {
            StyledIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onBackground.copy(alpha = .6f))
        }
    }
}

/** 半透明深色圆按钮（叠在头图上）。 */
@Composable
private fun GlassRound(icon: ImageVector, description: String, size: Dp, tint: Color, onClick: () -> Unit) {
    if (LocalGlasmio.current) {
        GlasmioPressable(
            onClick = onClick,
            modifier = Modifier.size(size),
            source = controlGlassSource(),
            fill = Color.Black.copy(alpha = .32f),
            circle = true,
            quiet = true,
        ) { StyledIcon(icon, description, Modifier.size(size * .46f), tint = tint) }
        return
    }
    Box(
        Modifier.size(size).pressScaleNoHaptic(onClick = onClick)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = .32f))
            .border(.7.dp, Color.White.copy(alpha = .14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        StyledIcon(icon, description, Modifier.size(size * .46f), tint = tint)
    }
}

/** 按下缩一点、松开弹回；不带震动。 */
@Composable
private fun Modifier.pressScaleNoHaptic(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .9f else 1f, appleSpring(response = .3f, damping = .7f), label = "press")
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interaction, indication = null, enabled = enabled, onClick = onClick)
}

/** 头图下半截的平均色（页面底色用）。 */
private fun averageBottom(url: String): Color? {
    val file = remoteArtworkFile(url) ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / sample > 96 || bounds.outHeight / sample > 96) sample *= 2
    val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    try {
        var r = 0L; var g = 0L; var b = 0L; var n = 0L
        for (y in bitmap.height / 2 until bitmap.height) for (x in 0 until bitmap.width) {
            val p = bitmap.getPixel(x, y)
            r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF; n++
        }
        if (n == 0L) return null
        return Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    } finally {
        bitmap.recycle()
    }
}

