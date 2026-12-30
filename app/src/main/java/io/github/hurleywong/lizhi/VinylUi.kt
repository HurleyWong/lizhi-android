package io.github.hurleywong.lizhi

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/**
 * Continuous monotonic rotation angle with realistic turntable direct-drive inertia:
 * accelerates smoothly on play and coasts naturally to a stop on pause without snapping back to 0.
 */
@Composable
fun rememberTurntableAngle(playing: Boolean, targetDegPerSec: Float = 42f): State<Float> {
    val angle = remember { mutableFloatStateOf(0f) }
    val playingState = rememberUpdatedState(playing)
    LaunchedEffect(targetDegPerSec) {
        var velocity = if (playingState.value) targetDegPerSec else 0f
        var lastNanos = 0L
        while (true) {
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
 * - Matte anodized plinth, corner screws, strobe-dot platter rim & glowing power LED
 * - High-precision 33⅓ RPM spinning vinyl disc with 48 micro-grooves, stationary conical specular
 *   light reflection, rotating center album artwork label, and brushed-steel spindle
 * - Articulated metallic S-shaped tonearm with spring-bounce needle drop, real-time track-progress
 *   sweep, and physical drag-to-play / drag-off-to-pause control (placing the arm on the record
 *   plays; lifting/moving the arm off the record pauses — never seeks the progress bar)
 */
@Composable
fun MdVinylTurntable(
    albumTitle: String,
    trackKey: String,
    playing: Boolean,
    progressFraction: Float,
    style: VinylStyle,
    modifier: Modifier = Modifier,
    onSetPlaying: (Boolean) -> Unit,
) {
    val discAngle by rememberTurntableAngle(playing = playing, targetDegPerSec = 42f)
    var dragArmAngle by remember(trackKey) { mutableStateOf<Float?>(null) }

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

    val restAngle = -20f
    val engageThreshold = -4f
    val engagedAngle = 5f + progressFraction.coerceIn(0f, 1f) * 21f
    val targetArmAngle = when {
        dragArmAngle != null -> dragArmAngle!!
        playing && !swapping -> engagedAngle
        else -> restAngle
    }
    val armAngle by animateFloatAsState(
        targetValue = targetArmAngle,
        animationSpec = spring(
            dampingRatio = if (playing && dragArmAngle == null) 0.58f else 0.78f,
            stiffness = if (dragArmAngle != null) Spring.StiffnessHigh else 165f,
        ),
        label = "tonearm_angle",
    )
    val armShadowLift by animateFloatAsState(
        targetValue = if (playing && !swapping && dragArmAngle == null) 0f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 220f),
        label = "tonearm_lift",
    )

    val livePlaying by rememberUpdatedState(playing)
    val liveArmAngle by rememberUpdatedState(armAngle)
    val liveEngagedAngle by rememberUpdatedState(engagedAngle)
    val liveOnSetPlaying by rememberUpdatedState(onSetPlaying)

    val deckShape = RoundedCornerShape(30.dp)
    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(1f)
            .shadow(30.dp, deckShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(deckShape)
            .background(Brush.linearGradient(listOf(style.deckTop, style.deckBottom)))
            .border(1.dp, style.deckBorder, deckShape)
            .pointerInput(trackKey) {
                var currentAngle = restAngle
                detectDragGestures(
                    onDragStart = {
                        currentAngle = liveArmAngle
                        dragArmAngle = currentAngle
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        // Dragging left places the tonearm onto the vinyl (play); dragging right lifts it off (pause)
                        val degPerPx = 46f / (size.width * 0.32f).coerceAtLeast(1f)
                        val maxAngle = liveEngagedAngle.coerceAtLeast(16f)
                        currentAngle = (currentAngle - dragAmount.x * degPerPx).coerceIn(restAngle - 2f, maxAngle)
                        dragArmAngle = currentAngle
                    },
                    onDragEnd = {
                        val finalAngle = dragArmAngle
                        dragArmAngle = null
                        if (finalAngle != null) {
                            val onRecord = finalAngle >= engageThreshold
                            if (onRecord != livePlaying) {
                                liveOnSetPlaying(onRecord)
                            }
                        }
                    },
                    onDragCancel = { dragArmAngle = null },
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

        // 1. Turntable plinth details: recessed platter well, 72 strobe dots, corner screws, power LED
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.065f + (w * 0.77f) / 2f
            val cy = h * 0.145f + (h * 0.77f) / 2f
            val platterR = (w * 0.77f) * 0.518f

            // Ambient subtle specular top-edge bevel across plinth
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.07f),
                    0.22f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.25f),
                ),
                cornerRadius = CornerRadius(30.dp.toPx()),
            )

            // 4 machined corner hex screws
            val screwInset = w * 0.062f
            listOf(
                Offset(screwInset, screwInset),
                Offset(w - screwInset, screwInset),
                Offset(screwInset, h - screwInset),
                Offset(w - screwInset, h - screwInset),
            ).forEach { pt ->
                drawCircle(Color.Black.copy(alpha = 0.45f), radius = w * 0.011f, center = pt)
                drawCircle(
                    brush = Brush.linearGradient(
                        listOf(style.armLight.copy(alpha = 0.55f), style.armDark.copy(alpha = 0.35f)),
                        start = pt - Offset(3f, 3f),
                        end = pt + Offset(3f, 3f),
                    ),
                    radius = w * 0.0085f,
                    center = pt,
                )
            }

            // Recessed platter well shadow
            drawCircle(
                brush = Brush.radialGradient(
                    0.82f to Color.Black.copy(alpha = 0.78f),
                    0.96f to Color.Black.copy(alpha = 0.42f),
                    1.0f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = platterR * 1.07f,
                ),
                radius = platterR * 1.07f,
                center = Offset(cx, cy),
            )

            // Machined brushed-aluminum platter rim
            drawCircle(
                brush = Brush.sweepGradient(
                    0.0f to style.armDark.copy(alpha = 0.55f),
                    0.2f to style.armLight.copy(alpha = 0.72f),
                    0.5f to style.armDark.copy(alpha = 0.42f),
                    0.72f to style.armLight.copy(alpha = 0.65f),
                    1.0f to style.armDark.copy(alpha = 0.55f),
                    center = Offset(cx, cy),
                ),
                radius = platterR,
                center = Offset(cx, cy),
                style = Stroke(width = w * 0.018f),
            )

            // Iconic Technics / MD Vinyl strobe calibration dots around the platter rim
            val dotRadius = platterR - w * 0.003f
            val dotCount = 60
            for (i in 0 until dotCount) {
                val theta = (i * 2.0 * PI / dotCount).toFloat()
                val dx = cx + cos(theta) * dotRadius
                val dy = cy + sin(theta) * dotRadius
                drawCircle(
                    color = style.armLight.copy(alpha = if (i % 2 == 0) 0.50f else 0.25f),
                    radius = w * 0.0032f,
                    center = Offset(dx, dy),
                )
            }

            // Bottom-left power indicator LED + tactile start/stop key plate
            val ledCenter = Offset(w * 0.095f, h * 0.895f)
            if (playing) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to style.ledActive.copy(alpha = 0.65f),
                        1f to Color.Transparent,
                        center = ledCenter,
                        radius = w * 0.042f,
                    ),
                    radius = w * 0.042f,
                    center = ledCenter,
                )
            }
            drawCircle(
                color = if (playing) style.ledActive else Color(0xFF39424E),
                radius = w * 0.011f,
                center = ledCenter,
            )
        }

        // Top-left engraved turntable badge (like MD Vinyl's subtle deck silk-screen)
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
                    rotationDegrees = discAngle,
                    style = style,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // 3. Articulated Metallic S-Shaped Tonearm overlaid on top-right
        Canvas(Modifier.fillMaxSize()) {
            drawTonearm(
                style = style,
                armAngleDeg = armAngle,
                shadowLift = armShadowLift,
            )
        }

        // 4. Interactive tonearm play/pause status hint pill (visible while dragging tonearm)
        val draggingAngle = dragArmAngle
        if (draggingAngle != null) {
            val onRecord = draggingAngle >= engageThreshold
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
 * - Rotating black/colored LP with 48 micro-grooves + track bands + circular center artwork label
 * - Stationary anisotropic conical light reflections on top for realistic physical gloss
 * - Machined brushed-steel center spindle pin
 */
@Composable
fun VinylRecordDisc(
    albumTitle: String,
    rotationDegrees: Float,
    style: VinylStyle,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // Rotating grooves + disc base
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = rotationDegrees },
        ) {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Outer LP body
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to style.discInner,
                    0.42f to style.discInner,
                    0.82f to style.discOuter,
                    1.0f to Color.Black,
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
            )

            // Crisp rim highlight
            drawCircle(
                color = style.grooveTint.copy(alpha = 0.16f),
                radius = r - 1.dp.toPx(),
                center = center,
                style = Stroke(width = 1.2.dp.toPx()),
            )

            // 44 concentric micro-grooves with realistic track-separator dark bands
            val innerGroove = r * 0.435f
            val outerGroove = r * 0.965f
            val count = 44
            for (i in 0..count) {
                val frac = i / count.toFloat()
                val gr = innerGroove + (outerGroove - innerGroove) * frac
                val isTrackGap = i == 12 || i == 25 || i == 37
                val alpha = when {
                    isTrackGap -> 0.03f
                    i % 3 == 0 -> 0.11f
                    i % 2 == 0 -> 0.065f
                    else -> 0.045f
                }
                drawCircle(
                    color = style.grooveTint.copy(alpha = alpha),
                    radius = gr,
                    center = center,
                    style = Stroke(width = if (isTrackGap) 1.6.dp.toPx() else 0.75.dp.toPx()),
                )
            }

            // Run-out dead-wax smooth band right outside the paper label
            drawCircle(
                color = Color.Black.copy(alpha = 0.48f),
                radius = r * 0.415f,
                center = center,
                style = Stroke(width = r * 0.04f),
            )
        }

        // Rotating center album artwork label (38.5% diameter)
        Box(
            modifier = Modifier
                .fillMaxSize(0.39f)
                .graphicsLayer { rotationZ = rotationDegrees }
                .clip(CircleShape)
                .border(1.4.dp, Color(0xCCFFFFFF), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Cover(title = albumTitle, modifier = Modifier.fillMaxSize())
            // Subtle paper-label inner press groove ring
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    color = Color.Black.copy(alpha = 0.25f),
                    radius = size.minDimension * 0.24f,
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }

        // STATIONARY anisotropic conical specular light reflection + brushed-steel center spindle
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Dual opposing bowtie specular reflections on the groove annulus (stationary to room light!)
            val grooveStroke = r * 0.56f
            val grooveMidR = r * 0.695f
            drawCircle(
                brush = Brush.sweepGradient(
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
                ),
                radius = grooveMidR,
                center = center,
                style = Stroke(width = grooveStroke),
            )

            // Center spindle collar + metallic brushed steel pin
            drawCircle(
                color = Color.Black.copy(alpha = 0.72f),
                radius = r * 0.055f,
                center = center,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color(0xFFF6F9FC),
                    0.6f to Color(0xFFB1BCC7),
                    1f to Color(0xFF454E58),
                    center = center - Offset(r * 0.01f, r * 0.01f),
                    radius = r * 0.045f,
                ),
                radius = r * 0.038f,
                center = center,
            )
        }
    }
}

private fun DrawScope.drawTonearm(
    style: VinylStyle,
    armAngleDeg: Float,
    shadowLift: Float,
) {
    val w = size.width
    val h = size.height
    val pivot = Offset(w * 0.855f, h * 0.168f)

    // Tonearm rest cradle post (stationary, on right edge of plinth)
    val restCenter = Offset(w * 0.892f, h * 0.44f)
    drawCircle(Color.Black.copy(alpha = 0.55f), radius = w * 0.024f, center = restCenter + Offset(2f, 3f))
    drawCircle(Color(0xFF2B323B), radius = w * 0.022f, center = restCenter)
    drawCircle(style.armDark, radius = w * 0.012f, center = restCenter, style = Stroke(width = w * 0.005f))

    // Stationary gimbal turret base
    drawCircle(Color.Black.copy(alpha = 0.6f), radius = w * 0.088f, center = pivot + Offset(3f, 5f))
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0xFF3A434F),
            0.7f to Color(0xFF1E242C),
            1f to Color(0xFF0E1217),
            center = pivot,
            radius = w * 0.084f,
        ),
        radius = w * 0.084f,
        center = pivot,
    )
    drawCircle(
        brush = Brush.linearGradient(
            listOf(style.armLight.copy(alpha = 0.85f), style.armDark.copy(alpha = 0.6f)),
            start = pivot - Offset(w * 0.06f, w * 0.06f),
            end = pivot + Offset(w * 0.06f, w * 0.06f),
        ),
        radius = w * 0.062f,
        center = pivot,
        style = Stroke(width = w * 0.008f),
    )

    // Rotating S-shaped metallic arm + counterweight + black headshell + drop shadow
    rotate(degrees = armAngleDeg, pivot = pivot) {
        val armPath = Path().apply {
            moveTo(pivot.x, pivot.y + w * 0.022f)
            cubicTo(
                pivot.x + w * 0.022f, pivot.y + h * 0.24f,
                pivot.x - w * 0.012f, pivot.y + h * 0.36f,
                pivot.x - w * 0.095f, pivot.y + h * 0.455f,
            )
        }

        // Dynamic drop shadow (shifts slightly wider/softer when tonearm lifts off the vinyl)
        val shadowDx = w * (0.014f + shadowLift * 0.016f)
        val shadowDy = h * (0.018f + shadowLift * 0.020f)
        val shadowPath = Path().apply {
            addPath(armPath, Offset(shadowDx, shadowDy))
        }
        drawPath(
            path = shadowPath,
            color = Color.Black.copy(alpha = 0.48f - shadowLift * 0.14f),
            style = Stroke(width = w * 0.026f, cap = StrokeCap.Round),
        )

        // Rear counterweight barrel behind pivot
        val cwW = w * 0.044f
        val cwH = h * 0.072f
        drawRoundRect(
            brush = Brush.horizontalGradient(
                listOf(style.armDark, style.armLight, style.armDark),
                startX = pivot.x - cwW / 2f,
                endX = pivot.x + cwW / 2f,
            ),
            topLeft = Offset(pivot.x - cwW / 2f, pivot.y - cwH - w * 0.018f),
            size = Size(cwW, cwH),
            cornerRadius = CornerRadius(w * 0.01f),
        )

        // Main brushed-metal S-shaped arm tube
        drawPath(
            path = armPath,
            brush = Brush.linearGradient(
                listOf(style.armLight, style.armDark, style.armLight),
                start = Offset(pivot.x - w * 0.03f, pivot.y),
                end = Offset(pivot.x + w * 0.03f, pivot.y + h * 0.44f),
            ),
            style = Stroke(width = w * 0.018f, cap = StrokeCap.Round),
        )
        // Crisp specular highlight stripe along arm tube
        drawPath(
            path = armPath,
            color = Color.White.copy(alpha = 0.42f),
            style = Stroke(width = w * 0.0045f, cap = StrokeCap.Round),
        )

        // Matte-black angled headshell + silver finger-lift + stylus cartridge tip
        val headCenter = Offset(pivot.x - w * 0.112f, pivot.y + h * 0.478f)
        rotate(degrees = 26f, pivot = headCenter) {
            val hw = w * 0.044f
            val hh = h * 0.095f
            // Headshell shadow
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.55f),
                topLeft = Offset(headCenter.x - hw / 2f + shadowDx * 0.6f, headCenter.y - hh / 2f + shadowDy * 0.6f),
                size = Size(hw, hh),
                cornerRadius = CornerRadius(w * 0.012f),
            )
            // Headshell body
            drawRoundRect(
                brush = Brush.linearGradient(
                    listOf(Color(0xFF343B46), Color(0xFF14181E)),
                    start = Offset(headCenter.x - hw / 2f, headCenter.y - hh / 2f),
                    end = Offset(headCenter.x + hw / 2f, headCenter.y + hh / 2f),
                ),
                topLeft = Offset(headCenter.x - hw / 2f, headCenter.y - hh / 2f),
                size = Size(hw, hh),
                cornerRadius = CornerRadius(w * 0.012f),
            )
            // Finger-lift metallic spur
            drawLine(
                color = style.armLight,
                start = Offset(headCenter.x + hw * 0.42f, headCenter.y + hh * 0.12f),
                end = Offset(headCenter.x + hw * 0.98f, headCenter.y + hh * 0.25f),
                strokeWidth = w * 0.007f,
                cap = StrokeCap.Round,
            )
            // Cartridge red stylus accent tip
            drawRoundRect(
                color = Color(0xFFE9566B),
                topLeft = Offset(headCenter.x - hw * 0.22f, headCenter.y + hh * 0.34f),
                size = Size(hw * 0.44f, hh * 0.18f),
                cornerRadius = CornerRadius(w * 0.006f),
            )
        }

        // Center gimbal bearing cap
        drawCircle(
            brush = Brush.radialGradient(
                0f to style.armLight,
                0.7f to style.armDark,
                1f to Color(0xFF28303B),
                center = pivot - Offset(w * 0.01f, w * 0.01f),
                radius = w * 0.042f,
            ),
            radius = w * 0.036f,
            center = pivot,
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
    val angle by rememberTurntableAngle(playing = playing, targetDegPerSec = 46f)
    val slideOut by animateFloatAsState(
        targetValue = if (playing) 1f else 0.62f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 210f),
        label = "sleeve_vinyl_peek",
    )
    val totalWidth = sleeveSize * (1f + peekFraction)
    Box(
        modifier = modifier.size(width = totalWidth, height = sleeveSize),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Peeking vinyl record sliding out to the right from behind the cardboard album sleeve
        VinylRecordDisc(
            albumTitle = albumTitle,
            rotationDegrees = angle,
            style = style,
            modifier = Modifier
                .size(sleeveSize * 0.92f)
                .offset(x = sleeveSize * (0.04f + peekFraction * slideOut)),
        )
        // Physical cardboard LP sleeve on the left with subtle crease & rim shadow
        val corner = (sleeveSize.value * 0.14f).dp.coerceIn(7.dp, 18.dp)
        val shape = RoundedCornerShape(corner)
        Box(
            modifier = Modifier
                .size(sleeveSize)
                .shadow(10.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(shape)
                .border(0.75.dp, Color.White.copy(alpha = 0.20f), shape),
        ) {
            Cover(title = albumTitle, modifier = Modifier.fillMaxSize())
            // Authentic cardboard spine light fold on left + right-edge opening shadow
            Canvas(Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        0.00f to Color.White.copy(alpha = 0.24f),
                        0.05f to Color.Black.copy(alpha = 0.18f),
                        0.09f to Color.Transparent,
                        0.92f to Color.Transparent,
                        1.00f to Color.Black.copy(alpha = 0.32f),
                    )
                )
            }
        }
    }
}
