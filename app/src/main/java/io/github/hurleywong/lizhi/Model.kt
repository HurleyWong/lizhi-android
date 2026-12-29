package io.github.hurleywong.lizhi

const val ONLINE_AUDIO_BASE = "https://testingcf.jsdelivr.net/gh/nj-lizhi/song@master/audio"

fun encodePathSegment(segment: String): String {
    val out = StringBuilder(segment.length * 2)
    val hex = "0123456789ABCDEF"
    for (b in segment.toByteArray(Charsets.UTF_8)) {
        val c = b.toInt() and 0xff
        val unreserved = (c in 'A'.code..'Z'.code) || (c in 'a'.code..'z'.code) ||
            (c in '0'.code..'9'.code) || c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
        if (unreserved) out.append(c.toChar())
        else out.append('%').append(hex[c ushr 4]).append(hex[c and 0x0f])
    }
    return out.toString()
}

fun onlineAudioUrl(album: String, title: String, ext: String = "mp3"): String =
    "$ONLINE_AUDIO_BASE/${encodePathSegment(album)}/${encodePathSegment("$title.$ext")}"

fun onlineAudioMirrors(url: String): List<String> {
    val prefix = "$ONLINE_AUDIO_BASE/"
    if (!url.startsWith(prefix)) return listOf(url)
    val suffix = url.removePrefix(prefix)
    return listOf(
        url,
        "https://cdn.jsdelivr.net/gh/nj-lizhi/song@master/audio/$suffix",
        "https://fastly.jsdelivr.net/gh/nj-lizhi/song@master/audio/$suffix",
        "https://raw.githubusercontent.com/nj-lizhi/song/main/audio/$suffix",
    )
}

data class LiveVideo(
    val id: String,
    val vol: String,
    val title: String,
    val year: String,
    val venue: String,
    val repo: String,
    val coverKey: String,
) {
    val url get() = "https://testingcf.jsdelivr.net/gh/nj-lizhi/$repo@main/video/roadmap.js"
}

val liveVideos = listOf(
    LiveVideo("kn-2009-wanj", "VOL.01", "2009 我爱南京跨年演唱会", "2009", "南京", "kn-2009-wanj", "我爱南京"),
    LiveVideo("kn-2014-io", "VOL.02", "2014 IO 跨年演唱会", "2014", "南京", "kn-2014-io", "io"),
    LiveVideo("kn-2015-kj", "VOL.03", "2015 看见北京站直播实录", "2015", "北京", "kn-2015-kj", "看见"),
    LiveVideo("kn-2018-xxgm", "VOL.04", "2018 洗心革面跨年演唱会", "2018", "欧拉艺术空间", "kn-2018-xxgm", "洗心革面"),
)

fun liveVideoMirrors(url: String): List<String> {
    val prefix = "https://testingcf.jsdelivr.net/gh/nj-lizhi/"
    if (!url.startsWith(prefix)) return listOf(url)
    val rest = url.removePrefix(prefix)
    return listOf(
        url,
        "https://cdn.jsdelivr.net/gh/nj-lizhi/$rest",
        "https://fastly.jsdelivr.net/gh/nj-lizhi/$rest",
        "https://raw.githubusercontent.com/nj-lizhi/${rest.replace("@main/", "/main/")}",
    )
}

data class Track(val title: String, val album: String, val artist: String = "李志",
                 val uri: String = "", val length: Long = 0, val grant: String = "") {
    val key get() = "$album\u001f$title"
    val playable get() = uri.isNotEmpty()
    val isOnline get() = uri.startsWith("https://") || uri.startsWith("http://")
    val isLocal get() = uri.startsWith("content://")
}

data class Album(val title: String, val year: String, val kind: String, val tracks: List<Track>) {
    val available get() = tracks.count { it.playable }
    val localCount get() = tracks.count { it.isLocal }
}

fun parseCatalog(lines: List<String>) = lines.filter { it.isNotBlank() }.map {
    val f = it.split('\t')
    val album = f[0]
    Album(album, f[1], f[2], f.drop(3).map { entry ->
        val split = entry.lastIndexOf('|')
        val title = if (split > 0) entry.substring(0, split) else entry
        val ext = if (split > 0) entry.substring(split + 1) else "mp3"
        Track(title, album, uri = onlineAudioUrl(album, title, ext))
    })
}

private fun clean(s: String) = s.lowercase().replace(separator, "")

fun matchSong(catalog: List<Album>, title: String, album: String?, directory: String?): Track? {
    val titles = listOf(title, title.replace(Regex("""^\d{1,3}[ .、_-]+"""), "")
        .replace(Regex("""^李志\s*[-·_]\s*"""), ""))
    val candidates = catalog.flatMap { it.tracks }
    val matches = titles.firstNotNullOfOrNull { name ->
        val target = clean(name)
        candidates.filter { clean(it.title) == target }.ifEmpty { null }
    } ?: return null
    val albumNames = listOfNotNull(album, directory).map { clean(it.removePrefix("专辑-")) }
    return matches.filter { clean(it.album) in albumNames }.singleOrNull()
        ?: matches.singleOrNull()?.takeIf { album.isNullOrBlank() }
}

enum class Mode(val label: String) { LOOP("列表循环"), ONE("单曲循环"), SHUFFLE("随机播放") }

fun nextIndex(size: Int, current: Int, step: Int, mode: Mode, auto: Boolean = false): Int {
    if (size <= 1) return 0
    if (auto && mode == Mode.ONE) return current
    if (mode == Mode.SHUFFLE) return (current + (1 until size).random()) % size
    return Math.floorMod(current + step, size)
}

fun versionIsNewer(candidate: String, current: String): Boolean {
    fun parts(name: String): List<Int> {
        require(Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""").matches(name))
        return name.split('.').map { it.toInt() }
    }
    val previous = parts(current)
    parts(candidate).forEachIndexed { i, n -> if (n != previous[i]) return n > previous[i] }
    return false
}

fun formatTime(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

fun formatDuration(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    else "$m:${s.toString().padStart(2, '0')}"
}

fun parseChecksum(line: String, filename: String): String {
    val fields = line.trim().split(Regex("""\s+"""))
    require(fields.size == 2 && fields[1] == filename && fields[0].matches(Regex("[a-f0-9]{64}")))
    return fields[0]
}

private val numberPrefix = Regex("""^\s*\d{1,3}[ .、_\-]+""")
private val singerPrefix = Regex("""^\s*(李志|李誌|Li\s*Zhi)\s*[-·_—]+\s*""", RegexOption.IGNORE_CASE)
private val singerSuffix = Regex("""\s*[-·_—]+\s*(李志|李誌|Li\s*Zhi)\s*$""", RegexOption.IGNORE_CASE)
private val separator = Regex("""[\s\p{P}]+""")

private fun titleKey(name: String): String = clean(name.trim().replace(numberPrefix, "")
    .replace(singerPrefix, "").replace(singerSuffix, "").replace(numberPrefix, ""))

class DeviceMatcher(catalog: List<Album>) {
    private val byTitle = catalog.flatMap { it.tracks }.groupBy { titleKey(it.title) }
    private val albums = catalog.associateBy { clean(it.title) }
    private fun isArtist(s: String) = clean(s) in setOf("李志", "李誌", "lizhi")

    fun find(title: String, album: String, artist: String, filename: String, path: String): Track? {
        val known = artist.isNotBlank() && artist != "<unknown>" && artist != "未知艺术家"
        if (known && !isArtist(artist) && !artist.contains("李志")) return null
        val names = listOf(title, filename).filter { it.isNotBlank() }
        val matches = names.firstNotNullOfOrNull { byTitle[titleKey(it)] } ?: return null
        val directories = path.split('/').filter { it.isNotBlank() }.asReversed()
        val albumHints = listOf(album) + directories
        for (name in albumHints) {
            val identified = albums[clean(name.removePrefix("专辑-").replace(singerPrefix, ""))] ?: continue
            return matches.singleOrNull { it.album == identified.title }
        }
        val marked = known || directories.any(::isArtist) ||
            names.any { it.contains("李志") || it.contains(singerPrefix) || it.contains(singerSuffix) }
        if (!marked) return null
        // Ambiguous versions remain playable in the local tab without claiming an album.
        return matches.singleOrNull() ?: Track(matches.first().title, "未分类")
    }
}

val Track.fromDevice: Boolean get() = grant.isEmpty() && uri.startsWith("content://media/")

fun mergeMusic(saved: List<Track>, discovered: List<Track>): List<Track> {
    val manual = saved.filterNot { it.fromDevice }
    val manualKeys = manual.mapTo(hashSetOf()) { it.key }
    return (manual + discovered.filterNot { it.key in manualKeys }).distinctBy { it.uri }
}
