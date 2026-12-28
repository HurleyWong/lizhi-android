package io.github.hurleywong.lizhi

data class Track(val title: String, val album: String, val artist: String = "李志",
                 val uri: String = "", val length: Long = 0, val grant: String = "") {
    val key get() = "$album\u001f$title"
    val playable get() = uri.isNotEmpty()
}

data class Album(val title: String, val year: String, val kind: String, val tracks: List<Track>) {
    val available get() = tracks.count { it.playable }
}

fun parseCatalog(lines: List<String>) = lines.filter { it.isNotBlank() }.map {
    val f = it.split('\t')
    Album(f[0], f[1], f[2], f.drop(3).map { title -> Track(title, f[0]) })
}

private fun clean(s: String) = s.lowercase().replace(Regex("""[\s\p{P}]+"""), "")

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

fun parseChecksum(line: String, filename: String): String {
    val fields = line.trim().split(Regex("""\s+"""))
    require(fields.size == 2 && fields[1] == filename && fields[0].matches(Regex("[a-f0-9]{64}")))
    return fields[0]
}
