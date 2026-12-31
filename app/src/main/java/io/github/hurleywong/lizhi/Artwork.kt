package io.github.hurleywong.lizhi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.get
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.hazeBlur
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bundled album artwork loader & memory-optimized cache:
 * - Decodes opaque JPEG covers in RGB_565 (50% less decoded RAM vs ARGB_8888, ~500 KB per 500×500 cover)
 * - Parallel IO decoding without global lock serialization for rapid cold-start rendering
 * - 12 MB LruCache holds all 23 album & live covers simultaneously with zero eviction churn
 */
object Artwork {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val tintCache = ConcurrentHashMap<String, Color>()
    private val catalogLock = Any()
    @Volatile
    private var catalog: Map<String, String>? = null

    private fun index(context: Context): Map<String, String> =
        catalog ?: synchronized(catalogLock) {
            catalog ?: context.assets.open("covers.tsv").bufferedReader().useLines { lines ->
                lines.associate { line ->
                    val (name, hash) = line.split('\t')
                    name to hash
                }
            }.also { catalog = it }
        }

    private fun decodeRgb565(context: Context, assetPath: String): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()

    fun peek(album: String): Bitmap? {
        val key = catalog?.get(album) ?: when (album) {
            "洗心革面" -> "live/xxgm.jpg"
            else -> return null
        }
        return cache.get(key)
    }

    fun peekTint(album: String): Color? = tintCache[album]

    fun rememberTint(album: String, color: Color) {
        tintCache[album] = color
    }

    fun bitmap(context: Context, album: String): Bitmap? {
        val id = index(context)[album]
        if (id != null) {
            cache.get(id)?.let { return it }
            return decodeRgb565(context, "covers/$id.jpg")?.also { cache.put(id, it) }
        }
        val extra = when (album) {
            "洗心革面" -> "live/xxgm.jpg"
            else -> return null
        }
        cache.get(extra)?.let { return it }
        return decodeRgb565(context, extra)?.also { cache.put(extra, it) }
    }
}

@Composable
fun Cover(title: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val cached = Artwork.peek(title)
    val loaded by produceState<Pair<String, Bitmap?>?>(
        initialValue = cached?.let { title to it },
        title,
    ) {
        val hit = Artwork.peek(title)
        value = title to (hit ?: withContext(Dispatchers.IO) { Artwork.bitmap(context, title) })
    }
    val bitmap = cached ?: loaded?.takeIf { it.first == title }?.second
    if (bitmap != null) {
        val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
        Image(
            bitmap = imageBitmap,
            contentDescription = "《$title》封面",
            modifier = modifier,
            contentScale = ContentScale.Crop,
        )
    } else {
        Box(modifier.background(TgSurfaceHigh), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Album, null, Modifier.size(32.dp), tint = TgTextTertiary)
        }
    }
}

@Composable
fun BlurredArtworkBackdrop(title: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val cached = Artwork.peek(title)
    val loaded by produceState<Pair<String, Bitmap?>?>(
        initialValue = cached?.let { title to it },
        title,
    ) {
        val hit = Artwork.peek(title)
        value = title to (hit ?: withContext(Dispatchers.IO) { Artwork.bitmap(context, title) })
    }
    val tone = tintFor(title)
    val scrimBrush = remember(tone) {
        Brush.verticalGradient(
            0f to lerp(TgCanvas, tone, 0.28f).copy(alpha = 0.55f),
            0.45f to TgCanvas.copy(alpha = 0.72f),
            1f to TgCanvas.copy(alpha = 0.96f),
        )
    }
    Box(modifier.background(TgCanvas)) {
        val bitmap = cached ?: loaded?.takeIf { it.first == title }?.second
        if (bitmap != null) {
            val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .hazeBlur(input = HazeInput.Content, style = ArtworkBackdropBlurStyle),
                contentScale = ContentScale.Crop,
            )
        }
        Box(Modifier.fillMaxSize().background(scrimBrush))
    }
}

@Composable
fun tintFor(title: String): Color {
    val context = LocalContext.current.applicationContext
    val cached = Artwork.peekTint(title)
    val loaded by produceState<Pair<String, Color>?>(
        initialValue = cached?.let { title to it },
        title,
    ) {
        val hit = Artwork.peekTint(title)
        if (hit != null) {
            value = title to hit
            return@produceState
        }
        val computed = withContext(Dispatchers.IO) {
            val image = Artwork.bitmap(context, title) ?: return@withContext TgSurface
            var r = 0
            var g = 0
            var b = 0
            for (x in 0 until 10) for (y in 0 until 10) {
                val pixel = image[(2 * x + 1) * image.width / 20, (2 * y + 1) * image.height / 20]
                r += android.graphics.Color.red(pixel)
                g += android.graphics.Color.green(pixel)
                b += android.graphics.Color.blue(pixel)
            }
            Color(r / 100, g / 100, b / 100).also { Artwork.rememberTint(title, it) }
        }
        value = title to computed
    }
    return cached ?: loaded?.takeIf { it.first == title }?.second ?: TgSurface
}
