package io.github.hurleywong.lizhi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass

// Telegram Android Night Palette
val TgCanvas = Color(0xFF0E1621)
val TgSurface = Color(0xFF17212B)
val TgSurfaceHigh = Color(0xFF202B36)
val TgSurfaceBright = Color(0xFF283544)
val TgAccent = Color(0xFF3390EC)
val TgAccentSoft = Color(0xFF5CA9F8)
val TgAccentMuted = Color(0x2B3390EC)
val TgTextPrimary = Color(0xFFF3F6FA)
val TgTextSecondary = Color(0xFF8A9AA9)
val TgTextTertiary = Color(0xFF5F7182)
val TgDivider = Color(0x14FFFFFF)
val TgBorder = Color(0x1FFFFFFF)
val TgFavorite = Color(0xFFFF5E7E)
val Mono = FontFamily.Monospace

val CardShape = RoundedCornerShape(18.dp)
val GroupShape = RoundedCornerShape(22.dp)
val PillShape = RoundedCornerShape(28.dp)
val MiniPlayerShape = RoundedCornerShape(22.dp)
val ModalShape = RoundedCornerShape(26.dp)
val CoverShape = RoundedCornerShape(14.dp)

val TgDarkColorScheme = darkColorScheme(
    primary = TgAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E3A5F),
    onPrimaryContainer = TgTextPrimary,
    secondary = TgAccentSoft,
    onSecondary = TgCanvas,
    secondaryContainer = TgSurfaceHigh,
    onSecondaryContainer = TgTextPrimary,
    background = TgCanvas,
    onBackground = TgTextPrimary,
    surface = TgSurface,
    onSurface = TgTextPrimary,
    surfaceVariant = TgSurfaceHigh,
    onSurfaceVariant = TgTextSecondary,
    surfaceContainerHigh = TgSurfaceHigh,
    outline = TgBorder,
    outlineVariant = TgDivider,
)

// Hoisted Haze 2.3 Styles (stable identity for zero-overhead frame updates)
val TopBarBlurStyle = HazeBlurStyle {
    blurRadius(24.dp)
    backgroundColor(TgCanvas)
    colorEffects(listOf(HazeColorEffect.tint(TgCanvas.copy(alpha = 0.78f))))
    fallbackColorEffect(HazeColorEffect.tint(TgCanvas.copy(alpha = 0.94f)))
    progressive(HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f))
    noiseFactor(0.025f)
}

val ArtworkBackdropBlurStyle = HazeBlurStyle {
    blurRadius(46.dp)
    backgroundColor(TgCanvas)
    colorEffects(listOf(HazeColorEffect.tint(TgCanvas.copy(alpha = 0.56f))))
    fallbackColorEffect(HazeColorEffect.tint(TgCanvas.copy(alpha = 0.72f)))
    noiseFactor(0.03f)
}

val GlassCircleStyle = GlassStyle.regular.then {
    shape(CircleShape)
    backgroundColor(TgCanvas)
    tint(Color(0x8A172432))
    fallbackColor(Color(0xEB1A2634))
    rimHighlight(0.68f, 1.dp, 0.32f)
    edgeOutline(Color(0x38000000), 0.7.dp, topAndBottomStrength = 0.35f)
}

val GlassNavCapsuleStyle = GlassStyle.regular.then {
    shape(PillShape)
    backgroundColor(TgCanvas)
    tint(Color(0xBA131E2B))
    fallbackColor(Color(0xF217212B))
    rimHighlight(0.75f, 1.dp, 0.28f)
    edgeOutline(Color(0x45000000), 0.7.dp, topAndBottomStrength = 0.4f)
}

val GlassMiniPlayerStyle = GlassStyle.regular.then {
    shape(MiniPlayerShape)
    backgroundColor(TgCanvas)
    tint(Color(0xC214202D))
    fallbackColor(Color(0xF417212B))
    rimHighlight(0.74f, 1.dp, 0.3f)
    edgeOutline(Color(0x45000000), 0.7.dp, topAndBottomStrength = 0.42f)
}

val GlassSearchCapsuleStyle = GlassStyle.regular.then {
    shape(CircleShape)
    backgroundColor(TgCanvas)
    tint(Color(0x90182534))
    fallbackColor(Color(0xEE1A2634))
    rimHighlight(0.65f, 1.dp, 0.28f)
}

val GlassPlayerDockStyle = GlassStyle.regular.then {
    shape(RoundedCornerShape(30.dp))
    backgroundColor(TgCanvas)
    tint(Color(0x7A162230))
    fallbackColor(Color(0xE817212B))
    rimHighlight(0.78f, 1.dp, 0.3f)
    edgeOutline(Color(0x36000000), 0.7.dp, topAndBottomStrength = 0.35f)
}

val GlassStatusPillStyle = GlassStyle.regular.then {
    shape(CircleShape)
    backgroundColor(TgCanvas)
    tint(Color(0x78172432))
    fallbackColor(Color(0xDF17212B))
    rimHighlight(0.65f, 1.dp, 0.3f)
}

val GlassVideoBarStyle = GlassStyle.regular.then {
    shape(RoundedCornerShape(22.dp))
    backgroundColor(Color.Black)
    tint(Color(0x9E0E1621))
    fallbackColor(Color(0xE00E1621))
    rimHighlight(0.68f, 1.dp, 0.25f)
}

@Composable
fun GlassCircleButton(
    icon: ImageVector,
    label: String,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    tint: Color = TgTextPrimary,
    buttonSize: Dp = 42.dp,
    iconSize: Dp = 21.dp,
    click: () -> Unit,
) {
    Box(
        modifier = modifier
            .size(buttonSize)
            .hazeGlass(input = HazeInput.Sources(hazeState), style = GlassCircleStyle),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .clickable(onClickLabel = label, onClick = click),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, Modifier.size(iconSize), tint = tint)
        }
    }
}

@Composable
fun Tool(
    icon: ImageVector,
    label: String,
    color: Color = TgTextPrimary,
    size: Int = 22,
    click: () -> Unit,
) {
    IconButton(click) {
        Icon(icon, label, Modifier.size(size.dp), tint = color)
    }
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier, size: Int = 20) {
    Text(
        text = text,
        modifier = modifier,
        color = TgTextPrimary,
        fontSize = size.sp,
        lineHeight = (size + 6).sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, color: Color = TgTextSecondary) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = 13.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun TgGroupedCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(GroupShape)
            .background(TgSurface)
            .border(0.75.dp, TgBorder, GroupShape),
        content = content,
    )
}

@Composable
fun TgModalDialog(
    onDismiss: () -> Unit,
    title: String,
    badge: String? = null,
    content: @Composable ColumnScope.() -> Unit,
    footer: @Composable RowScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(ModalShape)
                .background(TgSurface)
                .border(1.dp, TgBorder, ModalShape)
                .padding(top = 20.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Title(title, Modifier.weight(1f), 20)
                if (badge != null) {
                    Text(
                        text = badge,
                        color = TgAccentSoft,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(TgAccentMuted)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                content = content,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.End,
                content = footer,
            )
        }
    }
}
