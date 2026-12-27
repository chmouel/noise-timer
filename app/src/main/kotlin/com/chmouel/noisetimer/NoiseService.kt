package com.chmouel.noisetimer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Keeps the process alive in the foreground while noise is playing so
 * playback survives the app being backgrounded, and surfaces play/pause/stop
 * controls in a notification. All the actual audio work happens in
 * [NoiseEngine]; this service only reacts to its state.
 */
class NoiseService : LifecycleService() {

    companion object {
        const val ACTION_PLAY = "com.chmouel.noisetimer.action.PLAY"
        const val ACTION_PAUSE = "com.chmouel.noisetimer.action.PAUSE"
        const val ACTION_STOP = "com.chmouel.noisetimer.action.STOP"
        const val ACTION_SET_NOISE = "com.chmouel.noisetimer.action.SET_NOISE"
        const val ACTION_SET_TIMER = "com.chmouel.noisetimer.action.SET_TIMER"
        const val ACTION_SET_VOLUME = "com.chmouel.noisetimer.action.SET_VOLUME"
        const val ACTION_SET_FADE = "com.chmouel.noisetimer.action.SET_FADE"

        const val EXTRA_NOISE_TYPE = "extra_noise_type"
        const val EXTRA_TIMER_MINUTES = "extra_timer_minutes"
        const val EXTRA_VOLUME = "extra_volume"
        const val EXTRA_FADE = "extra_fade"

        private const val CHANNEL_ID = "noise_playback"
        private const val NOTIFICATION_ID = 1
        private const val PAUSE_TIMEOUT_MILLIS = 10 * 60_000L

        fun start(context: Context, action: String, build: Intent.() -> Unit = {}) {
            val intent = Intent(context, NoiseService::class.java).apply {
                this.action = action
                build()
            }
            if (action == ACTION_PLAY) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private var mediaSession: MediaSession? = null
    private var pauseTimeout: Job? = null
    private val contentIntent by lazy {
        PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    override fun onCreate() {
        super.onCreate()
        NoiseEngine.init(applicationContext)
        createNotificationChannel()
        // Ignore timer ticks and the initial stopped state replayed before ACTION_PLAY.
        NoiseEngine.state
            .distinctUntilChangedBy { Triple(it.status, it.noiseType, it.mediaControlsEnabled) }
            .drop(1)
            .onEach { state ->
                pauseTimeout?.cancel()
                if (state.status == PlaybackStatus.STOPPED || (!state.isPlaying && !state.mediaControlsEnabled)) {
                    endSession()
                    return@onEach
                }

                val session = sessionFor(state)
                session?.updatePlayback(state)
                postNotification(buildNotification(state, session))
                if (!state.isPlaying) {
                    // Match Media3's foreground grace period so Android can't stop the
                    // service during a short pause. The app can still resume afterwards.
                    pauseTimeout = lifecycleScope.launch {
                        delay(PAUSE_TIMEOUT_MILLIS)
                        if (NoiseEngine.state.value.status == PlaybackStatus.PAUSED) endSession()
                    }
                }
            }.launchIn(lifecycleScope)
    }

    private fun endSession() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        mediaSession?.release()
        super.onDestroy()
    }

    /**
     * Wraps [NotificationManagerCompat.notify] with an explicit runtime
     * permission check. On API 33+, POST_NOTIFICATIONS is revocable by the
     * user (they can dismiss the permission dialog MainActivity shows on
     * launch), so this call must not assume it's granted -- if it isn't,
     * we just skip updating the notification; playback itself is
     * unaffected either way.
     */
    private fun postNotification(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_PLAY -> {
                // Must call startForeground synchronously in response to
                // startForegroundService(), before doing anything async.
                val startingState = NoiseEngine.state.value.withStatus(PlaybackStatus.PLAYING)
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    buildNotification(startingState, sessionFor(startingState)),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
                NoiseEngine.play()
            }
            ACTION_PAUSE -> NoiseEngine.pause()
            ACTION_STOP -> NoiseEngine.stop()
            ACTION_SET_NOISE -> {
                val ordinal = intent.getIntExtra(EXTRA_NOISE_TYPE, 0)
                NoiseEngine.setNoiseType(NoiseType.entries.getOrElse(ordinal) { NoiseType.WHITE })
            }
            ACTION_SET_TIMER -> {
                NoiseEngine.setTimerMinutes(intent.getIntExtra(EXTRA_TIMER_MINUTES, 0))
            }
            ACTION_SET_VOLUME -> {
                NoiseEngine.setVolume(intent.getFloatExtra(EXTRA_VOLUME, 0.6f))
            }
            ACTION_SET_FADE -> {
                NoiseEngine.setFadeOutEnabled(intent.getBooleanExtra(EXTRA_FADE, true))
            }
        }
        // A stale notification action can start a new service without changing engine state.
        if (intent?.action != ACTION_PLAY && mediaSession == null && !NoiseEngine.state.value.isPlaying) {
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    private fun actionIntent(action: String): PendingIntent {
        val intent = Intent(this, NoiseService::class.java).apply { this.action = action }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (action == ACTION_PLAY) {
            PendingIntent.getForegroundService(this, action.hashCode(), intent, flags)
        } else {
            PendingIntent.getService(this, action.hashCode(), intent, flags)
        }
    }

    private fun createMediaSession() = MediaSession(this, "NoiseTimer").apply {
        setSessionActivity(contentIntent)
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = start(this@NoiseService, ACTION_PLAY)
            override fun onPause() = NoiseEngine.pause()
            override fun onStop() = NoiseEngine.stop()

            override fun onCustomAction(action: String, extras: Bundle?) {
                if (action == ACTION_STOP) onStop()
            }
        })
    }

    private fun sessionFor(state: NoisePlayerState): MediaSession? {
        if (state.mediaControlsEnabled) {
            if (mediaSession == null) mediaSession = createMediaSession()
        } else {
            mediaSession?.release()
            mediaSession = null
        }
        return mediaSession
    }

    private fun MediaSession.updatePlayback(state: NoisePlayerState) {
        setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, getString(R.string.noise_title, noiseLabel(state.noiseType)))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(R.string.app_name))
                .build()
        )
        setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
                )
                .setState(
                    if (state.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    if (state.isPlaying) 1f else 0f,
                )
                // Android 13+ builds the visible buttons from the session's actions.
                .addCustomAction(ACTION_STOP, getString(R.string.stop), R.drawable.ic_stop)
                .build()
        )
        isActive = true
    }

    private fun notificationAction(icon: Int, label: Int, action: String) =
        Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), actionIntent(action)).build()

    private fun noiseLabel(type: NoiseType) = when (type) {
        NoiseType.WHITE -> getString(R.string.noise_white)
        NoiseType.PINK -> getString(R.string.noise_pink)
        NoiseType.BROWN -> getString(R.string.noise_brown)
    }

    private fun buildNotification(state: NoisePlayerState, session: MediaSession?): Notification {
        val label = noiseLabel(state.noiseType)
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(state.isPlaying)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .addAction(
                if (state.isPlaying) notificationAction(android.R.drawable.ic_media_pause, R.string.pause, ACTION_PAUSE)
                else notificationAction(android.R.drawable.ic_media_play, R.string.play, ACTION_PLAY)
            )
            .addAction(notificationAction(R.drawable.ic_stop, R.string.stop, ACTION_STOP))
        if (session != null) {
            builder.setContentTitle(getString(R.string.noise_title, label))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setStyle(
                    Notification.MediaStyle()
                        .setMediaSession(session.sessionToken)
                        .setShowActionsInCompactView(0, 1)
                )
            if (!state.isPlaying) builder.setDeleteIntent(actionIntent(ACTION_STOP))
        } else {
            builder.setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notification_playing, label))
        }
        return builder.build()
    }
}
