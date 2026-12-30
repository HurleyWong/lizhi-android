package io.github.hurleywong.lizhi

import android.app.Application
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import android.provider.DocumentsContract as Docs
import android.provider.OpenableColumns
import android.widget.Toast
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray

class LizhiApp : Application() {
    val library by lazy { Library(this) }
    val updater by lazy { Updater(this) }
}

class Library(private val app: Application) {
    val prefs = app.getSharedPreferences("library", 0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val resolver get() = app.contentResolver
    val catalog = parseCatalog(app.assets.open("catalog.tsv").bufferedReader().use { it.readLines() })
    private val catalogByUri = catalog.flatMap { it.tracks }.associateBy { it.uri }
    val favorites = MutableStateFlow(prefs.getStringSet("favorites", null)?.toSet().orEmpty())
    val pipEnabled = MutableStateFlow(prefs.getBoolean("pip_enabled", true))
    val vinylStyle = MutableStateFlow(
        VinylStyle.entries.firstOrNull { it.name == prefs.getString("vinyl_style", null) } ?: VinylStyle.CLASSIC
    )
    val albumShelfMode = MutableStateFlow(prefs.getBoolean("album_shelf_mode", true))
    val progress = MutableStateFlow<String?>(null)
    val durations = MutableStateFlow<Map<String, Long>>(emptyMap())

    private fun restore(): List<Track> = runCatching {
        val saved = JSONArray(prefs.getString("tracks", "[]"))
        List(saved.length()) { i ->
            val fields = saved.getJSONArray(i)
            Track(fields.getString(0), fields.getString(1), fields.getString(2),
                fields.getString(3), fields.getLong(4), fields.getString(5))
        }
    }.getOrDefault(emptyList())

    val files = MutableStateFlow(restore().filter { !it.fromDevice || app.canReadMusic() })
    val scanning = MutableStateFlow(false)
    private var scanJob: Job? = null
    private var onScanned: ((List<Track>) -> Unit)? = null

    fun refreshMusic(result: ((List<Track>) -> Unit)? = null) {
        if (result != null) onScanned = result
        if (scanJob?.isActive == true) return
        scanning.value = true
        scanJob = scope.launch {
            try {
                val scanned = withContext(Dispatchers.IO) { app.findMusic(catalog) }
                val combined = mergeMusic(files.value, scanned)
                if (files.value != combined) {
                    persist(combined)
                    val byUri = combined.associateBy { it.uri }
                    queue.value = queue.value.mapNotNull { byUri[it.uri] ?: catalogByUri[it.uri] }
                    prefs.edit { putString("queue", queue.value.joinToString("\n") { it.uri }) }
                    if (current.value?.let { it.fromDevice && it.uri !in byUri } == true) {
                        app.stopService(Intent(app, PlayerService::class.java))
                        current.value = null
                        position.value = 0L
                        buffered.value = 0L
                        savePosition()
                    }
                }
                onScanned?.invoke(combined)
            } catch (_: Exception) {
                if (onScanned != null) message("无法读取手机音乐，请检查音乐和音频访问权限")
            } finally {
                scanning.value = false
                onScanned = null
            }
        }
    }

    val mode = MutableStateFlow(Mode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: Mode.LOOP)
    val queue = MutableStateFlow(run {
        val localByUri = files.value.associateBy { it.uri }
        prefs.getString("queue", null)?.split('\n')?.mapNotNull { id ->
            localByUri[id] ?: catalogByUri[id]
        }.orEmpty()
    })
    val current = MutableStateFlow(queue.value.find { it.uri == prefs.getString("last", null) })
    val playing = MutableStateFlow(false)
    val buffering = MutableStateFlow(false)
    val position = MutableStateFlow(prefs.getLong("position", 0L))
    val buffered = MutableStateFlow(0L)
    val duration = MutableStateFlow(current.value?.length ?: 0L)

    fun recordDuration(key: String, ms: Long) {
        if (ms > 0L && durations.value[key] != ms) {
            durations.value = durations.value + (key to ms)
        }
    }

    fun message(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()

    fun toggleFavorite(t: Track) {
        favorites.value = if (t.key in favorites.value) favorites.value - t.key else favorites.value + t.key
        prefs.edit { putStringSet("favorites", favorites.value) }
        VinylWidgetUpdater.updateAll(app)
    }

    fun cycle() {
        val values = Mode.entries
        mode.value = values[(mode.value.ordinal + 1) % values.size]
        prefs.edit { putString("mode", mode.value.name) }
        message(mode.value.label)
    }

    fun command(action: String, seek: Long = 0L) {
        val intent = Intent(app, PlayerService::class.java).setAction(action).putExtra("seek", seek)
        if (action in listOf("load", "toggle", "next", "prev")) app.startForegroundService(intent)
        else app.startService(intent)
    }

    fun pausePlayback() {
        if (playing.value || buffering.value) command("pause")
    }

    fun videoPosition(id: String): Long = prefs.getLong("video_pos_$id", 0L).coerceAtLeast(0L)

    fun saveVideoPosition(id: String, ms: Long) {
        prefs.edit { putLong("video_pos_$id", ms.coerceAtLeast(0L)) }
    }

    fun setPipEnabled(enabled: Boolean) {
        pipEnabled.value = enabled
        prefs.edit { putBoolean("pip_enabled", enabled) }
    }

    fun setVinylStyle(style: VinylStyle) {
        vinylStyle.value = style
        prefs.edit { putString("vinyl_style", style.name) }
        VinylWidgetUpdater.updateAll(app)
    }

    fun cycleVinylStyle() {
        val values = VinylStyle.entries
        setVinylStyle(values[(vinylStyle.value.ordinal + 1) % values.size])
    }

    fun setAlbumShelfMode(shelf: Boolean) {
        albumShelfMode.value = shelf
        prefs.edit { putBoolean("album_shelf_mode", shelf) }
    }

    fun play(t: Track, list: List<Track>) {
        if (!t.playable) return
        queue.value = list.filter { it.playable }.distinctBy { it.uri }.ifEmpty { listOf(t) }
        current.value = t
        position.value = 0
        buffered.value = 0
        duration.value = t.length.takeIf { it > 0L } ?: durations.value[t.key] ?: 0L
        prefs.edit { putString("queue", queue.value.joinToString("\n") { it.uri }) }
        savePosition()
        command("load")
    }

    fun savePosition() {
        prefs.edit { putString("last", current.value?.uri).putLong("position", position.value) }
    }

    private fun persist(tracks: List<Track>) {
        val json = JSONArray()
        tracks.forEach { t ->
            json.put(JSONArray(listOf(t.title, t.album, t.artist, t.uri, t.length, t.grant)))
        }
        files.value = tracks
        prefs.edit { putString("tracks", json.toString()) }
    }

    fun remove(track: Track) {
        if (progress.value != null) return
        if (current.value?.uri == track.uri) {
            app.stopService(Intent(app, PlayerService::class.java))
            current.value = null
            position.value = 0L
            buffered.value = 0L
            savePosition()
        }
        queue.value = queue.value.filterNot { it.uri == track.uri }
        prefs.edit { putString("queue", queue.value.joinToString("\n") { it.uri }) }
        persist(files.value.filterNot { it.uri == track.uri })
        if (track.grant.isNotEmpty() && files.value.none { it.grant == track.grant }) release(track.grant.toUri())
    }

    private fun release(uri: Uri) {
        runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private data class Entry(val uri: Uri, val name: String, val parent: String?, val grant: Uri)

    private fun folder(tree: Uri): List<Entry> {
        val output = arrayListOf<Entry>()
        val seen = hashSetOf<String>()
        val root = Docs.getTreeDocumentId(tree)
        fun scan(id: String, parent: String?, depth: Int) {
            if (!seen.add(id) || depth > 32) return
            val children = mutableListOf<Pair<String, String>>()
            val cols = arrayOf(Docs.Document.COLUMN_DOCUMENT_ID, Docs.Document.COLUMN_DISPLAY_NAME,
                Docs.Document.COLUMN_MIME_TYPE)
            resolver.query(Docs.buildChildDocumentsUriUsingTree(tree, id), cols, null, null, null)?.use {
                while (it.moveToNext()) {
                    val child = it.getString(0)
                    val name = it.getString(1) ?: continue
                    val mime = it.getString(2).orEmpty()
                    if (mime == Docs.Document.MIME_TYPE_DIR) children += child to name
                    else if (mime.startsWith("audio/") ||
                        name.substringAfterLast('.').lowercase() in listOf("mp3","m4a","ogg","wav","flac","opus","aac")) {
                        output += Entry(Docs.buildDocumentUriUsingTree(tree, child), name, parent, tree)
                    }
                }
            }
            children.forEach { (child, name) -> scan(child, name, depth + 1) }
        }
        scan(root, root.substringAfterLast('/').substringAfterLast(':'), 0)
        return output.sortedBy { it.name }
    }

    private fun read(entry: Entry, bind: Track?): Track? {
        val meta = MediaMetadataRetriever()
        try {
            meta.setDataSource(app, entry.uri)
            fun info(id: Int) = meta.extractMetadata(id)?.trim()?.takeIf { it.isNotBlank() }
            if (info(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes") return null
            val title = info(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: entry.name.substringBeforeLast('.')
            val album = info(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val artist = info(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val duration = info(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val track = bind ?: matchSong(catalog, title, album, entry.parent)
                ?: Track(title, album ?: entry.parent ?: "本地音乐", artist ?: "本地音乐")
            return track.copy(uri = entry.uri.toString(), length = duration, grant = entry.grant.toString())
        } finally {
            meta.release()
        }
    }

    fun addFiles(uris: List<Uri>, tree: Boolean = false, bind: Track? = null) {
        if (progress.value != null || uris.isEmpty()) return
        progress.value = "正在读取文件…"
        scope.launch {
            try {
                val found = withContext(Dispatchers.IO) {
                    val entries = uris.flatMap { uri ->
                        runCatching {
                            require(uri.scheme == "content")
                            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            if (tree) folder(uri) else {
                                val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                                    null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                                listOf(Entry(uri, name ?: uri.lastPathSegment.orEmpty(), null, uri))
                            }
                        }.getOrDefault(emptyList())
                    }
                    entries.mapIndexedNotNull { i, e ->
                        progress.value = "正在导入  ${i + 1} / ${entries.size}"
                        runCatching { read(e, bind) }.getOrNull()
                    }
                }
                val imported = found.mapTo(mutableSetOf()) { it.uri }
                val old = files.value.filterNot { old ->
                    old.uri in imported || (bind != null && found.isNotEmpty() && bind.key == old.key)
                }
                persist(mergeMusic(found + old, old.filter { it.fromDevice }))
                val activeGrants = files.value.map { it.grant }.toSet()
                withContext(Dispatchers.IO) {
                    resolver.persistedUriPermissions.forEach {
                        if (it.uri.toString() !in activeGrants) release(it.uri)
                    }
                }
                if (found.isEmpty()) message("未找到可读取的音频，请选择其他文件或文件夹")
                else {
                    message("已导入 ${found.size} 首歌曲")
                    if (bind != null) play(found.first(), listOf(found.first()))
                }
            } catch (_: Exception) {
                message("导入失败，请检查文件权限和音频格式")
            } finally {
                progress.value = null
            }
        }
    }
}
