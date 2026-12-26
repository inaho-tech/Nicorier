package jp.nico.client

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

private const val likedPlaylistKey = "account:likes"

@Composable
internal fun SavedPlaylistsScreen(model: NicoViewModel, wide: Boolean) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var create by rememberSaveable { mutableStateOf(false) }
    val bottom = (if (wide) 16.dp else 92.dp) + LocalMiniPlayerInset.current
    val state = rememberLazyListState()
    val canShowLikes = model.canShowLikedVideos
    LaunchedEffect(canShowLikes) {
        if (!canShowLikes && selectedId == likedPlaylistKey) selectedId = null
    }
    BackHandler((create || selectedId != null) && !model.watchExpanded) {
        if (create) create = false else selectedId = null
    }
    val direction = LocalLayoutDirection.current
    AnimatedContent(
        targetState = create,
        modifier = Modifier.fillMaxSize().clipToBounds(),
        transitionSpec = { playlistCreationTransition(direction) },
        label = "create playlist",
    ) { creating ->
        if (creating) {
            PlaylistCreationScreen(model, bottom, back = { create = false }) { name ->
                model.createSavedPlaylist(name)
                create = false
            }
        } else {
            SavedPlaylistList(model, selectedId, bottom, state, { create = true }) { selectedId = it }
        }
    }
}

@Composable
private fun SavedPlaylistList(
    model: NicoViewModel, selectedId: String?, bottom: Dp, state: LazyListState,
    create: () -> Unit, select: (String?) -> Unit,
) {
    AnimatedContent(
        targetState = selectedId,
        transitionSpec = { fadeIn(tween(NicoMotion.Standard)) togetherWith fadeOut(tween(NicoMotion.Quick)) },
        label = "saved playlists",
    ) { id ->
        if (id == likedPlaylistKey) {
            if (model.canShowLikedVideos) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ select(null) }) { AppIcon(R.drawable.ic_back, "保存済みの一覧に戻る") }
                        Text("いいねした動画", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    }
                    LikedLibrary(model, bottom)
                }
            }
            return@AnimatedContent
        }
        val playlist = model.savedPlaylists.firstOrNull { it.id == id }
        if (playlist == null) {
            val sort = model.savedPlaylistSort
            val likes = (model.likedVideos as? Load.Ready)?.value
            val accountPlaylist = if (model.canShowLikedVideos) SavedPlaylist(
                likedPlaylistKey, "いいねした動画", likes?.videos.orEmpty(),
                maxOf(likes?.latestAdditionAt ?: 0, model.likedPlaylistLastAddition),
            ) else null
            val entries = sortedSavedPlaylists(model.savedPlaylists + listOfNotNull(accountPlaylist), sort)
            val loadPreview = model.canShowLikedVideos && model.likedVideos == Load.Idle && !model.watchExpanded
            LaunchedEffect(loadPreview) {
                if (loadPreview) model.loadLikedVideos()
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                state = state,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = bottom),
            ) {
                item {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (entries.size > 1) Arrangement.SpaceBetween else Arrangement.End,
                    ) {
                        if (entries.size > 1) {
                            SortMenu(sort, SavedPlaylistSort.entries, SavedPlaylistSort::label) { selected ->
                                model.changeSavedPlaylistSort(selected)
                                state.requestScrollToItem(0)
                            }
                        }
                        FilledTonalButton(onClick = create) { NewPlaylistButtonLabel() }
                    }
                }
                if (entries.isEmpty()) {
                    item { MessageState("保存したプレイリストはありません") }
                }
                items(entries, key = { it.id }) { entry ->
                    val account = entry.id == likedPlaylistKey
                    val cover = if (account) entry.videos.firstOrNull { it.image.isNotBlank() } else entry.videos.firstOrNull()
                    val count = if (account) likes?.total ?: likes?.videos?.size?.takeIf { likes.next == null }
                        else entry.videos.size
                    SavedPlaylistRow(entry.name, cover, count, Modifier.animateItem()) {
                        select(entry.id)
                    }
                }
            }
        } else {
            SavedPlaylistDetail(model, playlist, bottom) { select(null) }
        }
    }
}

@Composable
private fun SavedPlaylistRow(title: String, cover: Video?, count: Int?, modifier: Modifier, open: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = count?.let { { Text("${it}本") } },
        leadingContent = {
            val imageSize = Modifier.width(80.dp).aspectRatio(16f / 9f)
            if (cover != null) Thumbnail(cover, imageSize, rank = null)
            else Surface(
                imageSize, shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(contentAlignment = Alignment.Center) { AppIcon(R.drawable.ic_playlist) }
            }
        },
        trailingContent = { SettingsChevron() },
        modifier = modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = open),
    )
}

@Composable
private fun sortedSavedPlaylists(playlists: List<SavedPlaylist>, sort: SavedPlaylistSort): List<SavedPlaylist> {
    return remember(playlists, sort) {
        if (sort == SavedPlaylistSort.RecentlyAdded) {
            playlists.sortedWith(compareByDescending<SavedPlaylist> { it.videos.isNotEmpty() }
                .thenByDescending { it.lastVideoAddition })
        } else {
            val collator = Collator.getInstance(Locale.JAPANESE).apply { strength = Collator.PRIMARY }
            val names = playlists.associate { it.id to collator.getCollationKey(Normalizer.normalize(it.name, Normalizer.Form.NFKC)) }
            val byName = compareBy<SavedPlaylist> { names.getValue(it.id) }
            playlists.sortedWith(if (sort == SavedPlaylistSort.NameAscending) byName else byName.reversed())
        }
    }
}

@Composable
private fun SavedPlaylistDetail(
    model: NicoViewModel, playlist: SavedPlaylist, bottom: Dp, back: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var rename by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var delete by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Video?>(null) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { AppIcon(R.drawable.ic_back, "保存済みの一覧に戻る") }
            Column(Modifier.weight(1f)) {
                Text(playlist.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${playlist.videos.size}本", style = MaterialTheme.typography.bodySmall)
            }
            Box {
                TextButton(onClick = { menu = true }) { Text("編集") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("名前を変更") }, onClick = { menu = false; rename = true })
                    DropdownMenuItem(text = { Text("プレイリストを削除") }, onClick = { menu = false; delete = true })
                }
            }
        }
        if (playlist.videos.isEmpty()) {
            MessageState("再生ページからこのプレイリストに保存できます")
        } else {
            val state = rememberLazyListState()
            val entries = playlist.videos.associateBy { it.id }
            val drag = rememberPlaylistDrag(state, playlist.videos.map { it.id }) {
                model.reorderSavedPlaylistVideos(playlist.id, it)
            }
            LazyColumn(state = state, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottom)) {
                items(drag.order.mapNotNull(entries::get), key = { it.id }) { video ->
                    val moving = drag.activeKey == video.id
                    Surface(
                        modifier = if (moving) drag.position(video.id) else Modifier.animateItem(),
                        color = if (moving) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (entries.size > 1) PlaylistDragHandle(video.id, video.title, drag)
                            Box(Modifier.weight(1f)) {
                                RowVideo(video, thumbnailWidth = 88.dp) { model.openSavedVideo(playlist.id, video) }
                            }
                            IconButton(onClick = { remove = video }) {
                                AppIcon(R.drawable.ic_clear, "このプレイリストから動画を外す")
                            }
                        }
                    }
                }
            }
        }
    }
    if (rename) {
        PlaylistNameDialog(model, playlist, { rename = false }) {
            model.renameSavedPlaylist(playlist.id, it)
            rename = false
        }
    }
    if (delete) {
        AlertDialog(
            onDismissRequest = { delete = false },
            title = { Text("プレイリストを削除しますか？") },
            text = { Text(playlist.name) },
            dismissButton = { TextButton({ delete = false }) { Text("キャンセル") } },
            confirmButton = {
                TextButton({
                    model.deleteSavedPlaylist(playlist.id)
                    back()
                }) { Text("削除") }
            },
        )
    }
    remove?.let { video ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("このプレイリストから外しますか？") },
            text = { Text(video.displayTitle) },
            dismissButton = { TextButton({ remove = null }) { Text("キャンセル") } },
            confirmButton = {
                TextButton({
                    model.setSavedPlaylistVideo(playlist.id, video, included = false)
                    remove = null
                }) { Text("外す") }
            },
        )
    }
}

@Composable
internal fun SaveToPlaylistContent(
    model: NicoViewModel, video: Video, back: (() -> Unit)? = null, close: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    val direction = LocalLayoutDirection.current
    val listState = rememberLazyListState()
    val entries = sortedSavedPlaylists(model.savedPlaylists, model.savedPlaylistSort)
    BackHandler(creating || back != null) {
        if (creating) creating = false else back?.invoke()
    }
    AnimatedContent(
        targetState = creating,
        modifier = Modifier.fillMaxWidth().clipToBounds(),
        transitionSpec = { playlistCreationTransition(direction) },
        label = "create playlist from video",
    ) { form ->
        if (form) {
            PlaylistCreationScreen(
                model, 16.dp, back = { creating = false }, saveVideo = true, fullScreen = false,
                submit = { name ->
                    model.createSavedPlaylist(name, video)
                    creating = false
                },
            )
        } else {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (back != null) IconButton(back) { AppIcon(R.drawable.ic_back, "動画のオプションに戻る") }
                    Text("プレイリストに保存", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge)
                    TextButton(close) { Text("完了") }
                }
                TextButton(onClick = { creating = true }) { NewPlaylistButtonLabel() }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp), state = listState) {
                    items(entries, key = { it.id }) { playlist ->
                        val included = playlist.videos.any { it.id == video.id }
                        val scheme = MaterialTheme.colorScheme
                        ListItem(
                            headlineContent = { Text(playlist.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            leadingContent = {
                                AppIcon(if (included) R.drawable.ic_checkbox_checked else R.drawable.ic_checkbox_unchecked,
                                    tint = if (included) scheme.primary else scheme.onSurfaceVariant)
                            },
                            modifier = Modifier.clip(MaterialTheme.shapes.medium)
                                .toggleable(included, role = Role.Checkbox) {
                                    model.setSavedPlaylistVideo(playlist.id, video, it)
                                },
                            colors = ListItemDefaults.colors(containerColor = scheme.surfaceContainerLow),
                        )
                    }
                }
            }
        }
    }
}

internal fun AnimatedContentTransitionScope<Boolean>.playlistCreationTransition(direction: LayoutDirection) =
    (if (targetState == (direction == LayoutDirection.Ltr)) 1 else -1).let { sign ->
        (fadeIn(tween(NicoMotion.Standard)) +
            slideInHorizontally(tween(NicoMotion.Enter, easing = NicoMotion.decelerate)) { it * sign / 5 })
            .togetherWith(
                fadeOut(tween(NicoMotion.Quick)) +
                    slideOutHorizontally(tween(NicoMotion.Standard, easing = NicoMotion.standardEasing)) { -it * sign / 6 },
            )
    }

@Composable
private fun PlaylistCreationScreen(
    model: NicoViewModel, bottom: Dp, back: () -> Unit, saveVideo: Boolean = false, fullScreen: Boolean = true,
    submit: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    val available = model.playlistNameAvailable(name)
    val keyboard = LocalSoftwareKeyboardController.current
    val enabled = name.isNotBlank() && available
    val create = {
        if (enabled) {
            keyboard?.hide()
            submit(name)
        }
    }
    val frame = if (fullScreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
    Column(frame.imePadding().verticalScroll(rememberScrollState()).padding(bottom = bottom)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({
                keyboard?.hide()
                back()
            }) { AppIcon(R.drawable.ic_back, "戻る") }
            Text("新しいプレイリスト", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().align(Alignment.CenterHorizontally)
            .padding(horizontal = 20.dp, vertical = 12.dp)) {
            PlaylistNameField(name, { name = it }, available, create)
            FilledTonalButton(create, enabled = enabled, modifier = Modifier.align(Alignment.End).padding(top = 12.dp)) {
                Text(if (saveVideo) "作成して保存" else "作成")
            }
        }
    }
}

@Composable
private fun NewPlaylistButtonLabel() {
    AppIcon(R.drawable.ic_playlist_add, modifier = Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text("新しいプレイリスト", maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PlaylistNameDialog(
    model: NicoViewModel, playlist: SavedPlaylist, dismiss: () -> Unit, submit: (String) -> Unit,
) {
    var name by rememberSaveable(playlist.id) { mutableStateOf(playlist.name) }
    val available = model.playlistNameAvailable(name, playlist.id)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("名前を変更") },
        text = { PlaylistNameField(name, { name = it }, available) },
        dismissButton = { TextButton(dismiss) { Text("キャンセル") } },
        confirmButton = {
            TextButton(onClick = { submit(name) }, enabled = name.isNotBlank() && available) {
                Text("保存")
            }
        },
    )
}

@Composable
private fun PlaylistNameField(name: String, changeName: (String) -> Unit, available: Boolean, submit: (() -> Unit)? = null) {
    OutlinedTextField(
        value = name, onValueChange = changeName, modifier = Modifier.fillMaxWidth(),
        label = { Text("プレイリスト名") }, singleLine = true, isError = !available,
        supportingText = if (!available) ({ Text("同じ名前のプレイリストがあります") }) else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = if (submit == null) KeyboardActions.Default else KeyboardActions(onDone = { submit() }),
    )
}
