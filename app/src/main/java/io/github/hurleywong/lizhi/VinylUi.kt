package io.github.hurleywong.lizhi

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class VinylStyle(
    val label: String,
    val deckTop: Color,
    val deckBottom: Color,
    val deckBorder: Color,
    val discOuter: Color,
    val discInner: Color,
    val grooveTint: Color,
    val armLight: Color,
    val armDark: Color,
    val ledActive: Color,
) {
    CLASSIC(
        label = "经典黑胶",
        deckTop = Color(0xFF1F2732),
        deckBottom = Color(0xFF121821),
        deckBorder = Color(0x38FFFFFF),
        discOuter = Color(0xFF0A0B0F),
        discInner = Color(0xFF171A21),
        grooveTint = Color(0xFFFFFFFF),
        armLight = Color(0xFFE5ECF4),
        armDark = Color(0xFF7D8996),
        ledActive = Color(0xFF4CC3FF),
    ),
    WALNUT(
        label = "胡桃复古",
        deckTop = Color(0xFF33241B),
        deckBottom = Color(0xFF1E140E),
        deckBorder = Color(0x42F5C78E),
        discOuter = Color(0xFF0B0A09),
        discInner = Color(0xFF1B1815),
        grooveTint = Color(0xFFFFE7C2),
        armLight = Color(0xFFF0D7A7),
        armDark = Color(0xFF8C724A),
        ledActive = Color(0xFFFFB24A),
    ),
    AMBER(
        label = "琥珀彩胶",
        deckTop = Color(0xFF211C18),
        deckBottom = Color(0xFF131110),
        deckBorder = Color(0x38FFB85C),
        discOuter = Color(0xFF5D2F09),
        discInner = Color(0xFFB5661B),
        grooveTint = Color(0xFFFFDFA6),
        armLight = Color(0xFFECE6DD),
        armDark = Color(0xFF877D72),
        ledActive = Color(0xFFFFA940),
    ),
    OCEAN(
        label = "深海蓝胶",
        deckTop = Color(0xFF152333),
        deckBottom = Color(0xFF0D1622),
        deckBorder = Color(0x3B5CA9F8),
        discOuter = Color(0xFF0B2440),
        discInner = Color(0xFF1E5792),
        grooveTint = Color(0xFFA8D8FF),
        armLight = Color(0xFFE4EFFB),
        armDark = Color(0xFF758CA3),
        ledActive = Color(0xFF5CA9F8),
    ),
}

private val DeckShape = RoundedCornerShape(30.dp)
private const val TONEARM_REST_ANGLE = -20f
private const val TONEARM_ENGAGE_THRESHOLD = -4f

/**
 * Continuous monotonic rotation angle with realistic turntable direct-drive inertia:
 * accelerates smoothly on play, coasts naturally to a stop on pause, and suspends with
 * ZERO Choreographer frame wakeups whenever stopped.
 */
@Composable
fun rememberTurntableAngle(playing: Boolean, targetDegPerSec: Float = 42f): State<Float> {
    val angle = remember { mutableFloatStateOf(0f) }
    val playingState = rememberUpdatedState(playing)
    LaunchedEffect(targetDegPerSec) {
        var velocity = if (playingState.value) targetDegPerSec else 0f
        var lastNanos = 0L
        while (true) {
            if (!playingState.value && velocity == 0f) {
                snapshotFlow { playingState.value }.first { it }
                lastNanos = 0L
            }
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val target = if (playingState.value) targetDegPerSec else 0f
                    val rate = if (target > velocity) 3.4f else 2.2f
                    velocity += (target - velocity) * (1f - kotlin.math.exp(-rate * dt))
                    if (velocity < 0.08f && target == 0f) velocity = 0f
                    if (velocity > 0f) {
                        angle.floatValue = (angle.floatValue + velocity * dt) % 360f
                    }
                }
                lastNanos = now
            }
        }
    }
    return angle
}

/**
 * Full MD Vinyl (谜底黑胶) style skeuomorphic turntable deck with:
 * - Cached plinth, corner screws, strobe-dot platter rim & glowing power LED
 * - High-precision 33⅓ RPM spinning vinyl disc driven purely via graphicsLayer (zero recomposition per frame)
 * - Articulated metallic S-shaped tonearm isolated from disc/plinth recomposition
 */
@Composable
fun MdVinylTurntable(
    albumTitle: String,
    trackKey: String,
    playing: Boolean,
    progressFractionState: State<Float>,
    style: VinylStyle,
    modifier: Modifier = Modifier,
    onSetPlaying: (Boolean) -> Unit,
) {
    val discAngleState = rememberTurntableAngle(playing = playing, targetDegPerSec = 42f)
    val dragArmAngleState = remember(trackKey) { mutableStateOf<Float?>(null) }
    val liveArmAngleRef = remember { mutableFloatStateOf(TONEARM_REST_ANGLE) }

    // Brief lift when switching tracks so the tonearm visibly lifts and drops onto the new record
    var swapping by remember { mutableStateOf(false) }
    var lastTrackKey by remember { mutableStateOf(trackKey) }
    LaunchedEffect(trackKey) {
        if (trackKey != lastTrackKey) {
            lastTrackKey = trackKey
            swapping = true
            kotlinx.coroutines.delay(260)
            swapping = false
        }
    }

    val livePlaying by rememberUpdatedState(playing)
    val liveOnSetPlaying by rememberUpdatedState(onSetPlaying)
    val deckBrush = remember(style) { Brush.linearGradient(listOf(style.deckTop, style.deckBottom)) }

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(1f)
            .shadow(30.dp, DeckShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(DeckShape)
            .background(deckBrush)
            .border(1.dp, style.deckBorder, DeckShape)
            .pointerInput(trackKey) {
                var currentAngle = TONEARM_REST_ANGLE
                detectDragGestures(
                    onDragStart = {
                        currentAngle = liveArmAngleRef.floatValue
                        dragArmAngleState.value = currentAngle
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        // Dragging left places the tonearm onto the vinyl (play); dragging right lifts it off (pause)
                        val degPerPx = 46f / (size.width * 0.32f).coerceAtLeast(1f)
                        val engagedAngle = 5f + progressFractionState.value.coerceIn(0f, 1f) * 21f
                        val maxAngle = engagedAngle.coerceAtLeast(16f)
                        currentAngle = (currentAngle - dragAmount.x * degPerPx).coerceIn(TONEARM_REST_ANGLE - 2f, maxAngle)
                        dragArmAngleState.value = currentAngle
                    },
                    onDragEnd = {
                        val finalAngle = dragArmAngleState.value
                        dragArmAngleState.value = null
                        if (finalAngle != null) {
                            val onRecord = finalAngle >= TONEARM_ENGAGE_THRESHOLD
                            if (onRecord != livePlaying) {
                                liveOnSetPlaying(onRecord)
                            }
                        }
                    },
                    onDragCancel = { dragArmAngleState.value = null },
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { liveOnSetPlaying(!livePlaying) },
            ),
    ) {
        val deckSize = maxWidth
        // Platter slightly offset to bottom-left so top-right tonearm gimbal has authentic turntable geometry
        val discSize = deckSize * 0.77f
        val discOffsetX = deckSize * 0.065f
        val discOffsetY = deckSize * 0.145f

        // 1. Turntable plinth details cached per size/style (0 allocations per draw)
        TurntablePlinth(style = style, playing = playing, modifier = Modifier.fillMaxSize())

        // Top-left engraved turntable badge
        Text(
            text = "33⅓ RPM · HI-FI",
            color = style.armLight.copy(alpha = 0.42f),
            fontFamily = Mono,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.2.sp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = deckSize * 0.09f, top = deckSize * 0.052f),
        )

        // 2. Spinning Vinyl Disc with smooth slide-in swap on album change
        Box(
            modifier = Modifier
                .offset(x = discOffsetX, y = discOffsetY)
                .size(discSize),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = albumTitle,
                transitionSpec = {
                    (slideInHorizontally(spring(dampingRatio = 0.8f, stiffness = 240f)) { -it / 2 } + fadeIn()) togetherWith
                        (slideOutHorizontally(tween(240)) { it / 2 } + fadeOut())
                },
                label = "vinyl_disc_swap",
            ) { currentAlbum ->
                VinylRecordDisc(
                    albumTitle = currentAlbum,
                    rotationDegrees = { discAngleState.value },
                    style = style,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // 3 & 4. Isolated Tonearm & drag status pill so 500ms progress ticks never recompose the disc or plinth
        TurntableTonearmOverlay(
            style = style,
            playing = playing,
            swapping = swapping,
            progressFractionState = progressFractionState,
            dragArmAngleState = dragArmAngleState,
            liveArmAngleRef = liveArmAngleRef,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun TurntablePlinth(
    style: VinylStyle,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    val playingState = rememberUpdatedState(playing)
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val cx = w * 0.065f + (w * 0.77f) / 2f
            val cy = h * 0.145f + (h * 0.77f) / 2f
            val platterCenter = Offset(cx, cy)
            val platterR = (w * 0.77f) * 0.518f
            val cornerRadius = CornerRadius(30.dp.toPx())

            val bevelBrush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.07f),
                0.22f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.25f),
            )
            val screwInset = w * 0.062f
            val screwPts = arrayOf(
                Offset(screwInset, screwInset),
                Offset(w - screwInset, screwInset),
                Offset(screwInset, h - screwInset),
                Offset(w - screwInset, h - screwInset),
            )
            val screwColors = listOf(style.armLight.copy(alpha = 0.55f), style.armDark.copy(alpha = 0.35f))
            val screwBrushes = Array(screwPts.size) { i ->
                val pt = screwPts[i]
                Brush.linearGradient(screwColors, start = pt - Offset(3f, 3f), end = pt + Offset(3f, 3f))
            }
            val screwShadowColor = Color.Black.copy(alpha = 0.45f)
            val screwShadowR = w * 0.011f
            val screwR = w * 0.0085f

            val wellR = platterR * 1.07f
            val wellBrush = Brush.radialGradient(
                0.82f to Color.Black.copy(alpha = 0.78f),
                0.96f to Color.Black.copy(alpha = 0.42f),
                1.0f to Color.Transparent,
                center = platterCenter,
                radius = wellR,
            )
            val rimBrush = Brush.sweepGradient(
                0.0f to style.armDark.copy(alpha = 0.55f),
                0.2f to style.armLight.copy(alpha = 0.72f),
                0.5f to style.armDark.copy(alpha = 0.42f),
                0.72f to style.armLight.copy(alpha = 0.65f),
                1.0f to style.armDark.copy(alpha = 0.55f),
                center = platterCenter,
            )
            val rimStroke = Stroke(width = w * 0.018f)

            val dotRadius = platterR - w * 0.003f
            val dotCount = 60
            val dotOffsets = Array(dotCount) { i ->
                val theta = (i * 2.0 * PI / dotCount).toFloat()
                Offset(cx + cos(theta) * dotRadius, cy + sin(theta) * dotRadius)
            }
            val dotColorEven = style.armLight.copy(alpha = 0.50f)
            val dotColorOdd = style.armLight.copy(alpha = 0.25f)
            val dotR = w * 0.0032f

            val ledCenter = Offset(w * 0.095f, h * 0.895f)
            val ledGlowR = w * 0.042f
            val ledGlowBrush = Brush.radialGradient(
                0f to style.ledActive.copy(alpha = 0.65f),
                1f to Color.Transparent,
                center = ledCenter,
                radius = ledGlowR,
            )
            val ledOffColor = Color(0xFF39424E)
            val ledDotR = w * 0.011f

            onDrawBehind {
                drawRoundRect(brush = bevelBrush, cornerRadius = cornerRadius)
                for (i in screwPts.indices) {
                    val pt = screwPts[i]
                    drawCircle(screwShadowColor, radius = screwShadowR, center = pt)
                    drawCircle(brush = screwBrushes[i], radius = screwR, center = pt)
                }
                drawCircle(brush = wellBrush, radius = wellR, center = platterCenter)
                drawCircle(brush = rimBrush, radius = platterR, center = platterCenter, style = rimStroke)
                for (i in 0 until dotCount) {
                    drawCircle(
                        color = if (i % 2 == 0) dotColorEven else dotColorOdd,
                        radius = dotR,
                        center = dotOffsets[i],
                    )
                }
                val isPlaying = playingState.value
                if (isPlaying) {
                    drawCircle(brush = ledGlowBrush, radius = ledGlowR, center = ledCenter)
                }
                drawCircle(
                    color = if (isPlaying) style.ledActive else ledOffColor,
                    radius = ledDotR,
                    center = ledCenter,
                )
            }
        }
    )
}

@Composable
private fun TurntableTonearmOverlay(
    style: VinylStyle,
    playing: Boolean,
    swapping: Boolean,
    progressFractionState: State<Float>,
    dragArmAngleState: State<Float?>,
    liveArmAngleRef: MutableFloatState,
    modifier: Modifier = Modifier,
) {
    val dragArmAngle = dragArmAngleState.value
    val engagedAngle = 5f + progressFractionState.value.coerceIn(0f, 1f) * 21f
    val targetArmAngle = when {
        dragArmAngle != null -> dragArmAngle
        playing && !swapping -> engagedAngle
        else -> TONEARM_REST_ANGLE
    }
    val armAngleState = animateFloatAsState(
        targetValue = targetArmAngle,
        animationSpec = spring(
            dampingRatio = if (playing && dragArmAngle == null) 0.58f else 0.78f,
            stiffness = if (dragArmAngle != null) Spring.StiffnessHigh else 165f,
        ),
        label = "tonearm_angle",
    )
    val armShadowLiftState = animateFloatAsState(
        targetValue = if (playing && !swapping && dragArmAngle == null) 0f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 220f),
        label = "tonearm_lift",
    )

    Box(modifier = modifier) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val pivot = Offset(w * 0.855f, h * 0.168f)
                    val restCenter = Offset(w * 0.892f, h * 0.44f)
                    val restShadowCenter = restCenter + Offset(2f, 3f)
                    val restShadowColor = Color.Black.copy(alpha = 0.55f)
                    val restBodyColor = Color(0xFF2B323B)
                    val restRingStroke = Stroke(width = w * 0.005f)

                    val turretShadowCenter = pivot + Offset(3f, 5f)
                    val turretShadowColor = Color.Black.copy(alpha = 0.6f)
                    val turretBrush = Brush.radialGradient(
                        0f to Color(0xFF3A434F),
                        0.7f to Color(0xFF1E242C),
                        1f to Color(0xFF0E1217),
                        center = pivot,
                        radius = w * 0.084f,
                    )
                    val turretRingBrush = Brush.linearGradient(
                        listOf(style.armLight.copy(alpha = 0.85f), style.armDark.copy(alpha = 0.6f)),
                        start = pivot - Offset(w * 0.06f, w * 0.06f),
                        end = pivot + Offset(w * 0.06f, w * 0.06f),
                    )
                    val turretRingStroke = Stroke(width = w * 0.008f)

                    val armPath = Path().apply {
                        moveTo(pivot.x, pivot.y + w * 0.022f)
                        cubicTo(
                            pivot.x + w * 0.022f, pivot.y + h * 0.24f,
                            pivot.x - w * 0.012f, pivot.y + h * 0.36f,
                            pivot.x - w * 0.095f, pivot.y + h * 0.455f,
                        )
                    }
                    val shadowPath = Path()
                    val armShadowStroke = Stroke(width = w * 0.026f, cap = StrokeCap.Round)

                    val cwW = w * 0.044f
                    val cwH = h * 0.072f
                    val cwTopLeft = Offset(pivot.x - cwW / 2f, pivot.y - cwH - w * 0.018f)
                    val cwSize = Size(cwW, cwH)
                    val cwCorner = CornerRadius(w * 0.01f)
                    val cwBrush = Brush.horizontalGradient(
                        listOf(style.armDark, style.armLight, style.armDark),
                        startX = pivot.x - cwW / 2f,
                        endX = pivot.x + cwW / 2f,
                    )

                    val armTubeBrush = Brush.linearGradient(
                        listOf(style.armLight, style.armDark, style.armLight),
                        start = Offset(pivot.x - w * 0.03f, pivot.y),
                        end = Offset(pivot.x + w * 0.03f, pivot.y + h * 0.44f),
                    )
                    val armTubeStroke = Stroke(width = w * 0.018f, cap = StrokeCap.Round)
                    val armHighlightColor = Color.White.copy(alpha = 0.42f)
                    val armHighlightStroke = Stroke(width = w * 0.0045f, cap = StrokeCap.Round)

                    val headCenter = Offset(pivot.x - w * 0.112f, pivot.y + h * 0.478f)
                    val hw = w * 0.044f
                    val hh = h * 0.095f
                    val headTopLeft = Offset(headCenter.x - hw / 2f, headCenter.y - hh / 2f)
                    val headSize = Size(hw, hh)
                    val headCorner = CornerRadius(w * 0.012f)
                    val headShadowColor = Color.Black.copy(alpha = 0.55f)
                    val headBrush = Brush.linearGradient(
                        listOf(Color(0xFF343B46), Color(0xFF14181E)),
                        start = headTopLeft,
                        end = Offset(headCenter.x + hw / 2f, headCenter.y + hh / 2f),
                    )
                    val liftStart = Offset(headCenter.x + hw * 0.42f, headCenter.y + hh * 0.12f)
                    val liftEnd = Offset(headCenter.x + hw * 0.98f, headCenter.y + hh * 0.25f)
                    val liftStrokeW = w * 0.007f
                    val tipColor = Color(0xFFE9566B)
                    val tipTopLeft = Offset(headCenter.x - hw * 0.22f, headCenter.y + hh * 0.34f)
                    val tipSize = Size(hw * 0.44f, hh * 0.18f)
                    val tipCorner = CornerRadius(w * 0.006f)

                    val capBrush = Brush.radialGradient(
                        0f to style.armLight,
                        0.7f to style.armDark,
                        1f to Color(0xFF28303B),
                        center = pivot - Offset(w * 0.01f, w * 0.01f),
                        radius = w * 0.042f,
                    )

                    onDrawBehind {
                        val armAngleDeg = armAngleState.value
                        val shadowLift = armShadowLiftState.value
                        liveArmAngleRef.floatValue = armAngleDeg

                        // Tonearm rest cradle post
                        drawCircle(restShadowColor, radius = w * 0.024f, center = restShadowCenter)
                        drawCircle(restBodyColor, radius = w * 0.022f, center = restCenter)
                        drawCircle(style.armDark, radius = w * 0.012f, center = restCenter, style = restRingStroke)

                        // Stationary gimbal turret base
                        drawCircle(turretShadowColor, radius = w * 0.088f, center = turretShadowCenter)
                        drawCircle(brush = turretBrush, radius = w * 0.084f, center = pivot)
                        drawCircle(brush = turretRingBrush, radius = w * 0.062f, center = pivot, style = turretRingStroke)

                        // Rotating S-shaped metallic arm + counterweight + headshell + shadow
                        rotate(degrees = armAngleDeg, pivot = pivot) {
                            val shadowDx = w * (0.014f + shadowLift * 0.016f)
                            val shadowDy = h * (0.018f + shadowLift * 0.020f)
                            shadowPath.reset()
                            shadowPath.addPath(armPath, Offset(shadowDx, shadowDy))
                            drawPath(
                                path = shadowPath,
                                color = Color.Black.copy(alpha = 0.48f - shadowLift * 0.14f),
                                style = armShadowStroke,
                            )
                            drawRoundRect(brush = cwBrush, topLeft = cwTopLeft, size = cwSize, cornerRadius = cwCorner)
                            drawPath(path = armPath, brush = armTubeBrush, style = armTubeStroke)
                            drawPath(path = armPath, color = armHighlightColor, style = armHighlightStroke)

                            rotate(degrees = 26f, pivot = headCenter) {
                                drawRoundRect(
                                    color = headShadowColor,
                                    topLeft = Offset(headTopLeft.x + shadowDx * 0.6f, headTopLeft.y + shadowDy * 0.6f),
                                    size = headSize,
                                    cornerRadius = headCorner,
                                )
                                drawRoundRect(brush = headBrush, topLeft = headTopLeft, size = headSize, cornerRadius = headCorner)
                                drawLine(
                                    color = style.armLight,
                                    start = liftStart,
                                    end = liftEnd,
                                    strokeWidth = liftStrokeW,
                                    cap = StrokeCap.Round,
                                )
                                drawRoundRect(color = tipColor, topLeft = tipTopLeft, size = tipSize, cornerRadius = tipCorner)
                            }
                            drawCircle(brush = capBrush, radius = w * 0.036f, center = pivot)
                        }
                    }
                },
        )

        if (dragArmAngle != null) {
            val onRecord = dragArmAngle >= TONEARM_ENGAGE_THRESHOLD
            val hint = when {
                onRecord && !playing -> "松手开始播放"
                !onRecord && playing -> "松手暂停播放"
                onRecord -> "保持播放"
                else -> "放上唱片开始播放"
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .clip(CircleShape)
                    .background(Color(0xD90E1621))
                    .border(
                        0.8.dp,
                        if (onRecord) TgAccentSoft.copy(alpha = 0.72f) else TgBorder,
                        CircleShape,
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = hint,
                    color = if (onRecord) TgTextPrimary else TgTextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * Pure reusable Vinyl Record Disc:
 * - Rotating black/colored LP with 44 micro-grooves + circular center artwork label
 * - Rotation read strictly inside GPU graphicsLayer (zero recompositions while spinning)
 * - All gradients, strokes, and groove radii cached in drawWithCache
 */
@Composable
fun VinylRecordDisc(
    albumTitle: String,
    rotationDegrees: () -> Float,
    style: VinylStyle,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // Rotating grooves + disc base
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = rotationDegrees() }
                .drawWithCache {
                    val r = size.minDimension / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val bodyBrush = Brush.radialGradient(
                        0.0f to style.discInner,
                        0.42f to style.discInner,
                        0.82f to style.discOuter,
                        1.0f to Color.Black,
                        center = center,
                        radius = r,
                    )
                    val rimColor = style.grooveTint.copy(alpha = 0.16f)
                    val rimRadius = r - 1.dp.toPx()
                    val rimStroke = Stroke(width = 1.2.dp.toPx())

                    val innerGroove = r * 0.435f
                    val outerGroove = r * 0.965f
                    val count = 44
                    val grooveRadii = FloatArray(count + 1) { i ->
                        innerGroove + (outerGroove - innerGroove) * (i / count.toFloat())
                    }
                    val gapColor = style.grooveTint.copy(alpha = 0.03f)
                    val strongColor = style.grooveTint.copy(alpha = 0.11f)
                    val midColor = style.grooveTint.copy(alpha = 0.065f)
                    val softColor = style.grooveTint.copy(alpha = 0.045f)
                    val gapStroke = Stroke(width = 1.6.dp.toPx())
                    val thinStroke = Stroke(width = 0.75.dp.toPx())

                    val deadWaxColor = Color.Black.copy(alpha = 0.48f)
                    val deadWaxRadius = r * 0.415f
                    val deadWaxStroke = Stroke(width = r * 0.04f)

                    onDrawBehind {
                        drawCircle(brush = bodyBrush, radius = r, center = center)
                        drawCircle(color = rimColor, radius = rimRadius, center = center, style = rimStroke)
                        for (i in 0..count) {
                            val isTrackGap = i == 12 || i == 25 || i == 37
                            val color = when {
                                isTrackGap -> gapColor
                                i % 3 == 0 -> strongColor
                                i % 2 == 0 -> midColor
                                else -> softColor
                            }
                            drawCircle(
                                color = color,
                                radius = grooveRadii[i],
                                center = center,
                                style = if (isTrackGap) gapStroke else thinStroke,
                            )
                        }
                        drawCircle(color = deadWaxColor, radius = deadWaxRadius, center = center, style = deadWaxStroke)
                    }
                },
        )

        // Rotating center album artwork label (39% diameter)
        Box(
            modifier = Modifier
                .fillMaxSize(0.39f)
                .graphicsLayer { rotationZ = rotationDegrees() }
                .clip(CircleShape)
                .border(1.4.dp, Color(0xCCFFFFFF), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Cover(title = albumTitle, modifier = Modifier.fillMaxSize())
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val ringColor = Color.Black.copy(alpha = 0.25f)
                        val ringRadius = size.minDimension * 0.24f
                        val ringStroke = Stroke(width = 1.dp.toPx())
                        onDrawBehind {
                            drawCircle(color = ringColor, radius = ringRadius, style = ringStroke)
                        }
                    },
            )
        }

        // Stationary anisotropic conical specular light reflection + brushed-steel center spindle
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val r = size.minDimension / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val grooveStroke = Stroke(width = r * 0.56f)
                    val grooveMidR = r * 0.695f
                    val sheenBrush = Brush.sweepGradient(
                        0.00f to Color.Transparent,
                        0.07f to Color.White.copy(alpha = 0.06f),
                        0.12f to Color.White.copy(alpha = 0.19f),
                        0.17f to Color.White.copy(alpha = 0.05f),
                        0.24f to Color.Transparent,
                        0.50f to Color.Transparent,
                        0.57f to Color.White.copy(alpha = 0.05f),
                        0.62f to Color.White.copy(alpha = 0.16f),
                        0.67f to Color.White.copy(alpha = 0.04f),
                        0.75f to Color.Transparent,
                        1.00f to Color.Transparent,
                        center = center,
                    )
                    val collarColor = Color.Black.copy(alpha = 0.72f)
                    val collarR = r * 0.055f
                    val spindleBrush = Brush.radialGradient(
                        0f to Color(0xFFF6F9FC),
                        0.6f to Color(0xFFB1BCC7),
                        1f to Color(0xFF454E58),
                        center = center - Offset(r * 0.01f, r * 0.01f),
                        radius = r * 0.045f,
                    )
                    val spindleR = r * 0.038f
                    onDrawBehind {
                        drawCircle(brush = sheenBrush, radius = grooveMidR, center = center, style = grooveStroke)
                        drawCircle(color = collarColor, radius = collarR, center = center)
                        drawCircle(brush = spindleBrush, radius = spindleR, center = center)
                    }
                },
        )
    }
}

/**
 * Iconic MD Vinyl compact sleeve + peeking spinning black vinyl disc (used in MiniPlayer & AlbumDetail).
 */
@Composable
fun VinylSleevePeek(
    albumTitle: String,
    playing: Boolean,
    style: VinylStyle,
    sleeveSize: Dp,
    peekFraction: Float = 0.44f,
    modifier: Modifier = Modifier,
) {
    val angleState = rememberTurntableAngle(playing = playing, targetDegPerSec = 46f)
    val slideOutState = animateFloatAsState(
        targetValue = if (playing) 1f else 0.62f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 210f),
        label = "sleeve_vinyl_peek",
    )
    val totalWidth = sleeveSize * (1f + peekFraction)
    Box(
        modifier = modifier.size(width = totalWidth, height = sleeveSize),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Peeking vinyl record sliding out to the right (deferred offset + graphicsLayer rotation)
        VinylRecordDisc(
            albumTitle = albumTitle,
            rotationDegrees = { angleState.value },
            style = style,
            modifier = Modifier
                .size(sleeveSize * 0.92f)
                .offset { IntOffset((sleeveSize * (0.04f + peekFraction * slideOutState.value)).roundToPx(), 0) },
        )
        // Physical cardboard LP sleeve on the left with cached crease & rim shadow
        val corner = (sleeveSize.value * 0.14f).dp.coerceIn(7.dp, 18.dp)
        val shape = remember(corner) { RoundedCornerShape(corner) }
        Box(
            modifier = Modifier
                .size(sleeveSize)
                .shadow(10.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(shape)
                .border(0.75.dp, Color.White.copy(alpha = 0.20f), shape),
        ) {
            Cover(title = albumTitle, modifier = Modifier.fillMaxSize())
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val foldBrush = Brush.horizontalGradient(
                            0.00f to Color.White.copy(alpha = 0.24f),
                            0.05f to Color.Black.copy(alpha = 0.18f),
                            0.09f to Color.Transparent,
                            0.92f to Color.Transparent,
                            1.00f to Color.Black.copy(alpha = 0.32f),
                        )
                        onDrawBehind { drawRect(brush = foldBrush) }
                    },
            )
        }
    }
}
