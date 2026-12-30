package com.arybishal.filespace

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Background audio (v0.4.0 part C): a mediaPlayback foreground
 * service owns the MediaPlayer so leaving the preview screen (or
 * the app) keeps audio playing. The preview UI binds to
 * [AudioPlayerState] (service singleton state) and drives playback
 * through [AudioController]; the notification offers play/pause
 * and stop. Audio focus: transient loss pauses and resumes on
 * gain, duckable loss lowers volume, permanent loss pauses.
 * Headphones unplugged (ACTION_AUDIO_BECOMING_NOISY) pauses.
 */
object AudioPlayerState {
    var itemId by mutableStateOf<String?>(null)
    var itemName by mutableStateOf("")
    var playing by mutableStateOf(false)
    var positionMs by mutableStateOf(0)
    var durationMs by mutableStateOf(0)
    var error by mutableStateOf<String?>(null)

    fun reset() {
        itemId = null; itemName = ""; playing = false
        positionMs = 0; durationMs = 0; error = null
    }
}

object AudioController {
    /** Live service instance, set in onCreate / cleared in onDestroy. */
    @Volatile var service: AudioPlaybackService? = null

    fun play(context: Context, item: FsItem) {
        val svc = service
        if (svc != null && AudioPlayerState.itemId == item.id) {
            svc.resume(); return
        }
        val intent = Intent(context, AudioPlaybackService::class.java).apply {
            action = AudioPlaybackService.ACTION_PLAY
            putExtra(AudioPlaybackService.EXTRA_ID, item.id)
            putExtra(AudioPlaybackService.EXTRA_NAME, item.name)
        }
        // minSdk 26: always startForegroundService; the service
        // calls startForeground immediately in onStartCommand.
        runCatching { context.startForegroundService(intent) }
            .onFailure {
                AudioPlayerState.error =
                    "Background playback could not be started on this phone."
            }
    }

    fun toggle(context: Context, item: FsItem) {
        val svc = service
        when {
            svc == null || AudioPlayerState.itemId != item.id -> play(context, item)
            AudioPlayerState.playing -> svc.pause()
            else -> svc.resume()
        }
    }

    fun pause() = service?.pause()
    fun resume() = service?.resume()
    fun seekTo(ms: Int) = service?.seekTo(ms)

    /** Stop button: ends playback and the service entirely. */
    fun stop(context: Context) {
        val svc = service
        if (svc != null) svc.stopPlayback()
        else {
            runCatching {
                context.stopService(Intent(context, AudioPlaybackService::class.java))
            }
            AudioPlayerState.reset()
        }
    }
}

class AudioPlaybackService : Service() {
    companion object {
        const val ACTION_PLAY = "com.arybishal.filespace.AUDIO_PLAY"
        const val ACTION_TOGGLE = "com.arybishal.filespace.AUDIO_TOGGLE"
        const val ACTION_STOP = "com.arybishal.filespace.AUDIO_STOP"
        const val EXTRA_ID = "id"
        const val EXTRA_NAME = "name"
        private const val CHANNEL_ID = "audio_playback"
        private const val NOTIFICATION_ID = 4101
    }

    private var player: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false
    private var ducked = false
    private val handler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            val p = player
            if (p != null) {
                AudioPlayerState.positionMs =
                    runCatching { p.currentPosition }.getOrDefault(0)
                if (AudioPlayerState.durationMs <= 0) {
                    AudioPlayerState.durationMs =
                        runCatching { p.duration }.getOrDefault(0).coerceAtLeast(0)
                }
                AudioPlayerState.playing =
                    runCatching { p.isPlaying }.getOrDefault(false)
            }
            handler.postDelayed(this, 500)
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false; pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = AudioPlayerState.playing; pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                ducked = true
                runCatching { player?.setVolume(0.2f, 0.2f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (ducked) {
                    ducked = false
                    runCatching { player?.setVolume(1f, 1f) }
                }
                if (resumeOnFocusGain) { resumeOnFocusGain = false; resume() }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AudioController.service = this
        audioManager = getSystemService(AudioManager::class.java)
        runCatching {
            registerReceiver(noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        }
        handler.post(ticker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must go foreground promptly after startForegroundService.
        startForegroundWith(buildNotification())
        when (intent?.action) {
            ACTION_PLAY -> {
                val id = intent.getStringExtra(EXTRA_ID)
                val name = intent.getStringExtra(EXTRA_NAME) ?: ""
                if (id != null) load(id, name)
            }
            ACTION_TOGGLE -> if (AudioPlayerState.playing) pause() else resume()
            ACTION_STOP -> stopPlayback()
        }
        return START_NOT_STICKY
    }

    private fun load(id: String, name: String) {
        releasePlayer()
        AudioPlayerState.itemId = id
        AudioPlayerState.itemName = name
        AudioPlayerState.positionMs = 0
        AudioPlayerState.durationMs = 0
        AudioPlayerState.error = null
        val item = FsItem(id, name, isFolder = false)
        val mp = MediaPlayer()
        player = mp
        runCatching {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build())
            mp.setDataSource(this, FileEngine.itemUri(this, item))
            mp.setOnPreparedListener {
                AudioPlayerState.durationMs = it.duration.coerceAtLeast(0)
                if (requestFocus()) {
                    it.start(); AudioPlayerState.playing = true
                } else {
                    AudioPlayerState.error =
                        "Another app is using audio right now — tap play to retry."
                }
                refreshNotification()
            }
            mp.setOnCompletionListener {
                AudioPlayerState.playing = false
                AudioPlayerState.positionMs = 0
                runCatching { it.seekTo(0) }
                abandonFocus()
                refreshNotification()
            }
            mp.setOnErrorListener { _, _, _ ->
                AudioPlayerState.playing = false
                AudioPlayerState.error =
                    "This audio file could not be played here. Try Open with."
                refreshNotification()
                true
            }
            mp.prepareAsync()
        }.onFailure {
            AudioPlayerState.error = "This audio file could not be opened."
            refreshNotification()
        }
        refreshNotification()
    }

    fun resume() {
        val p = player ?: return
        if (!requestFocus()) {
            AudioPlayerState.error =
                "Another app is using audio right now — tap play to retry."
            return
        }
        AudioPlayerState.error = null
        runCatching { p.start() }
        AudioPlayerState.playing = true
        refreshNotification()
    }

    fun pause() {
        runCatching { player?.pause() }
        AudioPlayerState.playing = false
        refreshNotification()
    }

    fun seekTo(ms: Int) {
        runCatching { player?.seekTo(ms.coerceAtLeast(0)) }
        AudioPlayerState.positionMs = ms.coerceAtLeast(0)
    }

    fun stopPlayback() {
        releasePlayer()
        abandonFocus()
        AudioPlayerState.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        runCatching { unregisterReceiver(noisyReceiver) }
        releasePlayer()
        abandonFocus()
        if (AudioController.service === this) AudioController.service = null
        if (AudioPlayerState.itemId != null) AudioPlayerState.reset()
        super.onDestroy()
    }

    private fun releasePlayer() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    private fun requestFocus(): Boolean {
        val am = audioManager ?: return true
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build())
            .setOnAudioFocusChangeListener(focusListener, handler)
            .setWillPauseWhenDucked(false)
            .build()
        focusRequest = request
        return am.requestAudioFocus(request) ==
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        val am = audioManager ?: return
        focusRequest?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        focusRequest = null
    }

    private fun startForegroundWith(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun refreshNotification() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm?.getNotificationChannel(CHANNEL_ID) == null) {
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Audio playback",
                    NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Background audio controls"
                    setShowBadge(false)
                })
        }
        fun actionIntent(action: String, requestCode: Int): PendingIntent {
            val intent = Intent(this, AudioPlaybackService::class.java)
                .setAction(action)
            return PendingIntent.getService(
                this, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val playing = AudioPlayerState.playing
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(AudioPlayerState.itemName.ifBlank { "Audio" })
            .setContentText(if (playing) "Playing" else "Paused")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    if (playing) android.R.drawable.ic_media_pause
                    else android.R.drawable.ic_media_play,
                    if (playing) "Pause" else "Play",
                    actionIntent(ACTION_TOGGLE, 1)).build())
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Stop",
                    actionIntent(ACTION_STOP, 2)).build())
            .build()
    }
}
