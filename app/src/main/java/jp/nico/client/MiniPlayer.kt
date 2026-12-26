package jp.nico.client

import android.graphics.Rect
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import coil.compose.AsyncImage

@OptIn(UnstableApi::class)
@Composable
internal fun MiniPlayer(
    video: Video, playback: NicoPlayback?, expand: () -> Unit, close: () -> Unit,
    onVideoBounds: (Rect) -> Unit, showSurface: Boolean, interactive: Boolean,
    waitingForComments: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 580.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).heightIn(min = 56.dp).clip(MaterialTheme.shapes.medium)
                    .clickable(enabled = interactive, onClickLabel = "再生ページを開く", onClick = expand),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(width = 96.dp, height = 54.dp).clip(MaterialTheme.shapes.medium)
                        .background(Color.Black),
                ) {
                    if (showSurface && playback != null && !playback.failed) {
                        PlaybackSurface(playback, Modifier.matchParentSize(), onVideoBounds)
                    } else if (video.image.isNotBlank()) {
                        AsyncImage(video.image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(video.displayTitle, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (waitingForComments) {
                        Text("コメントを取得中", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else if (video.author.isNotBlank()) {
                        Text(video.author, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (waitingForComments) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            } else if (interactive && playback != null && !playback.failed) {
                NicoPlayPauseButton(playback.player)
            } else if (!interactive) {
                Spacer(Modifier.width(48.dp))
            }
            IconButton(close, enabled = interactive) { AppIcon(R.drawable.ic_clear, "ミニプレーヤーを閉じる") }
        }
    }
}

