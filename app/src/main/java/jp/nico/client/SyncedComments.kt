package jp.nico.client

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun SyncedComments(state: Load<List<VideoComment>>, playback: NicoPlayback?, retry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val position = playback?.positionMs ?: 0
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("コメント", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(formatTime(position / 1000), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
        }
        when (state) {
            Load.Idle, Load.Loading -> LoadingState("コメントを取得中")
            Load.Failed -> MessageState("コメントを取得できませんでした", action = "再試行", onAction = retry)
            is Load.Ready -> if (state.value.isEmpty()) {
                MessageState("コメントはありません")
            } else {
                CommentTimeline(state.value, playback)
            }
        }
    }
}

@Composable
private fun CommentTimeline(comments: List<VideoComment>, playback: NicoPlayback?) {
    val scheme = MaterialTheme.colorScheme
    val scroll = rememberLazyListState()
    val activeIndex by remember(comments, playback) {
        derivedStateOf { lastCommentAt(comments, playback?.positionMs ?: 0L) }
    }
    val activeTime = comments.getOrNull(activeIndex)?.timeMs
    LaunchedEffect(comments, activeIndex) {
        if (activeIndex < 0) {
            scroll.scrollToItem(0)
        } else if (scroll.layoutInfo.visibleItemsInfo.none { it.index == activeIndex }) {
            scroll.scrollToItem(activeIndex)
        }
    }
    LazyColumn(
        Modifier.fillMaxWidth().heightIn(max = 390.dp),
        state = scroll,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
    ) {
        itemsIndexed(comments, key = { index, _ -> index }) { _, comment ->
            val active = comment.timeMs == activeTime
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (active) scheme.secondaryContainer else Color.Transparent,
                contentColor = if (active) scheme.onSecondaryContainer else scheme.onSurface,
                modifier = Modifier.fillMaxWidth().semantics { selected = active },
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clickable(enabled = playback != null, onClickLabel = "この時刻に移動") {
                            playback?.seek(comment.timeMs)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(formatTime(comment.timeMs / 1000), Modifier.widthIn(min = 42.dp),
                        color = if (active) scheme.onSecondaryContainer else scheme.primary,
                        style = MaterialTheme.typography.labelMedium)
                    Text(comment.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

private fun lastCommentAt(comments: List<VideoComment>, position: Long): Int {
    var first = 0
    var end = comments.size
    while (first < end) {
        val middle = first + (end - first) / 2
        if (comments[middle].timeMs <= position) first = middle + 1 else end = middle
    }
    return first - 1
}

