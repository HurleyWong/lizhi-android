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
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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

        fun ensureTrackAndPlay(): Boolean {
            if (lib.current.value != null) return false
            val fallbackAlbum = lib.catalog.firstOrNull { it.tracks.any { t -> t.playable } } ?: return false
            val ready = fallbackAlbum.tracks.filter { it.playable }
            val first = ready.firstOrNull() ?: return false
            lib.play(first, ready)
            return true
        }

        when (action) {
            ACTION_TOGGLE -> {
                if (!ensureTrackAndPlay()) lib.command("toggle")
            }
            ACTION_PREV -> {
                if (!ensureTrackAndPlay()) lib.command("prev")
            }
            ACTION_NEXT -> {
                if (!ensureTrackAndPlay()) lib.command("next")
            }
            ACTION_FAV -> {
                val track = lib.current.value ?: lib.catalog.firstOrNull()?.tracks?.firstOrNull()
                if (track != null) lib.toggleFavorite(track)
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE = "io.github.hurleywong.lizhi.WIDGET_TOGGLE"
        const val ACTION_PREV = "io.github.hurleywong.lizhi.WIDGET_PREV"
        const val ACTION_NEXT = "io.github.hurleywong.lizhi.WIDGET_NEXT"
        const val ACTION_FAV = "io.github.hurleywong.lizhi.WIDGET_FAV"
    }
}

/**
 * Serialized, race-free widget updater:
 * - Single conflated worker guarantees stale renders can NEVER overwrite newer playback states
 *   when multiple widgets of the same or different sizes are placed simultaneously.
 * - Uses high-resolution 300×300 bitmaps paired with native hardware 60/120fps ViewFlipper
 *   RotateAnimation so vinyl rotation is razor-sharp and silky smooth without Binder bloat.
 */
object VinylWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val appContextRef = AtomicReference<Context?>(null)
    private val trigger = Channel<Unit>(Channel.CONFLATED)
    private val spinChildToggle = AtomicInteger(0)

    init {
        scope.launch {
            for (signal in trigger) {
                val ctx = appContextRef.get() ?: continue
                runCatching { pushAllWidgetsSync(ctx) }
            }
        }
    }

    fun hasAnyWidgets(context: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(context)
        return VinylWidgetSize.entries.any { size ->
            mgr.getAppWidgetIds(ComponentName(context, size.providerClass)).isNotEmpty()
        }
    }

    fun updateAll(context: Context) {
        val appContext = context.applicationContext
        if (!hasAnyWidgets(appContext)) return
        appContextRef.set(appContext)
        trigger.trySend(Unit)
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
                    val appContext = context.applicationContext
                    appContextRef.set(appContext)
                    val mgr = AppWidgetManager.getInstance(appContext)
                    val snapshot = readSnapshot(appContext)
                    val assets = renderSharedAssets(snapshot)
                    val childIdx = spinChildToggle.incrementAndGet() and 1
                    for (id in ids) {
                        val views = buildRemoteViews(appContext, size, snapshot, assets, childIdx)
                        mgr.updateAppWidget(id, views)
                    }
                }
            } finally {
                onDone()
            }
        }
    }

    private fun pushAllWidgetsSync(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val targets = VinylWidgetSize.entries.mapNotNull { size ->
            val ids = mgr.getAppWidgetIds(ComponentName(context, size.providerClass))
            if (ids.isNotEmpty()) size to ids else null
        }
        if (targets.isEmpty()) return

        val snapshot = readSnapshot(context)
        val assets = renderSharedAssets(snapshot)
        val childIdx = spinChildToggle.incrementAndGet() and 1

        for ((size, ids) in targets) {
            for (id in ids) {
                val views = buildRemoteViews(context, size, snapshot, assets, childIdx)
                mgr.updateAppWidget(id, views)
            }
        }
    }

    fun requestPinWidget(context: Context, size: VinylWidgetSize): Boolean {
        val mgr = AppWidgetManager.getInstance(context)
        if (!mgr.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(context, size.providerClass)
        val preview = runCatching {
            val snap = readSnapshot(context).copy(playing = false)
            val assets = renderSharedAssets(snap)
            buildRemoteViews(context.applicationContext, size, snap, assets, 0)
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

    private data class SharedBitmaps(
        val disc: Bitmap,
        val overlay: Bitmap,
    )

    private val renderLock = Any()
    private var cachedDiscKey: Pair<String, VinylStyle>? = null
    private var cachedDiscBitmap: Bitmap? = null
    private var cachedOverlayKey: Pair<VinylStyle, Boolean>? = null
    private var cachedOverlayBitmap: Bitmap? = null

    private fun renderSharedAssets(s: WidgetSnapshot): SharedBitmaps = synchronized(renderLock) {
        // Reuse already-rendered bitmaps when album/style/playing haven't changed (e.g. Favorite or same-album skip)
        val discKey = s.album to s.style
        val disc = cachedDiscBitmap?.takeIf { !it.isRecycled && cachedDiscKey == discKey }
            ?: VinylWidgetRenderer.renderDisc(
                sizePx = 300,
                albumCover = s.cover,
                style = s.style,
            ).also {
                cachedDiscKey = discKey
                cachedDiscBitmap = it
            }

        val overlayKey = s.style to s.playing
        val overlay = cachedOverlayBitmap?.takeIf { !it.isRecycled && cachedOverlayKey == overlayKey }
            ?: VinylWidgetRenderer.renderTurntableOverlay(
                sizePx = 280,
                style = s.style,
                playing = s.playing,
            ).also {
                cachedOverlayKey = overlayKey
                cachedOverlayBitmap = it
            }
        SharedBitmaps(disc, overlay)
    }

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
        assets: SharedBitmaps,
        spinChildIndex: Int,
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

        // When playing: ViewFlipper hardware RotateAnimation spins the crisp 300×300 disc at 60/120fps.
        // Both children share the exact same Bitmap reference so RemoteViews deduplicates it once over Binder.
        if (s.playing) {
            views.setViewVisibility(R.id.vinyl_spinner, View.VISIBLE)
            views.setViewVisibility(R.id.vinyl_static, View.GONE)
            views.setImageViewResource(R.id.vinyl_static, 0)
            views.setImageViewBitmap(R.id.vinyl_spin_a, assets.disc)
            views.setImageViewBitmap(R.id.vinyl_spin_b, assets.disc)
            // Trigger inAnimation (@anim/widget_vinyl_spin) immediately on apply
            views.setDisplayedChild(R.id.vinyl_spinner, spinChildIndex)
        } else {
            views.setViewVisibility(R.id.vinyl_spinner, View.GONE)
            views.setViewVisibility(R.id.vinyl_static, View.VISIBLE)
            views.setImageViewResource(R.id.vinyl_spin_a, 0)
            views.setImageViewResource(R.id.vinyl_spin_b, 0)
            views.setImageViewBitmap(R.id.vinyl_static, assets.disc)
        }
        views.setImageViewBitmap(R.id.vinyl_overlay, assets.overlay)

        return views
    }
}

/**
 * High-resolution Android Canvas renderer for MD Vinyl Home Screen Widgets.
 * Disc is centered strictly at (50%, 50%) so hardware RotateAnimation(pivotX=50%, pivotY=50%)
 * rotates with zero off-axis wobble inside any square or rectangular widget container.
 */
object VinylWidgetRenderer {
    fun renderDisc(
        sizePx: Int,
        albumCover: Bitmap?,
        style: VinylStyle,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = sizePx.toFloat()
        val cx = w * 0.50f
        val cy = w * 0.50f
        val r = w * 0.395f

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Soft platter drop shadow
        p.shader = RadialGradient(
            cx, cy, r * 1.13f,
            intArrayOf(Color.argb(195, 0, 0, 0), Color.argb(90, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.80f, 0.94f, 1.0f),
            Shader.TileMode.CLAMP,
        )
        c.drawCircle(cx, cy, r * 1.13f, p)

        // LP vinyl disc body
        p.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(style.discInner.toArgb(), style.discInner.toArgb(), style.discOuter.toArgb(), Color.BLACK),
            floatArrayOf(0.0f, 0.42f, 0.84f, 1.0f),
            Shader.TileMode.CLAMP,
        )
        c.drawCircle(cx, cy, r, p)
        p.shader = null

        // 36 crisp concentric LP micro-grooves with LP track-gap bands
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
        }
        val baseTint = style.grooveTint.toArgb()
        val tr = Color.red(baseTint)
        val tg = Color.green(baseTint)
        val tb = Color.blue(baseTint)
        val innerG = r * 0.435f
        val outerG = r * 0.965f
        val count = 36
        for (i in 0..count) {
            val gr = innerG + (outerG - innerG) * (i / count.toFloat())
            val gap = i == 10 || i == 22 || i == 31
            groovePaint.strokeWidth = if (gap) (w * 0.0065f).coerceAtLeast(1.4f) else (w * 0.0032f).coerceAtLeast(0.9f)
            groovePaint.color = Color.argb(if (gap) 10 else if (i % 3 == 0) 32 else 18, tr, tg, tb)
            c.drawCircle(cx, cy, gr, groovePaint)
        }

        // Run-out dead-wax band outside paper label
        groovePaint.color = Color.argb(120, 0, 0, 0)
        groovePaint.strokeWidth = r * 0.04f
        c.drawCircle(cx, cy, r * 0.415f, groovePaint)

        // High-resolution circular center album artwork label
        val labelR = r * 0.39f
        val labelRect = RectF(cx - labelR, cy - labelR, cx + labelR, cy + labelR)
        c.save()
        val clipPath = Path().apply { addCircle(cx, cy, labelR, Path.Direction.CW) }
        c.clipPath(clipPath)
        if (albumCover != null) {
            c.drawBitmap(
                albumCover,
                null,
                labelRect,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG),
            )
        } else {
            val fb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(44, 62, 80) }
            c.drawCircle(cx, cy, labelR, fb)
        }
        c.restore()

        // Crisp paper-label outer border + subtle inner press ring
        groovePaint.color = Color.argb(220, 255, 255, 255)
        groovePaint.strokeWidth = (w * 0.006f).coerceAtLeast(1.4f)
        c.drawCircle(cx, cy, labelR, groovePaint)

        groovePaint.color = Color.argb(65, 0, 0, 0)
        groovePaint.strokeWidth = (w * 0.0035f).coerceAtLeast(1f)
        c.drawCircle(cx, cy, labelR * 0.46f, groovePaint)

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
        val cx = w * 0.50f
        val cy = h * 0.50f
        val r = w * 0.395f

        val armLight = style.armLight.toArgb()
        val armDark = style.armDark.toArgb()

        // 1. Machined aluminum platter outer rim + 48 strobe calibration dots
        val rimR = r * 1.05f
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = w * 0.015f
            shader = SweepGradient(
                cx, cy,
                intArrayOf(armDark, armLight, armDark, armLight, armDark),
                floatArrayOf(0f, 0.22f, 0.52f, 0.76f, 1f),
            )
            alpha = 175
        }
        c.drawCircle(cx, cy, rimR, rimPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = armLight }
        val dotCount = 48
        for (i in 0 until dotCount) {
            val theta = (i * 2.0 * PI / dotCount).toFloat()
            dotPaint.alpha = if (i % 2 == 0) 140 else 70
            c.drawCircle(cx + cos(theta) * rimR, cy + sin(theta) * rimR, w * 0.0038f, dotPaint)
        }

        // 2. Stationary dual opposing anisotropic specular bowtie light reflection across grooves
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = r * 0.54f
            shader = SweepGradient(
                cx, cy,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb(52, 255, 255, 255),
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    Color.argb(44, 255, 255, 255),
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0.0f, 0.12f, 0.23f, 0.50f, 0.62f, 0.73f, 1.0f),
            )
        }
        c.drawCircle(cx, cy, r * 0.695f, sheenPaint)

        // 3. Brushed-steel center spindle pin
        val spindlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(195, 0, 0, 0) }
        c.drawCircle(cx, cy, r * 0.068f, spindlePaint)
        spindlePaint.shader = RadialGradient(
            cx - r * 0.015f, cy - r * 0.015f, r * 0.052f,
            intArrayOf(Color.rgb(246, 250, 254), Color.rgb(172, 184, 196), Color.rgb(66, 74, 84)),
            null,
            Shader.TileMode.CLAMP,
        )
        c.drawCircle(cx, cy, r * 0.045f, spindlePaint)

        // 4. Bottom-left glowing power strobe LED
        val ledX = w * 0.105f
        val ledY = h * 0.895f
        val ledColor = style.ledActive.toArgb()
        if (playing) {
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    ledX, ledY, w * 0.045f,
                    intArrayOf(Color.argb(190, Color.red(ledColor), Color.green(ledColor), Color.blue(ledColor)), Color.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            c.drawCircle(ledX, ledY, w * 0.045f, glow)
        }
        val ledDot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (playing) ledColor else Color.rgb(58, 68, 80)
        }
        c.drawCircle(ledX, ledY, w * 0.013f, ledDot)

        // 5. Articulated metallic S-shaped tonearm anchored at top-right corner
        val px = w * 0.875f
        val py = h * 0.155f

        // Tonearm rest cradle post
        val restPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(42, 50, 60) }
        c.drawCircle(w * 0.915f, h * 0.44f, w * 0.022f, restPaint)

        // Gimbal turret base
        val turretShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 0, 0) }
        c.drawCircle(px + w * 0.010f, py + h * 0.016f, w * 0.082f, turretShadow)
        val turretPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                px, py, w * 0.078f,
                intArrayOf(Color.rgb(62, 72, 84), Color.rgb(28, 35, 44), Color.rgb(14, 18, 24)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(px, py, w * 0.078f, turretPaint)
        val turretRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = w * 0.008f
            color = armLight
            alpha = 185
        }
        c.drawCircle(px, py, w * 0.056f, turretRing)

        // Rotating S-shaped arm tube + counterweight + matte-black headshell + red stylus tip
        val armAngle = if (playing) 17f else -15f
        c.save()
        c.rotate(armAngle, px, py)

        val armPath = Path().apply {
            moveTo(px, py + w * 0.018f)
            cubicTo(
                px + w * 0.018f, py + h * 0.22f,
                px - w * 0.014f, py + h * 0.34f,
                px - w * 0.092f, py + h * 0.435f,
            )
        }

        // Drop shadow
        val shadowPath = Path().apply { addPath(armPath, w * 0.016f, h * 0.020f) }
        val armShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = w * 0.024f
            color = Color.argb(125, 0, 0, 0)
        }
        c.drawPath(shadowPath, armShadowPaint)

        // Rear counterweight barrel
        val cwW = w * 0.042f
        val cwH = h * 0.068f
        val cwRect = RectF(px - cwW / 2f, py - cwH - w * 0.016f, px + cwW / 2f, py - w * 0.016f)
        val metalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cwRect.left, 0f, cwRect.right, 0f,
                intArrayOf(armDark, armLight, armDark),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawRoundRect(cwRect, w * 0.010f, w * 0.010f, metalPaint)

        // Main S-shaped arm tube
        val tubePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = w * 0.018f
            shader = LinearGradient(
                px - w * 0.04f, py, px + w * 0.04f, py + h * 0.43f,
                intArrayOf(armLight, armDark, armLight),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawPath(armPath, tubePaint)

        // Angled matte-black headshell + silver finger-lift + red stylus tip
        val hx = px - w * 0.108f
        val hy = py + h * 0.460f
        c.save()
        c.rotate(26f, hx, hy)
        val hw = w * 0.042f
        val hh = h * 0.090f
        val headRect = RectF(hx - hw / 2f, hy - hh / 2f, hx + hw / 2f, hy + hh / 2f)
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(34, 41, 50) }
        c.drawRoundRect(headRect, w * 0.012f, w * 0.012f, headPaint)
        val liftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = armLight
            strokeWidth = w * 0.008f
            strokeCap = Paint.Cap.ROUND
        }
        c.drawLine(hx + hw * 0.4f, hy + hh * 0.1f, hx + hw * 0.92f, hy + hh * 0.24f, liftPaint)
        val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(233, 86, 107) }
        c.drawRoundRect(
            RectF(hx - hw * 0.24f, hy + hh * 0.34f, hx + hw * 0.24f, hy + hh * 0.52f),
            w * 0.006f, w * 0.006f, tipPaint,
        )
        c.restore()

        // Center pivot bearing cap
        val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                px - w * 0.01f, py - w * 0.01f, w * 0.038f,
                intArrayOf(armLight, armDark, Color.rgb(38, 46, 56)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(px, py, w * 0.034f, capPaint)
        c.restore()

        return bmp
    }
}
