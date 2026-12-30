package io.github.hurleywong.lizhi

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.glass.hazeGlassContainer
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {
    private data class PipConfig(val autoEnter: Boolean = false, val playing: Boolean = false, val ratio: Float = 16f / 9f)

    private val inPipFlow = MutableStateFlow(false)
    private var pipConfig = PipConfig()
    internal var onPipCommand: ((String) -> Unit)? = null

    private val pipActionName get() = "$packageName.PIP_CONTROL"
    val supportsPip: Boolean
        get() = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val cmd = intent?.getStringExtra("cmd") ?: return
            onPipCommand?.invoke(cmd)
        }
    }

    override fun onStart() {
        super.onStart()
        val lib = (application as LizhiApp).library
        if (canReadMusic() || lib.files.value.any { it.fromDevice }) lib.refreshMusic()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val filter = IntentFilter(pipActionName)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pipReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(pipReceiver, filter)
        inPipFlow.value = isInPictureInPictureMode
        val features = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this).map { info ->
            info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
        }
        setContent {
            val fold by features.collectAsState(null)
            val inPip by inPipFlow.collectAsState()
            val app = application as LizhiApp
            MaterialTheme(colorScheme = TgDarkColorScheme) {
                CompositionLocalProvider(LocalLibrary provides app.library) {
                    Home(fold, inPip, app.updater)
                }
            }
        }
    }

    override fun onDestroy() {
        onPipCommand = null
        runCatching { unregisterReceiver(pipReceiver) }
        super.onDestroy()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipFlow.value = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && supportsPip && pipConfig.autoEnter && pipConfig.playing) {
            enterVideoPip(pipConfig.playing, pipConfig.ratio)
        }
    }

    private fun pipAction(iconRes: Int, title: String, cmd: String, code: Int): RemoteAction {
        val intent = Intent(pipActionName).setPackage(packageName).putExtra("cmd", cmd)
        val pending = PendingIntent.getBroadcast(
            this,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteAction(Icon.createWithResource(this, iconRes), title, title, pending)
    }

    private fun buildPipParams(autoEnter: Boolean, playing: Boolean, ratio: Float): PictureInPictureParams {
        val clamped = ratio.coerceIn(0.5f, 2.35f)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((clamped * 1000).toInt(), 1000))
            .setActions(
                listOf(
                    pipAction(android.R.drawable.ic_media_rew, "快退 15 秒", PIP_REWIND, 1),
                    pipAction(
                        if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                        if (playing) "暂停" else "播放",
                        PIP_TOGGLE,
                        2,
                    ),
                    pipAction(android.R.drawable.ic_media_ff, "快进 15 秒", PIP_FORWARD, 3),
                )
            )
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    fun updatePipParams(autoEnter: Boolean, playing: Boolean, ratio: Float) {
        pipConfig = PipConfig(autoEnter, playing, ratio)
        if (!supportsPip) return
        runCatching { setPictureInPictureParams(buildPipParams(autoEnter, playing, ratio)) }
    }

    fun enterVideoPip(playing: Boolean, ratio: Float) {
        if (!supportsPip) {
            (application as LizhiApp).library.message("当前设备不支持小窗播放")
            return
        }
        val auto = (application as LizhiApp).library.pipEnabled.value
        runCatching { enterPictureInPictureMode(buildPipParams(auto, playing, ratio)) }
            .onFailure { (application as LizhiApp).library.message("无法进入小窗模式，请检查系统画中画权限") }
    }

    companion object {
        const val PIP_TOGGLE = "toggle"
        const val PIP_REWIND = "rewind"
        const val PIP_FORWARD = "forward"
    }
}

val LocalLibrary = staticCompositionLocalOf<Library> { error("Library missing") }

private data class NavTab(val label: String, val icon: ImageVector)

private val navTabs = listOf(
    NavTab("专辑", Icons.Rounded.Album),
    NavTab("现场", Icons.Rounded.SmartDisplay),
    NavTab("收藏", Icons.Rounded.Favorite),
    NavTab("本地", Icons.Rounded.Folder),
)

private val albumFilters = listOf("全部", "录音室", "现场录音", "合集")

@Composable
private fun Home(fold: FoldingFeature?, inPip: Boolean, updater: Updater) {
    val lib = LocalLibrary.current
    val files by lib.files.collectAsState()
    val fav by lib.favorites.collectAsState()
    val pipEnabled by lib.pipEnabled.collectAsState()
    val importing by lib.progress.collectAsState()
    val scanning by lib.scanning.collectAsState()
    val progress = importing ?: if (scanning) "正在查找手机音乐…" else null
    val albums = remember(files) {
        val linked = files.reversed().associateBy { it.key }
        lib.catalog.map { a -> a.copy(tracks = a.tracks.map { linked[it.key] ?: it }) }
    }
    val all = remember(albums, files) {
        val tracks = albums.flatMap { it.tracks }
        val keys = tracks.map { it.uri }.toSet()
        tracks + files.filterNot { it.uri in keys }
    }
    val current by lib.current.collectAsState()
    val videoController = rememberLiveVideoController(lib)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var albumFilter by rememberSaveable { mutableIntStateOf(0) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var activeVideoId by rememberSaveable { mutableStateOf<String?>(null) }
    var videoFullscreen by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var player by rememberSaveable { mutableStateOf(false) }
    var queue by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var link by rememberSaveable { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<Track?>(null) }

    val one = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val requested = all.find { it.key == link }
        if (uri != null && requested != null) lib.addFiles(listOf(uri), bind = requested)
        link = null
    }
    val multi = rememberLauncherForActivityResult(OpenMultipleDocuments()) {
        lib.addFiles(it)
    }
    val directory = rememberLauncherForActivityResult(OpenDocumentTree()) {
        if (it != null) lib.addFiles(listOf(it), true)
    }

    val grid = rememberLazyGridState()
    val filteredAlbums = remember(albums, albumFilter) {
        when (albumFilter) {
            1 -> albums.filter { it.kind == "album" }
            2 -> albums.filter { it.kind == "live" }
            3 -> albums.filter { it.kind == "other" }
            else -> albums
        }
    }
    val album = albums.firstOrNull { it.title == detail } ?: filteredAlbums.firstOrNull() ?: albums.first()
    val selectedVideo = liveVideos.firstOrNull { it.id == activeVideoId } ?: videoController.current ?: liveVideos[2]
    val showVideoDetail = activeVideoId != null
    val showPlayer = player && current != null
    val trackScroll = key(album.title) { rememberLazyListState() }
    val context = LocalContext.current
    val mainActivity = remember(context) { context.findActivity() as? MainActivity }
    val pipSupported = mainActivity?.supportsPip == true
    var scanTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    var missingAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var access by remember { mutableStateOf(context.canReadMusic()) }
    val openAdd = { link = null; missingAlbum = null; adding = true }

    // Wire PiP RemoteAction commands & reactive Android 12+ auto-enter PiP params
    DisposableEffect(mainActivity, videoController) {
        mainActivity?.onPipCommand = { cmd ->
            when (cmd) {
                MainActivity.PIP_TOGGLE -> videoController.togglePlay()
                MainActivity.PIP_REWIND -> videoController.seekBy(-15_000L)
                MainActivity.PIP_FORWARD -> videoController.seekBy(15_000L)
            }
        }
        onDispose { mainActivity?.onPipCommand = null }
    }

    val shouldAutoPip = pipSupported && pipEnabled && videoController.current != null && videoController.isActive
    LaunchedEffect(mainActivity, shouldAutoPip, videoController.playing, videoController.aspectRatio) {
        mainActivity?.updatePipParams(shouldAutoPip, videoController.playing, videoController.aspectRatio)
    }

    LaunchedEffect(inPip) {
        if (inPip) {
            videoFullscreen = false
            videoController.current?.let { activeVideoId = it.id }
        }
    }

    if (inPip) {
        val pipVideo = videoController.current ?: selectedVideo
        PiPVideoSurface(video = pipVideo, controller = videoController)
        return
    }

    val enterPipNow: () -> Unit = {
        val target = videoController.current ?: selectedVideo
        if (!videoController.isActive) {
            videoController.play(target)
        }
        videoFullscreen = false
        mainActivity?.enterVideoPip(playing = true, ratio = videoController.aspectRatio)
    }

    fun discover(target: String?) {
        lib.refreshMusic { tracks ->
            if (target == null) {
                val count = tracks.count { it.fromDevice }
                lib.message(if (count > 0) "已识别 $count 首歌曲" else "未在手机音乐中找到匹配曲目")
            } else {
                val group = lib.catalog.find { it.title == target || it.tracks.any { t -> t.key == target } }
                val byKey = tracks.associateBy { it.key }
                val list = group?.tracks.orEmpty().mapNotNull { byKey[it.key] }
                val picked = if (target == group?.title) list.firstOrNull() else byKey[target]
                if (picked != null) lib.play(picked, list)
                else {
                    missingAlbum = group?.title?.takeIf { it == target }
                    link = if (target == group?.title) null else target
                    adding = true
                }
            }
        }
    }

    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        access = granted
        if (granted) discover(scanTarget)
        else {
            permissionDenied = true
            link = scanTarget?.takeIf { key -> all.any { it.key == key } }
            adding = true
        }
        scanTarget = null
    }
    fun scan(target: String? = null) {
        access = context.canReadMusic()
        if (access) discover(target)
        else {
            scanTarget = target
            permission.launch(audioPermission)
        }
    }
    val play: (Track, List<Track>) -> Unit = { t, list ->
        videoController.stopAndClear()
        if (t.playable) lib.play(t, list) else scan(t.key)
    }
    // Browsing albums does NOT pause an actively playing video.
    val openAlbum: (Album) -> Unit = {
        activeVideoId = null
        detail = it.title
        player = false
    }
    // Selecting a concert video opens its player preview without auto-playing.
    val openVideo: (LiveVideo) -> Unit = {
        detail = null
        player = false
        activeVideoId = it.id
        videoController.select(it)
    }
    val returnToPlayingVideo: (LiveVideo) -> Unit = { v ->
        tab = 1
        detail = null
        player = false
        search = false
        activeVideoId = v.id
    }
    val closeSearch = { query = ""; search = false }

    val browseHaze = rememberHazeState()
    val detailHaze = rememberHazeState()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val playingVideo = videoController.current?.takeIf { videoController.miniVisible }

    BoxWithConstraints(Modifier.fillMaxSize().background(TgCanvas)) {
        val density = LocalDensity.current
        val horizontal = fold?.orientation == FoldingFeature.Orientation.HORIZONTAL &&
            fold.state == FoldingFeature.State.HALF_OPENED
        val vertical = fold?.orientation == FoldingFeature.Orientation.VERTICAL
        val wide = maxWidth >= 640.dp || (vertical && maxWidth >= 560.dp)
        val table = horizontal && maxHeight >= 510.dp
        val split = wide || table

        BackHandler(videoFullscreen || showPlayer || showVideoDetail || detail != null || search) {
            when {
                videoFullscreen -> videoFullscreen = false
                showPlayer -> player = false
                showVideoDetail -> activeVideoId = null
                detail != null -> detail = null
                search -> closeSearch()
            }
        }

        val browse: @Composable (Boolean, Boolean) -> Unit = { useTopInset, useBottomInset ->
            val topInset = if (useTopInset) statusTop else 0.dp
            val bottomInset = if (useBottomInset) navBottom else 0.dp
            val showMiniVideoInBrowse = !split && detail == null && !showVideoDetail && !showPlayer && playingVideo != null
            val showMiniAudioInBrowse = !split && detail == null && !showVideoDetail && !showPlayer && !showMiniVideoInBrowse && current != null
            val hasFloatingMini = showMiniVideoInBrowse || showMiniAudioInBrowse
            val contentTop = topInset + 72.dp
            val contentBottom = bottomInset + when {
                search && hasFloatingMini -> 96.dp
                search -> 24.dp
                hasFloatingMini -> 158.dp
                else -> 88.dp
            }

            Box(Modifier.fillMaxSize().background(TgCanvas)) {
                Box(Modifier.fillMaxSize().hazeSource(browseHaze)) {
                    if (search) {
                        val results = remember(all, query) {
                            val q = query.trim()
                            if (q.isEmpty()) all
                            else all.filter {
                                it.title.contains(q, true) || it.album.contains(q, true) || it.artist.contains(q, true)
                            }
                        }
                        Songs(
                            title = if (query.isBlank()) "全部曲目" else "搜索结果",
                            tracks = results,
                            play = play,
                            empty = "没有匹配的曲目",
                            topPadding = contentTop,
                            bottomPadding = contentBottom,
                        )
                    } else when (tab) {
                        0 -> AlbumGrid(
                            items = filteredAlbums,
                            filter = albumFilter,
                            onFilter = { albumFilter = it },
                            state = grid,
                            selected = if (split && !showPlayer && !showVideoDetail) album.title else null,
                            topPadding = contentTop,
                            bottomPadding = contentBottom,
                            open = openAlbum,
                        )
                        1 -> LiveVideoList(
                            selectedId = if (split && !showPlayer) selectedVideo.id else activeVideoId,
                            controller = videoController,
                            topPadding = contentTop,
                            bottomPadding = contentBottom,
                            onSelect = openVideo,
                        )
                        2 -> Songs(
                            title = "我的收藏",
                            tracks = all.filter { it.key in fav },
                            play = play,
                            empty = "点击歌曲旁的心形图标即可收藏",
                            topPadding = contentTop,
                            bottomPadding = contentBottom,
                        )
                        3 -> Songs(
                            title = "本地音乐",
                            tracks = files,
                            play = play,
                            add = { scan() },
                            remove = { remove = it },
                            empty = "可选：自动识别手机中已有的李志歌曲",
                            topPadding = contentTop,
                            bottomPadding = contentBottom,
                        )
                    }
                }

                // Floating progressive-blurred top header with Liquid Glass action cluster
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .hazeBlur(input = HazeInput.Sources(browseHaze), style = TopBarBlurStyle)
                        .padding(top = topInset + 8.dp, bottom = 14.dp, start = 16.dp, end = 14.dp),
                ) {
                    if (search) {
                        SearchCapsule(query, { query = it }, closeSearch, browseHaze)
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(TgAccentMuted)
                                    .border(0.8.dp, TgAccentSoft.copy(alpha = 0.35f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Album, null, Modifier.size(23.dp), tint = TgAccentSoft)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "李志",
                                    color = TgTextPrimary,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = when (tab) {
                                        0 -> "24 组专辑与现场录音"
                                        1 -> "跨年演唱会与现场录像"
                                        2 -> "我的收藏"
                                        else -> "手机本地曲库"
                                    },
                                    color = TgTextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                modifier = Modifier.hazeGlassContainer(mergeDistance = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                GlassCircleButton(Icons.Rounded.Search, "搜索", browseHaze) {
                                    search = true; detail = null
                                }
                                GlassCircleButton(Icons.Rounded.LibraryMusic, "我的音乐", browseHaze, click = openAdd)
                                GlassCircleButton(Icons.Rounded.Settings, "设置与检查更新", browseHaze) {
                                    settings = true
                                }
                            }
                        }
                    }
                }

                // Floating bottom dock: MiniVideo / MiniAudio + Telegram Liquid Glass 4-tab pill
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = bottomInset + 10.dp)
                        .imePadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showMiniVideoInBrowse) {
                        MiniVideoPlayer(
                            video = playingVideo,
                            controller = videoController,
                            hazeState = browseHaze,
                            open = { returnToPlayingVideo(playingVideo) },
                            close = { videoController.stopAndClear() },
                        )
                    } else if (showMiniAudioInBrowse) {
                        MiniPlayer(
                            t = current!!,
                            hazeState = browseHaze,
                            open = { player = true },
                            queue = { queue = true },
                        )
                    }
                    if (!search) {
                        FloatingGlassNavBar(
                            selected = tab,
                            hazeState = browseHaze,
                            onSelect = {
                                // Switching tabs never pauses an actively playing video.
                                tab = it
                                detail = null
                                if (it != 1) activeVideoId = null
                            },
                        )
                    }
                }
            }
        }

        val right: @Composable (Boolean, Boolean) -> Unit = { useTopInset, useBottomInset ->
            val topInset = if (useTopInset) statusTop else 0.dp
            val bottomInset = if (useBottomInset) navBottom else 0.dp
            val showingVideoPane = !showPlayer && (showVideoDetail || (split && tab == 1 && detail == null))
            Box(Modifier.fillMaxSize().background(TgCanvas)) {
                when {
                    showPlayer -> NowPlaying(
                        t = current!!,
                        topInset = topInset,
                        bottomInset = bottomInset,
                        close = { player = false },
                        queue = { queue = true },
                        settings = { settings = true },
                    )
                    showingVideoPane -> LiveVideoDetailScreen(
                        video = selectedVideo,
                        controller = videoController,
                        split = split,
                        attachSurface = !videoFullscreen && !inPip,
                        pipSupported = pipSupported,
                        hazeState = detailHaze,
                        topInset = topInset,
                        bottomPadding = bottomInset + 24.dp,
                        onBack = { activeVideoId = null },
                        onSelect = openVideo,
                        onFullscreen = { videoFullscreen = true },
                        onEnterPip = enterPipNow,
                    )
                    split || detail != null -> key(album.title) {
                        val hasMini = playingVideo != null || current != null
                        Box(Modifier.fillMaxSize()) {
                            AlbumDetail(
                                a = album,
                                split = split,
                                state = trackScroll,
                                hazeState = detailHaze,
                                topInset = topInset,
                                bottomPadding = bottomInset + if (hasMini) 92.dp else 24.dp,
                                back = { detail = null },
                                play = play,
                                add = openAdd,
                            )
                            if (playingVideo != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp)
                                        .padding(bottom = bottomInset + 10.dp),
                                ) {
                                    MiniVideoPlayer(
                                        video = playingVideo,
                                        controller = videoController,
                                        hazeState = detailHaze,
                                        open = { returnToPlayingVideo(playingVideo) },
                                        close = { videoController.stopAndClear() },
                                    )
                                }
                            } else if (current != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp)
                                        .padding(bottom = bottomInset + 10.dp),
                                ) {
                                    MiniPlayer(
                                        t = current!!,
                                        hazeState = detailHaze,
                                        open = { player = true },
                                        queue = { queue = true },
                                    )
                                }
                            }
                        }
                    }
                    else -> browse(useTopInset, useBottomInset)
                }
            }
        }

        when {
            table -> {
                val gap = with(density) { fold.bounds.height().toDp() } + 24.dp
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { browse(true, false) }
                    Spacer(Modifier.height(gap).fillMaxWidth().background(TgCanvas))
                    Box(Modifier.weight(1f)) { right(false, true) }
                }
            }
            wide -> {
                val gap = if (vertical) with(density) { fold.bounds.width().toDp() } + 12.dp else 1.dp
                val left = if (vertical) with(density) { fold.bounds.centerX().toDp() }
                    .coerceIn(maxWidth * .38f, maxWidth * .62f) - gap / 2 else maxWidth * .48f
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(left)) { browse(true, true) }
                    Spacer(Modifier.width(gap).fillMaxHeight().background(TgDivider))
                    Box(Modifier.weight(1f)) { right(true, true) }
                }
            }
            else -> right(true, true)
        }

        if (progress != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = statusTop + 68.dp)
                    .clip(CircleShape)
                    .background(TgSurfaceHigh)
                    .border(0.75.dp, TgBorder, CircleShape)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), color = TgAccentSoft, strokeWidth = 2.dp)
                Text(progress, color = TgTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (videoFullscreen) {
            FullscreenLiveVideoOverlay(
                video = selectedVideo,
                controller = videoController,
                pipSupported = pipSupported,
                onExit = { videoFullscreen = false },
                onEnterPip = enterPipNow,
            )
        }
    }

    if (queue) QueueDialog { queue = false }
    if (settings) SettingsDialog(updater, pipSupported) { settings = false }
    if (adding) {
        val requested = all.firstOrNull { it.key == link }
        fun cancel() { adding = false; link = null; permissionDenied = false; missingAlbum = null }
        TgModalDialog(
            onDismiss = ::cancel,
            title = requested?.title ?: "我的音乐",
            content = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = when {
                            permissionDenied -> "未获得音乐访问权限。你可以只选择指定文件，也可以在系统设置中允许访问音乐和音频。"
                            missingAlbum != null -> "手机音乐中没有找到《$missingAlbum》的录音。可以选择已授权的音乐文件夹。"
                            requested != null -> "手机音乐中没有找到这首歌。可选择自己的音频文件播放。"
                            else -> "全部曲目已支持直接在线播放。若手机中存有本地音频，也可授权扫描或手动导入，已匹配的曲目会优先使用本地文件播放。"
                        },
                        color = TgTextSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                    if (requested == null) {
                        if (!permissionDenied) {
                            Button(
                                onClick = { cancel(); scan() },
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text(if (access) "刷新手机音乐" else "自动查找手机音乐", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        FilledTonalButton(
                            onClick = { cancel(); directory.launch(null) },
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = TgSurfaceHigh,
                                contentColor = TgTextPrimary,
                            ),
                        ) {
                            Text("选择文件夹")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            adding = false
                            permissionDenied = false
                            missingAlbum = null
                            if (requested == null) multi.launch(arrayOf("audio/*")) else one.launch(arrayOf("audio/*"))
                        },
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, TgBorder),
                    ) {
                        Text(if (requested == null) "选择文件" else "选择文件并播放", color = TgAccentSoft)
                    }
                }
            },
            footer = {
                TextButton(::cancel) { Text("关闭", color = TgTextSecondary) }
            },
        )
    }

    remove?.let { t ->
        TgModalDialog(
            onDismiss = { remove = null },
            title = "从本地曲库移除？",
            content = {
                Text(
                    "将移除《${t.title}》的本地关联，原文件会保留，后续将自动回退在线播放。",
                    color = TgTextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            },
            footer = {
                TextButton({ remove = null }) { Text("取消", color = TgTextSecondary) }
                TextButton({ lib.remove(t); remove = null }) { Text("移除", color = TgFavorite) }
            },
        )
    }
}

@Composable
private fun FloatingGlassNavBar(
    selected: Int,
    hazeState: HazeState,
    onSelect: (Int) -> Unit,
) {
    Box(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .height(62.dp)
            .hazeGlass(input = HazeInput.Sources(hazeState), style = GlassNavCapsuleStyle),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            navTabs.forEachIndexed { i, item ->
                val active = i == selected
                val bg by animateColorAsState(if (active) TgAccentMuted else Color.Transparent, tween(180))
                val fg by animateColorAsState(if (active) TgAccentSoft else Color(0xFFB1C0CF), tween(180))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(23.dp))
                        .background(bg)
                        .clickable { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(item.icon, null, Modifier.size(20.dp), tint = fg)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        color = fg,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchCapsule(
    query: String,
    edit: (String) -> Unit,
    close: () -> Unit,
    hazeState: HazeState,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GlassCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", hazeState, click = close)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .hazeGlass(input = HazeInput.Sources(hazeState), style = GlassSearchCapsuleStyle),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = TgTextSecondary)
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = query,
                    onValueChange = edit,
                    modifier = Modifier.weight(1f),
                    textStyle = TextStyle(TgTextPrimary, 15.sp),
                    singleLine = true,
                    cursorBrush = SolidColor(TgAccentSoft),
                    decorationBox = { inner ->
                        if (query.isEmpty()) Muted("搜索歌曲或专辑")
                        inner()
                    },
                )
                if (query.isNotEmpty()) {
                    Tool(Icons.Rounded.Close, "清空", TgTextSecondary, 18) { edit("") }
                }
            }
        }
    }
}

@Composable
private fun AlbumGrid(
    items: List<Album>,
    filter: Int,
    onFilter: (Int) -> Unit,
    state: LazyGridState,
    selected: String?,
    topPadding: Dp,
    bottomPadding: Dp,
    open: (Album) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(154.dp),
        state = state,
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = topPadding, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "album_filter_bar", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                albumFilters.forEachIndexed { idx, label ->
                    val active = idx == filter
                    Text(
                        text = label,
                        color = if (active) Color.White else TgTextSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) TgAccent else TgSurface)
                            .border(0.7.dp, if (active) TgAccentSoft else TgBorder, CircleShape)
                            .clickable { onFilter(idx) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
        }
        items(items, key = { it.title }) { a ->
            val isSelected = selected == a.title
            Column(
                modifier = Modifier
                    .clip(CardShape)
                    .background(if (isSelected) TgSurfaceHigh else TgSurface)
                    .border(
                        width = if (isSelected) 1.5.dp else 0.75.dp,
                        color = if (isSelected) TgAccentSoft else TgBorder,
                        shape = CardShape,
                    )
                    .clickable { open(a) }
                    .padding(8.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    Cover(
                        title = a.title,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CoverShape)
                            .border(0.5.dp, Color.White.copy(alpha = 0.08f), CoverShape),
                    )
                    if (a.year.isNotBlank()) {
                        Text(
                            text = a.year,
                            color = TgTextPrimary,
                            fontSize = 11.sp,
                            fontFamily = Mono,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xB30E1621))
                                .border(0.5.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(9.dp))
                Text(
                    text = a.title,
                    color = TgTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 3.dp),
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Muted("${a.tracks.size} 首")
                    if (a.localCount > 0) {
                        Text(
                            text = "本地 ${a.localCount}",
                            color = TgAccentSoft,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}
