package io.github.hurleywong.lizhi

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val spinnerFrameIds = intArrayOf(
    R.id.vinyl_f0, R.id.vinyl_f1, R.id.vinyl_f2, R.id.vinyl_f3,
    R.id.vinyl_f4, R.id.vinyl_f5, R.id.vinyl_f6, R.id.vinyl_f7,
    R.id.vinyl_f8, R.id.vinyl_f9, R.id.vinyl_f10, R.id.vinyl_f11,
)

enum class VinylWidgetSize(
    val layoutRes: Int,
    val providerClass: Class<out AppWidgetProvider>,
    val label: String,
) {
    SMALL(R.layout.widget_vinyl_small, VinylSmallWidgetProvider::class.java, "2×2 迷你黑胶"),
    MEDIUM(R.layout.widget_vinyl_medium, VinylMediumWidgetProvider::class.java, "4×2 经典唱机"),
    LARGE(R.layout.widget_vinyl_large, VinylLargeWidgetProvider::class.java, "4×4 复古唱盘"),
}

abstract class BaseVinylWidgetProvider(private val size: VinylWidgetSize) : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        VinylWidgetUpdater.updateSizeAsync(context.applicationContext, size, appWidgetIds) {
            pending.finish()
        }
    }
}

class VinylSmallWidgetProvider : BaseVinylWidgetProvider(VinylWidgetSize.SMALL)
class VinylMediumWidgetProvider : BaseVinylWidgetProvider(VinylWidgetSize.MEDIUM)
class VinylLargeWidgetProvider : BaseVinylWidgetProvider(VinylWidgetSize.LARGE)

class VinylWidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? LizhiApp ?: return
        val lib = app.library

        fun ensureTrack(): Track? {
            lib.current.value?.let { return it }
            val fallbackAlbum = lib.catalog.firstOrNull { it.tracks.any { t -> t.playable } } ?: return null
            val ready = fallbackAlbum.tracks.filter { it.playable }
            val first = ready.firstOrNull() ?: return null
            lib.play(first, ready)
            return first
        }

        when (action) {
            ACTION_TOGGLE -> {
                if (lib.current.value == null) ensureTrack()
                else lib.command("toggle")
            }
            ACTION_PREV -> {
                if (lib.current.value == null) ensureTrack()
                else lib.command("prev")
            }
            ACTION_NEXT -> {
                if (lib.current.value == null) ensureTrack()
                else lib.command("next")
            }
            ACTION_FAV -> {
                val track = lib.current.value ?: lib.catalog.firstOrNull()?.tracks?.firstOrNull()
                if (track != null) lib.toggleFavorite(track)
            }
        }
        VinylWidgetUpdater.updateAll(app)
    }

    companion object {
        const val ACTION_TOGGLE = "io.github.hurleywong.lizhi.WIDGET_TOGGLE"
        const val ACTION_PREV = "io.github.hurleywong.lizhi.WIDGET_PREV"
        const val ACTION_NEXT = "io.github.hurleywong.lizhi.WIDGET_NEXT"
        const val ACTION_FAV = "io.github.hurleywong.lizhi.WIDGET_FAV"
    }
}

object VinylWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var updateJob: Job? = null

    fun hasAnyWidgets(context: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(context)
        return VinylWidgetSize.entries.any { size ->
            mgr.getAppWidgetIds(ComponentName(context, size.providerClass)).isNotEmpty()
        }
    }

    fun updateAll(context: Context) {
        val appContext = context.applicationContext
        if (!hasAnyWidgets(appContext)) return
        updateJob?.cancel()
        updateJob = scope.launch {
            val mgr = AppWidgetManager.getInstance(appContext)
            val snapshot = readSnapshot(appContext)
            VinylWidgetSize.entries.forEach { size ->
                val ids = mgr.getAppWidgetIds(ComponentName(appContext, size.providerClass))
                if (ids.isNotEmpty()) {
                    val views = buildRemoteViews(appContext, size, snapshot)
                    mgr.updateAppWidget(ids, views)
                }
            }
        }
    }

    fun updateSizeAsync(
        context: Context,
        size: VinylWidgetSize,
        ids: IntArray,
        onDone: () -> Unit,
    ) {
        scope.launch {
            try {
                if (ids.isNotEmpty()) {
                    val mgr = AppWidgetManager.getInstance(context)
                    val snapshot = readSnapshot(context)
                    val views = buildRemoteViews(context, size, snapshot)
                    mgr.updateAppWidget(ids, views)
                }
            } finally {
                onDone()
            }
        }
    }

    fun requestPinWidget(context: Context, size: VinylWidgetSize): Boolean {
        val mgr = AppWidgetManager.getInstance(context)
        if (!mgr.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(context, size.providerClass)
        val preview = runCatching {
            val snap = readSnapshot(context).copy(playing = false)
            buildRemoteViews(context.applicationContext, size, snap)
        }.getOrNull()
        val extras = preview?.let {
            Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, it) }
        }
        return runCatching { mgr.requestPinAppWidget(provider, extras, null) }.getOrDefault(false)
    }

    private data class WidgetSnapshot(
        val title: String,
        val artist: String,
        val album: String,
        val playing: Boolean,
        val buffering: Boolean,
        val favorite: Boolean,
        val style: VinylStyle,
        val cover: Bitmap?,
    )

    private fun readSnapshot(context: Context): WidgetSnapshot {
        val app = context.applicationContext as? LizhiApp
        val lib = app?.library
        val track = lib?.current?.value ?: lib?.catalog?.firstOrNull()?.tracks?.firstOrNull()
        val album = track?.album ?: "我爱南京"
        val title = track?.title ?: "李志 · 黑胶唱机"
        val artist = track?.artist ?: "李志"
        val playing = lib?.playing?.value == true
        val buffering = lib?.buffering?.value == true
        val favorite = track != null && track.key in lib?.favorites?.value.orEmpty()
        val style = lib?.vinylStyle?.value ?: VinylStyle.CLASSIC
        val cover = runCatching { Artwork.bitmap(context, album) }.getOrNull()
        return WidgetSnapshot(title, artist, album, playing, buffering, favorite, style, cover)
    }

    private fun actionPending(context: Context, action: String, code: Int): PendingIntent {
        val intent = Intent(context, VinylWidgetActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openPlayerPending(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildRemoteViews(
        context: Context,
        size: VinylWidgetSize,
        s: WidgetSnapshot,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, size.layoutRes)
        val active = s.playing || s.buffering

        views.setTextViewText(R.id.widget_title, s.title)
        views.setImageViewResource(
            R.id.widget_btn_play,
            if (active) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
        )

        if (size != VinylWidgetSize.SMALL) {
            views.setTextViewText(R.id.widget_subtitle, "${s.artist} · ${s.album}")
            val statusText = when {
                s.playing -> "● 33⅓ RPM · ${s.style.label}"
                s.buffering -> "◌ 缓冲中 · ${s.style.label}"
                else -> "33⅓ RPM · ${s.style.label}"
            }
            views.setTextViewText(R.id.widget_status, statusText)
            views.setImageViewResource(
                R.id.widget_btn_fav,
                if (s.favorite) R.drawable.ic_widget_heart_filled else R.drawable.ic_widget_heart,
            )
            views.setOnClickPendingIntent(R.id.widget_btn_prev, actionPending(context, VinylWidgetActionReceiver.ACTION_PREV, 11))
            views.setOnClickPendingIntent(R.id.widget_btn_next, actionPending(context, VinylWidgetActionReceiver.ACTION_NEXT, 13))
            views.setOnClickPendingIntent(R.id.widget_btn_fav, actionPending(context, VinylWidgetActionReceiver.ACTION_FAV, 14))
        }

        views.setOnClickPendingIntent(R.id.widget_btn_play, actionPending(context, VinylWidgetActionReceiver.ACTION_TOGGLE, 12))
        views.setOnClickPendingIntent(R.id.widget_info_bar, openPlayerPending(context))
        views.setOnClickPendingIntent(
            R.id.widget_deck_container,
            if (size == VinylWidgetSize.SMALL) actionPending(context, VinylWidgetActionReceiver.ACTION_TOGGLE, 15)
            else openPlayerPending(context),
        )

        // Render MD Vinyl turntable disc & tonearm bitmaps with transparent background within Binder budget (<660 KB)
        if (s.playing) {
            val framePx = when (size) {
                VinylWidgetSize.LARGE -> 104
                else -> 96
            }
            views.setViewVisibility(R.id.vinyl_spinner, View.VISIBLE)
            views.setViewVisibility(R.id.vinyl_static, View.GONE)
            views.setImageViewResource(R.id.vinyl_static, 0)
            for (i in spinnerFrameIds.indices) {
                val deg = i * (360f / spinnerFrameIds.size)
                val frame = VinylWidgetRenderer.renderDiscFrame(
                    sizePx = framePx,
                    albumCover = s.cover,
                    style = s.style,
                    angleDeg = deg,
                    opaqueWell = false,
                )
                views.setImageViewBitmap(spinnerFrameIds[i], frame)
            }
            val overlayPx = if (size == VinylWidgetSize.LARGE) 184 else 168
            views.setImageViewBitmap(
                R.id.vinyl_overlay,
                VinylWidgetRenderer.renderTurntableOverlay(overlayPx, s.style, playing = true),
            )
        } else {
            views.setViewVisibility(R.id.vinyl_spinner, View.GONE)
            views.setViewVisibility(R.id.vinyl_static, View.VISIBLE)
            for (id in spinnerFrameIds) {
                views.setImageViewResource(id, 0)
            }
            val staticPx = if (size == VinylWidgetSize.LARGE) 268 else 220
            views.setImageViewBitmap(
                R.id.vinyl_static,
                VinylWidgetRenderer.renderDiscFrame(
                    sizePx = staticPx,
                    albumCover = s.cover,
                    style = s.style,
                    angleDeg = 0f,
                    opaqueWell = false,
                ),
            )
            views.setImageViewBitmap(
                R.id.vinyl_overlay,
                VinylWidgetRenderer.renderTurntableOverlay(staticPx, s.style, playing = false),
            )
        }

        return views
    }
}

/**
 * Pure Android Canvas renderer matching [MdVinylTurntable] visuals for Home Screen AppWidgets:
 * - Rotating vinyl LP disc with concentric micro-grooves + circular album cover label
 * - Stationary specular bowtie reflections, brushed-steel spindle, strobe-dot rim & S-tonearm
 */
object VinylWidgetRenderer {
    fun renderDiscFrame(
        sizePx: Int,
        albumCover: Bitmap?,
        style: VinylStyle,
        angleDeg: Float,
        opaqueWell: Boolean,
    ): Bitmap {
        val config = if (opaqueWell) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val bmp = Bitmap.createBitmap(sizePx, sizePx, config)
        val c = Canvas(bmp)
        val w = sizePx.toFloat()
        val h = sizePx.toFloat()
        if (opaqueWell) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, w, h,
                    Color.rgb(26, 35, 47),
                    Color.rgb(17, 24, 34),
                    Shader.TileMode.CLAMP,
                )
            }
            c.drawRect(0f, 0f, w, h, bgPaint)
        }

        val cx = w * 0.445f
        val cy = h * 0.535f
        val r = w * 0.415f

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Soft drop shadow around platter
        p.shader = RadialGradient(
            cx, cy, r * 1.12f,
            intArrayOf(Color.argb(190, 0, 0, 0), Color.argb(90, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.80f, 0.94f, 1.0f),
            Shader.TileMode.CLAMP,
        )
        c.drawCircle(cx, cy, r * 1.12f, p)

        c.save()
        c.rotate(angleDeg, cx, cy)

        // LP vinyl body
        p.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(style.discInner.toArgb(), style.discInner.toArgb(), style.discOuter.toArgb(), Color.BLACK),
            floatArrayOf(0.0f, 0.42f, 0.84f, 1.0f),
            Shader.TileMode.CLAMP,
        )
        c.drawCircle(cx, cy, r, p)
        p.shader = null

        // Concentric LP micro-grooves
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
        }
        val baseTint = style.grooveTint.toArgb()
        val tr = Color.red(baseTint)
        val tg = Color.green(baseTint)
        val tb = Color.blue(baseTint)
        val innerG = r * 0.44f
        val outerG = r * 0.96f
        val count = 26
        for (i in 0..count) {
            val gr = innerG + (outerG - innerG) * (i / count.toFloat())
            val gap = i == 8 || i == 17
            groovePaint.strokeWidth = if (gap) w * 0.009f else (w * 0.0045f).coerceAtLeast(1f)
            groovePaint.color = Color.argb(if (gap) 12 else if (i % 2 == 0) 30 else 18, tr, tg, tb)
            c.drawCircle(cx, cy, gr, groovePaint)
        }

        // Circular center album artwork label
        val labelR = r * 0.39f
        val labelRect = RectF(cx - labelR, cy - labelR, cx + labelR, cy + labelR)
        c.save()
        val clipPath = Path().apply { addCircle(cx, cy, labelR, Path.Direction.CW) }
        c.clipPath(clipPath)
        if (albumCover != null) {
            c.drawBitmap(albumCover, null, labelRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            val fb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(44, 62, 80) }
            c.drawCircle(cx, cy, labelR, fb)
        }
        c.restore()

        // White outer paper label ring
        groovePaint.color = Color.argb(210, 255, 255, 255)
        groovePaint.strokeWidth = (w * 0.008f).coerceAtLeast(1.2f)
        c.drawCircle(cx, cy, labelR, groovePaint)

        c.restore()
        return bmp
    }

    fun renderTurntableOverlay(
        sizePx: Int,
        style: VinylStyle,
        playing: Boolean,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = sizePx.toFloat()
        val h = sizePx.toFloat()
        val cx = w * 0.445f
        val cy = h * 0.535f
        val r = w * 0.415f

        val armLight = style.armLight.toArgb()
        val armDark = style.armDark.toArgb()

        // 1. Machined platter outer rim + strobe dots
        val rimR = r * 1.045f
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = w * 0.016f
            shader = SweepGradient(
                cx, cy,
                intArrayOf(armDark, armLight, armDark, armLight, armDark),
                floatArrayOf(0f, 0.22f, 0.52f, 0.76f, 1f),
            )
            alpha = 165
        }
        c.drawCircle(cx, cy, rimR, rimPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = armLight }
        val dotCount = 44
        for (i in 0 until dotCount) {
            val theta = (i * 2.0 * PI / dotCount).toFloat()
            dotPaint.alpha = if (i % 2 == 0) 130 else 65
            c.drawCircle(cx + cos(theta) * rimR, cy + sin(theta) * rimR, w * 0.0042f, dotPaint)
        }

        // 2. Stationary anisotropic bowtie specular reflection across groove annulus
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = r * 0.55f
            shader = SweepGradient(
                cx, cy,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb(48, 255, 255, 255),
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    Color.argb(42, 255, 255, 255),
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0.0f, 0.12f, 0.23f, 0.50f, 0.62f, 0.73f, 1.0f),
            )
        }
        c.drawCircle(cx, cy, r * 0.695f, sheenPaint)

        // 3. Brushed-steel center spindle pin
        val spindlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 0, 0, 0) }
        c.drawCircle(cx, cy, r * 0.072f, spindlePaint)
        spindlePaint.shader = RadialGradient(
            cx - r * 0.015f, cy - r * 0.015f, r * 0.055f,
            intArrayOf(Color.rgb(245, 249, 253), Color.rgb(168, 180, 192), Color.rgb(66, 74, 84)),
            null,
            Shader.TileMode.CLAMP,
        )
        c.drawCircle(cx, cy, r * 0.048f, spindlePaint)

        // 4. Bottom-left power strobe LED
        val ledX = w * 0.085f
        val ledY = h * 0.90f
        val ledColor = style.ledActive.toArgb()
        if (playing) {
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    ledX, ledY, w * 0.045f,
                    intArrayOf(Color.argb(180, Color.red(ledColor), Color.green(ledColor), Color.blue(ledColor)), Color.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            c.drawCircle(ledX, ledY, w * 0.045f, glow)
        }
        val ledDot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (playing) ledColor else Color.rgb(58, 68, 80)
        }
        c.drawCircle(ledX, ledY, w * 0.014f, ledDot)

        // 5. Articulated metallic S-shaped tonearm at top-right
        val px = w * 0.855f
        val py = h * 0.175f

        // Tonearm rest cradle
        val restPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(42, 50, 60) }
        c.drawCircle(w * 0.892f, h * 0.45f, w * 0.025f, restPaint)

        // Gimbal turret base
        val turretShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 0, 0) }
        c.drawCircle(px + w * 0.012f, py + h * 0.018f, w * 0.095f, turretShadow)
        val turretPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                px, py, w * 0.09f,
                intArrayOf(Color.rgb(62, 72, 84), Color.rgb(28, 35, 44), Color.rgb(14, 18, 24)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(px, py, w * 0.09f, turretPaint)
        val turretRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = w * 0.009f
            color = armLight
            alpha = 185
        }
        c.drawCircle(px, py, w * 0.066f, turretRing)

        // Rotating S-shaped arm tube + counterweight + black headshell + stylus tip
        val armAngle = if (playing) 14f else -19f
        c.save()
        c.rotate(armAngle, px, py)

        val armPath = Path().apply {
            moveTo(px, py + w * 0.02f)
            cubicTo(
                px + w * 0.022f, py + h * 0.24f,
                px - w * 0.012f, py + h * 0.36f,
                px - w * 0.096f, py + h * 0.455f,
            )
        }

        // Drop shadow
        val shadowPath = Path().apply { addPath(armPath, w * 0.018f, h * 0.022f) }
        val armShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = w * 0.028f
            color = Color.argb(125, 0, 0, 0)
        }
        c.drawPath(shadowPath, armShadowPaint)

        // Rear counterweight barrel
        val cwW = w * 0.048f
        val cwH = h * 0.075f
        val cwRect = RectF(px - cwW / 2f, py - cwH - w * 0.02f, px + cwW / 2f, py - w * 0.02f)
        val metalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cwRect.left, 0f, cwRect.right, 0f,
                intArrayOf(armDark, armLight, armDark),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawRoundRect(cwRect, w * 0.012f, w * 0.012f, metalPaint)

        // Main S-shaped arm tube
        val tubePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = w * 0.021f
            shader = LinearGradient(
                px - w * 0.04f, py, px + w * 0.04f, py + h * 0.45f,
                intArrayOf(armLight, armDark, armLight),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawPath(armPath, tubePaint)

        // Angled matte-black headshell + red stylus tip
        val hx = px - w * 0.114f
        val hy = py + h * 0.48f
        c.save()
        c.rotate(26f, hx, hy)
        val hw = w * 0.048f
        val hh = h * 0.10f
        val headRect = RectF(hx - hw / 2f, hy - hh / 2f, hx + hw / 2f, hy + hh / 2f)
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(34, 41, 50) }
        c.drawRoundRect(headRect, w * 0.014f, w * 0.014f, headPaint)
        val liftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = armLight
            strokeWidth = w * 0.009f
            strokeCap = Paint.Cap.ROUND
        }
        c.drawLine(hx + hw * 0.4f, hy + hh * 0.1f, hx + hw * 0.96f, hy + hh * 0.25f, liftPaint)
        val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(233, 86, 107) }
        c.drawRoundRect(
            RectF(hx - hw * 0.24f, hy + hh * 0.34f, hx + hw * 0.24f, hy + hh * 0.52f),
            w * 0.006f, w * 0.006f, tipPaint,
        )
        c.restore()

        // Center pivot bearing cap
        val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                px - w * 0.01f, py - w * 0.01f, w * 0.044f,
                intArrayOf(armLight, armDark, Color.rgb(38, 46, 56)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(px, py, w * 0.039f, capPaint)
        c.restore()

        return bmp
    }
}
