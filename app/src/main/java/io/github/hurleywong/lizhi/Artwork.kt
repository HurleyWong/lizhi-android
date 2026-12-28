package io.github.hurleywong.lizhi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.get
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val Paper = Color(0xfff7f1e7)
val Ember = Color(0xffff8255)
val Dusk = Color(0xffa6a39e)
val Night = Color(0xff111110)
val Panel = Color(0xff21211f)
val Mono = FontFamily.Monospace

/** Assets are keyed by their original PNG digest. Shared artwork is decoded once. */
object Artwork {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private var catalog: Map<String,String>? = null

    @Synchronized
    fun bitmap(context: Context, album: String): Bitmap? {
        val index = catalog ?: context.assets.open("covers.tsv").bufferedReader().useLines { lines ->
            lines.associate { line ->
                val (name, hash) = line.split('\t')
                name to hash
            }
        }.also { catalog = it }
        val id = index[album] ?: return null
        return cache.get(id) ?: context.assets.open("covers/$id.png").use {
            BitmapFactory.decodeStream(it)
        }?.also { cache.put(id, it) }
    }
}

@Composable
fun Cover(title: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val cover by produceState<Bitmap?>(null, title) {
        value = null
        value = withContext(Dispatchers.IO) { Artwork.bitmap(context, title) }
    }
    val bitmap = cover
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), "《$title》封面", modifier,
            contentScale = ContentScale.Fit)
    } else {
        Box(modifier.background(Panel),contentAlignment=Alignment.Center) {
            Icon(Icons.Rounded.Album,null,Modifier.size(32.dp),tint=Dusk)
        }
    }
}

@Composable
fun tintFor(title: String): Color {
    val context = LocalContext.current.applicationContext
    val tone by produceState(Panel, title) {
        value = withContext(Dispatchers.IO) {
            val image = Artwork.bitmap(context, title) ?: return@withContext Panel
            var r = 0
            var g = 0
            var b = 0
            for (x in 0 until 10) for (y in 0 until 10) {
                val pixel = image[(2*x+1)*image.width/20, (2*y+1)*image.height/20]
                r += android.graphics.Color.red(pixel)
                g += android.graphics.Color.green(pixel)
                b += android.graphics.Color.blue(pixel)
            }
            Color(r / 100, g / 100, b / 100)
        }
    }
    return tone
}
