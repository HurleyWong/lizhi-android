package io.github.hurleywong.lizhi

import android.app.*
import android.content.*
import android.graphics.Bitmap
import androidx.core.graphics.scale
import android.media.*
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.core.net.toUri
import android.os.*
import kotlinx.coroutines.*

class PlayerService : Service() {
    private val lib get() = (application as LizhiApp).library
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val manager by lazy { getSystemService(AudioManager::class.java) }
    private var focusHeld = false
    private var resumeOnGain = false
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    player?.setVolume(1f, 1f)
                    if (resumeOnGain) resume()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.25f, 0.25f)
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (lib.playing.value) pause(true)
                AudioManager.AUDIOFOCUS_LOSS -> pause()
            }
        }.build()
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { pause() }
    }
    private lateinit var session: MediaSession
    private var player: MediaPlayer? = null
    private var cover: Bitmap? = null
    private var ready = false
    private var timeout: Job? = null
    private var preparing: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("music", "音乐播放", NotificationManager.IMPORTANCE_LOW))
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(unplugged, filter)
        session = MediaSession(this, "Lizhi")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = resume()
            override fun onPause() = pause()
            override fun onSkipToNext() = skip(1)
            override fun onSkipToPrevious() = skip(-1)
            override fun onSeekTo(pos: Long) = seek(pos)
            override fun onStop() = stopSelf()
        })
        session.isActive = true
        scope.launch {
            var ticks = 0
            while (isActive) {
                delay(500)
                if (ready && lib.playing.value) {
                    player?.let { lib.position.value = it.currentPosition.toLong() }
                    if (++ticks % 10 == 0) lib.savePosition()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (lib.current.value == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            "load" -> load()
            "toggle" -> if (lib.playing.value || lib.buffering.value) pause() else resume()
            "next" -> skip(1)
            "prev" -> skip(-1)
            "seek" -> seek(intent.getLongExtra("seek", 0L))
            "stop" -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun skip(step: Int, auto: Boolean = false) {
        val list = lib.queue.value
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.uri == lib.current.value?.uri }
        lib.current.value = list[nextIndex(list.size, idx, step, lib.mode.value, auto)]
        lib.position.value = 0L
        lib.duration.value = lib.current.value?.length ?: 0L
        lib.savePosition()
        load()
    }

    private fun failed() {
        lib.message("音频无法播放，请重新导入或检查文件格式")
        stopSelf()
    }

    private fun load() {
        val track = lib.current.value ?: return
        timeout?.cancel()
        preparing?.cancel()
        player?.release()
        player = null
        ready = false
        cover = null
        lib.buffering.value = true
        lib.playing.value = false
        publish()
        preparing = scope.launch {
            // Providers may be remote. Open descriptors away from the main thread.
            var afd: android.content.res.AssetFileDescriptor? = null
            try {
                cover = withContext(Dispatchers.IO) {
                    afd = contentResolver.openAssetFileDescriptor(track.uri.toUri(), "r")
                    Artwork.bitmap(applicationContext, track.album)?.let {
                        it.scale(320, 320)
                    }
                }
                val mp = MediaPlayer()
                player = mp
                mp.setAudioAttributes(attributes)
                mp.setWakeMode(this@PlayerService, PowerManager.PARTIAL_WAKE_LOCK)
                mp.setOnErrorListener { p, _, _ -> if (p === player) failed(); true }
                mp.setOnCompletionListener { if (it === player) skip(1, true) }
                mp.setOnPreparedListener {
                    if (it !== player) return@setOnPreparedListener
                    ready = true
                    lib.duration.value = it.duration.toLong().coerceAtLeast(0)
                    if (lib.position.value > 0) seek(lib.position.value)
                    if (lib.buffering.value) resume()
                }
                mp.setDataSource(requireNotNull(afd))
                mp.prepareAsync()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed()
            } finally {
                afd?.close()
            }
        }
    }

    private fun resume() {
        resumeOnGain = false
        if (!ready) { load(); return }
        timeout?.cancel()
        publish()
        if (!focusHeld) {
            focusHeld = manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!focusHeld) { pause(); return }
        }
        player?.setVolume(1f, 1f)
        player?.start()
        lib.playing.value = true
        lib.buffering.value = false
        publish()
    }

    private fun pause(transient: Boolean = false) {
        resumeOnGain = transient
        if (ready && lib.playing.value) {
            player?.pause()
            lib.position.value = player?.currentPosition?.toLong() ?: lib.position.value
        }
        lib.playing.value = false
        lib.buffering.value = false
        lib.savePosition()
        if (!transient) abandon()
        publish()
        stopForeground(STOP_FOREGROUND_DETACH)
        timeout?.cancel()
        timeout = scope.launch { delay(300_000); stopSelf() }
    }

    private fun seek(target: Long) {
        lib.position.value = target.coerceIn(0L, lib.duration.value)
        if (ready) player?.seekTo(lib.position.value, MediaPlayer.SEEK_CLOSEST)
        lib.savePosition()
        if (ready) {
            publish()
            if (!lib.playing.value) stopForeground(STOP_FOREGROUND_DETACH)
        } else if (!lib.buffering.value) stopSelf()
    }

    private fun publish() {
        val t = lib.current.value ?: return
        val playing = lib.playing.value
        val active = playing || lib.buffering.value
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        session.setSessionActivity(open)
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, t.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, t.artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, t.album)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, lib.duration.value).build())
        val state = when {
            playing -> PlaybackState.STATE_PLAYING
            lib.buffering.value -> PlaybackState.STATE_BUFFERING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_NEXT)
            .setState(state, lib.position.value, if (playing) 1f else 0f).build())
        fun pending(action: String) = PendingIntent.getService(this, 0,
            Intent(this, PlayerService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        fun action(icon: Int, name: String, id: String) = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, icon), name, pending(id)).build()
        val info = Notification.Builder(this, "music")
            .setContentTitle(t.title).setContentText("${t.artist} · ${t.album}")
            .setLargeIcon(cover)
            .setSmallIcon(R.drawable.note).setContentIntent(open).setDeleteIntent(pending("stop"))
            .setOnlyAlertOnce(true).setOngoing(active).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken)
                .setShowActionsInCompactView(0, 1, 2))
            .addAction(action(android.R.drawable.ic_media_previous, "上一首", "prev"))
            .addAction(action(if (active) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (active) "暂停" else "播放", "toggle"))
            .addAction(action(android.R.drawable.ic_media_next, "下一首", "next")).build()
        startForeground(9, info)
    }

    private fun abandon() {
        if (focusHeld) manager.abandonAudioFocusRequest(focus)
        focusHeld = false
    }

    override fun onDestroy() {
        scope.cancel()
        lib.savePosition()
        lib.playing.value = false
        lib.buffering.value = false
        abandon()
        player?.release()
        player = null
        session.release()
        unregisterReceiver(unplugged)
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(9)
        super.onDestroy()
    }
}
