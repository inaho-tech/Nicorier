package jp.nico.client

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data object Failed : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

internal data class SavedPlaylist(
    val id: String,
    val name: String,
    val videos: List<Video> = emptyList(),
    val lastVideoAddition: Long = 0,
)

internal enum class SavedPlaylistSort(val label: String) {
    RecentlyAdded("追加が新しい順"),
    NameAscending("名前順（昇順）"),
    NameDescending("名前順（降順）"),
}

internal enum class FollowingSort(val label: String) {
    NameAscending("名前順（昇順）"),
    NameDescending("名前順（降順）"),
    Newest("フォローが新しい順"),
    Oldest("フォローが古い順"),
}
internal enum class CommentDensity(val label: String, val lanes: Int, val archivePages: Int) {
    Low("少なめ", 4, 3),
    Standard("標準", 10, 6),
    High("多め", 14, 8),
    Maximum("最大", 18, 10),
    All("コメント増量", 18, 0);
}

internal fun commentMultiplierLabel(multiplier: Int) = "${multiplier}倍"
private data class PlaybackSnapshot(val video: Video, val positionMs: Long, val offline: Boolean)

internal enum class PlaybackRepeatMode(val label: String, val icon: Int) {
    Off("ループなし", R.drawable.ic_repeat),
    All("ループ", R.drawable.ic_repeat_on),
    One("1本リピート", R.drawable.ic_repeat_one);

    val next: PlaybackRepeatMode get() = entries[(ordinal + 1) % entries.size]
}

internal data class PlaybackPlaylist(
    val key: String,
    val title: String,
    val videos: List<Video>,
    val next: PublisherCursor? = null,
    val totalCount: Int = -1,
    val offlineOnly: Boolean = false,
)
private data class PlaylistAdvanceRequest(val videoId: String, val automatic: Boolean)
private val overallRankingGenre = Genre("all", "総合")

class NicoViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("library", Context.MODE_PRIVATE)

    internal var startupRankingGenre by mutableStateOf(
        Genre(
            prefs.getString("startupRankingGenreId", null) ?: overallRankingGenre.id,
            prefs.getString("startupRankingGenreLabel", null) ?: overallRankingGenre.label,
        ),
    )
        private set
    var ranking by mutableStateOf<Load<List<Video>>>(Load.Idle)
        private set
    var rankingGenre by mutableStateOf(startupRankingGenre)
        private set
    internal var startupRankingPeriod by mutableStateOf(
        RankingPeriod.entries.firstOrNull { it.name == prefs.getString("startupRankingPeriod", null) } ?: RankingPeriod.Day,
    )
        private set
    internal var rankingPeriod by mutableStateOf(startupRankingPeriod)
        private set
    var genres by mutableStateOf(rankingGenresWithDefaults(readRankingGenres()))
        private set
    var results by mutableStateOf<Load<List<Video>>>(Load.Idle)
        private set
    var query by mutableStateOf("")
        private set
    var searchType by mutableStateOf(SearchType.Keyword)
        private set
    var searchSort by mutableStateOf(SearchSort.Popular)
        private set
    var searchInputError by mutableStateOf(false)
        private set
    var submittedSearch by mutableStateOf<SearchRequest?>(null)
        private set
    var recentSearches by mutableStateOf(readSearches())
        private set
    var hasNext by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var pageFailed by mutableStateOf(false)
        private set

    var selected by mutableStateOf<Video?>(null)
        private set
    var watchExpanded by mutableStateOf(false)
        private set
    var details by mutableStateOf<VideoDetails?>(null)
        private set
    var watch by mutableStateOf<Load<MediaTrack>>(Load.Idle)
        private set
    var watchIssue by mutableStateOf<WatchIssue?>(null)
        private set
    var account by mutableStateOf<Load<NicoViewer?>>(Load.Idle)
        private set
    internal var watchLike by mutableStateOf(VideoLike())
        private set
    internal var changingLike by mutableStateOf(false)
        private set
    internal var likeLoginPrompt by mutableStateOf(false)
        private set
    internal var likeMessage by mutableStateOf<String?>(null)
        private set
    internal var likedVideos by mutableStateOf<Load<Results>>(Load.Idle)
        private set
    internal var likedPlaylistLastAddition by mutableLongStateOf(0L)
        private set
    internal var likesNeedLogin by mutableStateOf(false)
        private set
    internal val canShowLikedVideos: Boolean
        get() = (account as? Load.Ready)?.value != null && !likesNeedLogin
    internal var loadingMoreLikes by mutableStateOf(false)
        private set
    internal var moreLikesFailed by mutableStateOf(false)
        private set
    var loginOpen by mutableStateOf(false)
        private set
    var loginChecking by mutableStateOf(false)
        private set
    var loginError by mutableStateOf<String?>(null)
        private set
    var comments by mutableStateOf<Load<List<VideoComment>>>(Load.Idle)
        private set
    var related by mutableStateOf<Load<List<Video>>>(Load.Idle)
        private set
    var publisher by mutableStateOf<Publisher?>(null)
        private set
    internal var publisherListing by mutableStateOf<Load<PublisherListing>>(Load.Idle)
        private set
    var loadingPublisherMore by mutableStateOf(false)
        private set
    var publisherMoreFailed by mutableStateOf(false)
        private set
    var publisherSort by mutableStateOf(PublisherSort.Newest)
        private set
    var followed by mutableStateOf(readFollowing())
        private set
    internal var followingSort by mutableStateOf(
        FollowingSort.entries.firstOrNull { it.name == prefs.getString("followingSort", null) }
            ?: FollowingSort.NameAscending,
    )
        private set
    var playlists by mutableStateOf<Load<List<NicoPlaylist>>>(Load.Idle)
        private set
    var currentPlaylist by mutableStateOf<NicoPlaylist?>(null)
        private set
    internal var playlistVideos by mutableStateOf<Load<PublisherVideos>>(Load.Idle)
        private set
    var loadingPlaylistMore by mutableStateOf(false)
        private set
    var playlistMoreFailed by mutableStateOf(false)
        private set
    internal var playbackPlaylist by mutableStateOf<PlaybackPlaylist?>(null)
        private set
    internal var playlistAdvance by mutableStateOf<Load<Unit>>(Load.Idle)
        private set
    internal var playbackRevision by mutableIntStateOf(0)
        private set
    private var playlistAdvanceJob: Job? = null
    private var pendingPlaylistAdvance: PlaylistAdvanceRequest? = null

    internal var savedPlaylists by mutableStateOf(readSavedPlaylists())
        private set
    internal var savedPlaylistSort by mutableStateOf(
        SavedPlaylistSort.entries.firstOrNull { it.name == prefs.getString("savedPlaylistSort", null) }
            ?: SavedPlaylistSort.RecentlyAdded,
    )
        private set
    var history by mutableStateOf(readLibrary("history"))
        private set
    private var lastPlaybackSnapshot: PlaybackSnapshot? = null
    private var pendingOfflineRestore: PlaybackSnapshot? = null
    private var downloadsLoaded = false
    internal var startPositionMs = 0L
        private set
    internal var startPlaying = true
        private set
    internal var playbackRestoreKey: String? = null
        private set
    var showComments by mutableStateOf(prefs.getBoolean("showComments", true))
        private set
    internal var commentDensity by mutableStateOf(
        CommentDensity.entries.firstOrNull { it.name == prefs.getString("commentDensity", null) } ?: CommentDensity.Standard,
    )
        private set
    internal var defaultCommentMultiplier by mutableIntStateOf(
        prefs.getInt("defaultCommentMultiplier", 16).takeIf { it > 0 } ?: 16,
    )
        private set
    private var watchCommentMultiplier by mutableStateOf<Int?>(null)
    internal val commentMultiplier get() = watchCommentMultiplier ?: defaultCommentMultiplier
    private val commentArchivePages get() =
        if (commentDensity == CommentDensity.All) commentMultiplier - 1 else commentDensity.archivePages
    internal var saveOfflineComments by mutableStateOf(prefs.getBoolean("saveOfflineComments", true))
        private set
    internal var videoRepeatMode by mutableStateOf(readRepeatMode("repeatMode") ?:
        if (prefs.getBoolean("repeatVideo", false)) PlaybackRepeatMode.One else PlaybackRepeatMode.Off)
        private set
    internal var playlistRepeatMode by mutableStateOf(readRepeatMode("playlistRepeatMode") ?: PlaybackRepeatMode.Off)
        private set
    internal val repeatMode: PlaybackRepeatMode
        get() = if (playbackPlaylist == null) videoRepeatMode else playlistRepeatMode
    var playbackSpeed by mutableStateOf(prefs.getFloat("playbackSpeed", 1f))
        private set
    internal var themeMode by mutableStateOf(
        NicoThemeMode.entries.firstOrNull { it.name == prefs.getString("themeMode", null) } ?: NicoThemeMode.System,
    )
        private set
    internal var hideStatusBar by mutableStateOf(prefs.getBoolean("hideStatusBar", false))
        private set
    internal var hideNavigationBar by mutableStateOf(prefs.getBoolean("hideNavigationBar", false))
        private set
    var pictureInPicture by mutableStateOf(prefs.getBoolean("pictureInPicture", true))
        private set
    private var indexedDownloads by mutableStateOf<List<OfflineVideo>>(emptyList())
    private var downloadDrafts by mutableStateOf(NicoDownloads.readDrafts(application))
    private val preparationJobs = mutableMapOf<String, Job>()
    private val awaitingDownloadIndex = mutableSetOf<String>()
    private val replacingDownloads = mutableSetOf<String>()
    internal val downloads: List<OfflineVideo>
        get() = downloadDrafts.map {
            OfflineVideo(it.video, if (it.failed) OfflineStatus.Failed else OfflineStatus.Preparing, "", emptyList(),
                height = it.height, commentPages = it.commentPages)
        } + indexedDownloads.filter { item -> downloadDrafts.none { it.video.id == item.video.id } }
    var downloadError by mutableStateOf<String?>(null)
        private set
    private var offlineSelection: OfflineVideo? = null

    private var nextPage: Int? = null
    private var rankingJob: Job? = null
    private var searchJob: Job? = null
    private var watchJob: Job? = null
    private var commentsJob: Job? = null
    private var commentsWatchPage: WatchPage? = null
    private var fetchedCommentPages: Int? = null
    internal var usingSavedComments by mutableStateOf(false)
        private set
    private var commentsPending by mutableStateOf(false)
    internal val waitingForComments get() = commentDensity == CommentDensity.All && commentsPending
    private var relatedJob: Job? = null
    private var accountJob: Job? = null
    private var likeStatusJob: Job? = null
    private var likeChangeJob: Job? = null
    private var likedVideosJob: Job? = null
    private var loginJob: Job? = null
    private var retryAfterLogin: String? = null
    private var publisherJob: Job? = null
    private var playlistsJob: Job? = null
    private var playlistJob: Job? = null
    internal val playbackHost = NicoPlaybackHost(application, this, viewModelScope)
    internal var backgroundPlayback by mutableStateOf(false)
        private set
    internal var updateChecks by mutableIntStateOf(0)
        private set

    internal fun checkForUpdates() { updateChecks++ }

    internal fun setBackgroundPlayback(enabled: Boolean) { backgroundPlayback = enabled }

    init {
        refreshRanking()
        viewModelScope.launch {
            val result = load { NicoRepository.rankingGenres() }
            if (result is Load.Ready && result.value.isNotEmpty()) {
                val catalog = result.value
                catalog.firstOrNull { it.id == startupRankingGenre.id }?.let(::changeStartupRankingGenre)
                genres = rankingGenresWithDefaults(catalog)
                rankingGenre = genres.firstOrNull { it.id == rankingGenre.id } ?: rankingGenre
                saveRankingGenres(catalog)
            }
        }
        viewModelScope.launch {
            var resumed = false
            NicoDownloads.observe(application).collect { queue ->
                indexedDownloads = queue
                downloadsLoaded = true
                reconcileDownloads()
                pruneOfflinePlaylist()
                pendingOfflineRestore?.let { snapshot ->
                    pendingOfflineRestore = null
                    if (selected == null) restoreWatch(snapshot)
                }
                if (!resumed && queue.any { it.status == OfflineStatus.Waiting || it.status == OfflineStatus.Downloading }) {
                    resumed = true
                    runCatching { NicoDownloads.resume(application) }
                }
            }
        }
    }

    fun refreshRanking() {
        if (ranking == Load.Loading) return
        requestRanking()
    }

    fun selectGenre(genre: Genre) {
        if (genre.id == rankingGenre.id) return
        rankingGenre = genre
        requestRanking()
    }

    internal fun changeStartupRankingGenre(genre: Genre) {
        if (genre == startupRankingGenre) return
        startupRankingGenre = genre
        prefs.edit().putString("startupRankingGenreId", genre.id)
            .putString("startupRankingGenreLabel", genre.label).apply()
    }

    internal fun selectRankingPeriod(period: RankingPeriod) {
        if (rankingPeriod == period) return
        rankingPeriod = period
        requestRanking()
    }

    internal fun changeStartupRankingPeriod(period: RankingPeriod) {
        startupRankingPeriod = period
        prefs.edit().putString("startupRankingPeriod", period.name).apply()
    }

    private fun requestRanking() {
        rankingJob?.cancel()
        val genre = rankingGenre
        val period = rankingPeriod
        ranking = Load.Loading
        rankingJob = viewModelScope.launch {
            ranking = load { NicoRepository.ranking(genre, period) }
        }
    }

    private fun rankingGenresWithDefaults(catalog: List<Genre>): List<Genre> =
        (listOf(overallRankingGenre) + catalog + startupRankingGenre).distinctBy(Genre::id)

    private fun readRankingGenres(): List<Genre> = try {
        val entries = JSONArray(prefs.getString("rankingGenres", "[]"))
        List(entries.length()) { index ->
            val entry = entries.getJSONObject(index)
            Genre(entry.getString("id"), entry.getString("label"))
        }
    } catch (_: org.json.JSONException) {
        emptyList()
    }

    private fun saveRankingGenres(catalog: List<Genre>) {
        val entries = JSONArray()
        catalog.forEach { entries.put(JSONObject().put("id", it.id).put("label", it.label)) }
        val encoded = entries.toString()
        if (encoded != prefs.getString("rankingGenres", null)) {
            prefs.edit().putString("rankingGenres", encoded).apply()
        }
    }

    fun changeQuery(value: String) {
        query = value
        searchInputError = false
        if (value.isBlank()) resetSearch()
    }

    fun changeSearchType(type: SearchType) {
        if (type == searchType) return
        val wasShowingQuery = submittedSearch?.query == query.trim()
        searchType = type
        searchInputError = false
        resetSearch()
        if (wasShowingQuery && type != SearchType.Direct) search()
    }

    fun changeSearchSort(sort: SearchSort) {
        if (sort == searchSort) return
        searchSort = sort
        submittedSearch?.let { requestSearch(it.copy(sort = sort)) }
    }

    fun search() {
        val keyword = query.trim()
        if (keyword.isEmpty()) return
        if (searchType != SearchType.Tag) {
            val video = Video.fromInput(keyword)
            if (video != null) {
                open(video)
                return
            }
            if (searchType == SearchType.Direct) {
                searchInputError = true
                return
            }
        }
        requestSearch(SearchRequest(keyword, searchType, searchSort))
    }

    fun searchAgain(request: SearchRequest) {
        query = request.query
        searchType = request.type
        searchSort = request.sort
        searchInputError = false
        requestSearch(request)
    }

    fun searchFromDescription(query: String, type: SearchType) {
        clearPublisher()
        watchExpanded = false
        searchAgain(SearchRequest(query, type, searchSort))
    }

    fun retrySearch() {
        submittedSearch?.let(::requestSearch)
    }

    fun clearSearchHistory() {
        recentSearches = emptyList()
        prefs.edit().remove("recentSearches").apply()
    }

    internal fun removeSearchHistory(request: SearchRequest) {
        recentSearches = recentSearches.filterNot { it.query == request.query && it.type == request.type }
        saveSearchHistory()
    }

    internal suspend fun searchCandidates(query: String): List<String> =
        (load { NicoRepository.searchCandidates(query) } as? Load.Ready)?.value.orEmpty()

    private fun resetSearch() {
        searchJob?.cancel()
        submittedSearch = null
        nextPage = null
        hasNext = false
        loadingMore = false
        pageFailed = false
        results = Load.Idle
    }

    private fun requestSearch(request: SearchRequest) {
        resetSearch()
        submittedSearch = request
        results = Load.Loading
        searchJob = viewModelScope.launch {
            results = when (val result = load { NicoRepository.search(request) }) {
                is Load.Ready -> {
                    nextPage = result.value.next
                    hasNext = nextPage != null
                    recordSearch(request)
                    Load.Ready(result.value.videos)
                }
                else -> Load.Failed
            }
        }
    }

    fun more() {
        val page = nextPage ?: return
        val current = (results as? Load.Ready)?.value ?: return
        if (loadingMore) return
        val request = submittedSearch ?: return
        loadingMore = true
        pageFailed = false
        searchJob = viewModelScope.launch {
            when (val result = load { NicoRepository.search(request, page) }) {
                is Load.Ready -> {
                    nextPage = result.value.next.takeIf { result.value.videos.isNotEmpty() }
                    hasNext = nextPage != null
                    results = Load.Ready((current + result.value.videos).distinctBy { it.id })
                }
                else -> pageFailed = true
            }
            loadingMore = false
        }
    }

    fun open(video: Video) {
        clearPublisher()
        showWatch(video)
    }

    fun openRelated(video: Video) {
        val current = details?.video ?: selected ?: return
        if (current.id == video.id) return
        clearPlaybackPlaylist()
        val downloaded = completedDownload(video.id)
        loadWatch(downloaded?.video ?: video, downloaded)
    }

    private fun completedDownload(id: String) =
        indexedDownloads.firstOrNull { it.video.id == id && it.status == OfflineStatus.Complete }

    internal fun savedThumbnail(id: String) = completedDownload(id)?.thumbnail

    internal fun withSavedThumbnail(video: Video): Video =
        savedThumbnail(video.id)?.let { video.copy(image = Uri.fromFile(it).toString()) } ?: video

    fun openPublisher(creator: Publisher) {
        if (selected == null) return
        showPublisher(creator)
    }

    fun openPublisherVideo(video: Video) {
        if (publisher != null || currentPlaylist != null) showWatch(video)
    }

    internal fun openPlaylistVideo(video: Video) {
        val playlist = currentPlaylist ?: return
        val contents = (playlistVideos as? Load.Ready)?.value ?: return
        startPlaylist(
            PlaybackPlaylist(playlist.url, playlist.title, contents.videos.distinctBy { it.id }, contents.next, playlist.count),
            video,
        )
    }

    internal fun openLibraryVideo(page: LibraryPage, video: Video) {
        val videos = when (page) {
            LibraryPage.History -> history
            LibraryPage.Offline -> downloads.filter { it.status == OfflineStatus.Complete }.map { it.video }
            LibraryPage.Saved, LibraryPage.Liked, LibraryPage.Following -> return
        }
        if (videos.none { it.id == video.id }) return
        clearPublisher()
        startPlaylist(
            PlaybackPlaylist("library:${page.name}", page.label, videos.distinctBy { it.id },
                offlineOnly = page == LibraryPage.Offline),
            video,
        )
    }

    internal fun openLikedVideo(video: Video) {
        val videos = (likedVideos as? Load.Ready)?.value?.videos ?: return
        if (videos.none { it.id == video.id }) return
        clearPublisher()
        startPlaylist(PlaybackPlaylist("account:likes", "いいねした動画", videos), video)
    }

    internal fun openSavedVideo(playlistId: String, video: Video) {
        val playlist = savedPlaylists.firstOrNull { it.id == playlistId && it.videos.any { entry -> entry.id == video.id } }
            ?: return
        clearPublisher()
        startPlaylist(PlaybackPlaylist("saved:${playlist.id}", playlist.name, playlist.videos), video)
    }

    private fun startPlaylist(queue: PlaybackPlaylist, video: Video) {
        val offline = if (queue.offlineOnly) completedDownload(video.id) ?: return else null
        val switchingToOffline = offline != null && offline.uri != offlineSelection?.uri
        clearPlaybackPlaylist()
        playbackPlaylist = queue
        if (selected?.id != video.id || watch == Load.Failed || switchingToOffline) playPlaylistVideo(video)
        watchExpanded = true
    }

    internal fun onVideoFinished(id: String) {
        if ((selected?.id == id || details?.video?.id == id) && playlistRepeatMode != PlaybackRepeatMode.One) {
            moveInPlaylist(1, automatic = true)
        }
    }

    internal fun moveInPlaylist(direction: Int, automatic: Boolean = false) {
        val queue = playbackPlaylist ?: return
        val videoId = selected?.id ?: return
        val index = queue.videos.indexOfFirst { it.id == videoId }
        if (index < 0) return
        val adjacent = queue.videos.getOrNull(index + direction)
        if (adjacent != null) {
            selectPlaybackPlaylistVideo(adjacent.id)
            return
        }
        if (direction != 1) return
        if (queue.next != null) {
            pendingPlaylistAdvance = PlaylistAdvanceRequest(videoId, automatic)
            loadMorePlaybackPlaylist()
        } else if (playlistRepeatMode == PlaybackRepeatMode.All) {
            queue.videos.firstOrNull()?.let(::playPlaylistVideo)
        }
    }

    internal fun selectPlaybackPlaylistVideo(id: String) {
        if (selected?.id == id) return
        val video = playbackPlaylist?.videos?.firstOrNull { it.id == id } ?: return
        cancelPlaylistAdvance()
        playPlaylistVideo(video)
    }

    internal fun loadMorePlaybackPlaylist() {
        if (playlistAdvance == Load.Loading) return
        val queue = playbackPlaylist ?: return
        val cursor = queue.next ?: return
        playlistAdvance = Load.Loading
        playlistAdvanceJob = viewModelScope.launch {
            val page = load { NicoRepository.publisherMore(cursor) }
            val current = playbackPlaylist?.takeIf { it.key == queue.key } ?: return@launch
            val advance = pendingPlaylistAdvance
            pendingPlaylistAdvance = null
            if (page is Load.Ready) {
                val ordered = (current.videos + page.value.videos).distinctBy { it.id }
                val next = if (current.next != cursor) current.next
                    else page.value.next?.takeIf { it.page.url != cursor.page.url }
                playbackPlaylist = current.copy(videos = ordered, next = next)
                playlistAdvance = Load.Idle
                if (advance != null && selected?.id == advance.videoId &&
                    (!advance.automatic || playlistRepeatMode != PlaybackRepeatMode.One)) {
                    moveInPlaylist(1, advance.automatic)
                }
            } else {
                playlistAdvance = Load.Failed
            }
        }
    }

    private fun playPlaylistVideo(video: Video) {
        val downloaded = completedDownload(video.id)
        if (playbackPlaylist?.offlineOnly == true && downloaded == null) return
        if (selected?.id == video.id) playbackRevision++
        loadWatch(downloaded?.video ?: video, downloaded)
        pruneOfflinePlaylist()
    }

    private fun pruneOfflinePlaylist() {
        val queue = playbackPlaylist?.takeIf { it.offlineOnly } ?: return
        val available = downloads.filter { it.status == OfflineStatus.Complete }.mapTo(mutableSetOf()) { it.video.id }
        val videos = queue.videos.filter { it.id == selected?.id || it.id in available }
        if (videos.size != queue.videos.size) playbackPlaylist = queue.copy(videos = videos)
    }

    private fun clearPlaybackPlaylist() {
        cancelPlaylistAdvance()
        playbackPlaylist = null
    }

    private fun cancelPlaylistAdvance() {
        playlistAdvanceJob?.cancel()
        pendingPlaylistAdvance = null
        playlistAdvance = Load.Idle
    }

    fun openFollowed(creator: Publisher) {
        showPublisher(creator)
    }

    fun toggleFollow(creator: Publisher) {
        followed = if (followed.any { it.url == creator.url }) followed.filterNot { it.url == creator.url }
            else listOf(creator) + followed
        val values = JSONArray()
        followed.forEach { values.put(JSONObject().put("id", it.id).put("name", it.name)
            .put("image", it.image).put("channel", it.channel)) }
        prefs.edit().putString("following", values.toString()).apply()
    }

    internal fun changeFollowingSort(sort: FollowingSort) {
        if (sort == followingSort) return
        followingSort = sort
        prefs.edit().putString("followingSort", sort.name).apply()
    }

    private fun showPublisher(creator: Publisher) {
        watchExpanded = false
        clearPublisher()
        publisher = creator
        refreshPublisher()
        refreshPlaylists()
    }

    fun refreshPlaylists() {
        val creator = publisher ?: return
        playlistsJob?.cancel()
        playlists = Load.Loading
        playlistsJob = viewModelScope.launch {
            playlists = load { NicoRepository.playlists(creator) }
        }
    }

    fun openLinkedPlaylist(playlist: NicoPlaylist) {
        watchExpanded = false
        clearPublisher()
        openPlaylist(playlist)
    }

    fun openPlaylist(playlist: NicoPlaylist) {
        playlistJob?.cancel()
        currentPlaylist = playlist
        playlistVideos = Load.Loading
        loadingPlaylistMore = false
        playlistMoreFailed = false
        playlistJob = viewModelScope.launch {
            when (val result = load { NicoRepository.playlistListing(playlist) }) {
                is Load.Ready -> {
                    val listing = result.value
                    currentPlaylist = playlist.copy(title = listing.title)
                    playlistVideos = Load.Ready(listing.uploads)
                }
                else -> playlistVideos = Load.Failed
            }
        }
    }

    fun morePlaylistVideos() {
        val current = (playlistVideos as? Load.Ready)?.value ?: return
        val cursor = current.next ?: return
        if (loadingPlaylistMore) return
        loadingPlaylistMore = true
        playlistMoreFailed = false
        playlistJob = viewModelScope.launch {
            when (val result = load { NicoRepository.publisherMore(cursor) }) {
                is Load.Ready -> {
                    val videos = (current.videos + result.value.videos).distinctBy { it.id }
                    val next = result.value.next.takeIf { videos.size > current.videos.size }
                    playlistVideos = Load.Ready(PublisherVideos(videos, next))
                    val queue = playbackPlaylist
                    if (queue != null && queue.key == currentPlaylist?.url && videos.size > queue.videos.size) {
                        playbackPlaylist = queue.copy(videos = videos, next = next)
                    }
                }
                else -> playlistMoreFailed = true
            }
            loadingPlaylistMore = false
        }
    }

    fun refreshPublisher() {
        val creator = publisher ?: return
        val sort = publisherSort
        publisherJob?.cancel()
        publisherListing = Load.Loading
        loadingPublisherMore = false
        publisherMoreFailed = false
        publisherJob = viewModelScope.launch {
            publisherListing = load { NicoRepository.publisher(creator, sort) }
        }
    }

    fun changePublisherSort(sort: PublisherSort) {
        if (publisherSort == sort) return
        publisherSort = sort
        refreshPublisher()
    }

    fun morePublisherVideos() {
        val listing = (publisherListing as? Load.Ready)?.value ?: return
        val cursor = listing.uploads.next ?: return
        if (loadingPublisherMore) return
        loadingPublisherMore = true
        publisherMoreFailed = false
        publisherJob = viewModelScope.launch {
            when (val result = load { NicoRepository.publisherMore(cursor) }) {
                is Load.Ready -> {
                    val all = (listing.uploads.videos + result.value.videos).distinctBy { it.id }
                    val next = result.value.next.takeIf { all.size > listing.uploads.videos.size }
                    publisherListing = Load.Ready(listing.copy(uploads = PublisherVideos(all, next)))
                }
                else -> publisherMoreFailed = true
            }
            loadingPublisherMore = false
        }
    }

    private fun clearPublisher() {
        publisherJob?.cancel()
        playlistsJob?.cancel()
        playlistJob?.cancel()
        publisher = null
        publisherSort = PublisherSort.Newest
        playlists = Load.Idle
        currentPlaylist = null
        playlistVideos = Load.Idle
        loadingPlaylistMore = false
        playlistMoreFailed = false
        publisherListing = Load.Idle
        loadingPublisherMore = false
        publisherMoreFailed = false
    }

    fun retryWatch() {
        selected?.let { loadWatch(it, offlineSelection, startPositionMs, startPlaying) }
    }

    fun download(video: Video, height: Int?) {
        if (downloads.any { it.video.id == video.id }) return
        val pages = if (selected?.id == video.id) commentArchivePages
            else if (commentDensity == CommentDensity.All) defaultCommentMultiplier - 1 else commentDensity.archivePages
        val draft = DownloadDraft(video, height, commentPages = pages.takeIf { saveOfflineComments })
        if (persistDownloads(listOf(draft) + downloadDrafts)) reconcileDownloads()
        else downloadError = video.id
    }

    internal fun retryDownload(item: OfflineVideo) {
        if (item.status != OfflineStatus.Failed) return
        val replace = indexedDownloads.any { it.video.id == item.video.id }
        val drafts = listOf(DownloadDraft(item.video, item.height, replacing = replace, commentPages = item.commentPages)) +
            downloadDrafts.filterNot { it.video.id == item.video.id }
        if (persistDownloads(drafts)) reconcileDownloads() else downloadError = item.video.id
    }

    private fun persistDownloads(drafts: List<DownloadDraft>): Boolean {
        if (!NicoDownloads.saveDrafts(getApplication(), drafts)) return false
        downloadDrafts = drafts
        return true
    }

    private fun reconcileDownloads() {
        val indexed = indexedDownloads.mapTo(mutableSetOf()) { it.video.id }
        awaitingDownloadIndex.removeAll(indexed)
        replacingDownloads.retainAll(indexed)
        val drafts = downloadDrafts.mapNotNull { draft ->
            if (draft.replacing) {
                if (draft.video.id in indexed) draft else draft.copy(replacing = false)
            } else draft.takeIf { it.video.id !in indexed }
        }
        if (drafts != downloadDrafts && !persistDownloads(drafts)) return
        drafts.filterNot { it.failed }.forEach { draft ->
            if (draft.replacing) {
                if (replacingDownloads.add(draft.video.id)) {
                    try {
                        NicoDownloads.remove(getApplication(), draft.video.id)
                    } catch (_: RuntimeException) {
                        replacingDownloads.remove(draft.video.id)
                        downloadError = draft.video.id
                    }
                }
            } else prepareDownload(draft)
        }
    }

    private fun prepareDownload(draft: DownloadDraft) {
        val video = draft.video
        if (video.id in awaitingDownloadIndex || preparationJobs[video.id]?.isActive == true) return
        preparationJobs[video.id] = viewModelScope.launch {
            try {
                val page = NicoRepository.watchPage(video)
                val media = NicoRepository.stream(page)
                val savedComments = draft.commentPages?.let { pages -> commentsForDownload(page, pages) }
                awaitingDownloadIndex.add(video.id)
                val withThumbnail = video.copy(image = page.details.video.image.ifBlank { video.image })
                NicoDownloads.enqueue(getApplication(), draft.copy(video = withThumbnail), media, savedComments)
            } catch (e: CancellationException) {
                if (preparationJobs[video.id] === coroutineContext[Job]) awaitingDownloadIndex.remove(video.id)
                throw e
            } catch (e: Exception) {
                awaitingDownloadIndex.remove(video.id)
                persistDownloads(downloadDrafts.map { if (it.video.id == video.id) it.copy(failed = true) else it })
                downloadError = video.id
            } finally {
                if (preparationJobs[video.id] === coroutineContext[Job]) preparationJobs.remove(video.id)
            }
        }
    }

    private suspend fun commentsForDownload(page: WatchPage, pages: Int): List<VideoComment>? {
        val id = page.details.video.id
        if (selected?.id == id && !usingSavedComments && pages == commentArchivePages) {
            commentsJob?.join()
            if (selected?.id == id && !commentsPending && fetchedCommentPages == pages) {
                (comments as? Load.Ready)?.value?.let { return it }
            }
        }
        return (load { NicoRepository.comments(page, pages) {} } as? Load.Ready)?.value
    }

    fun clearDownloadError() { downloadError = null }

    fun removeDownload(video: Video) {
        val queued = video.id in awaitingDownloadIndex || indexedDownloads.any { it.video.id == video.id }
        if (!persistDownloads(downloadDrafts.filterNot { it.video.id == video.id })) {
            downloadError = video.id
            return
        }
        preparationJobs.remove(video.id)?.cancel()
        awaitingDownloadIndex.remove(video.id)
        if (queued) NicoDownloads.remove(getApplication(), video.id)
    }

    private fun showWatch(video: Video, offline: OfflineVideo? = null) {
        if (selected?.id != video.id || offline?.uri != offlineSelection?.uri || watch == Load.Failed) {
            clearPlaybackPlaylist()
            loadWatch(video, offline)
        }
        watchExpanded = true
    }

    fun expandWatch() {
        if (selected != null) watchExpanded = true
    }

    fun stopWatch() = clearWatch()

    fun refreshAccount() {
        if (accountJob?.isActive == true || loginChecking) return
        account = Load.Loading
        accountJob = viewModelScope.launch {
            val result = load { NicoRepository.accountViewer() }
            if (result is Load.Ready && result.value == null) {
                likeStatusJob?.cancel()
                watchLike = watchLike.copy(liked = null)
                resetLikedVideos(needsLogin = true)
            }
            account = result
        }
    }

    fun openLogin(forVideo: Boolean = false) {
        if (loginOpen) return
        retryAfterLogin = selected?.id.takeIf { forVideo }
        loginError = null
        loginOpen = true
    }

    fun closeLogin() {
        loginJob?.cancel()
        retryAfterLogin = null
        loginChecking = false
        loginError = null
        loginOpen = false
    }

    fun confirmLogin() {
        if (!loginOpen || loginChecking) return
        accountJob?.cancel()
        loginChecking = true
        loginError = null
        loginJob = viewModelScope.launch {
            val result = load { NicoAccountSession.flush(); NicoRepository.accountViewer() }
            loginChecking = false
            val viewer = (result as? Load.Ready)?.value
            if (viewer == null) {
                loginError = if (result == Load.Failed) "ログインを確認できませんでした。もう一度お試しください。"
                    else "ログインを完了してから確認してください。"
                return@launch
            }
            val retry = retryAfterLogin
            account = Load.Ready(viewer)
            watchLike = watchLike.copy(liked = null)
            resetLikedVideos()
            loginOpen = false
            retryAfterLogin = null
            if (retry != null && selected?.id == retry && watch == Load.Failed) {
                retryWatch()
            } else {
                selected?.let(::refreshWatchLike)
            }
        }
    }

    fun signOut() {
        closeLogin()
        accountJob?.cancel()
        likeStatusJob?.cancel()
        likeChangeJob?.cancel()
        watchLike = watchLike.copy(liked = null)
        likeMessage = null
        resetLikedVideos(needsLogin = true)
        account = Load.Loading
        accountJob = viewModelScope.launch {
            account = load { NicoAccountSession.clear(); null }
        }
    }

    internal fun toggleWatchLike() {
        val selection = selected ?: return
        if (changingLike) return
        if (!NicoAccountSession.hasSession()) {
            likeLoginPrompt = true
            return
        }
        val video = details?.video ?: selection
        val current = watchLike
        likeStatusJob?.cancel()
        likeMessage = null
        changingLike = true
        likeChangeJob = viewModelScope.launch {
            try {
                val previous = if (current.liked == null) NicoRepository.watchPage(video).like else current
                val hadLike = previous.liked ?: throw IllegalStateException("Niconico like status is missing")
                val result = NicoRepository.setVideoLike(video.id, !hadLike)
                if (!hadLike && result.liked == true) likedPlaylistLastAddition = nextVideoAddition()
                if (selected?.id == selection.id) {
                    val base = previous.count.takeIf { it >= 0 } ?: watchLike.count
                    val delta = if (result.liked == hadLike) 0 else if (hadLike) -1 else 1
                    watchLike = result.copy(count = result.count.takeIf { it >= 0 }
                        ?: if (base >= 0) (base + delta).coerceAtLeast(0) else -1)
                }
                resetLikedVideos()
            } catch (e: CancellationException) {
                throw e
            } catch (_: NicoLikesLoginRequired) {
                resetLikedVideos(needsLogin = true)
                if (selected?.id == selection.id) {
                    watchLike = watchLike.copy(liked = null)
                    likeLoginPrompt = true
                }
            } catch (_: Exception) {
                if (selected?.id == selection.id) {
                    watchLike = watchLike.copy(liked = null)
                    likeMessage = "いいねを更新できませんでした"
                }
            } finally {
                changingLike = false
            }
        }
    }

    internal fun clearLikeMessage() { likeMessage = null }

    internal fun dismissLikeLoginPrompt() { likeLoginPrompt = false }

    internal fun confirmLikeLogin() {
        dismissLikeLoginPrompt()
        openLogin()
    }

    private fun refreshWatchLike(video: Video) {
        likeStatusJob?.cancel()
        likeStatusJob = viewModelScope.launch {
            val result = load { NicoRepository.watchPage(video) }
            if (selected?.id == video.id && result is Load.Ready) {
                watchLike = result.value.like
                commentsWatchPage = result.value
                if (!usingSavedComments) restartComments()
            }
        }
    }

    internal fun loadLikedVideos(more: Boolean = false) {
        if (likedVideosJob?.isActive == true || likesNeedLogin) return
        if (!NicoAccountSession.hasSession()) {
            resetLikedVideos(needsLogin = true)
            return
        }
        val previous = if (more) (likedVideos as? Load.Ready)?.value ?: return else null
        val page = if (previous != null) previous.next ?: return else 1
        if (more) {
            moreLikesFailed = false
            loadingMoreLikes = true
        } else {
            moreLikesFailed = false
            likedVideos = Load.Loading
        }
        likedVideosJob = viewModelScope.launch {
            try {
                val result = NicoRepository.likedVideos(page)
                val videos = if (previous != null) (previous.videos + result.videos).distinctBy(Video::id) else result.videos
                likedVideos = Load.Ready(result.copy(videos = videos,
                    latestAdditionAt = maxOf(previous?.latestAdditionAt ?: 0, result.latestAdditionAt)))
            } catch (e: CancellationException) {
                throw e
            } catch (_: NicoLikesLoginRequired) {
                likesNeedLogin = true
                likedVideos = Load.Idle
            } catch (_: Exception) {
                if (more) moreLikesFailed = true else likedVideos = Load.Failed
            } finally {
                if (likedVideosJob === coroutineContext[Job]) loadingMoreLikes = false
            }
        }
    }

    private fun resetLikedVideos(needsLogin: Boolean = false) {
        likedVideosJob?.cancel()
        likedVideosJob = null
        likesNeedLogin = needsLogin
        if (needsLogin) likedPlaylistLastAddition = 0
        if (needsLogin && playbackPlaylist?.key == "account:likes") clearPlaybackPlaylist()
        likedVideos = Load.Idle
        loadingMoreLikes = false
        moreLikesFailed = false
    }

    private fun loadWatch(video: Video, offline: OfflineVideo? = null, positionMs: Long = 0L, play: Boolean = true) {
        watchJob?.cancel()
        pendingOfflineRestore = null
        clearPlaybackSnapshot()
        val differentVideo = selected?.id != video.id
        if (differentVideo) {
            watchCommentMultiplier = null
            relatedJob?.cancel()
            likeStatusJob?.cancel()
            details = null
            watchLike = VideoLike()
            likeMessage = null
            dismissLikeLoginPrompt()
            related = Load.Idle
        }
        if (differentVideo || offlineSelection?.commentFile != offline?.commentFile) {
            commentsJob?.cancel()
            commentsJob = null
            commentsWatchPage = null
            fetchedCommentPages = null
            usingSavedComments = false
            comments = Load.Idle
        }
        if (comments !is Load.Ready) commentsPending = true
        startPositionMs = positionMs
        startPlaying = play
        offlineSelection = offline
        selected = video
        watchIssue = null
        watch = if (offline == null) Load.Loading
            else Load.Ready(MediaTrack(offline.uri, emptyMap(), offline = true, streamKeys = offline.streamKeys))
        if (related == Load.Idle || related == Load.Failed) refreshRelated()
        val likeBeforeLoad = watchLike
        watchJob = viewModelScope.launch {
            if (offline?.commentFile != null && !usingSavedComments) {
                val saved = load { NicoDownloads.readComments(getApplication(), offline) }
                val rows = (saved as? Load.Ready)?.value
                if (rows != null) {
                    comments = Load.Ready(rows)
                    usingSavedComments = true
                    commentsPending = false
                }
            }
            when (val result = loadForPlayback(offline == null) { NicoRepository.watchPage(video) }) {
                is Load.Ready -> {
                    details = result.value.details
                    commentsWatchPage = result.value
                    if (watchLike == likeBeforeLoad) {
                        val incoming = result.value.like
                        watchLike = incoming.copy(liked = incoming.liked ?: likeBeforeLoad.liked)
                    }
                    val enriched = result.value.details.video
                    if (enriched.postedAt >= 0 && history.any { it.id == enriched.id && it.postedAt < 0 }) {
                        history = history.map { if (it.id == enriched.id) it.copy(postedAt = enriched.postedAt) else it }
                        saveHistory()
                    }
                    if (comments !is Load.Ready) refreshComments()
                    if (offline == null) watch = loadForPlayback(true) { NicoRepository.stream(result.value) }
                }
                else -> {
                    if (commentsJob?.isActive != true) commentsPending = false
                    if (offline != null && comments !is Load.Ready) comments = Load.Failed
                    if (offline == null) watch = Load.Failed
                }
            }
        }
    }

    fun refreshComments() {
        loadComments()
    }

    private fun loadComments(keepVisible: Boolean = false) {
        val page = commentsWatchPage ?: return
        if (usingSavedComments || commentsJob?.isActive == true) return
        commentsPending = true
        if (comments !is Load.Ready) comments = Load.Loading
        val archivePages = commentArchivePages
        commentsJob = viewModelScope.launch {
            val result = load {
                NicoRepository.comments(page, archivePages) { recent ->
                    if (!keepVisible || comments !is Load.Ready) comments = Load.Ready(recent)
                }
            }
            if (result is Load.Ready || comments !is Load.Ready) comments = result
            if (result is Load.Ready) fetchedCommentPages = archivePages
            commentsPending = false
        }
    }

    private fun restartComments() {
        if (commentsWatchPage == null || usingSavedComments) return
        commentsJob?.cancel()
        commentsJob = null
        loadComments(keepVisible = true)
    }

    fun refreshRelated() {
        val current = details?.video ?: selected ?: return
        if (related == Load.Loading) return
        related = Load.Loading
        relatedJob = viewModelScope.launch {
            related = load { NicoRepository.related(current) }
        }
    }

    fun closePage() {
        if (watchExpanded) {
            watchExpanded = false
            return
        }
        if (currentPlaylist != null) {
            playlistJob?.cancel()
            currentPlaylist = null
            playlistVideos = Load.Idle
            return
        }
        clearPublisher()
    }

    private fun clearWatch() {
        setBackgroundPlayback(false)
        pendingOfflineRestore = null
        clearPlaybackSnapshot()
        clearPlaybackPlaylist()
        watchJob?.cancel()
        commentsJob?.cancel()
        commentsJob = null
        commentsWatchPage = null
        commentsPending = false
        fetchedCommentPages = null
        usingSavedComments = false
        watchCommentMultiplier = null
        relatedJob?.cancel()
        likeStatusJob?.cancel()
        selected = null
        watchExpanded = false
        offlineSelection = null
        startPositionMs = 0L
        startPlaying = true
        details = null
        watchLike = VideoLike()
        likeMessage = null
        dismissLikeLoginPrompt()
        watch = Load.Idle
        watchIssue = null
        comments = Load.Idle
        related = Load.Idle
    }

    internal fun playlistNameAvailable(name: String, exceptId: String? = null): Boolean =
        savedPlaylists.none { it.id != exceptId && it.name.equals(name.trim(), ignoreCase = true) }

    internal fun createSavedPlaylist(name: String, video: Video? = null) {
        val title = name.trim()
        if (title.isBlank() || !playlistNameAvailable(title)) return
        val order = if (video == null) 0 else nextVideoAddition()
        val playlist = SavedPlaylist(java.util.UUID.randomUUID().toString(), title, listOfNotNull(video), order)
        writeSavedPlaylists(listOf(playlist) + savedPlaylists)
    }

    internal fun renameSavedPlaylist(id: String, name: String) {
        val title = name.trim()
        if (title.isBlank() || !playlistNameAvailable(title, id)) return
        writeSavedPlaylists(savedPlaylists.map { if (it.id == id) it.copy(name = title) else it })
        val queue = playbackPlaylist
        if (queue?.key == "saved:$id") playbackPlaylist = queue.copy(title = title)
    }

    internal fun deleteSavedPlaylist(id: String) {
        writeSavedPlaylists(savedPlaylists.filterNot { it.id == id })
        if (playbackPlaylist?.key == "saved:$id") clearPlaybackPlaylist()
    }

    internal fun changeSavedPlaylistSort(sort: SavedPlaylistSort) {
        savedPlaylistSort = sort
        prefs.edit().putString("savedPlaylistSort", sort.name).apply()
    }

    internal fun reorderSavedPlaylistVideos(id: String, ids: List<String>) {
        val playlist = savedPlaylists.firstOrNull { it.id == id } ?: return
        val videos = playlist.videos.inOrder(ids, Video::id)
        writeSavedPlaylists(savedPlaylists.map { if (it.id == id) it.copy(videos = videos) else it })
        val queue = playbackPlaylist
        if (queue?.key == "saved:$id") playbackPlaylist = queue.copy(videos = videos)
    }

    private fun <T> List<T>.inOrder(ids: List<String>, id: (T) -> String): List<T> {
        val existing = associateBy(id)
        val requested = ids.toHashSet()
        return filterNot { id(it) in requested } + ids.mapNotNull(existing::get)
    }

    internal fun setSavedPlaylistVideo(id: String, video: Video, included: Boolean) {
        writeSavedPlaylists(savedPlaylists.map { playlist ->
            if (playlist.id != id) return@map playlist
            val existing = playlist.videos.any { it.id == video.id }
            when {
                existing == included -> playlist
                included -> playlist.copy(videos = listOf(video) + playlist.videos, lastVideoAddition = nextVideoAddition())
                else -> playlist.copy(videos = playlist.videos.filterNot { it.id == video.id })
            }
        })
    }

    private fun nextVideoAddition(): Long = maxOf(System.currentTimeMillis(),
        (savedPlaylists.maxOfOrNull { it.lastVideoAddition } ?: 0L) + 1L, likedPlaylistLastAddition + 1L)

    internal fun restorePlayback() {
        if (selected != null || pendingOfflineRestore != null) return
        val raw = prefs.getString("activePlayback", null) ?: return
        clearPlaybackSnapshot()
        val snapshot = try {
            val json = JSONObject(raw)
            PlaybackSnapshot(decodeVideo(json.getJSONObject("video")), json.optLong("position").coerceAtLeast(0),
                json.optBoolean("offline"))
        } catch (_: org.json.JSONException) {
            return
        }
        if (snapshot.offline && !downloadsLoaded) pendingOfflineRestore = snapshot else restoreWatch(snapshot)
    }

    private fun restoreWatch(snapshot: PlaybackSnapshot) {
        val offline = if (snapshot.offline) completedDownload(snapshot.video.id) else null
        playbackRestoreKey = java.util.UUID.randomUUID().toString()
        loadWatch(snapshot.video, offline, snapshot.positionMs, play = false)
    }

    internal fun updatePlaybackIntent(id: String, positionMs: Long, play: Boolean) {
        if (selected?.id != id) return
        startPositionMs = positionMs.coerceAtLeast(0)
        startPlaying = play
    }

    internal fun rememberActivePlayback(id: String, positionMs: Long) {
        val current = selected?.takeIf { it.id == id } ?: return
        val snapshot = PlaybackSnapshot(details?.video?.copy(id = id) ?: current, positionMs.coerceAtLeast(0),
            offlineSelection != null)
        if (lastPlaybackSnapshot == snapshot) return
        lastPlaybackSnapshot = snapshot
        prefs.edit().putString("activePlayback", JSONObject().put("video", encodeVideo(snapshot.video))
            .put("position", snapshot.positionMs).put("offline", snapshot.offline).toString()).apply()
    }

    internal fun forgetActivePlayback(id: String) {
        if (selected?.id == id) clearPlaybackSnapshot()
    }

    private fun clearPlaybackSnapshot() {
        if (lastPlaybackSnapshot != null || prefs.contains("activePlayback")) {
            lastPlaybackSnapshot = null
            prefs.edit().remove("activePlayback").apply()
        }
    }

    fun recordPlayback(video: Video) {
        if (history.firstOrNull() == video) return
        history = (listOf(video) + history.filterNot { it.id == video.id }).take(100)
        saveHistory()
    }

    fun removeFromHistory(ids: Set<String>) {
        val updated = history.filterNot { it.id in ids }
        if (updated.size == history.size) return
        history = updated
        saveHistory()
    }

    private fun saveHistory() {
        prefs.edit().putString("history", encodeVideos(history).toString()).apply()
    }

    fun setCommentsVisible(visible: Boolean) {
        showComments = visible
        prefs.edit().putBoolean("showComments", visible).apply()
    }

    internal fun changeCommentDensity(density: CommentDensity) {
        val previousPages = commentArchivePages
        commentDensity = density
        prefs.edit().putString("commentDensity", density.name).apply()
        if (commentArchivePages != previousPages && NicoAccountSession.hasSession()) restartComments()
    }

    internal fun changeDefaultCommentMultiplier(multiplier: Int) {
        if (multiplier < 1 || multiplier == defaultCommentMultiplier) return
        defaultCommentMultiplier = multiplier
        prefs.edit().putInt("defaultCommentMultiplier", multiplier).apply()
        if (watchCommentMultiplier == null) reloadForMultiplier()
    }

    internal fun changeWatchCommentMultiplier(multiplier: Int) {
        if (multiplier < 1 || multiplier == commentMultiplier) return
        watchCommentMultiplier = multiplier
        reloadForMultiplier()
    }

    private fun reloadForMultiplier() {
        if (commentDensity == CommentDensity.All && NicoAccountSession.hasSession()) {
            restartComments()
        }
    }

    internal fun changeSaveOfflineComments(enabled: Boolean) {
        saveOfflineComments = enabled
        prefs.edit().putBoolean("saveOfflineComments", enabled).apply()
    }

    internal fun changeRepeatMode(mode: PlaybackRepeatMode) {
        if (playbackPlaylist == null) changeVideoRepeatMode(mode) else changePlaylistRepeatMode(mode)
    }

    internal fun changeVideoRepeatMode(mode: PlaybackRepeatMode) {
        videoRepeatMode = mode
        prefs.edit().putString("repeatMode", mode.name).apply()
    }

    internal fun changePlaylistRepeatMode(mode: PlaybackRepeatMode) {
        playlistRepeatMode = mode
        prefs.edit().putString("playlistRepeatMode", mode.name).apply()
    }

    private fun readRepeatMode(key: String): PlaybackRepeatMode? {
        val name = prefs.getString(key, null)
        return PlaybackRepeatMode.entries.firstOrNull { it.name == name }
    }

    fun changePlaybackSpeed(speed: Float) {
        playbackSpeed = speed
        prefs.edit().putFloat("playbackSpeed", speed).apply()
    }

    internal fun changeThemeMode(mode: NicoThemeMode) {
        themeMode = mode
        prefs.edit().putString("themeMode", mode.name).apply()
    }

    internal fun changeHideStatusBar(hidden: Boolean) {
        hideStatusBar = hidden
        prefs.edit().putBoolean("hideStatusBar", hidden).apply()
    }

    internal fun changeHideNavigationBar(hidden: Boolean) {
        hideNavigationBar = hidden
        prefs.edit().putBoolean("hideNavigationBar", hidden).apply()
    }

    fun changePictureInPicture(enabled: Boolean) {
        pictureInPicture = enabled
        prefs.edit().putBoolean("pictureInPicture", enabled).apply()
    }

    private fun recordSearch(request: SearchRequest) {
        recentSearches = (listOf(request) + recentSearches.filterNot {
            it.query == request.query && it.type == request.type
        }).take(10)
        saveSearchHistory()
    }

    private fun saveSearchHistory() {
        val records = JSONArray()
        recentSearches.forEach {
            records.put(JSONObject().put("query", it.query).put("type", it.type.name).put("sort", it.sort.name))
        }
        prefs.edit().putString("recentSearches", records.toString()).apply()
    }

    private fun readSearches(): List<SearchRequest> = try {
        val records = JSONArray(prefs.getString("recentSearches", "[]"))
        List(records.length()) { index ->
            val row = records.getJSONObject(index)
            SearchRequest(row.getString("query"), SearchType.valueOf(row.getString("type")),
                SearchSort.valueOf(row.getString("sort")))
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun readFollowing(): List<Publisher> = try {
        val records = JSONArray(prefs.getString("following", "[]"))
        List(records.length()) { index ->
            val row = records.getJSONObject(index)
            Publisher(row.getString("id"), row.getString("name"), row.optString("image"), row.optBoolean("channel"))
        }
    } catch (e: org.json.JSONException) {
        emptyList()
    }

    private suspend fun <T> load(block: suspend () -> T): Load<T> = try {
        Load.Ready(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Load.Failed
    }

    private suspend fun <T> loadForPlayback(reportIssue: Boolean, block: suspend () -> T): Load<T> =
        load {
            try {
                block()
            } catch (failure: WatchAccessException) {
                if (reportIssue) {
                    watchIssue = failure.issue
                    if (failure.issue.loginRelevant && account !is Load.Ready) refreshAccount()
                }
                throw failure
            }
        }

    private fun readLibrary(key: String): List<Video> = try {
        val array = JSONArray(prefs.getString(key, "[]"))
        decodeVideos(array)
    } catch (e: org.json.JSONException) {
        emptyList()
    }

    private fun readSavedPlaylists(): List<SavedPlaylist> {
        val raw = prefs.getString("savedPlaylists", null)
        if (raw == null) {
            val videos = readLibrary("saved")
            val migrated = if (videos.isEmpty()) emptyList() else listOf(SavedPlaylist("legacy-saved", "保存済み", videos))
            prefs.edit().putString("savedPlaylists", encodeSavedPlaylists(migrated)).apply()
            return migrated
        }
        return try {
            val values = JSONArray(raw)
            List(values.length()) { index ->
                val entry = values.getJSONObject(index)
                SavedPlaylist(entry.getString("id"), entry.getString("name"),
                    decodeVideos(entry.getJSONArray("videos")), entry.optLong("lastVideoAddition"))
            }
        } catch (_: org.json.JSONException) { emptyList() }
    }

    private fun writeSavedPlaylists(playlists: List<SavedPlaylist>) {
        if (savedPlaylists == playlists) return
        savedPlaylists = playlists
        prefs.edit().putString("savedPlaylists", encodeSavedPlaylists(playlists)).apply()
    }

    private fun encodeSavedPlaylists(playlists: List<SavedPlaylist>): String {
        val array = JSONArray()
        playlists.forEach { playlist ->
            array.put(JSONObject().put("id", playlist.id).put("name", playlist.name)
                .put("videos", encodeVideos(playlist.videos)).put("lastVideoAddition", playlist.lastVideoAddition))
        }
        return array.toString()
    }

    private fun decodeVideos(array: JSONArray): List<Video> = List(array.length()) { decodeVideo(array.getJSONObject(it)) }

    private fun decodeVideo(row: JSONObject) = Video(row.getString("id"), row.getString("title"), row.optString("author"),
        row.optString("image"), row.optLong("duration", -1), row.optLong("views", -1), row.optLong("postedAt", -1))

    private fun encodeVideos(videos: List<Video>) = JSONArray().apply { videos.forEach { put(encodeVideo(it)) } }

    private fun encodeVideo(video: Video) = JSONObject().put("id", video.id).put("title", video.title)
        .put("author", video.author).put("image", video.image).put("duration", video.duration).put("views", video.views)
        .put("postedAt", video.postedAt)
}

