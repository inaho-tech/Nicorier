package jp.nico.client

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun DownloadLibrary(model: NicoViewModel, wide: Boolean) {
    var remove by remember { mutableStateOf<OfflineVideo?>(null) }
    if (model.downloads.isEmpty()) {
        MessageState("ダウンロードした動画はありません")
    } else {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
                bottom = (if (wide) 16.dp else 92.dp) + LocalMiniPlayerInset.current),
        ) {
            items(model.downloads, key = { it.video.id }) { item ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            if (item.status == OfflineStatus.Complete) {
                                RowVideo(item.video, actionSource = VideoActionSource.Download,
                                    thumbnailImage = model.withSavedThumbnail(item.video).image) {
                                    model.openLibraryVideo(LibraryPage.Offline, item.video)
                                }
                            } else {
                                ListItem(
                                    headlineContent = { Text(item.video.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { DownloadProgress(item) },
                                    leadingContent = { AppIcon(R.drawable.ic_download) },
                                )
                            }
                        }
                        if (item.status == OfflineStatus.Failed) {
                            IconButton({ model.retryDownload(item) }) { AppIcon(R.drawable.ic_refresh, "ダウンロードを再試行") }
                        }
                        IconButton(
                            onClick = { remove = item }, enabled = item.status != OfflineStatus.Removing,
                        ) {
                            val active = item.status.isActive()
                            AppIcon(if (active) R.drawable.ic_clear else R.drawable.ic_delete,
                                if (active) "ダウンロードを中止" else "端末のダウンロードを削除")
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    remove?.let { item ->
        val cancel = item.status.isActive()
        val action = if (cancel) "中止" else "削除"
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("ダウンロードを$action") },
            text = { Text(item.video.displayTitle) },
            confirmButton = {
                TextButton({ model.removeDownload(item.video); remove = null }) { Text(action) }
            },
            dismissButton = { TextButton({ remove = null }) { Text("閉じる") } },
        )
    }
}

internal fun OfflineStatus.isActive() =
    this == OfflineStatus.Preparing || this == OfflineStatus.Waiting || this == OfflineStatus.Downloading

@Composable
internal fun DownloadProgress(item: OfflineVideo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val label = when (item.status) {
        OfflineStatus.Preparing -> "ダウンロードを準備中"
        OfflineStatus.Waiting -> "ダウンロード待ち"
        OfflineStatus.Downloading -> item.percent?.let { "${it.roundToInt()}%" }
            ?: if (item.bytes > 0) Formatter.formatShortFileSize(context, item.bytes) + " を保存"
            else "ダウンロード中"
        OfflineStatus.Failed -> "ダウンロードできませんでした"
        OfflineStatus.Removing -> "削除中"
        OfflineStatus.Complete -> "ダウンロード済み"
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        if (item.status == OfflineStatus.Downloading) {
            if (item.percent == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { item.percent / 100f }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

