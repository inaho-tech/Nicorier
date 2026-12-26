package jp.nico.client

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

internal enum class VideoActionSource { General, History, Download }
internal data class VideoActionRequest(val video: Video, val source: VideoActionSource)
internal val LocalVideoActions = staticCompositionLocalOf<((VideoActionRequest) -> Unit)?> { null }

@Composable
internal fun videoItemInteraction(
    video: Video, source: VideoActionSource, checked: Boolean?, open: () -> Unit,
): Modifier {
    val show = LocalVideoActions.current
    if (checked != null) return Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = { open() })
    return Modifier.combinedClickable(
        role = Role.Button,
        onClick = open,
        onLongClickLabel = "動画のオプション",
        onLongClick = show?.let { action -> { action(VideoActionRequest(video, source)) } },
    )
}

private enum class VideoActionsPanel { Actions, Save, RemoveHistory, RemoveDownload }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoActionsHost(model: NicoViewModel, request: VideoActionRequest?, close: () -> Unit) {
    val context = LocalContext.current
    var pendingDownload by remember { mutableStateOf<Video?>(null) }
    var askedNotifications by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingDownload?.let { model.download(it, null) }
        pendingDownload = null
    }
    val video = request?.video ?: return
    var panel by remember(request) { mutableStateOf(VideoActionsPanel.Actions) }
    val download = model.downloads.firstOrNull { it.video.id == video.id }
    if (panel == VideoActionsPanel.RemoveHistory || panel == VideoActionsPanel.RemoveDownload) {
        val history = panel == VideoActionsPanel.RemoveHistory
        val cancel = !history && download?.status?.isActive() == true
        val action = if (cancel) "中止" else "削除"
        AlertDialog(
            onDismissRequest = close,
            title = { Text(if (history) "履歴から削除しますか？" else "ダウンロードを${action}しますか？") },
            text = { Text(video.displayTitle) },
            dismissButton = { TextButton(close) { Text("キャンセル") } },
            confirmButton = {
                TextButton(onClick = {
                    if (history) model.removeFromHistory(setOf(video.id)) else model.removeDownload(video)
                    close()
                }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(action)
                }
            },
        )
        return
    }
    val direction = LocalLayoutDirection.current
    ModalBottomSheet(onDismissRequest = close) {
        AnimatedContent(
            targetState = panel == VideoActionsPanel.Save,
            modifier = Modifier.fillMaxWidth().clipToBounds(),
            transitionSpec = { playlistCreationTransition(direction) },
            label = "video actions panel",
        ) { saving ->
            if (saving) {
                SaveToPlaylistContent(model, video, back = { panel = VideoActionsPanel.Actions }, close = close)
                return@AnimatedContent
            }
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                Text(video.displayTitle, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                VideoActionItem("プレイリストに保存", R.drawable.ic_playlist_add) { panel = VideoActionsPanel.Save }
                VideoActionItem("リンクをコピー", R.drawable.ic_link) {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("ニコニコ動画", video.url))
                    if (Build.VERSION.SDK_INT < 33) {
                        Toast.makeText(context, "リンクをコピーしました", Toast.LENGTH_SHORT).show()
                    }
                    close()
                }
                if (download == null) {
                    VideoActionItem("ダウンロード", R.drawable.ic_download) {
                        if (Build.VERSION.SDK_INT >= 33 && !askedNotifications &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED) {
                            pendingDownload = video
                            askedNotifications = true
                            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            model.download(video, null)
                        }
                        close()
                    }
                } else if (download.status == OfflineStatus.Failed) {
                    VideoActionItem("ダウンロードを再試行", R.drawable.ic_refresh) {
                        model.retryDownload(download)
                        close()
                    }
                }
                if (request.source == VideoActionSource.History) {
                    VideoActionItem("履歴から削除", R.drawable.ic_delete) { panel = VideoActionsPanel.RemoveHistory }
                }
                if (request.source == VideoActionSource.Download && download != null &&
                    download.status != OfflineStatus.Removing) {
                    val active = download.status.isActive()
                    VideoActionItem(if (active) "ダウンロードを中止" else "端末から削除",
                        if (active) R.drawable.ic_clear else R.drawable.ic_delete) {
                        panel = VideoActionsPanel.RemoveDownload
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoActionItem(label: String, icon: Int, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { AppIcon(icon) },
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    )
}
