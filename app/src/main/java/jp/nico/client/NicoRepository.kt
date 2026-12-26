package jp.nico.client

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.StreamKey
import androidx.media3.common.util.UnstableApi
import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.bulletComments.BulletCommentsInfoItem
import org.schabi.newpipe.extractor.bulletComments.BulletCommentsInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AntiBotException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.services.niconico.NiconicoService
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper
import org.schabi.newpipe.extractor.services.niconico.extractors.NiconicoWatchDataCache
import org.schabi.newpipe.extractor.services.niconico.extractors.NicoArchivedComment
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Video(
    val id: String,
    val title: String = id,
    val author: String = "",
    val image: String = "",
    val duration: Long = -1,
    val views: Long = -1,
    val postedAt: Long = -1,
) {
    val url: String get() = NiconicoService.WATCH_URL + id
    internal val displayTitle: String get() = title.replace(titleLineBreaks, " ").trim().ifBlank { id }

    companion object {
        private val idPattern = Regex("(?:[a-z]{2})?[0-9]{1,20}")
        private val titleLineBreaks = Regex("[ \\t]*[\\r\\n\\u2028\\u2029]+[ \\t]*")

        fun fromInput(input: String): Video? {
            val value = input.trim()
            if (idPattern.matches(value)) return Video(value)
            val uri = Uri.parse(value)
            if (uri.scheme != "https" && uri.scheme != "http") return null
            val parts = uri.pathSegments
            val id = when (uri.host?.lowercase()) {
                "www.nicovideo.jp", "nicovideo.jp", "sp.nicovideo.jp" ->
                    parts.getOrNull(1)?.takeIf { parts.size == 2 && parts[0] == "watch" }
                "nico.ms" -> parts.singleOrNull()
                else -> null
            }
            return id?.takeIf(idPattern::matches)?.let { Video(it) }
        }
    }
}

data class Results(val videos: List<Video>, val next: Int?, val total: Int? = null, val latestAdditionAt: Long = 0)
data class Genre(val id: String, val label: String)
internal enum class RankingPeriod(val label: String) {
    Hour("毎時"), Day("24時間"), Week("週間"), Month("月間"), All("全期間");

    fun start(now: OffsetDateTime): OffsetDateTime? = when (this) {
        Hour -> now.minusHours(1)
        Day -> now.minusHours(24)
        Week -> now.minusWeeks(1)
        Month -> now.minusMonths(1)
        All -> null
    }
}

enum class SearchType(val label: String, val path: String) {
    Keyword("キーワード", "search"), Tag("タグ", "tag"), Direct("動画ID", ""),
}

enum class SearchSort(val label: String, val code: String) {
    Popular("人気順", "h"), Newest("新着順", "f"), Views("再生数順", "v"),
}

data class SearchRequest(val query: String, val type: SearchType, val sort: SearchSort)
@OptIn(UnstableApi::class)
data class MediaTrack(
    val url: String, val headers: Map<String, String>, val offline: Boolean = false,
    val streamKeys: List<StreamKey> = emptyList(),
)
data class Publisher(val id: String, val name: String, val image: String, val channel: Boolean) {
    val url: String get() = (if (channel) NiconicoService.CHANNEL_URL else NiconicoService.USER_URL) + id
}

data class PublisherProfile(val publisher: Publisher, val description: String, val followers: Long)
enum class PublisherSort(val label: String, val apiKey: String, val rssKey: String, val descending: Boolean) {
    Newest("新着順", "registeredAt", "f", true),
    MostViewed("再生数順", "viewCount", "v", true),
    Oldest("古い順", "registeredAt", "f", false),
}
data class NicoPlaylist(val id: String, val title: String, val image: String, val count: Int, val series: Boolean) {
    val url: String get() = "https://www.nicovideo.jp/${if (series) "series" else "mylist"}/$id"
}
internal data class PublisherCursor(val extractor: ListExtractor<out InfoItem>, val page: Page)
internal data class PublisherVideos(val videos: List<Video>, val next: PublisherCursor?)
internal data class PublisherListing(val profile: PublisherProfile, val uploads: PublisherVideos)
internal data class PlaylistListing(val title: String, val uploads: PublisherVideos)
data class VideoDetails(
    val video: Video,
    val description: String,
    val authorImage: String,
    val publisher: Publisher?,
    val genre: String,
    val tags: List<String>,
)
internal data class VideoLike(val count: Long = -1, val liked: Boolean? = null)
internal data class WatchPage(val details: VideoDetails, val data: JsonObject, val like: VideoLike)
internal class NicoLikesLoginRequired : IOException("Niconico login is required")
data class VideoComment(val timeMs: Long, val text: String, val color: Int, val placement: String)

object NicoRepository {
    private val service = ServiceList.NicoNico
    private val downloader = NicoDownloader()
    private val commentsLock = Mutex()
    private val likesUrl = "https://nvapi.nicovideo.jp/v1/users/me/likes".toHttpUrl()
    private val snapshotUrl = "https://snapshot.search.nicovideo.jp/api/v2/snapshot/video/contents/search".toHttpUrl()
    @Volatile private var snapshotWindow: Pair<Long, OffsetDateTime>? = null

    init {
        NewPipe.init(downloader, NiconicoService.LOCALE)
    }

    internal suspend fun rankingGenres(): List<Genre> = runInterruptible(Dispatchers.IO) {
        val html = downloader.get(NiconicoService.DAILY_TREND_URL, NiconicoService.LOCALE).requireSuccess().responseBody()
        val result = NicoPageParser.ranking(html)
        result.genres().map { Genre(it.id(), it.label()) }
    }

    internal suspend fun ranking(genre: Genre, period: RankingPeriod): List<Video> = runInterruptible(Dispatchers.IO) {
        val url = snapshotUrl.newBuilder().addQueryParameter("q", "")
            .addQueryParameter("targets", "title")
            .addQueryParameter("fields", "contentId,title,viewCounter,lengthSeconds,thumbnailUrl,startTime")
            .addQueryParameter("_sort", "-viewCounter")
            .addQueryParameter("_limit", "100")
            .addQueryParameter("_context", "Nicorier")
        if (period != RankingPeriod.All) {
            val latest = latestSnapshotPost()
            period.start(latest)?.let { from ->
                url.addQueryParameter("filters[startTime][gte]", from.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                url.addQueryParameter("filters[startTime][lte]", latest.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            }
        }
        val tag = when (genre.id) {
            "dshv5do5" -> "VOCALOID"
            "wnm2mhv0" -> "ソフトウェアトーク"
            "1ya6bnqd", "6yuf530c", "6r5jr8nd", "p1acxuoz", "6mkdo4xd" -> genre.label
            else -> null
        }
        if (tag != null) {
            url.addQueryParameter("filters[tagsExact][0]", tag)
        } else if (genre.id != "all") {
            val snapshotGenre = when (genre.id) {
                "8kjl94d9" -> "エンターテイメント"
                "wq76qdin" -> "音楽・サウンド"
                else -> genre.label
            }
            url.addQueryParameter("filters[genre][0]", snapshotGenre)
        }
        snapshotRows(url.build()).filterIsInstance<JsonObject>().mapNotNull { row ->
            val id = row.getString("contentId").orEmpty().takeIf(String::isNotBlank) ?: return@mapNotNull null
            val postedAt = runCatching { OffsetDateTime.parse(row.getString("startTime")).toEpochSecond() }.getOrDefault(-1L)
            Video(id, row.getString("title", id), image = row.getString("thumbnailUrl", ""),
                duration = row.getLong("lengthSeconds", -1L), views = row.getLong("viewCounter", -1L), postedAt = postedAt)
        }
    }

    private fun latestSnapshotPost(): OffsetDateTime {
        val now = android.os.SystemClock.elapsedRealtime()
        snapshotWindow?.let { (checked, latest) -> if (now - checked < 5 * 60_000L) return latest }
        val url = snapshotUrl.newBuilder().addQueryParameter("q", "").addQueryParameter("targets", "title")
            .addQueryParameter("fields", "startTime").addQueryParameter("_sort", "-startTime")
            .addQueryParameter("_limit", "1").addQueryParameter("_context", "Nicorier").build()
        val latest = OffsetDateTime.parse(snapshotRows(url).getObject(0).getString("startTime"))
        snapshotWindow = now to latest
        return latest
    }

    private fun snapshotRows(url: okhttp3.HttpUrl): JsonArray {
        val body = downloader.get(url.toString(), NiconicoService.LOCALE).requireSuccess().responseBody()
        val result = JsonParser.`object`().from(body)
        if (result.getObject("meta").getInt("status") != 200 || !result.has("data")) {
            throw IOException("Niconico snapshot ranking is unavailable")
        }
        return result.getArray("data")
    }

    suspend fun search(request: SearchRequest, page: Int = 1): Results = runInterruptible(Dispatchers.IO) {
        require(request.type != SearchType.Direct)
        val url = NiconicoService.BASE_URL.toHttpUrl().newBuilder()
            .addPathSegment(request.type.path)
            .addPathSegment(request.query)
            .addQueryParameter("sort", request.sort.code)
            .addQueryParameter("order", "d")
            .addQueryParameter("page", page.toString())
            .build()
        val html = downloader.get(url.toString(), NiconicoService.LOCALE).requireSuccess().responseBody()
        val result = NicoPageParser.list(html, "\$getSearchVideoV2")
        Results(result.videos().map { it.toVideo() }, (page + 1).takeIf { result.hasNext() })
    }

    internal suspend fun searchCandidates(query: String): List<String> {
        val url = "https://sug.search.nicovideo.jp/suggestion/expand/".toHttpUrl()
            .newBuilder().addPathSegment(query).build()
        val response = suspendCancellableCoroutine { continuation ->
            val call = downloader.getAsync(url.toString(), object : Downloader.AsyncCallback {
                override fun onSuccess(response: Response) { continuation.resume(response) }
                override fun onError(error: Exception) { continuation.resumeWithException(error) }
            })
            continuation.invokeOnCancellation { call.cancel() }
        }
        return JsonParser.`object`().from(response.requireSuccess().responseBody())
            .getArray("candidates").filterIsInstance<String>().map { it.trim() }.filter { it.isNotEmpty() }
    }

    internal suspend fun watchPage(video: Video): WatchPage = runInterruptible(Dispatchers.IO) {
        val cache = NiconicoWatchDataCache()
        val data = try {
            cache.refreshAndGetWatchData(downloader, video.id)
        } catch (cause: Exception) {
            if (cause is AntiBotException || cause is InterruptedException) throw cause
            val response = cache.lastResponse ?: throw cause
            throw WatchAccess.fromWatchFailure(response, cause)?.let(::WatchAccessException) ?: cause
        }
        val info = NicoPageParser.watchInfo(data, video.id)
        val parsed = info.video().toVideo()
        val row = parsed.copy(
            author = parsed.author.ifBlank { video.author },
            postedAt = parsed.postedAt.takeIf { it >= 0 } ?: video.postedAt,
        )
        val authorId = if (info.channel()) {
            info.authorId().removePrefix("ch").takeIf { it.matches(Regex("[0-9]+")) }?.let { "ch$it" }
        } else {
            info.authorId().takeIf { it.matches(Regex("[0-9]+")) }
        }
        val publisher = authorId?.let { Publisher(it, row.author, info.authorImage(), info.channel()) }
        WatchPage(VideoDetails(row, info.description(), info.authorImage(), publisher, info.genre(), info.tags()), data,
            VideoLike(info.likeCount(), info.liked()))
    }

    suspend fun accountViewer(): NicoViewer? = runInterruptible(Dispatchers.IO) {
        if (!NicoAccountSession.hasSession()) return@runInterruptible null
        val response = downloader.get("https://nvapi.nicovideo.jp/v1/users/me",
            NiconicoService.getMylistHeaders(), NiconicoService.LOCALE)
        if (response.responseCode() == 401) return@runInterruptible null
        val data = JsonParser.`object`().from(response.requireSuccess().responseBody()).getObject("data")
        val user = if (data.has("user")) data.getObject("user") else data
        NicoViewer(
            user["id"]?.toString().orEmpty(),
            user.getString("nickname", user.getString("name", "")),
            user.getObject("icons").getString("large", user.getString("iconUrl", "")),
        )
    }

    internal suspend fun likedVideos(page: Int): Results {
        val size = 30
        val url = likesUrl.newBuilder().addQueryParameter("page", page.toString())
            .addQueryParameter("pageSize", size.toString()).build()
        val data = requestLikes(url, "GET")
        val rows = NicoPageParser.likedVideos(data, page, size)
        return Results(rows.videos().map { it.toVideo() }, (page + 1).takeIf { rows.hasNext() },
            data.getInt("totalCount", -1).takeIf { it >= 0 }, NicoPageParser.latestLikedAt(data))
    }

    internal suspend fun setVideoLike(id: String, liked: Boolean): VideoLike {
        val url = likesUrl.newBuilder().addPathSegment("items").addQueryParameter("videoId", id).build()
        val data = requestLikes(url, if (liked) "POST" else "DELETE")
        return VideoLike(
            count = data.getLong("count", data.getLong("likeCount", -1)),
            liked = (data["isLiked"] as? Boolean) ?: liked,
        )
    }

    private suspend fun requestLikes(url: okhttp3.HttpUrl, method: String): JsonObject {
        if (!NicoAccountSession.hasSession()) throw NicoLikesLoginRequired()
        val response = suspendCancellableCoroutine<Response> { continuation ->
            val request = Request.newBuilder().url(url.toString()).httpMethod(method)
                .headers(NiconicoService.getMylistHeaders()).localization(NiconicoService.LOCALE)
                .setHeader("X-Request-With", "https://www.nicovideo.jp")
                .followRedirects(false).build()
            val call = downloader.executeAsync(request, object : Downloader.AsyncCallback {
                override fun onSuccess(response: Response) { continuation.resume(response) }
                override fun onError(error: Exception) { continuation.resumeWithException(error) }
            })
            continuation.invokeOnCancellation { call.cancel() }
        }
        if (response.responseCode() == 401) throw NicoLikesLoginRequired()
        val body = response.requireSuccess().responseBody()
        if (body.isBlank()) return JsonObject()
        val payload = JsonParser.`object`().from(body)
        val status = payload.getObject("meta").getInt("status", response.responseCode())
        if (status == 401) throw NicoLikesLoginRequired()
        if (status !in 200..299) throw IOException("Niconico likes HTTP $status")
        return payload.getObject("data")
    }

    internal suspend fun publisher(publisher: Publisher, sort: PublisherSort): PublisherListing = runInterruptible(Dispatchers.IO) {
        val extractor = service.getChannelExtractor(publisher.url)
        extractor.fetchPage()
        val page = if (sort == PublisherSort.Newest) {
            extractor.initialPage
        } else if (publisher.channel) {
            val order = if (sort.descending) "d" else "a"
            extractor.getPage(Page("${publisher.url}/video?rss=2.0&sort=${sort.rssKey}&order=$order&page=1"))
        } else {
            val order = if (sort.descending) "desc" else "asc"
            extractor.getPage(Page("https://nvapi.nicovideo.jp/v3/users/${publisher.id}/videos" +
                "?sortKey=${sort.apiKey}&sortOrder=$order&sensitiveContents=mask&pageSize=100&page=1"))
        }
        val profile = publisher.copy(
            name = extractor.name.orEmpty().ifBlank { publisher.name },
            image = extractor.avatarUrl.orEmpty().ifBlank { publisher.image },
        )
        PublisherListing(
            PublisherProfile(profile, extractor.description.orEmpty(), extractor.subscriberCount),
            PublisherVideos(page.items.mapNotNull { it.toVideo() }, page.nextPage?.let { PublisherCursor(extractor, it) }),
        )
    }

    internal suspend fun publisherMore(cursor: PublisherCursor): PublisherVideos = runInterruptible(Dispatchers.IO) {
        val page = cursor.extractor.getPage(cursor.page)
        val videos = page.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideo() }
        PublisherVideos(videos, page.nextPage?.takeIf { videos.isNotEmpty() }?.let { PublisherCursor(cursor.extractor, it) })
    }

    suspend fun playlists(publisher: Publisher): List<NicoPlaylist> = runInterruptible(Dispatchers.IO) {
        if (publisher.channel) {
            val html = downloader.get(publisher.url).requireSuccess().responseBody()
            val links = Jsoup.parse(html, publisher.url).select("a[href]")
            val route = Regex("/(mylist|series)/([0-9]+)")
            links.mapNotNull { link ->
                val url = link.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
                if (url.host != "www.nicovideo.jp") return@mapNotNull null
                val match = route.matchEntire(url.encodedPath) ?: return@mapNotNull null
                NicoPlaylist(match.groupValues[2], link.text().ifBlank { "プレイリスト" }, "", -1,
                    match.groupValues[1] == "series")
            }.distinctBy { it.url }
        } else {
            val base = "https://nvapi.nicovideo.jp/v1/users/${publisher.id}"
            fun request(path: String): JsonObject = JsonParser.`object`().from(
                downloader.get("$base/$path", NiconicoService.getMylistHeaders()).requireSuccess().responseBody(),
            ).getObject("data")
            fun parse(item: JsonObject, series: Boolean): NicoPlaylist? {
                val id = item["id"]?.toString()?.takeIf { it.matches(Regex("[0-9]+")) } ?: return null
                val title = item.getString(if (series) "title" else "name") ?: return null
                val image = item.getString("thumbnailUrl", "").ifBlank {
                    item.getArray("sampleItems").filterIsInstance<JsonObject>().firstOrNull()
                        ?.getObject("video")?.getObject("thumbnail")?.getString("url", "").orEmpty()
                }
                return NicoPlaylist(id, title, image, item.getInt("itemsCount", -1), series)
            }
            val mylists = request("mylists?sampleItemCount=3").getArray("mylists")
            val result = mylists.filterIsInstance<JsonObject>().mapNotNull { parse(it, false) }.toMutableList()
            var page = 1
            do {
                val data = request("series?page=$page&pageSize=100")
                val items = data.getArray("items")
                result += items.filterIsInstance<JsonObject>().mapNotNull { parse(it, true) }
                page++
            } while (items.size == 100 && (page - 1) * 100 < data.getInt("totalCount"))
            result.distinctBy { it.url }
        }
    }

    internal suspend fun playlistListing(playlist: NicoPlaylist): PlaylistListing = runInterruptible(Dispatchers.IO) {
        val extractor = service.getPlaylistExtractor(playlist.url)
        extractor.fetchPage()
        val page = extractor.initialPage
        val videos = PublisherVideos(page.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideo() },
            page.nextPage?.let { PublisherCursor(extractor, it) })
        val title = try {
            extractor.name.orEmpty().ifBlank { playlist.title }
        } catch (_: ParsingException) {
            playlist.title
        }
        PlaylistListing(title, videos)
    }

    suspend fun related(video: Video): List<Video> = runInterruptible(Dispatchers.IO) {
        val response = downloader.get(NiconicoService.RELATED_ITEMS_URL + video.id, NiconicoService.LOCALE)
            .requireSuccess()
        NicoPageParser.recommendations(response.responseBody(), video.id).map { it.toVideo() }
    }

    internal suspend fun stream(page: WatchPage): MediaTrack = runInterruptible(Dispatchers.IO) {
        val media = page.data.getObject("media")
        val contents = media.getObject(if (media.has("contents")) "contents" else "domand")
        fun available(type: String): List<String> = contents.getArray(type)
            .filterIsInstance<JsonObject>()
            .filter { it.getBoolean("isAvailable") }
            .mapNotNull { it.getString("id")?.takeIf(String::isNotBlank) }

        val audio = available("audios").firstOrNull()
        val videos = available("videos")
        if (audio == null || videos.isEmpty()) {
            throw WatchAccess.fromData(page.data)?.let(::WatchAccessException)
                ?: IOException("No available media tracks")
        }
        val payload = JsonWriter.string(mapOf("outputs" to videos.map { listOf(it, audio) }))
        val accessKey = media.getString("accessRightKey") ?: contents.getString("accessRightKey")
            ?: throw (WatchAccess.fromData(page.data)?.let(::WatchAccessException)
                ?: IOException("Missing playback access key"))
        val client = page.data.getObject("client")
        val trackId = client.getString("watchTrackId") ?: throw IOException("Missing watch identifier")
        val url = "https://nvapi.nicovideo.jp/v1/watch/".toHttpUrl().newBuilder()
            .addPathSegment(page.details.video.id)
            .addPathSegments("access-rights/hls")
            .addQueryParameter("actionTrackId", trackId)
            .build()
        val headers = NiconicoService.getStreamSourceHeaders(accessKey)
        client.getString("nicosid")?.takeIf(String::isNotBlank)?.let { headers["Cookie"] = listOf("nicosid=$it") }
        val response = downloader.post(url.toString(), headers, payload.toByteArray(Charsets.UTF_8))
        if (response.responseCode() !in 200..299) {
            NiconicoServiceParsingHelper.throwIfBlocked(response)
            WatchAccess.fromStreamFailure(response, page.data)?.let { throw WatchAccessException(it) }
            response.requireSuccess()
        }
        val master = JsonParser.`object`().from(response.responseBody()).getObject("data")
            .getString("contentUrl")?.toHttpUrlOrNull()
            ?: throw IOException("Missing HLS manifest")
        if (!master.isHttps || !master.host.endsWith(".nicovideo.jp")) {
            throw IOException("Unexpected HLS origin")
        }
        val cookie = response.responseHeaders().entries
            .filter { it.key.equals("Set-Cookie", ignoreCase = true) }
            .flatMap { it.value }
            .map { it.substringBefore(';') }
            .firstOrNull { it.startsWith("domand_bid=") }
            .orEmpty()
        val playbackHeaders = NiconicoService.getStreamHeaders(cookie)
            .filterKeys { it != "Accept-Encoding" && it != "Connection" && (it != "Cookie" || cookie.isNotEmpty()) }
            .mapValues { it.value.joinToString(", ") }
        MediaTrack(master.toString(), playbackHeaders)
    }

    internal suspend fun comments(
        watch: WatchPage, archivePages: Int, publishRecent: (List<VideoComment>) -> Unit,
    ): List<VideoComment> = withContext(Dispatchers.Default) {
        val video = watch.details.video
        val source = watch.data.getObject("comment").getObject("nvComment")
        val endpoint = source.getString("server", "").toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.port == 443 && it.host in setOf("public.nvcomment.nicovideo.jp", "nvcomment.nicovideo.jp")
        }?.newBuilder()?.encodedPath("/v1/threads")?.query(null)?.fragment(null)?.build()
            ?: return@withContext extractorComments(video)
        var key = source.getString("threadKey", "").takeIf { it.isNotBlank() }
            ?: return@withContext extractorComments(video)
        val params = source.getObject("params")
        val targets = params.getArray("targets").filterIsInstance<JsonObject>()
        if (targets.isEmpty()) return@withContext extractorComments(video)

        var refreshedKey = false
        suspend fun fetchThreads(batch: List<JsonObject>, before: Long? = null): List<CommentThread> {
            try {
                return requestCommentThreads(endpoint, key, params, batch, before)
            } catch (e: CommentTokenExpired) {
                if (refreshedKey || !NicoAccountSession.hasSession()) throw e
                refreshedKey = true
                delay(1_000)
                key = requestCommentThreadKey(video.id)
                delay(1_000)
                return requestCommentThreads(endpoint, key, params, batch, before)
            }
        }
        val recent = try {
            fetchThreads(targets)
        } catch (e: CancellationException) {
            throw e
        } catch (e: CommentRateLimited) {
            throw e
        } catch (_: Exception) {
            return@withContext extractorComments(video)
        }
        val collected = linkedMapOf<String, JsonObject>()
        recent.forEach { thread -> thread.comments.forEach { collected.putIfAbsent(thread.commentKey(it), it) } }
        val initialSize = collected.size
        val initial = decodeComments(video, collected.values)
        withContext(Dispatchers.Main.immediate) { publishRecent(initial) }
        if (!NicoAccountSession.hasSession()) return@withContext initial

        // Port of comment-zouryou's per-thread 'when' pagination (MIT, Copyright (c) 2022 tanbatu).
        // https://github.com/tanbatu/comment-zouryou/blob/master/scripts/comment-loader.js
        val remaining = ArrayDeque<Pair<JsonObject, Long>>()
        for (target in targets.sortedBy { it.getString("fork") != "main" }) {
            val thread = recent.firstOrNull { it.matches(target) } ?: continue
            thread.archiveCursor?.let { remaining.addLast(target to it) }
        }
        var requests = 0
        while (remaining.isNotEmpty() && requests < archivePages && NicoAccountSession.hasSession()) {
            val (target, before) = remaining.removeFirst()
            requests++
            delay(1_000)
            val older = try {
                fetchThreads(listOf(target), before).firstOrNull { it.matches(target) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                break
            } ?: continue
            val previousSize = collected.size
            older.comments.forEach { collected.putIfAbsent(older.commentKey(it), it) }
            val oldest = older.archiveCursor
            if (oldest != null && oldest < before && previousSize < collected.size) {
                remaining.addLast(target to oldest)
            }
        }
        if (collected.size == initialSize) initial else decodeComments(video, collected.values)
    }

    private data class CommentThread(val id: String, val fork: String, val comments: List<JsonObject>) {
        val archiveCursor: Long?
            get() {
                val first = comments.minByOrNull { it.getLong("no", Long.MAX_VALUE) } ?: return null
                if (first.getLong("no", Long.MAX_VALUE) <= 1) return null
                return try {
                    OffsetDateTime.parse(first.getString("postedAt", "")).toEpochSecond()
                } catch (_: DateTimeParseException) {
                    null
                }
            }

        fun matches(target: JsonObject): Boolean = id == target["id"]?.toString() && fork == target.getString("fork")

        fun commentKey(comment: JsonObject): String =
            "$id:$fork:${comment["no"] ?: comment["id"]?.toString()?.takeIf(String::isNotBlank) ?: comment}"
    }

    private class CommentRateLimited : IOException("Niconico comment requests are rate limited")
    private class CommentTokenExpired : IOException("Niconico comment thread key expired")

    private suspend fun requestCommentThreadKey(videoId: String): String {
        val url = "https://nvapi.nicovideo.jp/v1/comment/keys/thread".toHttpUrl().newBuilder()
            .addQueryParameter("videoId", videoId).build()
        val request = Request.newBuilder().url(url.toString()).httpMethod("GET")
            .setHeader("X-Frontend-Id", "6").setHeader("X-Frontend-Version", "0")
            .setHeader("Origin", "https://www.nicovideo.jp").setHeader("Referer", "https://www.nicovideo.jp/")
            .followRedirects(false).build()
        val response = executeCommentRequest(request)
        if (response.responseCode() == 429) throw CommentRateLimited()
        return JsonParser.`object`().from(response.requireSuccess().responseBody()).getObject("data")
            .getString("threadKey", "").takeIf(String::isNotBlank) ?: throw CommentTokenExpired()
    }

    private suspend fun requestCommentThreads(
        endpoint: okhttp3.HttpUrl, key: String, params: JsonObject, targets: List<JsonObject>, before: Long? = null,
    ): List<CommentThread> {
        val requestParams = JsonObject().apply {
            putAll(params)
            put("targets", JsonArray().apply { addAll(targets) })
        }
        val payload = JsonObject().apply {
            put("threadKey", key)
            put("params", requestParams)
            put("additionals", JsonObject().apply {
                put("res_from", -1_000)
                if (before != null) put("when", before)
            })
        }
        val request = Request.newBuilder().url(endpoint.toString()).httpMethod("POST")
            .setHeader("X-Frontend-Id", "6").setHeader("X-Frontend-Version", "0")
            .setHeader("X-Client-Os-Type", "others").setHeader("Content-Type", "text/plain;charset=UTF-8")
            .setHeader("Origin", "https://www.nicovideo.jp").setHeader("Referer", "https://www.nicovideo.jp/")
            .dataToSend(JsonWriter.string(payload).toByteArray()).followRedirects(false).build()
        val response = executeCommentRequest(request)
        if (response.responseCode() == 429) throw CommentRateLimited()
        val result = JsonParser.`object`().from(response.responseBody())
        when (result.getObject("meta").getString("errorCode")) {
            "TOO_MANY_REQUESTS" -> throw CommentRateLimited()
            "EXPIRED_TOKEN" -> throw CommentTokenExpired()
        }
        response.requireSuccess()
        val data = result.getObject("data")
        if (!data.has("threads")) throw IOException("Niconico comment threads are missing")
        return data.getArray("threads").filterIsInstance<JsonObject>().map { thread ->
            CommentThread(thread["id"]?.toString().orEmpty(), thread.getString("fork", ""),
                thread.getArray("comments").filterIsInstance<JsonObject>())
        }
    }

    private suspend fun executeCommentRequest(request: Request): Response =
        suspendCancellableCoroutine { continuation ->
            val call = downloader.executeAsync(request, object : Downloader.AsyncCallback {
                override fun onSuccess(response: Response) { continuation.resume(response) }
                override fun onError(error: Exception) { continuation.resumeWithException(error) }
            })
            continuation.invokeOnCancellation { call.cancel() }
        }

    private fun decodeComments(video: Video, items: Collection<JsonObject>): List<VideoComment> {
        val collector = BulletCommentsInfoItemsCollector(service.serviceId)
        return items.mapNotNull { item ->
            try {
                collector.extract(NicoArchivedComment(item, video.url)).toVideoComment()
            } catch (_: ParsingException) {
                null
            }
        }.sortedBy(VideoComment::timeMs)
    }

    private fun BulletCommentsInfoItem.toVideoComment(): VideoComment? {
        val text = commentText?.trim().orEmpty()
        val time = duration?.toMillis() ?: return null
        if (text.isEmpty() || time < 0) return null
        return VideoComment(time, text, argbColor, position?.name.orEmpty())
    }

    private suspend fun extractorComments(video: Video): List<VideoComment> = commentsLock.withLock {
        runInterruptible(Dispatchers.IO) {
            val extractor = service.getBulletCommentsExtractor(video.url)
            try {
                extractor.fetchPage()
                extractor.initialPage.items.mapNotNull { it.toVideoComment() }.sortedBy(VideoComment::timeMs)
            } finally {
                extractor.disconnect()
            }
        }
    }

    private fun Response.requireSuccess(): Response {
        NiconicoServiceParsingHelper.throwIfBlocked(this)
        if (responseCode() !in 200..299) throw IOException("Niconico HTTP ${responseCode()}")
        return this
    }

    private fun NicoPageParser.VideoRow.toVideo() = Video(id(), title(), author(), image(), duration(), views(), postedAt())

    private fun StreamInfoItem.toVideo(): Video? {
        val id = Video.fromInput(url)?.id ?: return null
        return Video(id, name.orEmpty().ifBlank { id }, uploaderName.orEmpty(), thumbnailUrl.orEmpty(),
            duration, viewCount, uploadDate?.offsetDateTime()?.toEpochSecond() ?: -1)
    }
}

private class NicoDownloader : Downloader() {
    private val desktopAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Gecko/20100101 Firefox/119.0"
    private val client = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val cookies = NicoAccountSession.requestCookies(request.url, request.headers("Cookie"))
            val signedIn = cookies.any(NicoAccountSession::isSessionCookie)
            val builder = request.newBuilder().removeHeader("Cookie")
            if (cookies.isNotEmpty()) builder.header("Cookie", cookies.joinToString("; "))
            if (signedIn && request.url.host == "www.nicovideo.jp" && request.url.pathSegments.firstOrNull() == "watch") {
                builder.header("User-Agent", desktopAgent)
            }
            val result = chain.proceed(builder.build())
            if (signedIn) NicoAccountSession.acceptSessionCookies(request.url, result.headers("Set-Cookie"))
            result
        }.build()
    private val withoutRedirects = client.newBuilder().followRedirects(false).build()

    private fun call(request: Request): Call {
        val method = request.httpMethod()
        val headers = request.headers()
        val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }
            ?.value?.firstOrNull()?.toMediaTypeOrNull() ?: "application/json".toMediaType()
        val data = request.dataToSend()?.toRequestBody(contentType)
        val body = if (data == null && method in setOf("POST", "PUT", "PATCH")) ByteArray(0).toRequestBody() else data
        val builder = okhttp3.Request.Builder().url(request.url()).method(method, body)
            .header("User-Agent", desktopAgent)
        headers.forEach { (name, values) ->
            // OkHttp negotiates gzip and returns the decompressed payload.
            if (!name.equals("Accept-Encoding", ignoreCase = true)) {
                builder.removeHeader(name)
                values.forEach { builder.addHeader(name, it) }
            }
        }
        return (if (request.followRedirects()) client else withoutRedirects).newCall(builder.build())
    }

    override fun execute(request: Request): Response = call(request).execute().use { it.toExtractorResponse() }

    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall {
        val call = call(request)
        val handle = CancellableCall(call)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                try { callback.onError(e) } finally { handle.setFinished() }
            }

            override fun onResponse(call: Call, response: okhttp3.Response) {
                try {
                    response.use { callback.onSuccess(it.toExtractorResponse()) }
                } catch (e: Exception) {
                    callback.onError(e)
                } finally {
                    handle.setFinished()
                }
            }
        })
        return handle
    }

    private fun okhttp3.Response.toExtractorResponse(): Response {
        val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
        val bytes = body.bytes()
        return Response(code, message, headers.toMultimap(), bytes.toString(charset), bytes, request.url.toString())
    }
}

