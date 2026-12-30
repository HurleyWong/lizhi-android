package io.github.hurleywong.lizhi

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CURRENT_RELEASE_NOTES = """
## v0.8.0 更新内容

- **Telegram Android 风格音视频进度条美化**：
  - 参考开源仓库 `DrKLO/Telegram` 的 `SeekBarView` 与 `VideoPlayerSeekBar` 自绘组件，全新打造 `TelegramSeekBar` 与 `TelegramMiniProgressBar`。
  - 采用纤细圆角胶囊轨道（`3dp` 音乐 / `3.5dp` 视频，拖动时平滑加粗至 `4.5dp`），完整呈现 **底轨 + 实时缓冲轨 + 渐变进度轨** 三层视觉层次。
  - 复刻 Telegram 标志性圆形光晕滑块（默认 `6dp`、按住弹大至 `8.5dp` 并绽放 `16dp` 柔光触控光环），拖动时滑块上方浮现悬浮时间预览胶囊。
  - 音乐播放页、底部迷你音视频条、现场视频内嵌及全屏播放器全部统一升级，支持点按直达与丝滑拖拽定位。
""".trimIndent()

private fun formatCacheSize(bytes: Long): String = when {
    bytes <= 0L -> "暂无缓存"
    bytes < 1024L * 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / 1048576.0)
}

@Composable
fun SettingsDialog(updater: Updater, pipSupported: Boolean = true, close: () -> Unit) {
    val context = LocalContext.current
    val lib = LocalLibrary.current
    val state by updater.state.collectAsState()
    val pipEnabled by lib.pipEnabled.collectAsState()
    val vinylStyle by lib.vinylStyle.collectAsState()
    val scope = rememberCoroutineScope()
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var clearing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        cacheBytes = withContext(Dispatchers.IO) { AudioCache.sizeBytes(context) }
    }

    fun install(ready: Update.Ready) {
        runCatching { context.startActivity(updater.installIntent(ready)) }.onFailure {
            updater.state.value = Update.Failure("无法打开安装程序，请重新下载或前往发布页安装。")
        }
    }

    val permission = rememberLauncherForActivityResult(StartActivityForResult()) {
        val ready = updater.state.value as? Update.Ready
        if (ready != null && context.packageManager.canRequestPackageInstalls()) install(ready)
        else lib.message("安装尚未获准，可稍后重试")
    }

    fun visit(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
            .onFailure { lib.message("请使用浏览器访问 GitHub") }
    }

    val checking = state == Update.Checking || state is Update.Progress
    val base = "https://github.com/${BuildConfig.REPO}"

    TgModalDialog(
        onDismiss = close,
        title = "设置与更新",
        badge = "v${BuildConfig.VERSION_NAME}",
        content = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // App Update grouped card
                SettingsSectionCard(
                    icon = Icons.Rounded.SystemUpdate,
                    iconTint = TgAccentSoft,
                    title = "李志音乐 · 版本更新",
                    subtitle = "当前版本  ${BuildConfig.VERSION_NAME}",
                ) {
                    when (val s = state) {
                        Update.Idle -> Text("检查 GitHub 上的最新正式版。", color = TgTextSecondary, fontSize = 13.5.sp)
                        Update.Checking -> {
                            Text("正在检查更新…", color = TgTextSecondary, fontSize = 13.5.sp)
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().clip(CircleShape),
                                color = TgAccentSoft,
                                trackColor = Color.White.copy(alpha = 0.10f),
                            )
                        }
                        is Update.Latest -> {
                            Text(
                                "已是最新版本  v${BuildConfig.VERSION_NAME}",
                                color = TgAccentSoft,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            val displayNotes = s.notes.ifBlank { CURRENT_RELEASE_NOTES }
                            ReleaseNotesCard(notes = displayNotes, onLinkClick = ::visit)
                        }
                        is Update.Failure -> Text(s.message, color = TgFavorite, fontSize = 13.5.sp)
                        is Update.Available -> {
                            Title("发现新版本  v${s.release.version}", size = 16)
                            if (s.release.notes.isNotBlank()) {
                                ReleaseNotesCard(notes = s.release.notes, onLinkClick = ::visit)
                            }
                            Button(
                                onClick = { updater.download(s.release) },
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                shape = RoundedCornerShape(13.dp),
                            ) {
                                if (s.release.size == 0L) Text("下载更新")
                                else Text("下载更新（${"%.1f".format(s.release.size / 1048576.0)} MB）")
                            }
                        }
                        is Update.Progress -> {
                            Text(
                                if (s.percent == 100) "正在校验签名…" else "下载中  ${s.percent}%",
                                color = TgTextSecondary,
                                fontSize = 13.5.sp,
                            )
                            LinearProgressIndicator(
                                progress = { s.percent / 100f },
                                modifier = Modifier.fillMaxWidth().clip(CircleShape),
                                color = TgAccentSoft,
                                trackColor = Color.White.copy(alpha = 0.10f),
                            )
                        }
                        is Update.Ready -> {
                            Text(
                                "版本 ${s.version} 已通过校验。首次安装更新时，请在系统设置中允许本应用安装软件，再返回确认。",
                                color = TgTextSecondary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                            )
                            Button(
                                onClick = {
                                    if (context.packageManager.canRequestPackageInstalls()) install(s)
                                    else runCatching {
                                        permission.launch(
                                            Intent(
                                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                "package:${context.packageName}".toUri(),
                                            )
                                        )
                                    }.onFailure { lib.message("请前往系统设置允许安装未知来源应用") }
                                },
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                shape = RoundedCornerShape(13.dp),
                            ) { Text("安装更新") }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (checking) {
                            OutlinedButton(
                                onClick = updater::cancel,
                                modifier = Modifier.weight(1f).height(42.dp),
                                shape = RoundedCornerShape(13.dp),
                                border = BorderStroke(1.dp, TgBorder),
                            ) { Text("取消", color = TgTextPrimary) }
                        } else if (state !is Update.Ready && state !is Update.Available) {
                            Button(
                                onClick = updater::check,
                                modifier = Modifier.weight(1f).height(42.dp),
                                shape = RoundedCornerShape(13.dp),
                            ) {
                                Text(if (state is Update.Failure) "重新检查" else "检查更新", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        OutlinedButton(
                            onClick = { visit("$base/releases/latest") },
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(13.dp),
                            border = BorderStroke(1.dp, TgBorder),
                        ) { Text("查看发布页", color = TgAccentSoft) }
                    }
                }

                // Desktop Picture-in-Picture toggle card
                if (pipSupported) {
                    SettingsSectionCard(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        iconTint = TgAccentSoft,
                        title = "桌面小窗播放",
                        subtitle = if (pipEnabled) "退至桌面时自动以画中画继续播放视频" else "已关闭，退至桌面时暂停视频",
                        trailing = {
                            Switch(
                                checked = pipEnabled,
                                onCheckedChange = { lib.setPipEnabled(it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = TgAccent,
                                    uncheckedThumbColor = TgTextSecondary,
                                    uncheckedTrackColor = TgSurface,
                                    uncheckedBorderColor = TgBorder,
                                ),
                            )
                        },
                    )
                }

                // MD Vinyl Turntable Theme & Home Screen Desktop Widgets card
                SettingsSectionCard(
                    icon = Icons.Rounded.Album,
                    iconTint = Color(0xFFFFB24A),
                    title = "黑胶唱盘与桌面小组件",
                    subtitle = "自定义唱盘风格，或一键添加 2×2 / 4×2 / 4×4 桌面黑胶小组件",
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VinylStyle.entries.forEach { style ->
                            val selected = style == vinylStyle
                            Text(
                                text = style.label,
                                color = if (selected) Color.White else TgTextSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) TgAccent else TgSurface)
                                    .border(0.7.dp, if (selected) TgAccentSoft else TgBorder, CircleShape)
                                    .clickable { lib.setVinylStyle(style) }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VinylWidgetSize.entries.forEach { widgetSize ->
                            OutlinedButton(
                                onClick = {
                                    val ok = VinylWidgetUpdater.requestPinWidget(context, widgetSize)
                                    if (!ok) {
                                        lib.message("请长按手机桌面空白处 → 小组件 → 选择「李志音乐」添加")
                                    }
                                },
                                modifier = Modifier.weight(1f).height(38.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(0.8.dp, TgBorder),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    text = when (widgetSize) {
                                        VinylWidgetSize.SMALL -> "+ 2×2"
                                        VinylWidgetSize.MEDIUM -> "+ 4×2"
                                        VinylWidgetSize.LARGE -> "+ 4×4"
                                    },
                                    color = TgAccentSoft,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                // Online audio cache grouped card
                SettingsSectionCard(
                    icon = Icons.Rounded.Storage,
                    iconTint = Color(0xFF4CD964),
                    title = "在线音频缓存",
                    subtitle = formatCacheSize(cacheBytes),
                    trailing = {
                        FilledTonalButton(
                            onClick = {
                                clearing = true
                                scope.launch {
                                    withContext(Dispatchers.IO) { AudioCache.clear(context) }
                                    cacheBytes = withContext(Dispatchers.IO) { AudioCache.sizeBytes(context) }
                                    clearing = false
                                    lib.message("已清理在线音频缓存")
                                }
                            },
                            enabled = cacheBytes > 0L && !clearing,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = TgSurfaceBright,
                                contentColor = TgAccentSoft,
                                disabledContainerColor = TgSurface,
                                disabledContentColor = TgTextTertiary,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(if (clearing) "清理中…" else "清理缓存", fontSize = 13.sp)
                        }
                    },
                )

                // About grouped card
                SettingsSectionCard(
                    icon = Icons.Rounded.Info,
                    iconTint = TgTextSecondary,
                    title = "关于本应用",
                    subtitle = "谜底黑胶 × Telegram × Haze 液态玻璃",
                ) {
                    Text(
                        "非官方播放器 · 曲目与在线音源参考 turkyden/lizhi。支持在线流式播放、自动缓存与本地音乐识别。",
                        color = TgTextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    TextButton(
                        onClick = { visit(base) },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                    ) {
                        Text("查看项目源码", color = TgAccentSoft, fontSize = 13.5.sp)
                    }
                }
            }
        },
        footer = {
            TextButton(close) { Text("关闭", color = TgAccentSoft) }
        },
    )
}

@Composable
private fun ReleaseNotesCard(notes: String, onLinkClick: (String) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(TgCanvas.copy(alpha = 0.62f))
            .border(0.6.dp, TgBorder, RoundedCornerShape(14.dp))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        MarkdownNotes(markdown = notes, onLinkClick = onLinkClick)
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
    body: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(TgSurfaceHigh)
            .border(0.6.dp, TgBorder, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(20.dp), tint = iconTint)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = TgTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = subtitle,
                    color = TgTextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
        if (body != null) {
            body()
        }
    }
}
