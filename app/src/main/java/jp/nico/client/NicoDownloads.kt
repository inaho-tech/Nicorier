package jp.nico.client

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.JsonReader
import android.util.JsonWriter
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.StreamKey
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal enum class OfflineStatus { Preparing, Waiting, Downloading, Complete, Failed, Removing }
@OptIn(UnstableApi::class)
internal data class OfflineVideo(
    val video: Video, val status: OfflineStatus, val uri: String, val streamKeys: List<StreamKey>,
    val percent: Float? = null, val bytes: Long = 0, val height: Int? = null,
    val commentPages: Int? = null, val commentFile: String? = null,
    val thumbnail: File? = null,
)

internal data class DownloadDraft(
    val video: Video, val height: Int?, val failed: Boolean = false, val replacing: Boolean = false,
    val commentPages: Int? = null,
)

@OptIn(UnstableApi::class)
internal object NicoDownloads {
    private var instance: Store? = null

    @Synchronized
    private fun store(context: Context): Store =
        instance ?: Store(context.applicationContext).also { instance = it }

    fun manager(context: Context): DownloadManager = store(context).manager

    fun offlineSource(context: Context): CacheDataSource.Factory =
        CacheDataSource.Factory().setCache(store(context).cache)

    fun observe(context: Context) = callbackFlow<Unit> {
        val manager = manager(context)
        var polling: Job? = null
        fun publish() {
            trySend(Unit)
            if (polling?.isActive != true && manager.currentDownloads.any { it.state == Download.STATE_DOWNLOADING }) {
                polling = launch {
                    while (manager.currentDownloads.any { it.state == Download.STATE_DOWNLOADING }) {
                        delay(750)
                        trySend(Unit)
                    }
                }
            }
        }
        val listener = object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) { publish() }
            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                publish()
            }
            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) { publish() }
        }
        manager.addListener(listener)
        publish()
        awaitClose { polling?.cancel(); manager.removeListener(listener) }
    }.conflate().map {
        val active = manager(context).currentDownloads.associateBy { it.request.id }
        withContext(Dispatchers.IO) {
            val values = mutableListOf<OfflineVideo>()
            try {
                store(context).index.getDownloads().use { cursor ->
                    while (cursor.moveToNext()) {
                        val saved = cursor.download
                        val item = active[saved.request.id] ?: saved
                        val video = decodeVideo(item.request) ?: continue
                        val status = when (item.state) {
                            Download.STATE_COMPLETED -> OfflineStatus.Complete
                            Download.STATE_FAILED -> OfflineStatus.Failed
                            Download.STATE_DOWNLOADING -> OfflineStatus.Downloading
                            Download.STATE_REMOVING, Download.STATE_RESTARTING -> OfflineStatus.Removing
                            else -> OfflineStatus.Waiting
                        }
                        val metadata = JSONObject(item.request.data.toString(Charsets.UTF_8))
                        values += OfflineVideo(
                            video, status, item.request.uri.toString(), item.request.streamKeys,
                            item.percentDownloaded.takeIf { it.isFinite() && it >= 0 }?.coerceAtMost(100f),
                            item.bytesDownloaded.coerceAtLeast(0), metadata.optInt("height").takeIf { it > 0 },
                            metadata.savedCommentPages(), metadata.optString("commentFile").takeIf(String::isNotBlank),
                            assetFile(context, "offline-thumbnails", metadata.optString("thumbnailFile"))?.takeIf(File::isFile),
                        )
                    }
                }
            } catch (_: java.io.IOException) {
                // The index can be unavailable while Media3 opens its database.
            }
            values.asReversed()
        }
    }

    suspend fun enqueue(context: Context, draft: DownloadDraft, track: MediaTrack, comments: List<VideoComment>?) {
        val (video, height) = draft
        val uri = Uri.parse(track.url)
        val keys = runInterruptible(Dispatchers.IO) {
            val network = DefaultHttpDataSource.Factory().setDefaultRequestProperties(track.headers)
            val specification = DataSpec.Builder().setUri(uri).setFlags(DataSpec.FLAG_ALLOW_GZIP).build()
            val manifest = DataSourceInputStream(network.createDataSource(), specification).use {
                HlsPlaylistParser().parse(uri, it)
            }
            if (manifest !is HlsMultivariantPlaylist) {
                emptyList()
            } else {
                val ranked = manifest.variants.withIndex().sortedByDescending { it.value.format.height }
                val selected = (ranked.firstOrNull { height == null || it.value.format.height in 1..height }
                    ?: ranked.lastOrNull()) ?: throw java.io.IOException("No downloadable video variant")
                buildList {
                    add(StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_VARIANT, selected.index))
                    manifest.audios.forEachIndexed { index, audio ->
                        if (audio.groupId == selected.value.audioGroupId) {
                            add(StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_AUDIO, index))
                        }
                    }
                }
            }
        }
        val assetId = UUID.randomUUID().toString()
        val commentFile = comments?.let { assetFile(context, "offline-comments", assetId) }
        val thumbnailFile = assetFile(context, "offline-thumbnails", assetId)
        var enqueued = false
        try {
            val thumbnail = video.image.takeIf(String::isNotBlank)?.let { loadNicoArtwork(context, it) }
            val thumbnailSaved = if (thumbnail != null && thumbnailFile != null) {
                withContext(Dispatchers.IO) {
                    try {
                        thumbnailFile.parentFile?.mkdirs()
                        thumbnailFile.outputStream().buffered().use {
                            thumbnail.compress(Bitmap.CompressFormat.JPEG, 85, it)
                        }
                    } catch (_: java.io.IOException) {
                        false
                    }.also { saved -> if (!saved) thumbnailFile.delete() }
                }
            } else false
            if (commentFile != null) withContext(Dispatchers.IO) {
                commentFile.parentFile?.mkdirs()
                JsonWriter(commentFile.bufferedWriter()).use { writer ->
                    writer.beginArray()
                    for (comment in comments) {
                        writer.beginArray().value(comment.timeMs).value(comment.text)
                            .value(comment.color.toLong()).value(comment.placement).endArray()
                    }
                    writer.endArray()
                }
            }
            val data = encodeVideo(video).put("height", height ?: 0)
                .put("headers", JSONObject(track.headers)).put("commentPages", draft.commentPages)
                .put("commentFile", commentFile?.name)
                .put("thumbnailFile", thumbnailFile?.name?.takeIf { thumbnailSaved })
            val request = DownloadRequest.Builder(video.id, uri)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .setStreamKeys(keys)
                .setData(data.toString().toByteArray(Charsets.UTF_8))
                .build()
            try {
                DownloadService.sendAddDownload(context, NicoDownloadService::class.java, request, true)
            } catch (e: IllegalStateException) {
                if (Build.VERSION.SDK_INT < 31 || e !is android.app.ForegroundServiceStartNotAllowedException) throw e
                // Preparation may finish just after the app leaves the foreground.
                manager(context).apply {
                    addDownload(request)
                    resumeDownloads()
                }
            }
            enqueued = true
        } finally {
            if (!enqueued) {
                commentFile?.delete()
                thumbnailFile?.delete()
            }
        }
    }

    suspend fun readComments(context: Context, item: OfflineVideo): List<VideoComment>? = withContext(Dispatchers.IO) {
        val file = item.commentFile?.let { assetFile(context, "offline-comments", it) } ?: return@withContext null
        JsonReader(file.bufferedReader()).use { reader ->
            buildList {
                reader.beginArray()
                while (reader.hasNext()) {
                    reader.beginArray()
                    add(VideoComment(reader.nextLong(), reader.nextString(), reader.nextInt(), reader.nextString()))
                    reader.endArray()
                }
                reader.endArray()
            }
        }
    }

    private fun assetFile(context: Context, directory: String, name: String): File? =
        if (name.length == 36 && name.all { it in 'a'..'f' || it in '0'..'9' || it == '-' }) {
            File(File(context.filesDir, directory), name)
        } else null

    private fun JSONObject.savedCommentPages(): Int? = optInt("commentPages", -1).takeIf { it >= 0 }

    fun remove(context: Context, id: String) {
        DownloadService.sendRemoveDownload(context, NicoDownloadService::class.java, id, false)
    }

    fun resume(context: Context) {
        DownloadService.sendResumeDownloads(context, NicoDownloadService::class.java, false)
    }

    fun restoreNotification(context: Context) {
        val active = instance?.manager?.currentDownloads.orEmpty()
        if (active.any { it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_QUEUED }) {
            runCatching { DownloadService.startForeground(context, NicoDownloadService::class.java) }
        }
    }

    fun readDrafts(context: Context): List<DownloadDraft> = try {
        val array = org.json.JSONArray(draftPreferences(context).getString("queue", "[]"))
        List(array.length()) { index ->
            val value = array.getJSONObject(index)
            DownloadDraft(
                decodeVideo(value.getString("id"), value), value.optInt("height").takeIf { it > 0 },
                value.optBoolean("failed"), value.optBoolean("replacing"), value.savedCommentPages(),
            )
        }
    } catch (_: org.json.JSONException) {
        emptyList()
    }

    fun saveDrafts(context: Context, queue: List<DownloadDraft>): Boolean {
        val rows = org.json.JSONArray()
        queue.forEach { draft ->
            rows.put(encodeVideo(draft.video).put("id", draft.video.id).put("height", draft.height ?: 0)
                .put("failed", draft.failed).put("replacing", draft.replacing).put("commentPages", draft.commentPages))
        }
        return draftPreferences(context).edit().putString("queue", rows.toString()).commit()
    }

    private fun draftPreferences(context: Context) = context.getSharedPreferences("offline-queue", Context.MODE_PRIVATE)

    private fun encodeVideo(video: Video): JSONObject = JSONObject()
        .put("title", video.title).put("author", video.author).put("image", video.image)
        .put("duration", video.duration).put("views", video.views).put("postedAt", video.postedAt)

    private fun decodeVideo(id: String, row: JSONObject) = Video(id, row.getString("title"), row.optString("author"),
        row.optString("image"), row.optLong("duration", -1), row.optLong("views", -1), row.optLong("postedAt", -1))

    fun decodeVideo(request: DownloadRequest): Video? = try {
        val row = JSONObject(request.data.toString(Charsets.UTF_8))
        decodeVideo(request.id, row)
    } catch (_: org.json.JSONException) {
        null
    }

    private class Store(context: Context) {
        private val database = StandaloneDatabaseProvider(context)
        val index = DefaultDownloadIndex(database)
        val cache = SimpleCache(File(context.filesDir, "offline-media"), NoOpCacheEvictor(), database)
        val manager = DownloadManager(context, index) { request ->
            val headers = JSONObject(request.data.toString(Charsets.UTF_8)).optJSONObject("headers")
            val properties = headers?.keys()?.asSequence()?.associateWith { headers.getString(it) }.orEmpty()
            val network = DefaultHttpDataSource.Factory().setDefaultRequestProperties(properties)
            val source = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(network)
            DefaultDownloaderFactory(source, Runnable::run).createDownloader(request)
        }.apply {
            addListener(object : DownloadManager.Listener {
                override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                    val metadata = runCatching { JSONObject(download.request.data.toString(Charsets.UTF_8)) }.getOrNull()
                    metadata?.optString("commentFile")?.let { assetFile(context, "offline-comments", it)?.delete() }
                    metadata?.optString("thumbnailFile")?.let { assetFile(context, "offline-thumbnails", it)?.delete() }
                }
            })
        }
    }
}

@OptIn(UnstableApi::class)
class NicoDownloadService : DownloadService(140, 1000L, "nico_offline", R.string.download_channel, 0) {
    private val completionListener = object : DownloadManager.Listener {
        override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
            if (download.state != Download.STATE_COMPLETED && download.state != Download.STATE_FAILED) return
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val title = NicoDownloads.decodeVideo(download.request)?.title
            val helper = DownloadNotificationHelper(this@NicoDownloadService, "nico_offline")
            val notification = if (download.state == Download.STATE_COMPLETED) {
                helper.buildDownloadCompletedNotification(this@NicoDownloadService, R.drawable.ic_download, openApp(), title)
            } else {
                helper.buildDownloadFailedNotification(this@NicoDownloadService, R.drawable.ic_download, openApp(), title)
            }
            getSystemService(NotificationManager::class.java).notify(download.request.id, 141,
                notification.withDownloadTitle(title))
        }
    }

    override fun onCreate() {
        super.onCreate()
        getDownloadManager().addListener(completionListener)
    }

    override fun onDestroy() {
        getDownloadManager().removeListener(completionListener)
        super.onDestroy()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(this, 140,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    override fun getDownloadManager(): DownloadManager = NicoDownloads.manager(this)
    override fun getScheduler(): Scheduler? = if (Build.VERSION.SDK_INT < 31) PlatformScheduler(this, 142) else null
    override fun getForegroundNotification(downloads: List<Download>, notMetRequirements: Int): Notification {
        val active = downloads.sortedBy { if (it.state == Download.STATE_DOWNLOADING) 0 else 1 }
        val title = active.firstOrNull()?.let { NicoDownloads.decodeVideo(it.request)?.title }
        val message = if (active.size > 1) title?.let { "$it ほか ${active.size - 1} 件" } else title
        return DownloadNotificationHelper(this, "nico_offline").buildProgressNotification(
            this, R.drawable.ic_download, openApp(), message, downloads, notMetRequirements,
        ).withDownloadTitle(message)
    }

    private fun Notification.withDownloadTitle(title: String?): Notification =
        if (title.isNullOrBlank()) this
        else Notification.Builder.recoverBuilder(this@NicoDownloadService, this).setContentText(title).build()
}

