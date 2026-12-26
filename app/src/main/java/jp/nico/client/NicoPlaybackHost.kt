package jp.nico.client

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.session.MediaSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

internal object NicoPlaybackOwner {
    private val store = ViewModelStore()

    fun model(application: Application): NicoViewModel =
        ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(application))[NicoViewModel::class.java]
}

private data class PlaybackSource(
    val video: Video, val track: MediaTrack, val revision: Int, val restoreKey: String?,
)

@OptIn(UnstableApi::class)
internal class NicoPlaybackHost(
    private val application: Application,
    private val model: NicoViewModel,
    scope: CoroutineScope,
) {
    var playback by mutableStateOf<NicoPlayback?>(null)
        private set
    var session by mutableStateOf<MediaSession?>(null)
        private set
    private var artworkCover by mutableStateOf<Pair<String, Bitmap>?>(null)
    val artwork: Bitmap? get() = artworkCover?.takeIf { it.first == model.selected?.id }?.second

    init {
        scope.launch {
            snapshotFlow {
                val video = model.selected
                val track = (model.watch as? Load.Ready)?.value
                if (video != null && track != null) PlaybackSource(video, track, model.playbackRevision, model.playbackRestoreKey)
                else null
            }.collectLatest { source ->
                if (source != null) playSource(source)
            }
        }
    }

    private suspend fun playSource(source: PlaybackSource) {
        val selectionId = source.video.id
        val video = model.details?.video ?: source.video
        val track = source.track
        val factory = if (track.offline) NicoDownloads.offlineSource(application)
            else DefaultHttpDataSource.Factory().setDefaultRequestProperties(track.headers)
        val item = MediaItem.Builder().setUri(track.url).setMimeType(MimeTypes.APPLICATION_M3U8)
            .setMediaId(video.id)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(video.displayTitle).setArtist(video.author).build())
            .setStreamKeys(track.streamKeys).build()
        val player = ExoPlayer.Builder(application)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build().apply {
                setAudioAttributes(AudioAttributes.DEFAULT, true)
                setWakeMode(C.WAKE_MODE_LOCAL)
                setMediaSource(HlsMediaSource.Factory(factory).createMediaSource(item), model.startPositionMs)
                playWhenReady = model.startPlaying && !model.waitingForComments
            }
        val current = NicoPlayback(player, model.waitingForComments, model.startPlaying)
        val sessionPlayer = object : ForwardingPlayer(player) {
            override fun play() {
                if (!model.waitingForComments) super.play()
            }

            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (!playWhenReady || !model.waitingForComments) super.setPlayWhenReady(playWhenReady)
            }
        }
        val mediaSession = MediaSession.Builder(application, sessionPlayer)
            .setId("nico-${System.identityHashCode(player)}")
            .setSessionActivity(playbackActivityIntent(application)).build()
        var recorded = false
        fun checkpoint() {
            if (recorded && player.playbackState != Player.STATE_ENDED && player.playerError == null) {
                model.rememberActivePlayback(selectionId, player.currentPosition)
            }
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                current.update()
                if (events.contains(Player.EVENT_POSITION_DISCONTINUITY) && player.playWhenReady) checkpoint()
                if (player.playerError != null) model.forgetActivePlayback(selectionId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && !recorded) {
                    recorded = true
                    model.recordPlayback(model.details?.video ?: video)
                }
                if (isPlaying) checkpoint()
            }

            override fun onTracksChanged(tracks: Tracks) { current.updateTracks(tracks) }

            override fun onPlayWhenReadyChanged(ready: Boolean, reason: Int) {
                when {
                    current.waitingForComments -> Unit
                    ready -> {
                        current.clearBackgroundPause()
                        model.updatePlaybackIntent(selectionId, player.currentPosition, play = true)
                    }
                    current.pausedForBackground -> checkpoint()
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> {
                        model.updatePlaybackIntent(selectionId, player.currentPosition, play = false)
                        model.forgetActivePlayback(selectionId)
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    model.forgetActivePlayback(selectionId)
                    model.onVideoFinished(video.id)
                }
            }
        }
        playback = current
        session = mediaSession
        player.addListener(listener)
        try {
            player.prepare()
            coroutineScope {
                launch {
                    snapshotFlow {
                        if (model.backgroundPlayback) {
                            model.savedThumbnail(selectionId) to
                                (model.details?.video?.takeIf { it.id == selectionId }?.image?.ifBlank { null } ?: video.image)
                        } else null
                    }.collectLatest { sources ->
                        if (sources == null) return@collectLatest
                        val (saved, remote) = sources
                        val image = saved?.let { loadNicoArtwork(application, it) }
                            ?: remote.takeIf(String::isNotBlank)?.let { loadNicoArtwork(application, it) }
                            ?: return@collectLatest
                        val encoded = withContext(Dispatchers.Default) {
                            ByteArrayOutputStream().use { buffer ->
                                if (image.compress(Bitmap.CompressFormat.JPEG, 85, buffer)) buffer.toByteArray() else null
                            }
                        }
                        if (encoded != null && player.currentMediaItem?.mediaId == selectionId) {
                            val metadata = item.mediaMetadata.buildUpon()
                                .setArtworkData(encoded, MediaMetadata.PICTURE_TYPE_FRONT_COVER).build()
                            player.replaceMediaItem(player.currentMediaItemIndex,
                                item.buildUpon().setMediaMetadata(metadata).build())
                            artworkCover = selectionId to image
                        }
                    }
                }
                launch {
                    snapshotFlow { model.waitingForComments }.collect(current::setCommentWait)
                }
                launch {
                    snapshotFlow {
                        val queue = model.playbackPlaylist
                        val single = queue == null || (queue.videos.size == 1 && queue.next == null)
                        val repeat = model.repeatMode
                        (repeat == PlaybackRepeatMode.One || (repeat == PlaybackRepeatMode.All && single)) to model.playbackSpeed
                    }.collect { (loop, speed) ->
                        player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                        player.setPlaybackSpeed(speed)
                    }
                }
                launch {
                    while (true) {
                        current.update()
                        delay(180)
                    }
                }
                launch {
                    while (true) {
                        delay(8_000)
                        if (player.isPlaying) checkpoint()
                    }
                }
                awaitCancellation()
            }
        } finally {
            playback = null
            session = null
            artworkCover = null
            player.removeListener(listener)
            mediaSession.release()
            player.release()
        }
    }
}

internal const val openPlaybackAction = "jp.nico.client.OPEN_PLAYBACK"
internal const val backgroundFromPipAction = "jp.nico.client.BACKGROUND_FROM_PIP"

internal fun playbackActivityIntent(application: Application): PendingIntent =
    PendingIntent.getActivity(application, 0, Intent(application, MainActivity::class.java)
        .setAction(openPlaybackAction)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
