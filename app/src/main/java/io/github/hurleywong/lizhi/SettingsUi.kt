package io.github.hurleywong.lizhi

import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun SettingsDialog(updater: Updater, close: () -> Unit) {
    val context = LocalContext.current
    val lib = LocalLibrary.current
    val state by updater.state.collectAsState()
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
    AlertDialog(onDismissRequest = close, title = { Text("设置与更新") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Title("李志音乐",size=19)
                Text("当前版本  ${BuildConfig.VERSION_NAME}", color=Dusk)
                HorizontalDivider()
                when (val s = state) {
                    Update.Idle -> Text("检查 GitHub 上的最新正式版。")
                    Update.Checking -> {
                        Text("正在检查更新…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Update.Latest -> Text("已是最新版本",color=Ember)
                    is Update.Failure -> Text(s.message)
                    is Update.Available -> {
                        Title("发现新版本  ${s.release.version}",size=18)
                        Text(s.release.notes)
                        Button({ updater.download(s.release) }, Modifier.fillMaxWidth()) {
                            if (s.release.size == 0L) Text("下载更新") else Text("下载更新（${"%.1f".format(s.release.size / 1048576.0)} MB）")
                        }
                    }
                    is Update.Progress -> {
                        Text(if (s.percent == 100) "正在校验签名…" else "下载中  ${s.percent}%")
                        LinearProgressIndicator({ s.percent / 100f },Modifier.fillMaxWidth())
                    }
                    is Update.Ready -> {
                        Text("版本 ${s.version} 已通过校验。首次安装更新时，请在系统设置中允许本应用安装软件，再返回确认。")
                        Button({
                            if (context.packageManager.canRequestPackageInstalls()) install(s)
                            else runCatching {
                                permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    "package:${context.packageName}".toUri()))
                            }.onFailure { lib.message("请前往系统设置允许安装未知来源应用") }
                        }, Modifier.fillMaxWidth()) { Text("安装更新") }
                    }
                }
                if (checking) TextButton(updater::cancel) { Text("取消") }
                else if (state !is Update.Ready && state !is Update.Available) {
                    Button(updater::check,Modifier.fillMaxWidth()) {
                        Text(if (state is Update.Failure) "重新检查" else "检查更新")
                    }
                }
                OutlinedButton({ visit("$base/releases/latest") },Modifier.fillMaxWidth()) { Text("查看发布页") }
                HorizontalDivider()
                Text("非官方播放器 · 曲目索引参考 turkyden/lizhi。经授权后自动识别手机音乐。音频、曲库和收藏保留在本机。",color=Dusk)
                TextButton({ visit(base) }) { Text("查看项目源码") }
            }
        },confirmButton={ TextButton(close) { Text("关闭") } })
}
