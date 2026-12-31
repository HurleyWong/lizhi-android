package io.github.hurleywong.lizhi

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.graphics.scale
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.flac.FlacExtractor
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.ogg.OggExtractor
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.AdtsExtractor
import androidx.media3.extractor.wav.WavExtractor
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

@OptIn(UnstableApi::class)
class PlayerService : Service() {
    private val lib get() = (application as LizhiApp).library
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val media3Attributes = Media3AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
    private val manager by lazy { getSystemService(AudioManager::class.java) }
    private var focusHeld = false
    private var resumeOnGain = false
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    player.volume = 1f
                    if (resumeOnGain) resume()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player.volume = 0.25f
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (lib.playing.value) pause(true)
                AudioManager.AUDIOFOCUS_LOSS -> pause()
            }
        }.build()
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { pause() }
    }
    private lateinit var session: MediaSession
    private lateinit var player: ExoPlayer
    private lateinit var onlineFactory: ProgressiveMediaSource.Factory
    private lateinit var localFactory: ProgressiveMediaSource.Factory
    private var cover: Bitmap? = null
    private var coverAlbum: String? = null
    private var activeTrack: Track? = null
    private var mirrors: List<String> = emptyList()
    private var mirrorIndex = 0
    private var loadToken = 0
    private var ready = false
    private var timeout: Job? = null
    private var coverJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> if (player.playWhenReady) {
                    lib.buffering.value = true
                    lib.playing.value = false
                    publish()
                }
                Player.STATE_READY -> {
                    ready = true
                    val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    if (dur > 0L) {
                        lib.duration.value = dur
                        activeTrack?.let { lib.recordDuration(it.key, dur) }
                    }
                    lib.buffering.value = false
                    lib.playing.value = player.isPlaying
                    publish()
                    if (!player.playWhenReady) stopForeground(STOP_FOREGROUND_DETACH)
                }
                Player.STATE_ENDED -> skip(1, true)
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!ready) return
            lib.playing.value = isPlaying
            if (isPlaying) {
                lib.buffering.value = false
                timeout?.cancel()
            }
            publish()
            if (!isPlaying && !lib.buffering.value) stopForeground(STOP_FOREGROUND_DETACH)
        }

        override fun onPlayerError(error: PlaybackException) {
            val track = activeTrack ?: lib.current.value
            if (track != null && track.isOnline && mirrorIndex + 1 < mirrors.size) {
                mirrorIndex++
                ready = false
                lib.buffering.value = true
                lib.playing.value = false
                publish()
                prepareMirror(track)
            } else {
                failed(track)
            }
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("music", "音乐播放", NotificationManager.IMPORTANCE_LOW))
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(unplugged, filter)
        val extractors = ExtractorsFactory {
            arrayOf(
                Mp3Extractor(Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING),
                FlacExtractor(),
                Mp4Extractor(SubtitleParser.Factory.UNSUPPORTED, Mp4Extractor.FLAG_EMIT_RAW_SUBTITLE_DATA),
                FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED, FragmentedMp4Extractor.FLAG_EMIT_RAW_SUBTITLE_DATA),
                OggExtractor(),
                WavExtractor(),
                AdtsExtractor(AdtsExtractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING),
            )
        }
        onlineFactory = ProgressiveMediaSource.Factory(AudioCache.dataSourceFactory(applicationContext), extractors)
        localFactory = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(applicationContext), extractors)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(localFactory)
            .setAudioAttributes(media3Attributes, false)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(playerListener)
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
                if (!lib.playing.value && !lib.buffering.value) {
                    combine(lib.playing, lib.buffering) { p, b -> p || b }.first { it }
                }
                delay(500)
                if (ready && (lib.playing.value || lib.buffering.value)) {
                    lib.position.value = player.currentPosition.coerceAtLeast(0L)
                    lib.buffered.value = player.bufferedPosition.coerceAtLeast(0L)
                    val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    if (dur > 0L) {
                        lib.duration.value = dur
                        activeTrack?.let { lib.recordDuration(it.key, dur) }
                    }
                    if (lib.playing.value && ++ticks % 10 == 0) lib.savePosition()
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
            "pause" -> pause()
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
        val idx = list.indexOfFirst { it.uri == lib.current.value?.uri }.coerceAtLeast(0)
        val next = list[nextIndex(list.size, idx, step, lib.mode.value, auto)]
        lib.current.value = next
        lib.position.value = 0L
        lib.buffered.value = 0L
        lib.duration.value = next.length.takeIf { it > 0L } ?: lib.durations.value[next.key] ?: 0L
        lib.savePosition()
        load()
    }

    private fun failed(track: Track?) {
        lib.buffering.value = false
        lib.playing.value = false
        val msg = if (track?.isOnline == true) "在线播放失败，请检查网络或稍后重试"
            else "音频无法播放，请重新导入或检查文件格式"
        lib.message(msg)
        stopSelf()
    }

    private fun requestFocus(): Boolean {
        if (!focusHeld) {
            focusHeld = manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        return focusHeld
    }

    private fun load() {
        val track = lib.current.value ?: return
        val token = ++loadToken
        timeout?.cancel()
        coverJob?.cancel()
        activeTrack = track
        ready = false
        val needCover = coverAlbum != track.album || cover == null
        if (needCover) {
            cover = null
            coverAlbum = null
        }
        lib.buffering.value = true
        lib.playing.value = false
        lib.buffered.value = 0L
        publish()
        if (needCover) {
            coverJob = scope.launch {
                val art = withContext(Dispatchers.IO) {
                    Artwork.bitmap(applicationContext, track.album)?.scale(320, 320)
                }
                if (token == loadToken) {
                    cover = art
                    coverAlbum = track.album
                    publish()
                    if (!lib.playing.value && !lib.buffering.value) stopForeground(STOP_FOREGROUND_DETACH)
                }
            }
        }
        if (!requestFocus()) {
            pause()
            return
        }
        mirrors = if (track.isOnline) onlineAudioMirrors(track.uri) else listOf(track.uri)
        mirrorIndex = 0
        prepareMirror(track)
    }

    private fun prepareMirror(track: Track) {
        val url = mirrors[mirrorIndex]
        val source = if (track.isOnline) {
            val item = MediaItem.Builder().setUri(url).setCustomCacheKey(track.key).build()
            onlineFactory.createMediaSource(item)
        } else {
            localFactory.createMediaSource(MediaItem.fromUri(url))
        }
        val startPos = lib.position.value.coerceAtLeast(0L)
        player.stop()
        player.clearMediaItems()
        player.setMediaSource(source, startPos)
        player.volume = 1f
        player.playWhenReady = true
        player.prepare()
    }

    private fun resume() {
        resumeOnGain = false
        if (!ready || player.playbackState == Player.STATE_IDLE || activeTrack?.uri != lib.current.value?.uri) {
            load()
            return
        }
        timeout?.cancel()
        publish()
        if (!requestFocus()) {
            pause()
            return
        }
        player.volume = 1f
        player.playWhenReady = true
        if (player.playbackState == Player.STATE_BUFFERING) {
            lib.buffering.value = true
            lib.playing.value = false
        } else {
            lib.playing.value = true
            lib.buffering.value = false
        }
        publish()
    }

    private fun pause(transient: Boolean = false) {
        resumeOnGain = transient
        if (ready && lib.playing.value) {
            lib.position.value = player.currentPosition.coerceAtLeast(0L)
        }
        player.playWhenReady = false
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
        val maxDur = lib.duration.value.coerceAtLeast(0L)
        val clamped = if (maxDur > 0L) target.coerceIn(0L, maxDur) else target.coerceAtLeast(0L)
        lib.position.value = clamped
        if (ready) player.seekTo(clamped)
        lib.savePosition()
        if (ready) {
            publish()
            if (!lib.playing.value && !lib.buffering.value) stopForeground(STOP_FOREGROUND_DETACH)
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
        VinylWidgetUpdater.updateAll(applicationContext)
    }

    private fun abandon() {
        if (focusHeld) manager.abandonAudioFocusRequest(focus)
        focusHeld = false
    }

    override fun onDestroy() {
        loadToken++
        scope.cancel()
        lib.savePosition()
        lib.playing.value = false
        lib.buffering.value = false
        abandon()
        player.removeListener(playerListener)
        player.release()
        session.release()
        unregisterReceiver(unplugged)
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(9)
        VinylWidgetUpdater.updateAll(applicationContext)
        super.onDestroy()
    }
}
