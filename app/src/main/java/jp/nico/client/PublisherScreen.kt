package jp.nico.client

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PublisherScreen(publisher: Publisher, model: NicoViewModel, wide: Boolean) {
    var tab by rememberSaveable(publisher.url) { mutableIntStateOf(if (model.currentPlaylist == null) 0 else 1) }
    val playlist = model.currentPlaylist
    val stateHolder = rememberSaveableStateHolder()
    val state = model.publisherListing
    val profile = (state as? Load.Ready)?.value?.profile ?: PublisherProfile(publisher, "", -1)
    val following = model.followed.any { it.url == publisher.url }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 430.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(model::closePage) { AppIcon(R.drawable.ic_back, "戻る") }
                if (playlist != null) PlaylistTitle(playlist)
            }
            if (playlist != null) {
                key(playlist.url) {
                    NicoEntrance(Modifier.weight(1f).fillMaxWidth()) { PlaylistVideos(playlist, model, wide) }
                }
            } else {
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds()
                        .swipePages(LocalLayoutDirection.current, tab) { tab = (tab + it).coerceIn(0, 1) },
                    transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (fadeIn(tween(NicoMotion.Standard)) + slideInHorizontally(
                            tween(NicoMotion.Standard, easing = NicoMotion.decelerate),
                        ) { it * direction / 18 }).togetherWith(fadeOut(tween(NicoMotion.Quick)))
                    },
                    label = "channel content",
                ) { page ->
                    stateHolder.SaveableStateProvider(page) {
                        val header: @Composable () -> Unit = {
                            Column {
                                Box(
                                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(Modifier.widthIn(max = 1100.dp).fillMaxWidth()) {
                                        PublisherHeader(profile, following, compact) { model.toggleFollow(profile.publisher) }
                                    }
                                }
                                PrimaryTabRow(selectedTabIndex = tab) {
                                    LabeledIconTab(tab == 0, { tab = 0 }, "投稿動画", R.drawable.ic_genre_animation)
                                    LabeledIconTab(tab == 1, { tab = 1 }, "プレイリスト", R.drawable.ic_playlist)
                                }
                            }
                        }
                        PullToRefreshBox(
                            isRefreshing = if (page == 0) state == Load.Loading else model.playlists == Load.Loading,
                            onRefresh = { if (page == 0) model.refreshPublisher() else model.refreshPlaylists() },
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (page == 0) PublisherUploads(model, wide, header) else PublisherPlaylists(model, header)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PublisherUploads(model: NicoViewModel, wide: Boolean, header: @Composable () -> Unit) {
    val uploads = (model.publisherListing as? Load.Ready)?.value?.uploads
    VideoGrid(
        videos = uploads?.videos.orEmpty(), wide = wide, gallery = true, hasPill = false,
        animateEntrance = false, open = model::openPublisherVideo,
        header = {
            Column {
                header()
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    SortMenu(model.publisherSort, PublisherSort.entries, PublisherSort::label, model::changePublisherSort)
                }
            }
        },
        footer = if (model.publisherListing == Load.Failed || uploads?.videos?.isEmpty() == true || uploads?.next != null) ({
            when {
                model.publisherListing == Load.Failed ->
                    MessageState("投稿動画を取得できませんでした", action = "再試行", onAction = model::refreshPublisher)
                uploads?.videos?.isEmpty() == true -> MessageState("公開されている投稿動画はありません")
                uploads?.next != null -> Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    when {
                        model.loadingPublisherMore -> CircularProgressIndicator(Modifier.size(24.dp))
                        model.publisherMoreFailed -> TextButton(model::morePublisherVideos) { Text("続きの取得を再試行") }
                        else -> OutlinedButton(model::morePublisherVideos) { Text("もっと見る") }
                    }
                }
            }
        }) else null,
    )
}

@Composable
private fun PublisherPlaylists(model: NicoViewModel, header: @Composable () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp + LocalMiniPlayerInset.current),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        item { header() }
        when (val lists = model.playlists) {
            Load.Idle, Load.Loading -> Unit
            Load.Failed -> item {
                MessageState("プレイリストを取得できませんでした", action = "再試行", onAction = model::refreshPlaylists)
            }
            is Load.Ready -> if (lists.value.isEmpty()) {
                item { MessageState("公開されているプレイリストはありません") }
            } else {
                items(lists.value, key = { it.url }) { entry -> PlaylistRow(entry) { model.openPlaylist(entry) } }
            }
        }
    }
}

@Composable
private fun PublisherHeader(profile: PublisherProfile, followed: Boolean, compact: Boolean, onFollow: () -> Unit) {
    val publisher = profile.publisher
    val scheme = MaterialTheme.colorScheme
    var expanded by rememberSaveable(publisher.url) { mutableStateOf(false) }
    val angle by animateFloatAsState(
        if (expanded) 180f else 0f, tween(NicoMotion.Standard, easing = NicoMotion.standardEasing),
        label = "profile disclosure",
    )
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainer, contentColor = scheme.onSurface,
    ) {
        Column(Modifier.padding(if (compact) 10.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(Modifier.size(if (compact) 42.dp else 68.dp), shape = CircleShape, color = scheme.surface) {
                    if (publisher.image.isBlank()) {
                        Box(contentAlignment = Alignment.Center) { AppIcon(R.drawable.ic_genre_avatar) }
                    } else {
                        AsyncImage(publisher.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val name = publisher.name.ifBlank { if (publisher.channel) "チャンネル" else "投稿者" }
                    Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, maxLines = if (expanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis)
                    if (profile.followers >= 0) {
                        val count = remember(profile.followers) { NumberFormat.getIntegerInstance(Locale.JAPAN).format(profile.followers) }
                        Text("$count フォロワー", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (followed) {
                    OutlinedButton(onFollow, Modifier.semantics { onClick(label = "フォローを解除", action = null) }) {
                        AppIcon(R.drawable.ic_following, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text("フォロー中")
                    }
                } else {
                    Button(onFollow) {
                        AppIcon(R.drawable.ic_follow, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text("フォロー")
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton({ expanded = !expanded }) {
                    AppIcon(R.drawable.ic_expand, if (expanded) "プロフィールを閉じる" else "プロフィールを表示",
                        Modifier.rotate(angle))
                }
            }
            AnimatedVisibility(
                expanded && profile.description.isNotBlank(),
                enter = expandVertically(tween(NicoMotion.Standard)) + fadeIn(tween(NicoMotion.Standard)),
                exit = shrinkVertically(tween(NicoMotion.Standard)) + fadeOut(tween(NicoMotion.Quick)),
            ) {
                Text(profile.description, Modifier.heightIn(max = if (compact) 52.dp else 112.dp)
                    .verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun LinkedPlaylistScreen(playlist: NicoPlaylist, model: NicoViewModel, wide: Boolean) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(model::closePage) { AppIcon(R.drawable.ic_back, "戻る") }
            PlaylistTitle(playlist)
        }
        NicoEntrance(Modifier.weight(1f).fillMaxWidth()) { PlaylistVideos(playlist, model, wide) }
    }
}

@Composable
private fun RowScope.PlaylistTitle(playlist: NicoPlaylist) {
    Text(playlist.title, Modifier.weight(1f).semantics { heading() },
        style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PlaylistRow(entry: NicoPlaylist, open: () -> Unit) {
    ListItem(
        headlineContent = { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val type = if (entry.series) "シリーズ" else "マイリスト"
            Text(if (entry.count >= 0) "$type ・ ${entry.count} 本" else type)
        },
        leadingContent = {
            Box(
                Modifier.size(width = 76.dp, height = 48.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (entry.image.isNotBlank()) AsyncImage(entry.image, null, Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop)
                else AppIcon(R.drawable.ic_genre_animation)
            }
        },
        trailingContent = { AppIcon(R.drawable.ic_expand, modifier = Modifier.rotate(-90f)) },
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable { open() },
    )
}

@Composable
private fun PlaylistVideos(playlist: NicoPlaylist, model: NicoViewModel, wide: Boolean) {
    when (val state = model.playlistVideos) {
        Load.Idle, Load.Loading -> LoadingState("プレイリストを読み込み中")
        Load.Failed -> MessageState("プレイリストを取得できませんでした", action = "再試行",
            onAction = { model.openPlaylist(playlist) })
        is Load.Ready -> if (state.value.videos.isEmpty()) {
            MessageState("公開動画はありません")
        } else {
            VideoGrid(state.value.videos, wide, gallery = true, hasPill = false, animateEntrance = false,
                open = model::openPlaylistVideo,
                footer = if (state.value.next != null) ({
                    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                        when {
                            model.loadingPlaylistMore -> CircularProgressIndicator(Modifier.size(24.dp))
                            model.playlistMoreFailed -> TextButton(model::morePlaylistVideos) { Text("続きの取得を再試行") }
                            else -> OutlinedButton(model::morePlaylistVideos) { Text("もっと見る") }
                        }
                    }
                }) else null)
        }
    }
}

