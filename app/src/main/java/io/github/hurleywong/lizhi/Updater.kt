package io.github.hurleywong.lizhi

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

data class Release(val version: String, val notes: String, val url: String, val size: Long, val digest: String)
sealed interface Update {
    data object Idle : Update
    data object Checking : Update
    data class Latest(val version: String = BuildConfig.VERSION_NAME, val notes: String = "") : Update
    data class Available(val release: Release) : Update
    data class Progress(val percent: Int) : Update
    data class Ready(val version: String, val apk: File) : Update
    data class Failure(val message: String) : Update
}

private class UpdateError(message: String) : IOException(message)

class Updater(private val app: Application) {
    val state = MutableStateFlow<Update>(Update.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val directory = File(app.cacheDir, "updates")
    private val api = "https://api.github.com/repos/${BuildConfig.REPO}/releases/latest"

    private val releases = "https://github.com/${BuildConfig.REPO}/releases"

    private fun <T> request(url: String, follow: Boolean = true, block: (HttpsURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.useCaches = false
            connection.instanceFollowRedirects = follow
            connection.setRequestProperty("User-Agent", "LizhiAndroid/${BuildConfig.VERSION_NAME}")
            if (url == api) connection.setRequestProperty("Accept", "application/vnd.github+json")
            when (val status = connection.responseCode) {
                200 -> return block(connection)
                301, 302, 303, 307, 308 -> {
                    require(!follow)
                    return block(connection)
                }
                403, 429 -> throw UpdateError("GitHub 暂时限制了请求，请稍后重试。")
                404 -> throw UpdateError("暂时找不到正式版本，请稍后重试。")
                else -> throw UpdateError("GitHub 返回 HTTP $status，请稍后重试。")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun runTask(initial: Update, task: suspend () -> Update) {
        job?.cancel()
        state.value = initial
        job = scope.launch {
            val result = try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateError) {
                Update.Failure(e.message.orEmpty())
            } catch (_: IOException) {
                Update.Failure("无法连接 GitHub 或写入文件，请检查网络和剩余空间。")
            } catch (_: Exception) {
                Update.Failure("版本信息异常，无法验证安装包。")
            }
            ensureActive()
            state.value = result
        }
    }

    fun check() = runTask(Update.Checking) {
        val json = try {
            request(api) { c -> JSONObject(c.inputStream.bufferedReader().use { it.readText() }) }
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            return@runTask fromPublicRelease()
        }
        require(!json.getBoolean("draft") && !json.getBoolean("prerelease"))
        val tag = json.getString("tag_name")
        require(tag.startsWith("v"))
        val version = tag.removePrefix("v")
        val notes = json.optString("body").take(4000)
        if (!versionIsNewer(version, BuildConfig.VERSION_NAME)) return@runTask Update.Latest(version, notes)
        val name = "lizhi-android-$version.apk"
        val assets = json.getJSONArray("assets")
        val file = (0 until assets.length()).map { assets.getJSONObject(it) }
            .singleOrNull { it.getString("name") == name && it.getString("state") == "uploaded" }
            ?: throw UpdateError("新版本尚未提供完整的安装包。")
        val url = file.getString("browser_download_url")
        require(url == "https://github.com/${BuildConfig.REPO}/releases/download/$tag/$name")
        val digest = file.getString("digest")
        require(digest.matches(Regex("sha256:[a-f0-9]{64}")))
        val bytes = file.getLong("size")
        require(bytes in 1..200_000_000L)
        Update.Available(Release(version, notes, url, bytes, digest))
    }

    // Shared networks may exhaust the anonymous API quota. The public latest
    // redirect still points to a tag. Never accept an arbitrary download host.
    private fun fromPublicRelease(): Update {
        val tagPrefix = "$releases/tag/v"
        val version = request("$releases/latest", follow = false) { c ->
            val target = c.getHeaderField("Location") ?: throw UpdateError("暂时没有可用的正式版。")
            val location = URL(c.url, target).toString()
            require(location.startsWith(tagPrefix))
            location.removePrefix(tagPrefix)
        }
        if (!versionIsNewer(version, BuildConfig.VERSION_NAME)) return Update.Latest(version)
        val filename = "lizhi-android-$version.apk"
        val url = "$releases/download/v$version/$filename"
        val sha = request("$url.sha256") { c ->
            val bytes = ByteArray(512)
            val n = c.inputStream.use { input ->
                var used = 0
                while (used < bytes.size) {
                    val read = input.read(bytes, used, bytes.size - used)
                    if (read < 0) break
                    used += read
                }
                used
            }
            require(n in 1 until bytes.size)
            parseChecksum(String(bytes, 0, n, Charsets.UTF_8), filename)
        }
        return Update.Available(Release(version, "已从 GitHub 发布页获取版本，可查看发布页了解详情。",
            url, 0L, "sha256:$sha"))
    }

    fun download(release: Release) = runTask(Update.Progress(0)) {
        directory.mkdirs()
        val tmp = File.createTempFile("install-", ".part", directory)
        val hash = MessageDigest.getInstance("SHA-256")
        val context = currentCoroutineContext()
        try {
            var total = 0L
            var expected = release.size
            request(release.url) { c ->
                if (expected == 0L) expected = c.contentLengthLong
                require(expected in 1..200_000_000L)
                c.inputStream.use { input ->
                    tmp.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            context.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            require(total <= expected)
                            hash.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            state.value = Update.Progress((100 * total / expected).toInt())
                        }
                    }
                }
            }
            val digest = hash.digest().joinToString("") { "%02x".format(it) }
            if (total != expected || "sha256:$digest" != release.digest)
                throw UpdateError("文件校验失败，已丢弃下载的安装包。")
            context.ensureActive()
            val apk = File(directory, "${release.version}.apk")
            if (!tmp.renameTo(apk)) throw UpdateError("无法保存安装包。")
            if (!trusted(apk, release.version)) {
                apk.delete()
                throw UpdateError("安装包的签名、包名或版本不匹配，已停止更新。")
            }
            Update.Ready(release.version, apk)
        } finally {
            tmp.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun trusted(file: File, version: String): Boolean {
        val pm = app.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val here = pm.getPackageInfo(app.packageName, flags)
        val next = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
        fun signers(info: PackageInfo) = info.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        return next.packageName == app.packageName && next.versionName == version &&
            next.longVersionCode > here.longVersionCode && signers(here).isNotEmpty() &&
            signers(here) == signers(next)
    }

    fun cancel() {
        job?.cancel()
        state.value = Update.Idle
    }

    fun installIntent(ready: Update.Ready): Intent {
        require(ready.apk.isFile)
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", ready.apk)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
