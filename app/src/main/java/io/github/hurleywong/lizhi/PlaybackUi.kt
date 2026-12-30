package io.github.hurleywong.lizhi

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

@Composable
fun AlbumDetail(
    a: Album,
    split: Boolean,
    state: LazyListState,
    hazeState: HazeState,
    topInset: Dp,
    bottomPadding: Dp,
    back: () -> Unit,
    play: (Track, List<Track>) -> Unit,
    add: () -> Unit,
) {
    val rawTone = tintFor(a.title)
    val tone by animateColorAsState(targetValue = rawTone, animationSpec = tween(220), label = "album_hero_tone")
    Box(Modifier.fillMaxSize().background(TgCanvas)) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().hazeSource(hazeState),
            contentPadding = PaddingValues(bottom = bottomPadding),
        ) {
            item(key = "hero") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to lerp(TgCanvas, tone, 0.36f),
                                0.72f to lerp(TgCanvas, tone, 0.10f),
                                1f to TgCanvas,
                            )
                        )
                        .padding(top = topInset + 68.dp, start = 18.dp, end = 18.dp, bottom = 18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val lib = LocalLibrary.current
                        val playing by lib.playing.collectAsState()
                        val current by lib.current.collectAsState()
                        val vinylStyle by lib.vinylStyle.collectAsState()
                        val albumPlaying = playing && current?.album == a.title
                        VinylSleevePeek(
                            albumTitle = a.title,
                            playing = albumPlaying,
                            style = vinylStyle,
                            sleeveSize = 114.dp,
                            peekFraction = 0.42f,
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = a.title,
                                color = TgTextPrimary,
                                fontSize = 22.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(8.dp))
                            Muted(listOf("李志", a.year).filter { it.isNotBlank() }.joinToString("  ·  "))
                            Spacer(Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "${a.tracks.size} 首",
                                    color = TgTextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                                if (a.localCount > 0) {
                                    Text(
                                        text = "本地 ${a.localCount} 首",
                                        color = TgAccentSoft,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(TgAccentMuted)
                                            .padding(horizontal = 10.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    PlayListButton(a.tracks, play)
                }
            }
            groupedTrackItems(a.tracks, play)
        }

        // Floating progressive blur + Liquid Glass header
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .hazeBlur(input = HazeInput.Sources(hazeState), style = TopBarBlurStyle)
                .padding(top = topInset + 8.dp, bottom = 14.dp, start = 14.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!split) GlassCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", hazeState, click = back)
            Title(if (a.kind == "live") "演出现场" else "专辑详情", Modifier.weight(1f), 18)
            GlassCircleButton(Icons.Rounded.Add, "添加音频", hazeState, click = add)
        }
    }
}

@Composable
fun Songs(
    title: String,
    tracks: List<Track>,
    play: (Track, List<Track>) -> Unit,
    add: (() -> Unit)? = null,
    remove: ((Track) -> Unit)? = null,
    empty: String,
    topPadding: Dp = 12.dp,
    bottomPadding: Dp = 24.dp,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
    ) {
        item(key = "section_header") {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Title(title, Modifier.weight(1f), 20)
                    Text(
                        text = "${tracks.size} 首",
                        color = TgTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(TgSurfaceHigh)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                if (tracks.any { it.playable }) {
                    Spacer(Modifier.height(12.dp))
                    PlayListButton(tracks, play)
                }
                if (tracks.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 36.dp)
                            .clip(GroupShape)
                            .background(TgSurface)
                            .border(0.75.dp, TgBorder, GroupShape)
                            .padding(horizontal = 24.dp, vertical = 38.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(66.dp)
                                .clip(CircleShape)
                                .background(TgAccentMuted),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (add != null) Icons.Rounded.FolderOpen else Icons.Rounded.LibraryMusic,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = TgAccentSoft,
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(empty, color = TgTextSecondary, fontSize = 14.sp)
                        if (add != null) {
                            Spacer(Modifier.height(18.dp))
                            Button(
                                onClick = add,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.height(44.dp),
                            ) {
                                Text("查找手机音乐", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
        groupedTrackItems(tracks, play, showAlbum = true, remove = remove)
    }
}

@Composable
private fun PlayListButton(tracks: List<Track>, play: (Track, List<Track>) -> Unit) {
    val ready = tracks.filter { it.playable }
    if (ready.isEmpty()) return
    Button(
        onClick = { play(ready.first(), ready) },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = TgAccent, contentColor = Color.White),
    ) {
        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(22.dp))
        Spacer(Modifier.width(6.dp))
        Text("播放全部  ·  ${ready.size} 首", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun LazyListScope.groupedTrackItems(
    tracks: List<Track>,
    play: (Track, List<Track>) -> Unit,
    showAlbum: Boolean = false,
    remove: ((Track) -> Unit)? = null,
    horizontalMargin: Dp = 14.dp,
) {
    itemsIndexed(tracks, key = { idx, t -> "${t.uri}#$idx" }) { i, t ->
        val lib = LocalLibrary.current
        val current by lib.current.collectAsState()
        val durations by lib.durations.collectAsState()
        val selected = current?.uri == t.uri
        val length = t.length.takeIf { it > 0L } ?: durations[t.key] ?: 0L
        val first = i == 0
        val last = i == tracks.lastIndex
        val shape = RoundedCornerShape(
            topStart = if (first) 20.dp else 0.dp,
            topEnd = if (first) 20.dp else 0.dp,
            bottomStart = if (last) 20.dp else 0.dp,
            bottomEnd = if (last) 20.dp else 0.dp,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalMargin)
                .clip(shape)
                .background(if (selected) lerp(TgSurface, TgAccent, 0.14f) else TgSurface)
                .clickable { play(t, tracks) },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showAlbum) {
                    Box(Modifier.size(44.dp)) {
                        Cover(t.album, Modifier.fillMaxSize().clip(RoundedCornerShape(11.dp)))
                        if (selected) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(Color(0x990E1621)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.GraphicEq, "当前曲目", Modifier.size(20.dp), tint = TgAccentSoft)
                            }
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                } else {
                    Box(Modifier.width(34.dp), contentAlignment = Alignment.CenterStart) {
                        if (selected) Icon(Icons.Rounded.GraphicEq, "当前曲目", Modifier.size(20.dp), tint = TgAccentSoft)
                        else Text(
                            text = (i + 1).toString().padStart(2, '0'),
                            color = TgTextTertiary,
                            fontFamily = Mono,
                            fontSize = 13.sp,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = t.title,
                        color = if (selected) TgAccentSoft else TgTextPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (showAlbum) {
                        Spacer(Modifier.height(2.dp))
                        Muted(t.album)
                    }
                }
                if (t.playable) {
                    if (remove != null && t.isLocal && !t.fromDevice) {
                        Tool(Icons.Rounded.RemoveCircleOutline, "移除关联", TgTextSecondary, 19) { remove(t) }
                    } else if (length > 0L) {
                        Text(
                            text = formatTime(length),
                            color = TgTextTertiary,
                            fontFamily = Mono,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(end = 2.dp),
                        )
                    }
                } else {
                    Tool(Icons.Rounded.PlayCircleOutline, "查找并播放", TgTextSecondary, 21) { play(t, tracks) }
                }
                Heart(t)
            }
            if (!last) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = if (showAlbum) 70.dp else 48.dp, end = 14.dp),
                    thickness = 0.6.dp,
                    color = TgDivider,
                )
            }
        }
    }
}

@Composable
private fun Heart(t: Track) {
    val lib = LocalLibrary.current
    val fav by lib.favorites.collectAsState()
    val selected = t.key in fav
    Tool(
        icon = if (selected) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        label = if (selected) "取消收藏" else "收藏歌曲",
        color = if (selected) TgFavorite else TgTextTertiary,
        size = 20,
    ) { lib.toggleFavorite(t) }
}

@Composable
fun MiniPlayer(
    t: Track,
    hazeState: HazeState,
    open: () -> Unit,
    queue: () -> Unit,
) {
    val lib = LocalLibrary.current
    val position by lib.position.collectAsState()
    val duration by lib.duration.collectAsState()
    val buffering by lib.buffering.collectAsState()
    val tone = tintFor(t.album)

    Box(
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .hazeGlass(input = HazeInput.Sources(hazeState), style = GlassMiniPlayerStyle),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MiniPlayerShape)
                .background(
                    Brush.horizontalGradient(
                        listOf(tone.copy(alpha = 0.22f), Color.Transparent)
                    )
                )
                .clickable(onClick = open),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 9.dp, end = 6.dp, top = 8.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val playing by lib.playing.collectAsState()
                val vinylStyle by lib.vinylStyle.collectAsState()
                VinylSleevePeek(
                    albumTitle = t.album,
                    playing = playing,
                    style = vinylStyle,
                    sleeveSize = 42.dp,
                    peekFraction = 0.40f,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Title(t.title, size = 15)
                    Muted("${t.album}  ·  ${if (t.isLocal) "本地" else "在线"}", color = Color(0xFFB7C7D8))
                }
                PlayButton(big = false)
                Tool(Icons.Rounded.SkipNext, "下一首", TgTextPrimary, 24) { lib.command("next") }
                Tool(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列", TgTextSecondary, 21, queue)
            }
            if (buffering && duration == 0L) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.5.dp),
                    color = TgAccentSoft,
                    trackColor = Color.White.copy(alpha = 0.10f),
                )
            } else {
                LinearProgressIndicator(
                    progress = { (position.toFloat() / duration.coerceAtLeast(1L)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(2.5.dp),
                    color = TgAccentSoft,
                    trackColor = Color.White.copy(alpha = 0.10f),
                )
            }
        }
    }
}

@Composable
private fun PlayButton(big: Boolean) {
    val lib = LocalLibrary.current
    val playing by lib.playing.collectAsState()
    val buffering by lib.buffering.collectAsState()
    val bg = if (big) TgAccent else TgAccentMuted
    val fg = if (big) Color.White else TgAccentSoft
    IconButton(
        onClick = { lib.command("toggle") },
        modifier = Modifier
            .size(if (big) 64.dp else 40.dp)
            .clip(CircleShape)
            .background(bg),
    ) {
        if (buffering) {
            CircularProgressIndicator(
                modifier = Modifier.size(if (big) 26.dp else 20.dp),
                color = fg,
                strokeWidth = if (big) 2.8.dp else 2.2.dp,
            )
        } else {
            Icon(
                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放",
                modifier = Modifier.size(if (big) 36.dp else 24.dp),
                tint = fg,
            )
        }
    }
}

@Composable
fun NowPlaying(
    t: Track,
    topInset: Dp,
    bottomInset: Dp,
    close: () -> Unit,
    queue: () -> Unit,
    settings: () -> Unit,
) {
    val lib = LocalLibrary.current
    val mode by lib.mode.collectAsState()
    val playing by lib.playing.collectAsState()
    val buffering by lib.buffering.collectAsState()
    val position by lib.position.collectAsState()
    val duration by lib.duration.collectAsState()
    val vinylStyle by lib.vinylStyle.collectAsState()
    val playerHaze = rememberHazeState()
    val progressFraction = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f

    BoxWithConstraints(Modifier.fillMaxSize().background(TgCanvas)) {
        BlurredArtworkBackdrop(t.album, Modifier.fillMaxSize().hazeSource(playerHaze))

        val availableH = maxHeight - topInset - bottomInset
        val deckSize = minOf(maxWidth - 36.dp, (availableH - 340.dp).coerceIn(190.dp, 390.dp))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = topInset + 10.dp, bottom = bottomInset + 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top glass header bar with MD Vinyl style switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                GlassCircleButton(Icons.Rounded.KeyboardArrowDown, "收起播放器", playerHaze, iconSize = 26.dp, click = close)
                Box(
                    modifier = Modifier
                        .hazeGlass(input = HazeInput.Sources(playerHaze), style = GlassStatusPillStyle)
                        .clip(CircleShape)
                        .clickable {
                            lib.cycleVinylStyle()
                            lib.message("唱盘风格：${lib.vinylStyle.value.label}")
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "${vinylStyle.label} · ${if (t.isLocal) "本地" else "在线"}",
                        color = TgTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                GlassCircleButton(Icons.Rounded.Settings, "设置与检查更新", playerHaze, click = settings)
            }

            // MD Vinyl (谜底黑胶) Interactive Spinning Turntable & Tonearm
            MdVinylTurntable(
                albumTitle = t.album,
                trackKey = t.key,
                playing = playing,
                progressFraction = progressFraction,
                style = vinylStyle,
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .size(deckSize.coerceAtLeast(180.dp)),
                onSetPlaying = { wantPlay ->
                    if (wantPlay && !playing && !buffering) lib.command("toggle")
                    else if (!wantPlay && (playing || buffering)) lib.command("pause")
                },
            )

            // Metadata + Seek + Liquid Glass Control Dock
            Column(
                modifier = Modifier
                    .widthIn(max = 500.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = t.title,
                            color = TgTextPrimary,
                            fontSize = 24.sp,
                            lineHeight = 30.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Muted("${t.artist}  ·  ${t.album}  ·  ${if (t.isLocal) "本地" else "在线"}")
                    }
                    val fav by lib.favorites.collectAsState()
                    val isFav = t.key in fav
                    GlassCircleButton(
                        icon = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        label = if (isFav) "取消收藏" else "收藏歌曲",
                        hazeState = playerHaze,
                        tint = if (isFav) TgFavorite else TgTextPrimary,
                        click = { lib.toggleFavorite(t) },
                    )
                }

                Spacer(Modifier.height(14.dp))
                SeekBar(t)
                Spacer(Modifier.height(16.dp))

                // Floating Liquid Glass controls dock
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .hazeGlass(input = HazeInput.Sources(playerHaze), style = GlassPlayerDockStyle)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Tool(
                            icon = when (mode) {
                                Mode.LOOP -> Icons.Rounded.Repeat
                                Mode.ONE -> Icons.Rounded.RepeatOne
                                Mode.SHUFFLE -> Icons.Rounded.Shuffle
                            },
                            label = mode.label,
                            color = if (mode == Mode.LOOP) TgTextSecondary else TgAccentSoft,
                            size = 22,
                            click = lib::cycle,
                        )
                        Tool(Icons.Rounded.SkipPrevious, "上一首", TgTextPrimary, 34) { lib.command("prev") }
                        PlayButton(big = true)
                        Tool(Icons.Rounded.SkipNext, "下一首", TgTextPrimary, 34) { lib.command("next") }
                        Tool(Icons.AutoMirrored.Rounded.QueueMusic, "播放列表", TgTextSecondary, 22, queue)
                    }
                }
            }
        }
    }
}

@Composable
private fun SeekBar(t: Track) {
    val lib = LocalLibrary.current
    val position by lib.position.collectAsState()
    val duration by lib.duration.collectAsState()
    val buffering by lib.buffering.collectAsState()
    var drag by remember(t) { mutableStateOf<Float?>(null) }
    val maxVal = duration.toFloat().coerceAtLeast(1f)
    val value = drag ?: position.toFloat().coerceIn(0f, maxVal)

    Slider(
        value = value,
        onValueChange = { drag = it },
        enabled = duration > 0L,
        valueRange = 0f..maxVal,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = TgAccentSoft,
            inactiveTrackColor = Color.White.copy(alpha = 0.16f),
            disabledThumbColor = TgTextTertiary,
            disabledActiveTrackColor = TgAccentMuted,
            disabledInactiveTrackColor = Color.White.copy(alpha = 0.10f),
        ),
        onValueChangeFinished = {
            drag?.let { lib.command("seek", it.toLong()) }
            drag = null
        },
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTime(value.toLong()), color = TgTextSecondary, fontFamily = Mono, fontSize = 12.sp)
        Text(
            text = if (duration > 0L) formatTime(duration) else if (buffering) "缓冲中…" else "--:--",
            color = TgTextSecondary,
            fontFamily = Mono,
            fontSize = 12.sp,
        )
    }
}

@Composable
fun QueueDialog(close: () -> Unit) {
    val lib = LocalLibrary.current
    val tracks by lib.queue.collectAsState()
    TgModalDialog(
        onDismiss = close,
        title = "播放队列",
        badge = "${tracks.size} 首",
        content = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
            ) {
                groupedTrackItems(
                    tracks = tracks,
                    play = { t, list -> lib.play(t, list); close() },
                    showAlbum = true,
                    horizontalMargin = 0.dp,
                )
            }
        },
        footer = {
            TextButton(close) { Text("关闭", color = TgAccentSoft) }
        },
    )
}
