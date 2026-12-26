package jp.nico.client

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.launch

private enum class WatchPanel { Playback, Comments, Save, Topics }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WatchScreen(
    selected: Video, model: NicoViewModel, playback: NicoPlayback?, fullscreen: Boolean,
    onVideoBounds: (Rect) -> Unit, playlistSheetOpen: Boolean, onOpenPlaylist: () -> Unit,
    onSearch: (String, SearchType) -> Unit, onEnterPip: (() -> Boolean)?,
    onBackgroundPlayback: () -> Boolean, toggleFullscreen: () -> Unit,
) {
    val details = model.details
    val video = details?.video ?: selected
    val context = LocalContext.current
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val enterPip = onEnterPip?.let { enter ->
        {
            if (!enter()) Toast.makeText(context, "小窓再生に切り替えられませんでした", Toast.LENGTH_SHORT).show()
        }
    }
    val backgroundPlayback = {
        if (!onBackgroundPlayback()) {
            Toast.makeText(context, "バックグラウンド再生に切り替えられませんでした", Toast.LENGTH_SHORT).show()
        }
    }
    val openDescriptionUrl: (String) -> Unit = { url ->
        when (val target = NicoContentLink.fromUrl(url)) {
            is NicoContentLink.Watch -> model.openRelated(target.video)
            is NicoContentLink.Author -> model.openPublisher(target.publisher)
            is NicoContentLink.Playlist -> model.openLinkedPlaylist(target.playlist)
            is NicoContentLink.Search -> onSearch(target.query, target.type)
            null -> if (!context.openInBrowser(url)) {
                scope.launch { snackbars.showSnackbar("ブラウザでリンクを開けませんでした") }
            }
        }
    }
    val onSearchTag: (String) -> Unit = { onSearch(it, SearchType.Tag) }
    var askedNotifications by rememberSaveable { mutableStateOf(false) }
    var pendingQuality by rememberSaveable { mutableStateOf<Int?>(null) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        model.download(video, pendingQuality)
        pendingQuality = null
    }
    val download: (Int?) -> Unit = { height ->
        if (Build.VERSION.SDK_INT >= 33 && !askedNotifications &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingQuality = height
            askedNotifications = true
            requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else model.download(video, height)
    }
    var panel by rememberSaveable { mutableStateOf<WatchPanel?>(null) }
    val openComments = { panel = WatchPanel.Comments }
    val openSave = { panel = WatchPanel.Save }
    val openTopics = { panel = WatchPanel.Topics }
    val player: @Composable (Modifier) -> Unit = { modifier ->
        if (playback != null && !playback.failed) {
            val comments = (model.comments as? Load.Ready)?.value.orEmpty()
            NicoPlayer(
                playback, comments, model.commentDensity, modifier,
                fullscreen, panel != null || playlistSheetOpen, toggleFullscreen,
                model.showComments, model::setCommentsVisible,
                openComments, { panel = WatchPanel.Playback }, onVideoBounds,
                model.backgroundPlayback, backgroundPlayback, enterPip, model.waitingForComments,
            )
        } else {
            VideoPlaceholder(
                model.withSavedThumbnail(video), model.watch == Load.Failed || playback?.failed == true, details != null,
                modifier, model::retryWatch, fullscreen, toggleFullscreen,
                model.watchIssue, (model.account as? Load.Ready)?.value != null,
                { model.openLogin(forVideo = true) },
                model.waitingForComments,
                { panel = WatchPanel.Playback },
            )
        }
    }
    val copyLink = {
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("ニコニコ動画", video.url))
        if (android.os.Build.VERSION.SDK_INT < 33) scope.launch {
            snackbars.showSnackbar("リンクをコピーしました")
        }
        Unit
    }

    if (model.likeLoginPrompt) {
        AlertDialog(
            onDismissRequest = model::dismissLikeLoginPrompt,
            icon = { AppIcon(R.drawable.ic_like) },
            title = { Text("ログインしますか？") },
            text = { Text("動画にいいねするにはニコニコへのログインが必要です。") },
            confirmButton = { TextButton(model::confirmLikeLogin) { Text("ログイン") } },
            dismissButton = { TextButton(model::dismissLikeLoginPrompt) { Text("キャンセル") } },
        )
    }
    if (panel != null) {
        ModalBottomSheet(onDismissRequest = { panel = null }) {
            when (panel) {
                WatchPanel.Playback -> PlaybackOptions(
                    model, playback,
                    onEnterPip?.let { enter -> { enter().also { if (it) panel = null } } },
                    { onBackgroundPlayback().also { if (it) panel = null } },
                )
                WatchPanel.Comments -> SyncedComments(model.comments, playback, model::refreshComments)
                WatchPanel.Save -> SaveToPlaylistContent(model, video) { panel = null }
                WatchPanel.Topics -> if (details != null) {
                    WatchTopics(details) { tag ->
                        panel = null
                        onSearchTag(tag)
                    }
                }
                null -> Unit
            }
        }
    }
    LaunchedEffect(model.downloadError, video.id) {
        if (model.downloadError == video.id) {
            model.clearDownloadError()
            snackbars.showSnackbar("ダウンロードを開始できませんでした")
        }
    }
    LaunchedEffect(model.likeMessage) {
        val message = model.likeMessage ?: return@LaunchedEffect
        model.clearLikeMessage()
        scope.launch { snackbars.showSnackbar(message) }
    }
    if (fullscreen) {
        player(Modifier.fillMaxSize())
        return
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbars) },
        topBar = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                IconButton(model::closePage) { AppIcon(R.drawable.ic_back, "戻る") }
            }
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            if (maxWidth >= 840.dp) {
                Row(
                    Modifier.widthIn(max = 1320.dp).fillMaxSize().padding(start = 24.dp, end = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    Column(
                        Modifier.weight(1.75f).fillMaxHeight().verticalScroll(rememberScrollState())
                            .padding(bottom = 24.dp),
                    ) {
                        player(Modifier.fillMaxWidth())
                        WatchMetadata(video, details, model, copyLink, openComments, playback?.quality, download,
                            openDescriptionUrl, onSearchTag, onOpenPlaylist, openSave, openTopics,
                            Modifier.padding(top = 18.dp))
                    }
                    LazyColumn(
                        Modifier.weight(1f).fillMaxHeight(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        relatedVideos(model.related, model::refreshRelated, model::openRelated)
                    }
                }
            } else {
                val playerWidth = (maxWidth - 28.dp).coerceIn(1.dp, maxOf(1.dp, maxHeight * 0.93f))
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        player(Modifier.width(playerWidth))
                    }
                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item("video-info") {
                            WatchMetadata(video, details, model, copyLink, openComments, playback?.quality, download,
                                openDescriptionUrl, onSearchTag, onOpenPlaylist, openSave, openTopics)
                        }
                        item("related-divider") {
                            HorizontalDivider(Modifier.padding(top = 10.dp, bottom = 6.dp))
                        }
                        relatedVideos(model.related, model::refreshRelated, model::openRelated)
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPlaceholder(
    video: Video, failed: Boolean, hasDetails: Boolean, modifier: Modifier, onRetry: () -> Unit,
    fullscreen: Boolean, exitFullscreen: () -> Unit,
    issue: WatchIssue?, signedIn: Boolean, onLogin: () -> Unit,
    waitingForComments: Boolean, onSettings: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val frame = if (fullscreen) modifier else modifier.aspectRatio(16f / 9f).clip(MaterialTheme.shapes.extraLarge)
    Box(
        frame.background(scheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!failed && video.image.isNotBlank()) {
            AsyncImage(video.image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        if (failed && issue != null) {
            val showLogin = issue.loginRelevant && (!signedIn || issue == WatchIssue.Login)
            when {
                showLogin -> MessageState(issue.title, action = if (signedIn) "再ログイン" else "ログイン",
                    onAction = onLogin)
                issue.loginRelevant -> MessageState(issue.title, action = "再試行", onAction = onRetry)
                else -> MessageState(issue.title)
            }
        } else if (failed) {
            MessageState(if (hasDetails) "再生できませんでした" else "動画を開けませんでした",
                action = "再試行", onAction = onRetry)
        } else if (waitingForComments) {
            CommentWaitStatus()
            Surface(Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.displayCutout).padding(4.dp),
                shape = CircleShape, color = scheme.surfaceContainerHigh) {
                IconButton(onSettings) { AppIcon(R.drawable.ic_settings, "再生設定") }
            }
        } else {
            Surface(shape = CircleShape, color = scheme.surface) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp)
                        .semantics { contentDescription = "動画を読み込み中" })
                }
            }
        }
        if (fullscreen) {
            IconButton(exitFullscreen, Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.displayCutout)) {
                AppIcon(R.drawable.ic_fullscreen_exit, "全画面を終了")
            }
        }
    }
}

@Composable
private fun WatchMetadata(
    video: Video, details: VideoDetails?, model: NicoViewModel, copyLink: () -> Unit, openComments: () -> Unit,
    quality: Int?, download: (Int?) -> Unit,
    openUrl: (String) -> Unit, searchTag: (String) -> Unit, openPlaylist: () -> Unit, openSave: () -> Unit,
    openTopics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val currentOpenUrl by rememberUpdatedState(openUrl)
    val currentSearchTag by rememberUpdatedState(searchTag)
    val description = remember(details?.description, video.url, scheme.primary) {
        videoDescription(details?.description.orEmpty(), video.url,
            TextLinkStyles(style = SpanStyle(color = scheme.primary, textDecoration = TextDecoration.Underline)),
            { currentOpenUrl(it) }, { currentSearchTag(it) })
    }
    var showDescription by rememberSaveable { mutableStateOf(false) }
    var titleClipped by remember(video.title) { mutableStateOf(false) }
    val isSaved = model.savedPlaylists.any { playlist -> playlist.videos.any { it.id == video.id } }
    val chevron by animateFloatAsState(
        if (showDescription) 180f else 0f,
        tween(NicoMotion.Standard, easing = NicoMotion.standardEasing),
        label = "description disclosure",
    )

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (video.title != video.id) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    video.displayTitle, Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = if (showDescription) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!showDescription) titleClipped = it.hasVisualOverflow },
                )
                if (description.isNotBlank() || titleClipped || showDescription) {
                    IconButton(onClick = { showDescription = !showDescription }) {
                        AppIcon(R.drawable.ic_expand, if (showDescription) "説明を閉じる" else "説明を表示",
                            Modifier.rotate(chevron))
                    }
                }
            }
        }

        if (video.author.isNotBlank() || video.views >= 0) {
            val avatar = details?.authorImage.orEmpty()
            val creator = details?.publisher
            val authorRow = if (creator == null) Modifier else Modifier
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClickLabel = "投稿者のページを開く") { model.openPublisher(creator) }
            Row(
                authorRow.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (avatar.isNotBlank()) {
                    AsyncImage(avatar, null, Modifier.size(34.dp).clip(CircleShape)
                        .background(scheme.secondaryContainer), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f)) {
                    if (video.author.isNotBlank()) {
                        Text(video.author, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (video.views >= 0) {
                        Text(remember(video.views) { formatViews(video.views) },
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
                if (creator != null) {
                    AppIcon(R.drawable.ic_expand, modifier = Modifier.rotate(-90f).padding(4.dp))
                }
            }
        }

        PlaylistPlaybackButton(model, openPlaylist)

        WatchDisclosure(showDescription && description.isNotBlank()) {
            Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerLow) {
                Text(description, Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }

        val entry = model.downloads.firstOrNull { it.video.id == video.id }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WatchLikeButton(model.watchLike, model.changingLike, model::toggleWatchLike)
            FilledTonalIconButton(
                onClick = openSave,
                enabled = video.title != video.id || isSaved,
            ) {
                AppIcon(if (isSaved) R.drawable.ic_saved else R.drawable.ic_bookmark,
                    if (isSaved) "保存先を変更" else "プレイリストに保存")
            }
            FilledTonalIconButton(openComments, enabled = details != null) {
                AppIcon(R.drawable.ic_comments, "コメント一覧を表示")
            }
            FilledTonalIconButton(
                onClick = openTopics,
                enabled = details != null && (details.tags.isNotEmpty() || details.genre.isNotBlank()),
            ) {
                AppIcon(R.drawable.ic_tag, "タグとジャンルを表示")
            }
            FilledTonalIconButton(copyLink) { AppIcon(R.drawable.ic_link, "動画リンクをコピー") }
            val stream = (model.watch as? Load.Ready)?.value
            FilledTonalIconButton(
                onClick = {
                    when {
                        entry == null -> download(quality)
                        entry.status.isActive() -> model.removeDownload(video)
                        entry.status == OfflineStatus.Failed -> model.retryDownload(entry)
                    }
                },
                enabled = (entry == null && stream?.offline == false) || entry?.status?.isActive() == true ||
                    entry?.status == OfflineStatus.Failed,
            ) {
                when {
                    entry?.status?.isActive() == true -> AppIcon(R.drawable.ic_clear, "ダウンロードを中止")
                    entry?.status == OfflineStatus.Failed -> AppIcon(R.drawable.ic_refresh, "ダウンロードを再試行")
                    entry?.status == OfflineStatus.Complete -> AppIcon(R.drawable.ic_check, "ダウンロード済み")
                    else -> AppIcon(R.drawable.ic_download, "端末にダウンロード")
                }
            }
        }
        if (entry != null && entry.status != OfflineStatus.Complete) {
            DownloadProgress(entry, Modifier.fillMaxWidth().padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun WatchTopics(details: VideoDetails, searchTag: (String) -> Unit) {
    val typography = MaterialTheme.typography
    Column(
        Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("タグ・ジャンル", Modifier.semantics { heading() }, style = typography.titleLarge)
        if (details.genre.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("ジャンル", Modifier.semantics { heading() }, style = typography.labelLarge)
                Text(details.genre, style = typography.bodyLarge)
            }
        }
        if (details.tags.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("タグ", Modifier.semantics { heading() }, style = typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    details.tags.forEach { tag ->
                        AssistChip(
                            onClick = { searchTag(tag) },
                            label = { Text(tag) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchLikeButton(like: VideoLike, changing: Boolean, toggle: () -> Unit) {
    val liked = like.liked == true
    val scheme = MaterialTheme.colorScheme
    val count = remember(like.count) {
        if (like.count >= 0) NumberFormat.getIntegerInstance(Locale.JAPAN).format(like.count) else ""
    }
    FilledTonalButton(
        onClick = toggle,
        enabled = !changing,
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = Modifier.semantics {
            stateDescription = when {
                changing -> "更新中"
                liked -> "いいね済み"
                else -> "未選択"
            }
        },
        colors = if (liked) ButtonDefaults.filledTonalButtonColors(
            containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer,
        ) else ButtonDefaults.filledTonalButtonColors(),
    ) {
        AppIcon(if (liked) R.drawable.ic_liked else R.drawable.ic_like, "いいね",
            modifier = Modifier.size(ButtonDefaults.IconSize))
        if (count.isNotEmpty()) {
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(count, maxLines = 1)
        }
    }
}

@Composable
private fun WatchDisclosure(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = expandVertically(tween(NicoMotion.Standard, easing = NicoMotion.standardEasing),
            expandFrom = Alignment.Top) + fadeIn(tween(NicoMotion.Standard)),
        exit = shrinkVertically(tween(NicoMotion.Standard, easing = NicoMotion.standardEasing),
            shrinkTowards = Alignment.Top) + fadeOut(tween(NicoMotion.Quick)),
    ) { content() }
}

private fun LazyListScope.relatedVideos(state: Load<List<Video>>, retry: () -> Unit, open: (Video) -> Unit) {
    item("related-heading") {
        Text(
            "関連動画", Modifier.padding(bottom = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        )
    }
    when (state) {
        Load.Idle, Load.Loading -> item("related-loading") { LoadingState("関連動画を取得中") }
        Load.Failed -> item("related-error") {
            MessageState("関連動画を取得できませんでした", action = "再試行", onAction = retry)
        }
        is Load.Ready -> if (state.value.isEmpty()) {
            item("related-empty") { MessageState("関連動画はありません") }
        } else {
            items(state.value, key = { "related-" + it.id }) { video ->
                Box(Modifier.animateItem()) { RowVideo(video, onClick = { open(video) }) }
            }
        }
    }
}
