package io.github.hurleywong.lizhi

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore

val audioPermission: String
    get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

fun Context.canReadMusic() = checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED

/** Query only Android's music collection. No filesystem walk or remote lookup. */
fun Context.findMusic(catalog: List<Album>): List<Track> {
    if (!canReadMusic()) return emptyList()
    val db = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val columns = mutableListOf(
        MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DURATION
    )
    if (Build.VERSION.SDK_INT >= 29) columns += MediaStore.Audio.Media.RELATIVE_PATH
    val matcher = DeviceMatcher(catalog)
    val found = mutableListOf<Track>()
    contentResolver.query(db, columns.toTypedArray(), "${MediaStore.Audio.Media.IS_MUSIC} != 0",
        null, "${MediaStore.Audio.Media._ID} DESC")?.use { cursor ->
        while (cursor.moveToNext()) {
            val title = cursor.getString(1).orEmpty()
            val album = cursor.getString(2).orEmpty()
            val artist = cursor.getString(3).orEmpty()
            val filename = cursor.getString(4).orEmpty().substringBeforeLast('.')
            val path = if (Build.VERSION.SDK_INT >= 29) cursor.getString(6).orEmpty() else ""
            val track = matcher.find(title, album, artist, filename, path) ?: continue
            found += track.copy(uri = ContentUris.withAppendedId(db, cursor.getLong(0)).toString(),
                length = cursor.getLong(5).coerceAtLeast(0))
        }
    } ?: error("MediaStore unavailable")
    return found.distinctBy { it.key }
}
