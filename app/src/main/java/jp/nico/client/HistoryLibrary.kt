package jp.nico.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun HistoryLibrary(model: NicoViewModel, wide: Boolean, openSearch: () -> Unit) {
    val history = model.history
    var editing by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    fun stopEditing() {
        editing = false
        confirm = false
        selection = arrayListOf()
    }

    if (history.isEmpty()) {
        LibraryEmptyState("視聴履歴はありません", R.drawable.ic_history, openSearch)
        return
    }

    BackHandler(editing && !model.watchExpanded) { stopEditing() }
    val selected = history.filter { it.id in selection }.mapTo(mutableSetOf()) { it.id }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (editing) {
                Text(
                    if (selected.isEmpty()) "動画を選択" else "${selected.size}件を選択中",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                TextButton(onClick = { stopEditing() }) { Text("キャンセル") }
                FilledTonalButton(onClick = { confirm = true }, enabled = selected.isNotEmpty()) {
                    Text("削除")
                }
            } else {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { editing = true }) { Text("選択") }
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                bottom = (if (wide) 16.dp else 92.dp) + LocalMiniPlayerInset.current,
            ),
        ) {
            items(history, key = { it.id }) { video ->
                val checked = if (editing) video.id in selected else null
                Column(Modifier.animateItem()) {
                    RowVideo(video, checked = checked, actionSource = VideoActionSource.History) {
                        when (checked) {
                            true -> selection = ArrayList(selection - video.id)
                            false -> selection = ArrayList(selection + video.id)
                            null -> model.openLibraryVideo(LibraryPage.History, video)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    if (confirm && selected.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("視聴履歴から${selected.size}件削除しますか？") },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("キャンセル") } },
            confirmButton = {
                TextButton(
                    onClick = {
                        model.removeFromHistory(selected)
                        stopEditing()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("削除") }
            },
        )
    }
}
