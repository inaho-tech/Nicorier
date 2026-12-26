package jp.nico.client

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaStyleNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
internal class NicoPlaybackService : Service() {
    private val model by lazy { NicoPlaybackOwner.model(application) }
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var updates: Job? = null
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(NotificationChannel(channel, "バックグラウンド再生",
            NotificationManager.IMPORTANCE_LOW))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != null && (!model.backgroundPlayback || model.selected == null)) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val playback = model.playbackHost.playback
        when (intent?.action) {
            play -> if (!model.waitingForComments) playback?.player?.play()
            pause -> playback?.player?.pause()
            stop -> model.stopWatch()
        }
        try {
            ServiceCompat.startForeground(this, notificationId, notification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (_: RuntimeException) {
            model.setBackgroundPlayback(false)
            playback?.pauseForBackground()
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (!model.backgroundPlayback || model.selected == null) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        updates?.cancel()
        updates = scope.launch {
            snapshotFlow {
                val current = model.playbackHost.playback
                PlaybackNotificationState(model.backgroundPlayback, model.selected, model.details?.video,
                    current?.pipPlaybackActive == true, model.playbackHost.session, model.waitingForComments,
                    model.playbackHost.artwork)
            }.collect { state ->
                if (!state.enabled || state.selected == null) stopSelfResult(startId)
                else notifications.notify(notificationId, notification())
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val video = model.details?.video ?: model.selected
        val playing = model.playbackHost.playback?.player?.playWhenReady == true
        val waiting = model.waitingForComments
        val builder = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_play)
            .setLargeIcon(model.playbackHost.artwork)
            .setContentTitle(video?.displayTitle ?: getString(R.string.app_name))
            .setContentText(if (waiting) "コメントを取得中" else video?.author?.ifBlank { null } ?: "バックグラウンド再生")
            .setContentIntent(playbackActivityIntent(application))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        if (!waiting) {
            builder.addAction(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                if (playing) "一時停止" else "再生", controlIntent(if (playing) pause else play),
            )
        }
        builder.addAction(R.drawable.ic_clear, "停止", controlIntent(stop))
        model.playbackHost.session?.let { session ->
            val style = MediaStyleNotificationHelper.MediaStyle(session)
            builder.setStyle(if (waiting) style.setShowActionsInCompactView(0) else style.setShowActionsInCompactView(0, 1))
        }
        return builder.build()
    }

    private fun controlIntent(action: String): PendingIntent = PendingIntent.getService(
        this, 0, Intent(this, NicoPlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onDestroy() {
        scope.cancel()
        if (model.backgroundPlayback) {
            model.setBackgroundPlayback(false)
            model.playbackHost.playback?.pauseForBackground()
        }
        super.onDestroy()
    }

    private data class PlaybackNotificationState(
        val enabled: Boolean, val selected: Video?, val details: Video?, val playing: Boolean,
        val session: androidx.media3.session.MediaSession?, val waiting: Boolean,
        val artwork: Bitmap?,
    )

    companion object {
        private const val channel = "nico_playback"
        private const val notificationId = 204
        private const val play = "play"
        private const val pause = "pause"
        private const val stop = "stop"
    }
}
