package jp.nico.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun PlaylistPlaybackButton(model: NicoViewModel, open: () -> Unit) {
    val playlist = model.playbackPlaylist ?: return
    val index = playlist.videos.indexOfFirst { it.id == model.selected?.id }
    if (index < 0) return
    val scheme = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(playlist.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text("プレイリスト · ${playlist.counter(index)}") },
        leadingContent = { AppIcon(R.drawable.ic_playlist, tint = scheme.onSecondaryContainer) },
        trailingContent = { SettingsChevron() },
        modifier = Modifier.clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClickLabel = "プレイリストの曲一覧を開く", onClick = open),
        colors = ListItemDefaults.colors(containerColor = scheme.secondaryContainer,
            headlineColor = scheme.onSecondaryContainer, supportingColor = scheme.onSecondaryContainer,
            trailingIconColor = scheme.onSecondaryContainer),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistPlaybackSheet(model: NicoViewModel, close: () -> Unit) {
    val playlist = model.playbackPlaylist ?: return
    val selectedId = model.selected?.id ?: return
    val index = playlist.videos.indexOfFirst { it.id == selectedId }
    if (index < 0) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = index)
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    LaunchedEffect(selectedId) {
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.animateScrollToItem(index)
        }
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = sheetState, sheetMaxWidth = 660.dp) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.72f)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(playlist.title, Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("プレイリスト · ${playlist.counter(index)}", color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = {
                    scope.launch {
                        sheetState.hide()
                        if (!sheetState.isVisible) close()
                    }
                }) { AppIcon(R.drawable.ic_clear, "プレイリストを閉じる") }
            }
            val canWrap = model.playlistRepeatMode == PlaybackRepeatMode.All && playlist.videos.size > 1
            PlaylistControls(model, index, index < playlist.videos.lastIndex || playlist.next != null || canWrap)
            HorizontalDivider()
            LazyColumn(
                state = listState, modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 16.dp),
            ) {
                itemsIndexed(playlist.videos, key = { _, video -> video.id }) { position, video ->
                    PlaylistTrackRow(model.withSavedThumbnail(video), position, video.id == selectedId) {
                        model.selectPlaybackPlaylistVideo(video.id)
                    }
                }
                if (playlist.next != null) {
                    item("playlist-more") {
                        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                            when (model.playlistAdvance) {
                                Load.Loading -> CircularProgressIndicator(Modifier.size(24.dp))
                                Load.Failed -> TextButton(model::loadMorePlaybackPlaylist) { Text("続きの取得を再試行") }
                                else -> TextButton(model::loadMorePlaybackPlaylist) { Text("もっと見る") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistControls(model: NicoViewModel, index: Int, canAdvance: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { model.moveInPlaylist(-1) }, enabled = index > 0) {
            AppIcon(R.drawable.ic_skip_previous, "前の動画")
        }
        IconButton(onClick = { model.moveInPlaylist(1) },
            enabled = canAdvance && model.playlistAdvance != Load.Loading) {
            AppIcon(R.drawable.ic_skip_next, "次の動画")
        }
        Spacer(Modifier.weight(1f))
        RepeatModeButton(model.playlistRepeatMode, model::changePlaylistRepeatMode)
    }
    if (model.playlistAdvance == Load.Failed) {
        Text(
            "続きの動画を取得できませんでした",
            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            color = scheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun PlaylistTrackRow(video: Video, index: Int, current: Boolean, play: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = if (current) Modifier.background(scheme.secondaryContainer).semantics { selected = true }
        else Modifier.clickable(role = Role.Button, onClickLabel = "再生", onClick = play)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(MaterialTheme.shapes.medium)
            .then(interaction).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
            if (current) AppIcon(R.drawable.ic_play, tint = scheme.onSecondaryContainer)
            else Text((index + 1).toString(), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
        Thumbnail(video, Modifier.width(88.dp).aspectRatio(16f / 9f), rank = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(video.displayTitle, style = MaterialTheme.typography.titleSmall,
                color = if (current) scheme.onSecondaryContainer else scheme.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (current || video.author.isNotBlank()) {
                Text(if (current) "再生中" else video.author, style = MaterialTheme.typography.bodySmall,
                    color = if (current) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun PlaybackPlaylist.counter(index: Int): String {
    val total = when {
        next == null -> videos.size.toString()
        totalCount > 0 -> maxOf(totalCount, videos.size).toString()
        else -> "${videos.size}+"
    }
    return "${index + 1} / $total"
}
