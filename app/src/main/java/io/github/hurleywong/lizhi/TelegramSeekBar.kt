package io.github.hurleywong.lizhi

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

enum class TelegramSeekBarVariant {
    /** Matches DrKLO/Telegram SeekBarView (AudioPlayerAlert): 3dp track, accent progress & glowing thumb. */
    AUDIO,
    /** Matches DrKLO/Telegram VideoPlayerSeekBar (PhotoViewer): crisp white progress with subtle shadow stroke. */
    VIDEO,
}

private val StaticZeroPhase: State<Float> = mutableFloatStateOf(0f)

/** Mounts an infinite shimmer transition ONLY when actively buffering with unknown duration (0 idle wakeups). */
@Composable
private fun rememberShimmerPhase(active: Boolean, durationMillis: Int): State<Float> {
    if (!active) return StaticZeroPhase
    val transition = rememberInfiniteTransition(label = "tg_seek_shimmer")
    return transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "tg_shimmer_phase",
    )
}

/**
 * Custom Canvas SeekBar modeled directly after Telegram Android's open-source
 * `org.telegram.ui.Components.SeekBarView` & `VideoPlayerSeekBar`:
 * - Slim 3dp rounded capsule track that subtly thickens while scrubbing
 * - 3-layer stack: background rail, animated buffered cache bar, active progress fill
 * - On-demand traveling shimmer while buffering with unknown duration (0 idle frame callbacks)
 * - 6dp -> 8.5dp animated circular thumb + 16dp soft radial press halo (`hoverDrawable`)
 * - All animated values read strictly inside Canvas draw phase to minimize recomposition
 */
@Composable
fun TelegramSeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    buffering: Boolean,
    variant: TelegramSeekBarVariant,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showDragBubble: Boolean = true,
    formatBubble: (Long) -> String = ::formatTime,
    onDraggingValueChange: ((Long?) -> Unit)? = null,
) {
    val enabled = durationMs > 0L
    val liveDuration by rememberUpdatedState(durationMs)
    val liveOnSeek by rememberUpdatedState(onSeek)
    val liveOnDragChange by rememberUpdatedState(onDraggingValueChange)

    var pressed by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }

    val targetProgress = if (enabled) {
        (dragFraction ?: (positionMs.toFloat() / durationMs.toFloat())).coerceIn(0f, 1f)
    } else 0f

    val targetBuffered = if (enabled) {
        (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    // Deferred State<*> reads inside Canvas draw phase
    val animatedProgressState = animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (pressed) snap() else tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "tg_seek_progress",
    )
    val animatedBufferedState = animateFloatAsState(
        targetValue = targetBuffered,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "tg_seek_buffered",
    )
    val thumbRadiusState = animateDpAsState(
        targetValue = when {
            !enabled -> 0.dp
            pressed -> 8.5.dp
            else -> 6.dp
        },
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
        label = "tg_thumb_radius",
    )
    val haloProgressState = animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "tg_thumb_halo",
    )
    val trackHeightState = animateDpAsState(
        targetValue = when {
            pressed && enabled -> 4.5.dp
            variant == TelegramSeekBarVariant.VIDEO -> 3.5.dp
            else -> 3.dp
        },
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
        label = "tg_track_height",
    )
    val shimmerActive = buffering && !enabled
    val shimmerPhaseState = rememberShimmerPhase(active = shimmerActive, durationMillis = 1250)

    val bgTrackColor = when (variant) {
        TelegramSeekBarVariant.AUDIO -> Color.White.copy(alpha = 0.16f)
        TelegramSeekBarVariant.VIDEO -> Color.White.copy(alpha = 0.24f)
    }
    val bufferedColor = when (variant) {
        TelegramSeekBarVariant.AUDIO -> TgAccentSoft.copy(alpha = 0.32f)
        TelegramSeekBarVariant.VIDEO -> Color.White.copy(alpha = 0.44f)
    }
    val activeColors = remember(variant) {
        when (variant) {
            TelegramSeekBarVariant.AUDIO -> listOf(TgAccent, TgAccentSoft)
            TelegramSeekBarVariant.VIDEO -> listOf(Color(0xFFEAF3FF), Color.White)
        }
    }
    val activeEndColor = activeColors[1]
    val thumbColor = when (variant) {
        TelegramSeekBarVariant.AUDIO -> TgAccentSoft
        TelegramSeekBarVariant.VIDEO -> Color.White
    }
    val haloColor = when (variant) {
        TelegramSeekBarVariant.AUDIO -> TgAccent.copy(alpha = 0.28f)
        TelegramSeekBarVariant.VIDEO -> Color.White.copy(alpha = 0.24f)
    }

    val touchPadDp = 8.dp
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        val totalWidthPx = with(density) { maxWidth.toPx() }
        val padPx = with(density) { touchPadDp.toPx() }
        val usableWidthPx = (totalWidthPx - padPx * 2f).coerceAtLeast(1f)

        fun fractionForX(x: Float): Float = ((x - padPx) / usableWidthPx).coerceIn(0f, 1f)

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onPress = { offset ->
                            pressed = true
                            val frac = fractionForX(offset.x)
                            dragFraction = frac
                            liveOnDragChange?.invoke((frac * liveDuration).toLong())
                            val released = tryAwaitRelease()
                            pressed = false
                            dragFraction = null
                            liveOnDragChange?.invoke(null)
                            if (released && liveDuration > 0L) {
                                liveOnSeek((frac * liveDuration).toLong())
                            }
                        },
                    )
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            pressed = true
                            val frac = fractionForX(offset.x)
                            dragFraction = frac
                            liveOnDragChange?.invoke((frac * liveDuration).toLong())
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val frac = fractionForX(change.position.x)
                            dragFraction = frac
                            liveOnDragChange?.invoke((frac * liveDuration).toLong())
                        },
                        onDragEnd = {
                            val finalFrac = dragFraction
                            pressed = false
                            dragFraction = null
                            liveOnDragChange?.invoke(null)
                            if (finalFrac != null && liveDuration > 0L) {
                                liveOnSeek((finalFrac * liveDuration).toLong())
                            }
                        },
                        onDragCancel = {
                            pressed = false
                            dragFraction = null
                            liveOnDragChange?.invoke(null)
                        },
                    )
                },
        ) {
            val left = padPx
            val right = (size.width - padPx).coerceAtLeast(left + 1f)
            val trackW = right - left
            val centerY = size.height / 2f
            val trackH = trackHeightState.value.toPx()
            val top = centerY - trackH / 2f
            val radius = CornerRadius(trackH / 2f, trackH / 2f)
            val animatedProgress = animatedProgressState.value
            val animatedBuffered = animatedBufferedState.value

            // Video variant subtle outer dark contrast stroke (matches VideoPlayerSeekBar strokePaint)
            if (variant == TelegramSeekBarVariant.VIDEO) {
                val pad = 0.8.dp.toPx()
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.28f),
                    topLeft = Offset(left - pad, top - pad),
                    size = Size(trackW + pad * 2f, trackH + pad * 2f),
                    cornerRadius = CornerRadius(trackH / 2f + pad),
                )
            }

            // 1. Background rail
            drawRoundRect(
                color = bgTrackColor,
                topLeft = Offset(left, top),
                size = Size(trackW, trackH),
                cornerRadius = radius,
            )

            // 2. Buffered cache progress rail (or indeterminate shimmer while loading metadata)
            if (shimmerActive) {
                val shimmerW = trackW * 0.34f
                val sStart = left + (shimmerPhaseState.value * trackW) - shimmerW / 2f
                val cLeft = sStart.coerceIn(left, right)
                val cRight = (sStart + shimmerW).coerceIn(left, right)
                if (cRight > cLeft) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.5f to activeEndColor.copy(alpha = 0.72f),
                            1f to Color.Transparent,
                            startX = cLeft,
                            endX = cRight,
                        ),
                        topLeft = Offset(cLeft, top),
                        size = Size(cRight - cLeft, trackH),
                        cornerRadius = radius,
                    )
                }
            } else if (animatedBuffered > 0.002f) {
                val bufW = (trackW * animatedBuffered).coerceAtLeast(trackH)
                drawRoundRect(
                    color = bufferedColor,
                    topLeft = Offset(left, top),
                    size = Size(bufW.coerceAtMost(trackW), trackH),
                    cornerRadius = radius,
                )
            }

            // 3. Active progress fill
            val thumbX = left + trackW * animatedProgress
            if (animatedProgress > 0.001f) {
                val activeW = (thumbX - left).coerceAtLeast(trackH)
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        activeColors,
                        startX = left,
                        endX = left + activeW,
                    ),
                    topLeft = Offset(left, top),
                    size = Size(activeW.coerceAtMost(trackW), trackH),
                    cornerRadius = radius,
                )
            }

            // 4. Telegram press halo (hoverDrawable, 16dp radius) & crisp circular thumb (6dp -> 8.5dp)
            val thumbR = thumbRadiusState.value.toPx()
            if (thumbR > 0.5f) {
                val haloProgress = haloProgressState.value
                if (haloProgress > 0.01f) {
                    drawCircle(
                        color = haloColor.copy(alpha = haloColor.alpha * haloProgress),
                        radius = 16.dp.toPx() * (0.65f + 0.35f * haloProgress),
                        center = Offset(thumbX, centerY),
                    )
                }
                drawCircle(
                    color = Color.Black.copy(alpha = if (variant == TelegramSeekBarVariant.VIDEO) 0.38f else 0.30f),
                    radius = thumbR + 1.4.dp.toPx(),
                    center = Offset(thumbX, centerY + 1.dp.toPx()),
                )
                drawCircle(
                    color = thumbColor,
                    radius = thumbR,
                    center = Offset(thumbX, centerY),
                )
                if (variant == TelegramSeekBarVariant.AUDIO) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = thumbR * 0.42f,
                        center = Offset(thumbX, centerY),
                    )
                }
            }
        }

        // 5. Floating Telegram-style timestamp bubble above thumb while dragging
        val activeFrac = dragFraction
        if (showDragBubble && enabled) {
            val bubbleWPx = with(density) { 58.dp.toPx() }
            val offsetY = with(density) { (-34).dp.toPx().roundToInt() }
            Box(
                modifier = Modifier.offset {
                    val thumbX = padPx + usableWidthPx * (activeFrac ?: animatedProgressState.value)
                    val offsetX = (thumbX - totalWidthPx / 2f).coerceIn(
                        -(totalWidthPx - bubbleWPx) / 2f,
                        (totalWidthPx - bubbleWPx) / 2f,
                    )
                    IntOffset(offsetX.roundToInt(), offsetY)
                },
            ) {
                AnimatedVisibility(
                    visible = pressed && activeFrac != null,
                    enter = fadeIn(tween(110)) + scaleIn(tween(130), initialScale = 0.86f),
                    exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.88f),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xE80E1621))
                            .border(0.8.dp, TgAccentSoft.copy(alpha = 0.55f), CircleShape)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = formatBubble(((activeFrac ?: 0f) * durationMs).toLong()),
                            color = TgTextPrimary,
                            fontFamily = Mono,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

private val MiniActiveColors = listOf(TgAccent, TgAccentSoft)
private val MiniTrackBg = Color.White.copy(alpha = 0.10f)
private val MiniBufferedColor = TgAccentSoft.copy(alpha = 0.28f)

/**
 * Slim Telegram-styled bottom edge progress line for floating MiniPlayer & MiniVideoPlayer bars,
 * with on-demand shimmer (0 idle Choreographer wakeups) and draw-phase state reads.
 */
@Composable
fun TelegramMiniProgressBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    buffering: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 2.5.dp,
) {
    val enabled = durationMs > 0L
    val targetProgress = if (enabled) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val targetBuffered = if (enabled) (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val progressState = animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "tg_mini_progress",
    )
    val bufferedState = animateFloatAsState(
        targetValue = targetBuffered,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "tg_mini_buffered",
    )
    val shimmerActive = buffering && !enabled
    val phaseState = rememberShimmerPhase(active = shimmerActive, durationMillis = 1200)

    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val h = size.height
        val w = size.width
        val r = CornerRadius(h / 2f, h / 2f)
        drawRoundRect(MiniTrackBg, cornerRadius = r)
        if (shimmerActive) {
            val phase = phaseState.value
            val sw = w * 0.36f
            val sLeft = (phase * w - sw / 2f).coerceIn(0f, w)
            val sRight = (phase * w + sw / 2f).coerceIn(0f, w)
            if (sRight > sLeft) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.5f to TgAccentSoft.copy(alpha = 0.85f),
                        1f to Color.Transparent,
                        startX = sLeft,
                        endX = sRight,
                    ),
                    topLeft = Offset(sLeft, 0f),
                    size = Size(sRight - sLeft, h),
                    cornerRadius = r,
                )
            }
        } else {
            val buffered = bufferedState.value
            val progress = progressState.value
            if (buffered > 0.002f) {
                drawRoundRect(
                    color = MiniBufferedColor,
                    size = Size(w * buffered, h),
                    cornerRadius = r,
                )
            }
            if (progress > 0.001f) {
                val activeW = (w * progress).coerceAtLeast(h).coerceAtMost(w)
                drawRoundRect(
                    brush = Brush.horizontalGradient(MiniActiveColors, endX = activeW),
                    size = Size(activeW, h),
                    cornerRadius = r,
                )
            }
        }
    }
}
