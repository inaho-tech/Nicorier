package jp.nico.client

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.VideoSize
import java.util.Locale
import java.text.NumberFormat
import java.text.Collator
import java.text.Normalizer

class MainActivity : ComponentActivity() {
    private val model by lazy { NicoPlaybackOwner.model(application) }
    private var inPip by mutableStateOf(false)
    private var playback: NicoPlayback? = null
    private var canEnterPip = false
    private var pipRequested = false
    private var pausedAfterMissedPip: NicoPlayback? = null
    private var videoBounds: Rect? = null
    private var reopenWatchFromPip = false
    private var resumed = false
    private var hiddenSystemBars = 0
    private data class PipState(val autoEnter: Boolean, val ratio: Rational, val bounds: Rect?, val playing: Boolean)
    private var publishedPip: PipState? = null
    internal val supportsPip by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }
    private val lifecycleHandler = Handler(Looper.getMainLooper())
    private val pauseAfterPipTransition = Runnable {
        if (!resumed && !isInPictureInPictureMode && !model.backgroundPlayback) {
            if (!reopenWatchFromPip && (canEnterPip || model.waitingForComments)) pausedAfterMissedPip = playback
            pipRequested = false
            reopenWatchFromPip = false
            playback?.pauseForBackground()
        }
    }
    private val pipControls = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!isInPictureInPictureMode) return
            when (intent.action) {
                backgroundFromPipAction -> toggleBackgroundPlayback()
                "jp.nico.client.TOGGLE_PIP_PLAYBACK" -> playback?.player?.let { player ->
                    if (player.playWhenReady) player.pause() else if (!model.waitingForComments) player.play()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(this, pipControls, IntentFilter().apply {
            addAction(backgroundFromPipAction)
            addAction("jp.nico.client.TOGGLE_PIP_PLAYBACK")
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        enableEdgeToEdge()
        if (savedInstanceState != null || !openIntent(intent)) model.restorePlayback()
        inPip = isInPictureInPictureMode
        reopenWatchFromPip = inPip
        val animateLaunch = savedInstanceState == null && ValueAnimator.areAnimatorsEnabled()
        setContent {
            val darkTheme = model.themeMode.isDark()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
            NicoTheme(darkTheme) {
                var showSplash by rememberSaveable { mutableStateOf(animateLaunch) }
                Box(Modifier.fillMaxSize()) {
                    NicoApp(model, this@MainActivity, inPip, ::updatePip, ::updateVideoBounds)
                    if (showSplash && !inPip) NicoLaunchSplash { showSplash = false }
                    NicoUpdatePrompt(model.updateChecks, visible = !showSplash && !inPip && !model.loginOpen)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBarVisibility()
    }

    internal fun updateSystemBarVisibility(hideStatus: Boolean, hideNavigation: Boolean) {
        val status = if (hideStatus) WindowInsetsCompat.Type.statusBars() else 0
        val navigation = if (hideNavigation) WindowInsetsCompat.Type.navigationBars() else 0
        val hidden = status or navigation
        if (hiddenSystemBars == hidden) return
        hiddenSystemBars = hidden
        applySystemBarVisibility()
    }

    private fun applySystemBarVisibility() {
        if (isInPictureInPictureMode) return
        val hidden = hiddenSystemBars
        val visible = (WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()) and hidden.inv()
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = if (hidden == 0) WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            else WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (visible != 0) controller.show(visible)
        if (hidden != 0) controller.hide(hidden)
    }

    private fun openIntent(intent: Intent): Boolean {
        if (intent.action == openPlaybackAction) {
            model.expandWatch()
            return model.selected != null
        }
        if (intent.action != Intent.ACTION_VIEW) return false
        val video = intent.dataString?.let(Video::fromInput) ?: return false
        model.open(video)
        return true
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        requestPipOnDeparture()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        pipRequested = false
        if (inPip) {
            lifecycleHandler.removeCallbacks(pauseAfterPipTransition)
            reopenWatchFromPip = true
        }
        publishPip()
        reopenWatchWhenVisible()
    }

    override fun onPostResume() {
        super.onPostResume()
        resumed = true
        if (!isInPictureInPictureMode) pipRequested = false
        val interrupted = pausedAfterMissedPip
        pausedAfterMissedPip = null
        if (interrupted === playback && interrupted?.pausedForBackground == true) interrupted.resumeAfterBackgroundPause()
        publishPip()
        reopenWatchWhenVisible()
    }

    override fun onPause() {
        if (resumed) requestPipOnDeparture()
        resumed = false
        super.onPause()
    }

    private fun requestPipOnDeparture() = model.pictureInPicture && !model.backgroundPlayback && requestPlaybackPip()

    internal fun toggleBackgroundPlayback(): Boolean {
        if (model.backgroundPlayback && !isInPictureInPictureMode) {
            model.setBackgroundPlayback(false)
            return true
        }
        val current = model.playbackHost.playback ?: return false
        current.update()
        if (!current.pipPlaybackActive) return false
        model.setBackgroundPlayback(true)
        try {
            ContextCompat.startForegroundService(this, Intent(this, NicoPlaybackService::class.java))
        } catch (_: RuntimeException) {
            model.setBackgroundPlayback(false)
            return false
        }
        lifecycleHandler.removeCallbacks(pauseAfterPipTransition)
        canEnterPip = false
        publishPip()
        if (isInPictureInPictureMode) finish() else moveTaskToBack(true)
        return true
    }

    internal fun requestPlaybackPip(): Boolean {
        if (!supportsPip || model.loginOpen || model.likeLoginPrompt ||
            pipRequested || isInPictureInPictureMode || isInMultiWindowMode || isFinishing || isChangingConfigurations ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked) return false
        val current = playback ?: return false
        current.update()
        if (!current.pipPlaybackActive) return false
        pipRequested = runCatching {
            enterPictureInPictureMode(pipParams(pipRatio(current.videoSize), videoBounds, autoEnter = false))
        }.getOrDefault(false)
        if (pipRequested) {
            publishedPip = null
            model.setBackgroundPlayback(false)
        }
        return pipRequested
    }

    private fun reopenWatchWhenVisible() {
        if (reopenWatchFromPip && resumed && !inPip && !isInPictureInPictureMode && !isFinishing) {
            reopenWatchFromPip = false
            model.expandWatch()
        }
    }

    override fun onStop() {
        if (canEnterPip && !reopenWatchFromPip) requestPipOnDeparture()
        super.onStop()
        if (isInPictureInPictureMode || model.backgroundPlayback) return
        if (pipRequested || canEnterPip) lifecycleHandler.postDelayed(pauseAfterPipTransition, 600L)
        else pauseAfterPipTransition.run()
    }

    override fun onStart() {
        super.onStart()
        lifecycleHandler.removeCallbacks(pauseAfterPipTransition)
        NicoDownloads.restoreNotification(applicationContext)
    }

    override fun onDestroy() {
        lifecycleHandler.removeCallbacks(pauseAfterPipTransition)
        unregisterReceiver(pipControls)
        if (!isChangingConfigurations && !model.backgroundPlayback) {
            model.playbackHost.playback?.pauseForBackground()
        }
        super.onDestroy()
    }

    private fun updatePip(current: NicoPlayback?, playing: Boolean, size: VideoSize?) {
        if (playback !== current) videoBounds = null
        playback = current
        canEnterPip = playing
        publishPip(size)
    }

    private fun updateVideoBounds(rect: Rect) {
        if (inPip || videoBounds == rect) return
        videoBounds = rect
        publishPip()
    }

    private fun pipRatio(size: VideoSize? = playback?.videoSize): Rational {
        if (size != null && size.width > 0 && size.height > 0) {
            val width = (size.width * size.pixelWidthHeightRatio).toInt().coerceAtLeast(1)
            val ratio = width.toFloat() / size.height
            if (ratio in 0.42f..2.38f) return Rational(width, size.height)
        }
        return Rational(16, 9)
    }

    private fun pipParams(ratio: Rational, rect: Rect?, autoEnter: Boolean = canEnterPip): PictureInPictureParams {
        val params = PictureInPictureParams.Builder().setAspectRatio(ratio)
        if (rect != null) params.setSourceRectHint(rect)
        if (Build.VERSION.SDK_INT >= 31) params.setAutoEnterEnabled(autoEnter)
        val playing = playback?.pipPlaybackActive == true
        params.setActions(listOf(
            pipAction("jp.nico.client.TOGGLE_PIP_PLAYBACK", if (playing) "一時停止" else "再生",
                if (playing) R.drawable.ic_pause else R.drawable.ic_play),
            pipAction(backgroundFromPipAction, "バックグラウンド再生", R.drawable.ic_background_playback)
                .apply { isEnabled = playing },
        ))
        return params.build()
    }

    private fun pipAction(action: String, text: String, icon: Int): RemoteAction {
        val intent = PendingIntent.getBroadcast(this, 0, Intent(action).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return RemoteAction(Icon.createWithResource(this, icon), text, text, intent)
    }

    private fun publishPip(size: VideoSize? = playback?.videoSize) {
        if (!supportsPip || pipRequested) return
        val state = PipState(canEnterPip, pipRatio(size), videoBounds, playback?.pipPlaybackActive == true)
        if (state != publishedPip) {
            runCatching { setPictureInPictureParams(pipParams(state.ratio, state.bounds, state.autoEnter)) }
                .onSuccess { publishedPip = state }
        }
    }
}

private enum class Destination(val label: String, val icon: Int) {
    Ranking("ランキング", R.drawable.ic_home),
    Search("検索", R.drawable.ic_search),
    Library("ライブラリ", R.drawable.ic_library),
    Account("マイページ", R.drawable.ic_genre_avatar),
}

internal enum class LibraryPage(val label: String, val icon: Int) {
    Saved("保存済み", R.drawable.ic_bookmark),
    History("履歴", R.drawable.ic_history),
    Offline("オフライン", R.drawable.ic_download),
    Liked("いいね", R.drawable.ic_like), // Retained for restoring saved activity state from older builds.
    Following("フォロー中", R.drawable.ic_following);

    companion object {
        val videoPages = listOf(Saved, History, Offline)
    }
}

internal val LocalMiniPlayerInset = staticCompositionLocalOf { 0.dp }

@Composable
private fun NicoApp(
    model: NicoViewModel, activity: MainActivity, inPip: Boolean,
    onPlayer: (NicoPlayback?, Boolean, VideoSize?) -> Unit, onVideoBounds: (Rect) -> Unit,
) {
    var destination by rememberSaveable { mutableStateOf(Destination.Ranking) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var libraryPage by rememberSaveable { mutableStateOf(LibraryPage.Saved) }
    var lastVideoPage by rememberSaveable { mutableStateOf(LibraryPage.Saved) }
    LaunchedEffect(destination) {
        if (destination == Destination.Library && (model.account == Load.Idle || model.account == Load.Failed)) {
            model.refreshAccount()
        }
    }
    val openLibraryPage: (LibraryPage) -> Unit = { page ->
        libraryPage = page
        if (page != LibraryPage.Following) lastVideoPage = page
        settingsOpen = false
        destination = Destination.Library
    }
    val stateHolder = rememberSaveableStateHolder()
    val selected = model.selected
    val video = model.details?.video ?: selected
    val publisher = model.publisher
    val playlist = model.currentPlaylist
    val showingDetail = publisher != null || playlist != null
    val expanded = model.watchExpanded && selected != null
    val playback = model.playbackHost.playback
    val playing = model.pictureInPicture && !model.backgroundPlayback && !model.loginOpen && !model.likeLoginPrompt &&
        playback?.pipPlaybackActive == true
    val sourceVideoSize = playback?.videoSize
    SideEffect { onPlayer(playback, playing, sourceVideoSize) }

    var fullscreen by rememberSaveable(selected?.id) { mutableStateOf(false) }
    var playlistSheetOpen by rememberSaveable(model.playbackPlaylist?.key) { mutableStateOf(false) }
    LaunchedEffect(expanded, inPip) {
        if (!expanded || inPip) playlistSheetOpen = false
    }
    val watchTransition = remember { MutableTransitionState(false) }
    watchTransition.targetState = expanded && !inPip
    val watchCoverActive = watchTransition.currentState || watchTransition.targetState
    val hasMini = selected != null && !expanded && !inPip
    val miniTransition = remember { MutableTransitionState(false) }
    miniTransition.targetState = hasMini
    var lastMiniVideo by remember { mutableStateOf<Video?>(null) }
    if (hasMini && video != null) SideEffect { lastMiniVideo = video }
    LaunchedEffect(hasMini, miniTransition.isIdle) {
        if (!hasMini && miniTransition.isIdle) lastMiniVideo = null
    }
    val miniVideo = if (hasMini) video else lastMiniVideo
    var videoAction by remember { mutableStateOf<VideoActionRequest?>(null) }
    LaunchedEffect(inPip) { if (inPip) videoAction = null }
    BackHandler(!inPip && (expanded || showingDetail || destination != Destination.Ranking)) {
        if (expanded && fullscreen) fullscreen = false
        else if (expanded || showingDetail) model.closePage()
        else if (settingsOpen) settingsOpen = false
        else destination = Destination.Ranking
    }
    LaunchedEffect(expanded, watchTransition.isIdle) {
        if (!expanded && watchTransition.isIdle) fullscreen = false
    }
    LaunchedEffect(inPip) {
        if (inPip) fullscreen = false
    }
    val fullscreenPlayback = expanded && fullscreen && !inPip
    val hideStatus = fullscreenPlayback || model.hideStatusBar
    val hideNavigation = fullscreenPlayback || model.hideNavigationBar
    LaunchedEffect(activity, hideStatus, hideNavigation) {
        activity.updateSystemBarVisibility(hideStatus, hideNavigation)
    }
    if (fullscreenPlayback) FullscreenVideoOrientation(activity, sourceVideoSize)

    CompositionLocalProvider(LocalVideoActions provides { videoAction = it }) {
        Surface(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val rail = maxWidth >= 600.dp
                val miniBottom by animateDpAsState(
                    targetValue = if (rail || showingDetail) 10.dp else 76.dp,
                    animationSpec = tween(NicoMotion.Standard, easing = NicoMotion.standardEasing),
                    label = "mini player vertical position",
                )
                val background = Modifier.fillMaxSize().then(
                    if (watchCoverActive || inPip) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier,
                )
                CompositionLocalProvider(
                    LocalMiniPlayerInset provides if (hasMini || (miniTransition.currentState && !inPip)) 76.dp else 0.dp,
                ) {
                    Box(background) {
                        if (publisher != null) {
                            key(publisher.url) {
                                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                    PublisherScreen(publisher, model, rail)
                                }
                            }
                        } else if (playlist != null) {
                            key(playlist.url) {
                                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                    LinkedPlaylistScreen(playlist, model, rail)
                                }
                            }
                        } else {
                            MainDestinations(model, rail, destination, { next ->
                                if (next != destination) {
                                    settingsOpen = false
                                    if (next == Destination.Library) {
                                        libraryPage = LibraryPage.Saved
                                        lastVideoPage = LibraryPage.Saved
                                    }
                                }
                                destination = next
                            }, stateHolder, settingsOpen, { settingsOpen = it },
                                if (libraryPage == LibraryPage.Liked) LibraryPage.Saved else libraryPage,
                                if (lastVideoPage == LibraryPage.Liked) LibraryPage.Saved else lastVideoPage,
                                openLibraryPage)
                        }
                    }
                }
                if (inPip) {
                    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(Color.Black)) {
                        if (playback != null) {
                            PlaybackSurface(playback, Modifier.matchParentSize())
                            val comments = (model.comments as? Load.Ready)?.value.orEmpty()
                            if (!model.waitingForComments && model.showComments && comments.isNotEmpty()) {
                                val lanes = (maxHeight / 12.dp).toInt().coerceIn(1, model.commentDensity.lanes)
                                Danmaku(playback.player, comments, lanes, model.commentDensity == CommentDensity.All,
                                    Modifier.matchParentSize())
                            }
                        }
                        if (model.waitingForComments) CommentWaitStatus(Modifier.align(Alignment.Center), compact = true)
                    }
                } else {
                    if (miniVideo != null) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.safeDrawing)
                                .padding(bottom = miniBottom),
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedVisibility(
                                visibleState = miniTransition,
                                enter = fadeIn(tween(NicoMotion.Quick)) +
                                    slideInVertically(tween(NicoMotion.Standard, easing = NicoMotion.decelerate)) { it / 3 },
                                exit = fadeOut(tween(NicoMotion.Quick)) +
                                    slideOutVertically(tween(NicoMotion.Standard, easing = NicoMotion.standardEasing)) { it / 3 },
                            ) {
                                MiniPlayer(model.withSavedThumbnail(miniVideo), playback, model::expandWatch, model::stopWatch, onVideoBounds,
                                    showSurface = hasMini && !watchCoverActive, interactive = hasMini,
                                    waitingForComments = hasMini && model.waitingForComments)
                            }
                        }
                    }
                    AnimatedVisibility(
                        visibleState = watchTransition,
                        modifier = Modifier.fillMaxSize(),
                        enter = fadeIn(tween(NicoMotion.Standard)) +
                            slideInVertically(tween(NicoMotion.Enter, easing = NicoMotion.decelerate)) { it / 9 },
                        exit = fadeOut(tween(NicoMotion.Standard)) +
                            slideOutVertically(tween(NicoMotion.Standard, easing = NicoMotion.standardEasing)) { it / 9 },
                    ) {
                        if (selected != null) {
                            key(selected.id) {
                                Surface(Modifier.fillMaxSize()) {
                                    Box(Modifier.fillMaxSize().then(
                                        if (fullscreen) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                                    )) {
                                        WatchScreen(selected, model, playback, fullscreen, onVideoBounds,
                                            playlistSheetOpen, onOpenPlaylist = { playlistSheetOpen = true }, onSearch = { query, type ->
                                            model.searchFromDescription(query, type)
                                            settingsOpen = false
                                            destination = Destination.Search
                                        }, onEnterPip = if (activity.supportsPip) activity::requestPlaybackPip else null,
                                            onBackgroundPlayback = activity::toggleBackgroundPlayback) {
                                            fullscreen = !fullscreen
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (model.loginOpen) {
        AccountLogin(model::closeLogin, model::confirmLogin, model.loginChecking, model.loginError)
    } else if (playlistSheetOpen && expanded && !inPip) {
        PlaylistPlaybackSheet(model) { playlistSheetOpen = false }
    }
    VideoActionsHost(model, videoAction.takeUnless { inPip || model.loginOpen || playlistSheetOpen }) { videoAction = null }
}

@Composable
private fun MainDestinations(
    model: NicoViewModel, rail: Boolean, destination: Destination, select: (Destination) -> Unit,
    stateHolder: androidx.compose.runtime.saveable.SaveableStateHolder,
    settingsOpen: Boolean, showSettings: (Boolean) -> Unit,
    libraryPage: LibraryPage, lastVideoPage: LibraryPage,
    openLibraryPage: (LibraryPage) -> Unit,
) {
    Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (rail) {
            NavigationRail(
                containerColor = MaterialTheme.colorScheme.surface,
                windowInsets = WindowInsets(0),
            ) {
                Spacer(Modifier.height(36.dp))
                Destination.entries.forEach { entry ->
                    NavigationRailItem(
                        selected = destination == entry,
                        onClick = { select(entry) },
                        icon = { AppIcon(entry.icon, entry.label) },
                        colors = NavigationRailItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primary,
                            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
        }
        val layoutDirection = LocalLayoutDirection.current
        val swipe = if (settingsOpen) Modifier else Modifier.swipePages(layoutDirection, destination) { step ->
            Destination.entries.getOrNull(destination.ordinal + step)?.let(select)
        }
        Box(Modifier.weight(1f).fillMaxHeight().then(swipe)) {
            AnimatedContent(
                targetState = destination,
                modifier = Modifier.fillMaxSize().clipToBounds(),
                transitionSpec = {
                    val order = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    val direction = if (layoutDirection == LayoutDirection.Ltr) order else -order
                    (fadeIn(tween(NicoMotion.Standard)) +
                        slideInHorizontally(tween(NicoMotion.Enter, easing = NicoMotion.decelerate)) { it * direction / 12 })
                        .togetherWith(fadeOut(tween(NicoMotion.Quick)) +
                            slideOutHorizontally(tween(NicoMotion.Standard, easing = NicoMotion.standardEasing)) { -it * direction / 16 })
                },
                label = "destination",
            ) { screen ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 1260.dp).fillMaxSize()) {
                        stateHolder.SaveableStateProvider(screen.name) {
                            when (screen) {
                                Destination.Ranking -> RankingScreen(model, rail)
                                Destination.Search -> SearchScreen(model, rail)
                                Destination.Library -> LibraryScreen(model, rail, libraryPage, lastVideoPage,
                                    openLibraryPage) { select(Destination.Search) }
                                Destination.Account -> AccountDestination(model, rail, settingsOpen, showSettings,
                                    openLibraryPage)
                            }
                        }
                    }
                }
            }
            if (!rail) {
                BottomPill(destination, Modifier.align(Alignment.BottomCenter), select)
            }
        }
    }
}

internal fun Modifier.swipePages(layoutDirection: LayoutDirection, page: Any, onSwipe: (Int) -> Unit): Modifier =
    pointerInput(layoutDirection, page) {
        var dragged = 0f
        val threshold = 68.dp.toPx()
        val direction = if (layoutDirection == LayoutDirection.Ltr) 1 else -1
        detectHorizontalDragGestures(
            onDragStart = { dragged = 0f },
            onHorizontalDrag = { _, amount -> dragged += amount },
            onDragEnd = {
                if (dragged < -threshold) onSwipe(direction)
                else if (dragged > threshold) onSwipe(-direction)
            },
        )
    }

@Composable
private fun FullscreenVideoOrientation(activity: MainActivity, videoSize: VideoSize?) {
    DisposableEffect(activity) {
        val previousOrientation = activity.requestedOrientation
        onDispose { activity.requestedOrientation = previousOrientation }
    }
    SideEffect {
        if (videoSize != null && videoSize.width > 0 && videoSize.height > 0) {
            val width = videoSize.width * videoSize.pixelWidthHeightRatio
            val orientation = when {
                width > videoSize.height -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                width < videoSize.height -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                else -> activity.requestedOrientation
            }
            if (activity.requestedOrientation != orientation) activity.requestedOrientation = orientation
        }
    }
}

@Composable
private fun BottomPill(destination: Destination, modifier: Modifier, onSelect: (Destination) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.widthIn(max = 272.dp).fillMaxWidth(),
            shape = CircleShape,
            color = scheme.surfaceContainerHigh.copy(alpha = 0.96f),
            border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outlineVariant),
            shadowElevation = 6.dp,
        ) {
            BoxWithConstraints(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                val diameter = 50.dp
                val cellWidth = maxWidth / Destination.entries.size
                val marker by animateDpAsState(
                    cellWidth * (destination.ordinal + 0.5f) - diameter / 2,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                    label = "selected destination",
                )
                Box(Modifier.offset(x = marker).size(diameter).background(scheme.primary, CircleShape))
                Row(Modifier.selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    Destination.entries.forEach { entry ->
                        val selected = destination == entry
                        val tint by animateColorAsState(
                            if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                            tween(NicoMotion.Quick), label = "destination icon color",
                        )
                        val scale by animateFloatAsState(
                            if (selected) 1.12f else 1f, tween(NicoMotion.Standard, easing = NicoMotion.decelerate),
                            label = "destination icon scale",
                        )
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.size(diameter).clip(CircleShape)
                                    .selectable(selected, role = Role.Tab, onClick = { onSelect(entry) })
                                    .semantics { contentDescription = entry.label },
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(entry.icon, modifier = Modifier.graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }, tint = tint)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RankingScreen(model: NicoViewModel, wide: Boolean) {
    val genreBar = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppIcon(R.drawable.ic_nico, modifier = Modifier.size(32.dp), tint = Color.Unspecified)
        Text(
            stringResource(R.string.app_name),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        RankingPeriodMenu(model.rankingPeriod, model::selectRankingPeriod)
    }
    Text("検索データの最新投稿を基準に、期間内の動画を累計再生数順で表示",
        Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.fillMaxSize().nestedScroll(genreBar.nestedScrollConnection)) {
        RankingFilters(model.genres, model.rankingGenre, genreBar) { genre ->
            genreBar.state.heightOffset = 0f
            model.selectGenre(genre)
        }
        PullToRefreshBox(
            isRefreshing = model.ranking == Load.Loading,
            onRefresh = model::refreshRanking,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when (val ranking = model.ranking) {
                Load.Idle, Load.Loading -> Box(Modifier.fillMaxSize())
                Load.Failed -> MessageState("ランキングを取得できませんでした",
                    action = "再試行", onAction = model::refreshRanking)
                is Load.Ready -> if (ranking.value.isEmpty()) {
                    MessageState("表示できる動画がありません", action = "更新", onAction = model::refreshRanking)
                } else {
                    key(model.rankingGenre.id, model.rankingPeriod) {
                        VideoGrid(ranking.value, wide, ranked = true, open = model::open)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(
    model: NicoViewModel, wide: Boolean, page: LibraryPage, lastVideoPage: LibraryPage,
    select: (LibraryPage) -> Unit, openSearch: () -> Unit,
) {
    val following = page == LibraryPage.Following
    PrimaryTabRow(selectedTabIndex = if (following) 1 else 0, modifier = Modifier.padding(top = 8.dp)) {
        LabeledIconTab(!following, { select(lastVideoPage) }, "動画", R.drawable.ic_genre_animation)
        LabeledIconTab(following, { select(LibraryPage.Following) }, LibraryPage.Following.label, LibraryPage.Following.icon)
    }
    if (!following) {
        val videoPages = LibraryPage.videoPages
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                videoPages.forEachIndexed { index, section ->
                    SegmentedButton(
                        selected = page == section, onClick = { select(section) },
                        shape = SegmentedButtonDefaults.itemShape(index, videoPages.size), icon = {},
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) { SegmentedIconLabel(section.label, section.icon) }
                }
            }
        }
    } else {
        Spacer(Modifier.height(12.dp))
    }
    AnimatedContent(
        targetState = page,
        transitionSpec = { fadeIn(tween(NicoMotion.Standard)).togetherWith(fadeOut(tween(NicoMotion.Quick))) },
        label = "library section",
    ) { screen ->
        when (screen) {
            LibraryPage.Offline -> DownloadLibrary(model, wide)
            LibraryPage.Following -> FollowingLibrary(model, wide)
            LibraryPage.History -> HistoryLibrary(model, wide, openSearch)
            LibraryPage.Saved, LibraryPage.Liked -> SavedPlaylistsScreen(model, wide)
        }
    }
}

@Composable
internal fun LibraryEmptyState(message: String, icon: Int, openSearch: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.secondaryContainer) {
            Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) { AppIcon(icon) }
        }
        Text(message, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        FilledTonalButton(openSearch) { Text("動画を探す") }
    }
}

@Composable
internal fun LabeledIconTab(selected: Boolean, onClick: () -> Unit, label: String, icon: Int) {
    Tab(selected = selected, onClick = onClick) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(icon, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun SegmentedIconLabel(label: String, icon: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        AppIcon(icon, modifier = Modifier.size(18.dp))
        Text(label, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FollowingLibrary(model: NicoViewModel, wide: Boolean) {
    val followed = model.followed
    val sort = model.followingSort
    val state = rememberLazyListState()
    val sorted = remember(followed, sort) {
        when (sort) {
            FollowingSort.Newest -> followed
            FollowingSort.Oldest -> followed.asReversed()
            FollowingSort.NameAscending, FollowingSort.NameDescending -> {
                val collator = Collator.getInstance(Locale.JAPANESE).apply { strength = Collator.PRIMARY }
                val byName = followed.map { publisher ->
                    val name = Normalizer.normalize(publisher.name.ifBlank { publisher.id }.trim(), Normalizer.Form.NFKC)
                    publisher to collator.getCollationKey(name)
                }.sortedWith(compareBy({ it.second }, { it.first.id })).map { it.first }
                if (sort == FollowingSort.NameAscending) byName else byName.asReversed()
            }
        }
    }
    if (sorted.isEmpty()) {
        MessageState("フォロー中のチャンネルはありません")
    } else {
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp,
                bottom = (if (wide) 16.dp else 92.dp) + LocalMiniPlayerInset.current),
        ) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    SortMenu(sort, FollowingSort.entries, FollowingSort::label) {
                        model.changeFollowingSort(it)
                        state.requestScrollToItem(0)
                    }
                }
            }
            items(sorted, key = { it.url }) { publisher ->
                ListItem(
                    headlineContent = { Text(publisher.name.ifBlank { publisher.id }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    leadingContent = {
                        if (publisher.image.isNotBlank()) {
                            AsyncImage(publisher.image, null, Modifier.size(48.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                        } else {
                            AppIcon(R.drawable.ic_genre_avatar, modifier = Modifier.size(48.dp).padding(10.dp))
                        }
                    },
                    trailingContent = { AppIcon(R.drawable.ic_expand, modifier = Modifier.graphicsLayer { rotationZ = -90f }) },
                    modifier = Modifier.animateItem().clickable(role = Role.Button) { model.openFollowed(publisher) },
                )
            }
        }
    }
}

@Composable
internal fun VideoGrid(
    videos: List<Video>, wide: Boolean, ranked: Boolean = false,
    open: (Video) -> Unit, footer: (@Composable () -> Unit)? = null, gallery: Boolean = false,
    header: (@Composable () -> Unit)? = null, hasPill: Boolean = !wide, animateEntrance: Boolean = true,
) {
    val grid: @Composable () -> Unit = {
        LazyVerticalGrid(
            columns = when {
                wide -> GridCells.Adaptive(235.dp)
                gallery -> GridCells.Adaptive(150.dp)
                else -> GridCells.Fixed(1)
            },
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp,
                bottom = (if (hasPill) 92.dp else 16.dp) + LocalMiniPlayerInset.current),
            verticalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
            itemsIndexed(videos, key = { _, video -> video.id }) { index, video ->
                val rank = (index + 1).takeIf { ranked }
                Box(Modifier.animateItem()) {
                    if (wide || gallery || (ranked && index == 0)) {
                        PosterVideo(video, rank, ranked && !wide) { open(video) }
                    } else {
                        RowVideo(video, rank) { open(video) }
                    }
                }
            }
            if (footer != null) item(span = { GridItemSpan(maxLineSpan) }) { footer() }
        }
    }
    if (animateEntrance) NicoEntrance { grid() } else grid()
}

@Composable
private fun PosterVideo(
    video: Video, rank: Int?, featured: Boolean, onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = if (featured) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .then(if (featured) Modifier.background(scheme.surfaceContainer) else Modifier)
            .then(videoItemInteraction(video, VideoActionSource.General, null, onClick)),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Thumbnail(video, Modifier.matchParentSize(), rank,
                shape = if (featured) RoundedCornerShape(0.dp) else MaterialTheme.shapes.large)
        }
        Column(Modifier.padding(if (featured) 14.dp else 4.dp)) {
            VideoTitle(video, featured)
        }
    }
}

@Composable
internal fun RowVideo(
    video: Video, rank: Int? = null, checked: Boolean? = null,
    actionSource: VideoActionSource = VideoActionSource.General, thumbnailWidth: Dp = 120.dp,
    thumbnailImage: String = video.image, onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(MaterialTheme.shapes.medium)
            .then(videoItemInteraction(video, actionSource, checked, onClick)).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Thumbnail(video, Modifier.width(thumbnailWidth).aspectRatio(16f / 9f), rank, image = thumbnailImage)
        Column(Modifier.weight(1f)) { VideoTitle(video) }
        if (checked != null) {
            val scheme = MaterialTheme.colorScheme
            AppIcon(if (checked) R.drawable.ic_checkbox_checked else R.drawable.ic_checkbox_unchecked,
                tint = if (checked) scheme.primary else scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun VideoTitle(video: Video, featured: Boolean = false) {
    Text(video.displayTitle, style = if (featured) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold, maxLines = if (featured) 3 else 2, overflow = TextOverflow.Ellipsis)
    val views = if (video.views >= 0) remember(video.views) { formatViews(video.views) } else ""
    val metadata = listOf(views, videoPostingAge(video.postedAt), video.author)
        .filter { it.isNotBlank() }.joinToString(" ・ ")
    if (metadata.isNotBlank()) {
        Text(metadata, Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun formatViews(views: Long): String = NumberFormat.getIntegerInstance(Locale.JAPAN).format(views) + " 回再生"

@Composable
internal fun Thumbnail(
    video: Video, modifier: Modifier, rank: Int?, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp),
    image: String = video.image,
) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.clip(shape).background(scheme.surfaceContainerHigh)) {
        AppIcon(R.drawable.ic_play, modifier = Modifier.align(Alignment.Center).size(30.dp),
            tint = scheme.onSurfaceVariant)
        if (image.isNotBlank()) {
            AsyncImage(model = image, contentDescription = null,
                modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        if (rank != null) {
            Surface(Modifier.align(Alignment.TopStart).padding(6.dp), shape = RoundedCornerShape(6.dp),
                color = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer) {
                Text(rank.toString(), Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    .semantics { contentDescription = "${rank}位" },
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
        if (video.duration > 0) {
            Surface(Modifier.align(Alignment.BottomEnd).padding(5.dp), shape = RoundedCornerShape(5.dp),
                color = scheme.inverseSurface, contentColor = scheme.inverseOnSurface) {
                Text(formatTime(video.duration), Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall, lineHeight = 14.sp)
            }
        }
    }
}

internal fun formatTime(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    val remainder = seconds % 60
    return if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, remainder)
    else String.format(Locale.ROOT, "%d:%02d", minutes, remainder)
}

@Composable
internal fun AppIcon(id: Int, description: String? = null, modifier: Modifier = Modifier,
    tint: androidx.compose.ui.graphics.Color = LocalContentColor.current) {
    Icon(painterResource(id), description, modifier, tint)
}

@Composable
internal fun LoadingState(label: String) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(26.dp).semantics { contentDescription = label })
    }
}

@Composable
internal fun MessageState(title: String, action: String? = null,
    onAction: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (action != null && onAction != null) OutlinedButton(onAction) { Text(action) }
    }
}



