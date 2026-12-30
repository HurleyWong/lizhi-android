package io.github.hurleywong.lizhi

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Shared filter chip row + view-mode switch ("黑胶架" MD Vinyl 3D crate vs "网格" compact grid).
 */
@Composable
fun AlbumFilterBar(
    filters: List<String>,
    filter: Int,
    onFilter: (Int) -> Unit,
    shelfMode: Boolean,
    onToggleShelf: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            filters.forEachIndexed { idx, label ->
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
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(TgSurface)
                .border(0.7.dp, TgBorder, CircleShape)
                .clickable { onToggleShelf(!shelfMode) }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (shelfMode) Icons.Rounded.GridView else Icons.Rounded.Album,
                contentDescription = if (shelfMode) "切换网格视图" else "切换黑胶唱片架",
                modifier = Modifier.size(15.dp),
                tint = TgAccentSoft,
            )
            Text(
                text = if (shelfMode) "网格" else "唱片架",
                color = TgAccentSoft,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/**
 * MD Vinyl (谜底黑胶) 3D Stacked Vinyl Record Crate:
 * - Physical LP sleeves tilted in real-time 3D perspective as you flip through the crate
 * - The focused sleeve rises upright with its black vinyl record smoothly gliding out of the jacket
 * - Tapping an album plays a spring pull-out animation where the vinyl slides further out & turns
 *   before opening the album tracks (or immediately starts playing when tapping the Play button)
 */
@Composable
fun VinylAlbumShelf(
    items: List<Album>,
    filters: List<String>,
    filter: Int,
    onFilter: (Int) -> Unit,
    onToggleShelf: (Boolean) -> Unit,
    listState: LazyListState,
    selected: String?,
    topPadding: Dp,
    bottomPadding: Dp,
    open: (Album) -> Unit,
    playAlbum: (Album) -> Unit,
) {
    val lib = LocalLibrary.current
    val playing by lib.playing.collectAsState()
    val current by lib.current.collectAsState()
    val vinylStyle by lib.vinylStyle.collectAsState()
    val scope = rememberCoroutineScope()
    var pickingTitle by remember { mutableStateOf<String?>(null) }

    // Determine which album card is closest to the upper-center focal band of the crate
    val focusedIndex by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val cards = info.visibleItemsInfo.filter { it.index >= 1 }
            if (cards.isEmpty()) 0
            else {
                val vpHeight = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
                val focalY = info.viewportStartOffset + vpHeight * 0.36f
                cards.minByOrNull { abs((it.offset + it.size * 0.5f) - focalY) }?.index?.minus(1) ?: 0
            }
        }
    }

    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)

    LazyColumn(
        state = listState,
        flingBehavior = snapFling,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = topPadding, bottom = bottomPadding + 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "shelf_filter_bar") {
            AlbumFilterBar(
                filters = filters,
                filter = filter,
                onFilter = onFilter,
                shelfMode = true,
                onToggleShelf = onToggleShelf,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        itemsIndexed(items, key = { _, a -> "shelf_${a.title}" }) { index, album ->
            // Real-time 3D perspective metrics driven smoothly by scroll position
            val normalizedOffset by remember(listState, index) {
                derivedStateOf {
                    val info = listState.layoutInfo
                    val item = info.visibleItemsInfo.firstOrNull { it.index == index + 1 }
                        ?: return@derivedStateOf if (index < focusedIndex) -1f else 1f
                    val vpHeight = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
                    val focalY = info.viewportStartOffset + vpHeight * 0.36f
                    val itemCenter = item.offset + item.size * 0.5f
                    ((itemCenter - focalY) / (vpHeight * 0.45f)).coerceIn(-1.25f, 1.25f)
                }
            }

            val isFocused = index == focusedIndex || selected == album.title
            val isPicking = pickingTitle == album.title
            val isPlayingThis = playing && current?.album == album.title

            VinylCrateRecordCard(
                album = album,
                vinylStyle = vinylStyle,
                normalizedOffset = normalizedOffset,
                isFocused = isFocused,
                isPicking = isPicking,
                isPlayingThis = isPlayingThis,
                isSelectedSplit = selected == album.title,
                onSelect = {
                    if (pickingTitle != null) return@VinylCrateRecordCard
                    pickingTitle = album.title
                    scope.launch {
                        delay(220)
                        open(album)
                        delay(120)
                        pickingTitle = null
                    }
                },
                onQuickPlay = {
                    if (pickingTitle != null) return@VinylCrateRecordCard
                    pickingTitle = album.title
                    scope.launch {
                        delay(190)
                        playAlbum(album)
                        delay(120)
                        pickingTitle = null
                    }
                },
            )
        }
    }
}

@Composable
private fun VinylCrateRecordCard(
    album: Album,
    vinylStyle: VinylStyle,
    normalizedOffset: Float,
    isFocused: Boolean,
    isPicking: Boolean,
    isPlayingThis: Boolean,
    isSelectedSplit: Boolean,
    onSelect: () -> Unit,
    onQuickPlay: () -> Unit,
) {
    val tone = tintFor(album.title)
    val absOff = abs(normalizedOffset).coerceIn(0f, 1.1f)

    // Authentic MD Vinyl 3D perspective tilt + sleeve lift on pick
    val pickScale by animateFloatAsState(
        targetValue = if (isPicking) 1.035f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 280f),
        label = "crate_pick_scale",
    )
    // Vinyl disc smoothly slides out of the cardboard sleeve on focus, and glides further out on selection
    val pullProgress by animateFloatAsState(
        targetValue = when {
            isPicking -> 0.86f
            isPlayingThis -> 0.56f
            isFocused -> 0.46f
            else -> 0.14f
        },
        animationSpec = spring(
            dampingRatio = if (isPicking) 0.56f else 0.72f,
            stiffness = if (isPicking) 230f else 190f,
        ),
        label = "vinyl_pull_out",
    )
    val pullTurnDeg by animateFloatAsState(
        targetValue = when {
            isPicking -> 44f
            isFocused -> 14f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 190f),
        label = "vinyl_pull_turn",
    )
    val spinDeg by rememberTurntableAngle(playing = isPlayingThis, targetDegPerSec = 42f)

    val depthScale = (1f - absOff * 0.085f).coerceIn(0.88f, 1f) * pickScale
    val tiltX = if (isPicking) 0f else (-normalizedOffset * 15f).coerceIn(-18f, 18f)
    val cardAlpha = if (isPicking || isFocused) 1f else (1f - absOff * 0.24f).coerceIn(0.72f, 1f)
    val cardShape = RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isPicking) 30f else if (isFocused) 15f else (10f - absOff * 5f))
            .graphicsLayer {
                scaleX = depthScale
                scaleY = depthScale
                rotationX = tiltX
                alpha = cardAlpha
                cameraDistance = 14f * density
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
            .shadow(
                elevation = if (isPicking || isFocused) 20.dp else 8.dp,
                shape = cardShape,
                ambientColor = Color.Black,
                spotColor = Color.Black,
            )
            .clip(cardShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        lerp(TgSurface, tone, if (isFocused || isPicking) 0.34f else 0.14f),
                        lerp(TgSurface, TgCanvas, 0.38f),
                    )
                )
            )
            .border(
                width = if (isSelectedSplit || isPicking) 1.4.dp else if (isFocused) 1.dp else 0.7.dp,
                color = when {
                    isPicking || isSelectedSplit -> TgAccentSoft.copy(alpha = 0.85f)
                    isFocused -> Color.White.copy(alpha = 0.22f)
                    else -> TgBorder
                },
                shape = cardShape,
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: Physical LP Cardboard Sleeve + Black Vinyl Disc sliding smoothly out to the right
            val sleeveSize = 120.dp
            val discSize = 110.dp
            Box(
                modifier = Modifier
                    .width(sleeveSize + 56.dp)
                    .height(sleeveSize),
                contentAlignment = Alignment.CenterStart,
            ) {
                // Sliding black vinyl disc behind the right edge of the sleeve
                VinylRecordDisc(
                    albumTitle = album.title,
                    rotationDegrees = if (isPlayingThis) spinDeg else pullTurnDeg,
                    style = vinylStyle,
                    modifier = Modifier
                        .size(discSize)
                        .offset(x = (6f + pullProgress * 58f).dp),
                )

                // Cardboard LP jacket with subtle tactile spine crease & shadow
                val jacketShape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .size(sleeveSize)
                        .shadow(14.dp, jacketShape, ambientColor = Color.Black, spotColor = Color.Black)
                        .clip(jacketShape)
                        .border(0.8.dp, Color.White.copy(alpha = 0.20f), jacketShape),
                ) {
                    Cover(title = album.title, modifier = Modifier.fillMaxSize())
                    Canvas(Modifier.fillMaxSize()) {
                        // Left cardboard spine fold & right sleeve opening shadow
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0.00f to Color.White.copy(alpha = 0.26f),
                                0.045f to Color.Black.copy(alpha = 0.22f),
                                0.085f to Color.Transparent,
                                0.90f to Color.Transparent,
                                1.00f to Color.Black.copy(alpha = 0.36f),
                            )
                        )
                    }
                    if (isPlayingThis) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xCC0E1621))
                                .border(0.6.dp, TgAccentSoft.copy(alpha = 0.6f), CircleShape)
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.GraphicEq, null, Modifier.size(12.dp), tint = TgAccentSoft)
                                Text("旋转中", color = TgAccentSoft, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            // Right: Album sleeve metadata + quick spin play trigger
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (album.year.isNotBlank()) {
                        Text(
                            text = album.year,
                            color = TgAccentSoft,
                            fontSize = 11.sp,
                            fontFamily = Mono,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(TgAccentMuted)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = when (album.kind) {
                            "album" -> "录音室"
                            "live" -> "现场录音"
                            else -> "合集"
                        },
                        color = TgTextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                Text(
                    text = album.title,
                    color = TgTextPrimary,
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Muted("${album.tracks.size} 首")
                    if (album.localCount > 0) {
                        Text(
                            text = "本地 ${album.localCount}",
                            color = TgAccentSoft,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (isPicking) "抽出唱片…" else "点击选碟",
                        color = if (isFocused || isPicking) TgAccentSoft else TgTextTertiary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (isFocused || isPlayingThis) TgAccent else TgSurfaceHigh)
                            .border(
                                0.7.dp,
                                if (isFocused || isPlayingThis) Color.White.copy(alpha = 0.25f) else TgBorder,
                                CircleShape,
                            )
                            .clickable(onClick = onQuickPlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "播放《${album.title}》",
                            modifier = Modifier.size(20.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact 2-column grid view with subtle MD Vinyl sleeve peek & pull-out animation on tap.
 */
@Composable
fun VinylAlbumGrid(
    items: List<Album>,
    filters: List<String>,
    filter: Int,
    onFilter: (Int) -> Unit,
    onToggleShelf: (Boolean) -> Unit,
    state: LazyGridState,
    selected: String?,
    topPadding: Dp,
    bottomPadding: Dp,
    open: (Album) -> Unit,
) {
    val lib = LocalLibrary.current
    val vinylStyle by lib.vinylStyle.collectAsState()
    val scope = rememberCoroutineScope()
    var pickingTitle by remember { mutableStateOf<String?>(null) }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(154.dp),
        state = state,
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = topPadding, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "album_filter_bar", span = { GridItemSpan(maxLineSpan) }) {
            AlbumFilterBar(
                filters = filters,
                filter = filter,
                onFilter = onFilter,
                shelfMode = false,
                onToggleShelf = onToggleShelf,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
        items(items, key = { it.title }) { a ->
            val isSelected = selected == a.title
            val isPicking = pickingTitle == a.title
            val peekOffset by animateFloatAsState(
                targetValue = if (isPicking) 1f else 0f,
                animationSpec = spring(dampingRatio = 0.62f, stiffness = 260f),
                label = "grid_vinyl_peek",
            )
            Column(
                modifier = Modifier
                    .graphicsLayer {
                        val s = 1f + peekOffset * 0.03f
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CardShape)
                    .background(if (isSelected || isPicking) TgSurfaceHigh else TgSurface)
                    .border(
                        width = if (isSelected || isPicking) 1.5.dp else 0.75.dp,
                        color = if (isSelected || isPicking) TgAccentSoft else TgBorder,
                        shape = CardShape,
                    )
                    .clickable {
                        if (pickingTitle != null) return@clickable
                        pickingTitle = a.title
                        scope.launch {
                            delay(170)
                            open(a)
                            delay(100)
                            pickingTitle = null
                        }
                    }
                    .padding(8.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    // Subtle peeking vinyl edge at top of sleeve that slides out on tap
                    VinylRecordDisc(
                        albumTitle = a.title,
                        rotationDegrees = peekOffset * 36f,
                        style = vinylStyle,
                        modifier = Modifier
                            .fillMaxSize(0.84f)
                            .align(Alignment.Center)
                            .offset(y = (-8f - peekOffset * 18f).dp),
                    )
                    Cover(
                        title = a.title,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 8.dp)
                            .clip(CoverShape)
                            .border(0.5.dp, Color.White.copy(alpha = 0.12f), CoverShape),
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
                                .padding(top = 15.dp, end = 7.dp)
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
