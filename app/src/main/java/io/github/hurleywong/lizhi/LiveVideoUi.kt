package io.github.hurleywong.lizhi

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay

private val videoSpeeds = listOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)
private val mirrorLabels = listOf("线路 1", "线路 2", "线路 3", "备用源")

@OptIn(UnstableApi::class)
class LiveVideoController(context: Context, private val lib: Library) {
    private val appContext = context.applicationContext
    private val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent("LizhiAndroid/${BuildConfig.VERSION_NAME}")
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(20_000)
        .setAllowCrossProtocolRedirects(true)
    private val hlsFactory = HlsMediaSource.Factory(httpFactory)
        .setAllowChunklessPreparation(false)

    val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    var current by mutableStateOf<LiveVideo?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var firstFrame by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(0L)
        private set
    var buffered by mutableLongStateOf(0L)
        private set
    var duration by mutableLongStateOf(0L)
        private set
    var aspectRatio by mutableFloatStateOf(16f / 9f)
        private set
    var mirrorIndex by mutableIntStateOf(0)
        private set
    var speedIndex by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var mirrors: List<String> = emptyList()
    private var released = false

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> {
                    buffering = true
                    playing = false
                }
                Player.STATE_READY -> {
                    buffering = false
                    playing = player.isPlaying
                    error = null
                    val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    if (dur > 0L) duration = dur
                }
                Player.STATE_ENDED -> {
                    buffering = false
                    playing = false
                    current?.let { lib.saveVideoPosition(it.id, 0L) }
                }
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playing = isPlaying
            if (isPlaying) {
                buffering = false
                error = null
            }
        }

        override fun onRenderedFirstFrame() {
            firstFrame = true
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                aspectRatio = ((videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height)
                    .coerceIn(0.75f, 2.5f)
            }
        }

        override fun onPlayerError(e: PlaybackException) {
            val v = current ?: return
            if (mirrorIndex + 1 < mirrors.size) {
                mirrorIndex++
                prepareCurrent(resumePos = position.coerceAtLeast(0L), autoPlay = true)
            } else {
                buffering = false
                playing = false
                error = "现场视频加载失败，请检查网络或切换线路"
                saveProgress()
            }
        }
    }

    init {
        player.addListener(listener)
    }

    fun open(video: LiveVideo, autoPlay: Boolean = true, fromStart: Boolean = false) {
        if (released) return
        if (current?.id == video.id && !fromStart && error == null) {
            if (autoPlay && !playing) {
                lib.pausePlayback()
                player.playWhenReady = true
            }
            return
        }
        saveProgress()
        current = video
        mirrors = liveVideoMirrors(video.url)
        mirrorIndex = 0
        firstFrame = false
        duration = 0L
        buffered = 0L
        error = null
        val startPos = if (fromStart) 0L else lib.videoPosition(video.id)
        position = startPos
        if (autoPlay) lib.pausePlayback()
        prepareCurrent(resumePos = startPos, autoPlay = autoPlay)
    }

    private fun prepareCurrent(resumePos: Long, autoPlay: Boolean) {
        val url = mirrors.getOrNull(mirrorIndex) ?: return
        buffering = autoPlay
        error = null
        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
        val source = hlsFactory.createMediaSource(item)
        player.stop()
        player.clearMediaItems()
        player.setMediaSource(source, resumePos.coerceAtLeast(0L))
        player.setPlaybackSpeed(videoSpeeds[speedIndex])
        player.playWhenReady = autoPlay
        player.prepare()
    }

    fun togglePlay() {
        val v = current ?: return
        if (error != null) {
            retry()
            return
        }
        if (player.playbackState == Player.STATE_ENDED) {
            open(v, autoPlay = true, fromStart = true)
            return
        }
        if (playing || buffering) {
            pause()
        } else {
            lib.pausePlayback()
            if (player.playbackState == Player.STATE_IDLE) {
                prepareCurrent(position, autoPlay = true)
            } else {
                player.playWhenReady = true
            }
        }
    }

    fun pause() {
        if (released) return
        saveProgress()
        player.playWhenReady = false
        playing = false
        buffering = false
    }

    fun seekTo(ms: Long) {
        if (released) return
        val clamped = if (duration > 0L) ms.coerceIn(0L, duration) else ms.coerceAtLeast(0L)
        position = clamped
        player.seekTo(clamped)
        current?.let { lib.saveVideoPosition(it.id, clamped) }
    }

    fun seekBy(deltaMs: Long) = seekTo(position + deltaMs)

    fun switchMirror(index: Int = (mirrorIndex + 1) % mirrors.size.coerceAtLeast(1)) {
        if (mirrors.isEmpty()) return
        val target = index.coerceIn(0, mirrors.lastIndex)
        mirrorIndex = target
        firstFrame = false
        lib.pausePlayback()
        prepareCurrent(resumePos = position, autoPlay = true)
    }

    fun retry() {
        if (current == null) return
        lib.pausePlayback()
        prepareCurrent(resumePos = position, autoPlay = true)
    }

    fun cycleSpeed() {
        speedIndex = (speedIndex + 1) % videoSpeeds.size
        player.setPlaybackSpeed(videoSpeeds[speedIndex])
    }

    fun speedLabel(): String {
        val s = videoSpeeds[speedIndex]
        return if (s % 1f == 0f) "${s.toInt()}.0x" else "${s}x"
    }

    fun mirrorLabel(idx: Int = mirrorIndex): String = mirrorLabels.getOrElse(idx) { "线路 ${idx + 1}" }

    fun syncTick() {
        if (released) return
        val state = player.playbackState
        if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) {
            position = player.currentPosition.coerceAtLeast(0L)
            buffered = player.bufferedPosition.coerceAtLeast(0L)
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            if (dur > 0L) duration = dur
        }
    }

    fun saveProgress() {
        if (released) return
        val v = current ?: return
        val pos = if (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING) {
            player.currentPosition.coerceAtLeast(0L)
        } else position
        if (pos > 0L) lib.saveVideoPosition(v.id, pos)
    }

    fun release() {
        if (released) return
        saveProgress()
        released = true
        player.removeListener(listener)
        player.release()
    }
}

@Composable
fun rememberLiveVideoController(lib: Library): LiveVideoController {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val controller = remember(context.applicationContext, lib) { LiveVideoController(context, lib) }

    LaunchedEffect(controller) {
        var ticks = 0
        while (true) {
            delay(500)
            controller.syncTick()
            if (controller.playing && ++ticks % 10 == 0) controller.saveProgress()
        }
    }

    DisposableEffect(lifecycle, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) controller.pause()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            controller.release()
        }
    }
    return controller
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun LiveVideoList(
    selectedId: String?,
    controller: LiveVideoController,
    topPadding: Dp,
    bottomPadding: Dp,
    onSelect: (LiveVideo) -> Unit,
) {
    val lib = LocalLibrary.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 14.dp,
            end = 14.dp,
            top = topPadding,
            bottom = bottomPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(liveVideos, key = { _, v -> v.id }) { _, v ->
            val isActive = selectedId == v.id
            val isPlayingThis = controller.current?.id == v.id && (controller.playing || controller.buffering)
            val savedPos = remember(v.id, controller.current?.id, controller.position) {
                if (controller.current?.id == v.id && controller.position > 0L) controller.position
                else lib.videoPosition(v.id)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(GroupShape)
                    .background(if (isActive) TgSurfaceHigh else TgSurface)
                    .border(
                        width = if (isActive) 1.5.dp else 0.75.dp,
                        color = if (isActive) TgAccentSoft else TgBorder,
                        shape = GroupShape,
                    )
                    .clickable { onSelect(v) }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(94.dp)) {
                    Cover(
                        title = v.coverKey,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(15.dp))
                            .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(15.dp)),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (isPlayingThis) TgAccent.copy(alpha = 0.92f) else Color(0xA60E1621))
                            .border(0.8.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlayingThis) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = Color.White,
                        )
                    }
                }
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = v.vol,
                            color = TgAccentSoft,
                            fontSize = 11.sp,
                            fontFamily = Mono,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(TgAccentMuted)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                        Text(
                            text = "${v.year} · ${v.venue}",
                            color = TgTextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = v.title,
                        color = if (isActive) TgAccentSoft else TgTextPrimary,
                        fontSize = 16.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val statusText = when {
                        isPlayingThis -> "正在播放 · ${controller.mirrorLabel()}"
                        savedPos > 10_000L -> "上次观看到 ${formatDuration(savedPos)}"
                        else -> "HLS 完整现场录像"
                    }
                    Text(
                        text = statusText,
                        color = if (isPlayingThis) TgAccentSoft else TgTextTertiary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        item(key = "live_audio_hint") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TgSurface)
                    .border(0.6.dp, TgBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Album, null, Modifier.size(18.dp), tint = TgAccentSoft)
                Text(
                    text = "13 组现场录音音频专辑已统一收纳在「专辑 → 现场录音」中。",
                    color = TgTextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

@Composable
fun LiveVideoDetailScreen(
    video: LiveVideo,
    controller: LiveVideoController,
    split: Boolean,
    attachSurface: Boolean,
    hazeState: HazeState,
    topInset: Dp,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onSelect: (LiveVideo) -> Unit,
    onFullscreen: () -> Unit,
) {
    val tone = tintFor(video.coverKey)
    LaunchedEffect(video.id) {
        if (controller.current?.id != video.id) {
            controller.open(video, autoPlay = true)
        }
    }

    Box(Modifier.fillMaxSize().background(TgCanvas)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().hazeSource(hazeState),
            contentPadding = PaddingValues(bottom = bottomPadding),
        ) {
            item(key = "video_stage") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to lerp(TgCanvas, tone, 0.30f),
                                0.7f to lerp(TgCanvas, tone, 0.08f),
                                1f to TgCanvas,
                            )
                        )
                        .padding(top = topInset + 66.dp, start = 14.dp, end = 14.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // 16:9 Live Video Player with rounded corners and Haze Liquid Glass HUD
                    LiveVideoSurface(
                        video = video,
                        controller = controller,
                        fullscreen = false,
                        attachSurface = attachSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(20.dp))
                            .border(0.8.dp, TgBorder, RoundedCornerShape(20.dp)),
                        onToggleFullscreen = onFullscreen,
                    )

                    // Metadata & mirror line selector card
                    TgGroupedCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = video.vol,
                                    color = TgAccentSoft,
                                    fontSize = 11.5.sp,
                                    fontFamily = Mono,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(TgAccentMuted)
                                        .padding(horizontal = 9.dp, vertical = 3.dp),
                                )
                                Muted("${video.year}  ·  ${video.venue}")
                                Spacer(Modifier.weight(1f))
                                if (controller.duration > 0L) {
                                    Text(
                                        text = formatDuration(controller.duration),
                                        color = TgTextSecondary,
                                        fontSize = 12.sp,
                                        fontFamily = Mono,
                                    )
                                }
                            }
                            Text(
                                text = video.title,
                                color = TgTextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            // CDN line switcher + actions
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                mirrorLabels.forEachIndexed { idx, label ->
                                    val selected = controller.mirrorIndex == idx
                                    Text(
                                        text = label,
                                        color = if (selected) Color.White else TgTextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (selected) TgAccent else TgSurfaceHigh)
                                            .clickable { controller.switchMirror(idx) }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                                Text(
                                    text = "从头播放",
                                    color = TgAccentSoft,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(TgAccentMuted)
                                        .clickable { controller.open(video, autoPlay = true, fromStart = true) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (!split) {
                item(key = "switch_title") {
                    Text(
                        text = "全部现场录像",
                        color = TgTextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 10.dp),
                    )
                }
                itemsIndexed(liveVideos, key = { _, v -> "switch_${v.id}" }) { i, v ->
                    val active = v.id == video.id
                    val first = i == 0
                    val last = i == liveVideos.lastIndex
                    val shape = RoundedCornerShape(
                        topStart = if (first) 20.dp else 0.dp,
                        topEnd = if (first) 20.dp else 0.dp,
                        bottomStart = if (last) 20.dp else 0.dp,
                        bottomEnd = if (last) 20.dp else 0.dp,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .clip(shape)
                            .background(if (active) lerp(TgSurface, TgAccent, 0.14f) else TgSurface)
                            .clickable { onSelect(v) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Cover(v.coverKey, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "${v.vol} · ${v.title}",
                                    color = if (active) TgAccentSoft else TgTextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Muted("${v.year} · ${v.venue}")
                            }
                            if (active) {
                                Icon(Icons.Rounded.GraphicEq, "当前录像", Modifier.size(20.dp), tint = TgAccentSoft)
                            }
                        }
                        if (!last) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 70.dp, end = 14.dp),
                                thickness = 0.6.dp,
                                color = TgDivider,
                            )
                        }
                    }
                }
            }
        }

        // Floating progressive-blur top bar
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .hazeBlur(input = HazeInput.Sources(hazeState), style = TopBarBlurStyle)
                .padding(top = topInset + 8.dp, bottom = 14.dp, start = 14.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!split) GlassCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", hazeState, click = onBack)
            Title("Live 现场", Modifier.weight(1f), 18)
            GlassCircleButton(Icons.Rounded.Fullscreen, "全屏播放", hazeState, click = onFullscreen)
        }
    }
}

@Composable
fun FullscreenLiveVideoOverlay(
    video: LiveVideo,
    controller: LiveVideoController,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    BackHandler(onBack = onExit)

    DisposableEffect(context, view) {
        val activity = context.findActivity()
        val window = activity?.window
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        insetsController?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LiveVideoSurface(
            video = video,
            controller = controller,
            fullscreen = true,
            modifier = Modifier.fillMaxSize(),
            onToggleFullscreen = onExit,
        )
    }
}

@Composable
private fun LiveVideoSurface(
    video: LiveVideo,
    controller: LiveVideoController,
    fullscreen: Boolean,
    attachSurface: Boolean = true,
    modifier: Modifier = Modifier,
    onToggleFullscreen: () -> Unit,
) {
    val videoHaze = rememberHazeState()
    var showHud by remember { mutableStateOf(true) }
    var dragPos by remember(video.id) { mutableStateOf<Float?>(null) }

    LaunchedEffect(showHud, controller.playing, dragPos) {
        if (showHud && controller.playing && dragPos == null) {
            delay(4000)
            showHud = false
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { showHud = !showHud },
        contentAlignment = Alignment.Center,
    ) {
        val boxRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else 16f / 9f
        val videoRatio = controller.aspectRatio
        val fitModifier = if (boxRatio > videoRatio) {
            Modifier.fillMaxHeight().aspectRatio(videoRatio, matchHeightConstraintsFirst = true)
        } else {
            Modifier.fillMaxWidth().aspectRatio(videoRatio, matchHeightConstraintsFirst = false)
        }

        // Video layer captured by Haze so the Glass HUD refracts live concert frames!
        Box(
            modifier = Modifier.fillMaxSize().hazeSource(videoHaze),
            contentAlignment = Alignment.Center,
        ) {
            if (attachSurface) {
                var boundView by remember { mutableStateOf<TextureView?>(null) }
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            tv.keepScreenOn = controller.playing
                            boundView = tv
                            controller.player.setVideoTextureView(tv)
                        }
                    },
                    update = { tv ->
                        tv.keepScreenOn = controller.playing
                        if (boundView !== tv) {
                            boundView = tv
                            controller.player.setVideoTextureView(tv)
                        }
                    },
                    modifier = fitModifier,
                )
                DisposableEffect(controller) {
                    onDispose {
                        boundView?.let { controller.player.clearVideoTextureView(it) }
                    }
                }
            }

            if (!controller.firstFrame || !attachSurface) {
                Cover(video.coverKey, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Color(0x990E1621)))
            }
        }

        // Center loading spinner when HUD is hidden during rebuffering
        if (controller.buffering && !showHud && controller.error == null) {
            CircularProgressIndicator(Modifier.size(34.dp), color = TgAccentSoft, strokeWidth = 3.dp)
        }

        // Error overlay
        controller.error?.let { errMsg ->
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .hazeGlass(input = HazeInput.Sources(videoHaze), style = GlassVideoBarStyle)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(errMsg, color = TgTextPrimary, fontSize = 13.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { controller.retry() },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    ) { Text("重试", fontSize = 13.sp) }
                    OutlinedButton(
                        onClick = { controller.switchMirror() },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, TgBorder),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) { Text("切换线路", color = TgAccentSoft, fontSize = 13.sp) }
                }
            }
        }

        // Animated Haze Liquid Glass HUD
        AnimatedVisibility(
            visible = (showHud || !controller.playing) && controller.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color(0x88000000),
                            0.35f to Color(0x22000000),
                            0.65f to Color(0x22000000),
                            1f to Color(0x99000000),
                        )
                    )
                    .padding(
                        horizontal = if (fullscreen) 24.dp else 10.dp,
                        vertical = if (fullscreen) 16.dp else 8.dp,
                    ),
            ) {
                // Top HUD row
                Row(
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (fullscreen) {
                        GlassCircleButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            label = "退出全屏",
                            hazeState = videoHaze,
                            buttonSize = 38.dp,
                            iconSize = 20.dp,
                            click = onToggleFullscreen,
                        )
                        Text(
                            text = "${video.vol} · ${video.title}",
                            color = TgTextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Box(
                        modifier = Modifier
                            .hazeGlass(input = HazeInput.Sources(videoHaze), style = GlassStatusPillStyle)
                            .clip(CircleShape)
                            .clickable { controller.switchMirror() }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(controller.mirrorLabel(), color = TgTextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    }
                    Box(
                        modifier = Modifier
                            .hazeGlass(input = HazeInput.Sources(videoHaze), style = GlassStatusPillStyle)
                            .clip(CircleShape)
                            .clickable { controller.cycleSpeed() }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(controller.speedLabel(), color = TgAccentSoft, fontSize = 11.5.sp, fontFamily = Mono, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Center playback controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (fullscreen) 28.dp else 18.dp),
                ) {
                    GlassCircleButton(
                        icon = Icons.Rounded.Replay10,
                        label = "快退 15 秒",
                        hazeState = videoHaze,
                        buttonSize = if (fullscreen) 46.dp else 40.dp,
                        iconSize = 22.dp,
                        click = { controller.seekBy(-15_000L) },
                    )
                    IconButton(
                        onClick = { controller.togglePlay() },
                        modifier = Modifier
                            .size(if (fullscreen) 62.dp else 54.dp)
                            .clip(CircleShape)
                            .background(TgAccent.copy(alpha = 0.94f)),
                    ) {
                        if (controller.buffering) {
                            CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.6.dp)
                        } else {
                            Icon(
                                imageVector = if (controller.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (controller.playing) "暂停视频" else "播放视频",
                                modifier = Modifier.size(34.dp),
                                tint = Color.White,
                            )
                        }
                    }
                    GlassCircleButton(
                        icon = Icons.Rounded.Forward10,
                        label = "快进 15 秒",
                        hazeState = videoHaze,
                        buttonSize = if (fullscreen) 46.dp else 40.dp,
                        iconSize = 22.dp,
                        click = { controller.seekBy(15_000L) },
                    )
                }

                // Bottom Liquid Glass seek bar
                val maxDur = controller.duration.toFloat().coerceAtLeast(1f)
                val sliderVal = dragPos ?: controller.position.toFloat().coerceIn(0f, maxDur)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .hazeGlass(input = HazeInput.Sources(videoHaze), style = GlassVideoBarStyle)
                        .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatDuration(sliderVal.toLong()),
                        color = TgTextPrimary,
                        fontFamily = Mono,
                        fontSize = 11.5.sp,
                    )
                    Slider(
                        value = sliderVal,
                        onValueChange = { dragPos = it },
                        enabled = controller.duration > 0L,
                        valueRange = 0f..maxDur,
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = TgAccentSoft,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                        ),
                        onValueChangeFinished = {
                            dragPos?.let { controller.seekTo(it.toLong()) }
                            dragPos = null
                        },
                    )
                    Text(
                        text = if (controller.duration > 0L) formatDuration(controller.duration) else "缓冲中",
                        color = Color(0xFFC5D2DF),
                        fontFamily = Mono,
                        fontSize = 11.5.sp,
                    )
                    IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            contentDescription = if (fullscreen) "退出全屏" else "全屏播放",
                            modifier = Modifier.size(21.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}
