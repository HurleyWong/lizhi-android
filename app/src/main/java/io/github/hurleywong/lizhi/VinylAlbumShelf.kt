package io.github.hurleywong.lizhi

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private val CrateCardShape = RoundedCornerShape(24.dp)
private val JacketShape = RoundedCornerShape(14.dp)

/**
 * Category filter chip row for the MD Vinyl 3D record crate.
 */
@Composable
fun AlbumFilterBar(
    filters: List<String>,
    filter: Int,
    onFilter: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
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
}

/**
 * MD Vinyl (谜底黑胶) 3D Stacked Vinyl Record Crate:
 * - Physical LP sleeves tilted in real-time 3D perspective strictly inside GPU graphicsLayer (0 recompositions per scroll frame)
 * - Focused sleeve rises upright with its black vinyl record smoothly gliding out of the jacket
 * - Tapping an album plays a spring pull-out animation before opening album tracks
 */
@Composable
fun VinylAlbumShelf(
    items: List<Album>,
    filters: List<String>,
    filter: Int,
    onFilter: (Int) -> Unit,
    listState: LazyListState,
    selected: String?,
    split: Boolean = false,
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
    val focusedIndexState = remember(listState) {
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
    val focusedIndex = focusedIndexState.value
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
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        itemsIndexed(items, key = { _, a -> "shelf_${a.title}" }) { index, album ->
            val isFocused = index == focusedIndex || selected == album.title
            val isPicking = pickingTitle == album.title
            val isPlayingThis = playing && current?.album == album.title

            VinylCrateRecordCard(
                album = album,
                vinylStyle = vinylStyle,
                listState = listState,
                cardIndex = index,
                focusedIndexState = focusedIndexState,
                isFocused = isFocused,
                isPicking = isPicking,
                isPlayingThis = isPlayingThis,
                isSelectedSplit = selected == album.title,
                onSelect = {
                    if (pickingTitle != null) return@VinylCrateRecordCard
                    pickingTitle = album.title
                    if (split) {
                        open(album)
                        scope.launch {
                            delay(240)
                            pickingTitle = null
                        }
                    } else {
                        scope.launch {
                            delay(220)
                            open(album)
                            delay(120)
                            pickingTitle = null
                        }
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
    listState: LazyListState,
    cardIndex: Int,
    focusedIndexState: State<Int>,
    isFocused: Boolean,
    isPicking: Boolean,
    isPlayingThis: Boolean,
    isSelectedSplit: Boolean,
    onSelect: () -> Unit,
    onQuickPlay: () -> Unit,
) {
    val tone = tintFor(album.title)

    // Deferred animation states — read in graphicsLayer / offset lambdas (0 recompositions per frame)
    val pickScaleState = animateFloatAsState(
        targetValue = if (isPicking) 1.035f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 280f),
        label = "crate_pick_scale",
    )
    val pullProgressState = animateFloatAsState(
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
    val pullTurnState = animateFloatAsState(
        targetValue = when {
            isPicking -> 44f
            isFocused -> 14f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 190f),
        label = "vinyl_pull_turn",
    )
    val spinDegState = rememberTurntableAngle(playing = isPlayingThis, targetDegPerSec = 42f)

    val emphasized = isFocused || isPicking
    val cardBrush = remember(tone, emphasized) {
        Brush.linearGradient(
            listOf(
                lerp(TgSurface, tone, if (emphasized) 0.34f else 0.14f),
                lerp(TgSurface, TgCanvas, 0.38f),
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isPicking) 30f else if (isFocused) 15f else 5f)
            .graphicsLayer {
                val info = listState.layoutInfo
                val item = info.visibleItemsInfo.firstOrNull { it.index == cardIndex + 1 }
                val normalizedOffset = if (item == null) {
                    if (cardIndex < focusedIndexState.value) -1f else 1f
                } else {
                    val vpHeight = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
                    val focalY = info.viewportStartOffset + vpHeight * 0.36f
                    val itemCenter = item.offset + item.size * 0.5f
                    ((itemCenter - focalY) / (vpHeight * 0.45f)).coerceIn(-1.25f, 1.25f)
                }
                val absOff = abs(normalizedOffset).coerceIn(0f, 1.1f)
                val depthScale = (1f - absOff * 0.085f).coerceIn(0.88f, 1f) * pickScaleState.value
                scaleX = depthScale
                scaleY = depthScale
                rotationX = if (isPicking) 0f else (-normalizedOffset * 15f).coerceIn(-18f, 18f)
                alpha = if (emphasized) 1f else (1f - absOff * 0.24f).coerceIn(0.72f, 1f)
                cameraDistance = 14f * density
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
            .shadow(
                elevation = if (emphasized) 20.dp else 8.dp,
                shape = CrateCardShape,
                ambientColor = Color.Black,
                spotColor = Color.Black,
            )
            .clip(CrateCardShape)
            .background(cardBrush)
            .border(
                width = if (isSelectedSplit || isPicking) 1.4.dp else if (isFocused) 1.dp else 0.7.dp,
                color = when {
                    isPicking || isSelectedSplit -> TgAccentSoft.copy(alpha = 0.85f)
                    isFocused -> Color.White.copy(alpha = 0.22f)
                    else -> TgBorder
                },
                shape = CrateCardShape,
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
                VinylRecordDisc(
                    albumTitle = album.title,
                    rotationDegrees = { if (isPlayingThis) spinDegState.value else pullTurnState.value },
                    style = vinylStyle,
                    modifier = Modifier
                        .size(discSize)
                        .offset { IntOffset((6f + pullProgressState.value * 58f).dp.roundToPx(), 0) },
                )

                // Cardboard LP jacket with cached spine crease & shadow
                Box(
                    modifier = Modifier
                        .size(sleeveSize)
                        .shadow(14.dp, JacketShape, ambientColor = Color.Black, spotColor = Color.Black)
                        .clip(JacketShape)
                        .border(0.8.dp, Color.White.copy(alpha = 0.20f), JacketShape),
                ) {
                    Cover(title = album.title, modifier = Modifier.fillMaxSize())
                    Spacer(
                        Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val spineBrush = Brush.horizontalGradient(
                                    0.00f to Color.White.copy(alpha = 0.26f),
                                    0.045f to Color.Black.copy(alpha = 0.22f),
                                    0.085f to Color.Transparent,
                                    0.90f to Color.Transparent,
                                    1.00f to Color.Black.copy(alpha = 0.36f),
                                )
                                onDrawBehind { drawRect(brush = spineBrush) }
                            },
                    )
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
                        color = if (emphasized) TgAccentSoft else TgTextTertiary,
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
