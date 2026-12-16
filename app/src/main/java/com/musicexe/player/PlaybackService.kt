package com.musicexe.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Base64
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.Equalizer
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle

class PlaybackService : Service() {
    companion object {
        const val ACTION_PLAY = "com.musicexe.PLAY"
        const val ACTION_TOGGLE = "com.musicexe.TOGGLE"
        const val ACTION_NEXT = "com.musicexe.NEXT"
        const val ACTION_PREVIOUS = "com.musicexe.PREVIOUS"
        const val ACTION_STOP = "com.musicexe.STOP"
        const val ACTION_EQ = "com.musicexe.EQ"
        const val ACTION_STATE = "com.musicexe.STATE"
        private const val CHANNEL = "music_playback"
        private const val NOTIFICATION_ID = 2006
    }

    private var player: MediaPlayer? = null
    private var session: MediaSession? = null
    private var equalizer: Equalizer? = null
    private var queue = arrayListOf<String>()
    private var titles = arrayListOf<String>()
    private var artists = arrayListOf<String>()
    private var albums = arrayListOf<String>()
    private var artworks = arrayListOf<String>()
    private var artwork = ""
    private var index = -1
    private var title = "MUSIC.exe"
    private var artist = "Твоя музыка"
    private var album = ""
    private var preset = "Ретро-поп"
    private var isPlaying = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSession(this, "MUSIC.exe").apply {
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resume()
                override fun onPause() = pause()
                override fun onSkipToNext() = next()
                override fun onSkipToPrevious() = previous()
                override fun onStop() = stopSelfPlayback()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                queue = intent.getStringArrayListExtra("queue") ?: arrayListOf()
                titles = intent.getStringArrayListExtra("titles") ?: arrayListOf()
                artists = intent.getStringArrayListExtra("artists") ?: arrayListOf()
                albums = intent.getStringArrayListExtra("albums") ?: arrayListOf()
                artworks = intent.getStringArrayListExtra("artworks") ?: arrayListOf()
                artwork = intent.getStringExtra("artwork") ?: ""
                index = intent.getIntExtra("index", 0)
                title = intent.getStringExtra("title") ?: "Unknown track"
                artist = intent.getStringExtra("artist") ?: "Unknown artist"
                album = intent.getStringExtra("album") ?: ""
                preset = intent.getStringExtra("preset") ?: preset
                playUri(intent.getStringExtra("uri") ?: return START_NOT_STICKY)
            }
            ACTION_TOGGLE -> if (isPlaying) pause() else resume()
            ACTION_NEXT -> next()
            ACTION_PREVIOUS -> previous()
            ACTION_STOP -> stopSelfPlayback()
            ACTION_EQ -> { preset = intent.getStringExtra("preset") ?: preset; applyEqualizer() }
        }
        return START_STICKY
    }

    private fun playUri(uri: String) {
        releasePlayer()
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setWakeMode(this@PlaybackService, PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(this@PlaybackService, Uri.parse(uri))
                setOnPreparedListener {
                    it.start(); isPlaying = true
                    equalizer = try { Equalizer(0, it.audioSessionId).also { eq -> eq.enabled = true } } catch (_: Exception) { null }
                    applyEqualizer(); updateSession(); startForeground(NOTIFICATION_ID, buildNotification()); broadcastState()
                }
                setOnCompletionListener { next() }
                setOnErrorListener { _, _, _ -> isPlaying = false; updateSession(); broadcastState(); true }
                prepareAsync()
            }
            isPlaying = false
            updateSession(); startForeground(NOTIFICATION_ID, buildNotification()); broadcastState()
        } catch (_: Exception) { stopSelfPlayback() }
    }

    private fun resume() { player?.let { try { it.start(); isPlaying = true; updateSession(); startForeground(NOTIFICATION_ID, buildNotification()); broadcastState() } catch (_: Exception) {} } }
    private fun pause() { player?.let { try { it.pause(); isPlaying = false; updateSession(); startForeground(NOTIFICATION_ID, buildNotification()); broadcastState() } catch (_: Exception) {} } }

    private fun next() {
        if (player != null && isPlaying) {
            val duration = player?.duration ?: 0
            val position = player?.currentPosition ?: 0
            if (duration > 0 && position < duration * 0.6f) sendBroadcast(Intent(ACTION_STATE).setPackage(packageName).putExtra("skip", true))
        }
        if (queue.isEmpty()) return
        index = (index + 1).mod(queue.size)
        title = titles.getOrElse(index) { "Трек ${index + 1}" }; artist = artists.getOrElse(index) { "MUSIC.exe" }; album = albums.getOrElse(index) { "" }; artwork = artworks.getOrElse(index) { "" }
        playUri(queue[index])
    }

    private fun previous() {
        if ((player?.currentPosition ?: 0) > 3000) { player?.seekTo(0); return }
        if (queue.isEmpty()) return
        index = if (index <= 0) queue.lastIndex else index - 1
        title = titles.getOrElse(index) { "Трек ${index + 1}" }; artist = artists.getOrElse(index) { "MUSIC.exe" }; album = albums.getOrElse(index) { "" }; artwork = artworks.getOrElse(index) { "" }
        playUri(queue[index])
    }

    private fun stopSelfPlayback() {
        isPlaying = false; releasePlayer(); session?.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        broadcastState(); stopSelf()
    }

    private fun releasePlayer() {
        try { equalizer?.release() } catch (_: Exception) {}
        equalizer = null
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    private fun applyEqualizer() {
        val eq = equalizer ?: return
        try {
            val range = eq.bandLevelRange
            val max = range[1].toInt()
            val min = range[0].toInt()
            val patterns = when (preset) {
                "Y2K Bass" -> listOf(85, 65, 20, -5, 5)
                "Eurodance" -> listOf(75, 35, 10, 30, 65)
                "Vocal 2000s" -> listOf(-25, 5, 55, 65, 25)
                "Rock" -> listOf(55, 25, -5, 35, 65)
                "Flat" -> listOf(0, 0, 0, 0, 0)
                else -> listOf(45, 30, 10, 25, 45)
            }
            for (band in 0 until eq.numberOfBands.toInt()) {
                val value = (patterns.getOrElse(band) { 0 } * 10).coerceIn(min, max).toShort()
                eq.setBandLevel(band.toShort(), value)
            }
        } catch (_: Exception) {}
    }

    private fun updateSession() {
        val s = session ?: return
        val metadata = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist).putString(MediaMetadata.METADATA_KEY_ALBUM, album).putLong(MediaMetadata.METADATA_KEY_DURATION, player?.duration?.toLong() ?: 0L)
        decodeArtwork()?.let { metadata.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        s.setMetadata(metadata.build())
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
        s.setPlaybackState(PlaybackState.Builder().setActions(actions).setState(if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, player?.currentPosition?.toLong() ?: 0L, if (isPlaying) 1f else 0f).build())
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val previous = servicePending(ACTION_PREVIOUS, 2)
        val toggle = servicePending(ACTION_TOGGLE, 3)
        val next = servicePending(ACTION_NEXT, 4)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title).setContentText(artist)
            .setContentIntent(open).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setLargeIcon(decodeArtwork())
            .setOnlyAlertOnce(true).setOngoing(isPlaying)
            .addAction(android.R.drawable.ic_media_previous, "Предыдущий", previous)
            .addAction(if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, if (isPlaying) "Пауза" else "Играть", toggle)
            .addAction(android.R.drawable.ic_media_next, "Следующий", next)
            .setStyle(MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun decodeArtwork() = try { if (artwork.isBlank()) null else Base64.decode(artwork, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) } } catch (_: Exception) { null }

    private fun servicePending(action: String, request: Int) = PendingIntent.getService(this, request, Intent(this, PlaybackService::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Воспроизведение музыки", NotificationManager.IMPORTANCE_LOW).apply { description = "Управление MUSIC.exe с экрана блокировки" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun broadcastState() { sendBroadcast(Intent(ACTION_STATE).setPackage(packageName).putExtra("playing", isPlaying).putExtra("index", index)) }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { releasePlayer(); session?.release(); super.onDestroy() }
}
