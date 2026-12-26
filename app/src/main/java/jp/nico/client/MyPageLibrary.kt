package jp.nico.client

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun MyPageLibrary(
    model: NicoViewModel, openPage: (LibraryPage) -> Unit,
) {
    val history = model.history
    val downloads = model.downloads
    val active = downloads.count { it.status.isActive() }
    val offline = if (active > 0) "${active}件進行中" else "${downloads.count { it.status == OfflineStatus.Complete }}件"
    val shortcuts = listOf(
        LibraryPage.Saved to "${model.savedPlaylists.size}リスト",
        LibraryPage.History to "${history.size}件",
        LibraryPage.Offline to offline,
        LibraryPage.Following to "${model.followed.size}件",
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MyPageSectionTitle("ライブラリ")
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(8.dp)) {
                val fontScale = LocalDensity.current.fontScale
                val columns = when {
                    maxWidth >= (520 * fontScale).dp -> 4
                    maxWidth >= (252 * fontScale).dp -> 2
                    else -> 1
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    shortcuts.chunked(columns).forEachIndexed { index, group ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            group.forEach { (page, count) -> LibraryShortcut(page, count, openPage) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MyPageSectionTitle(title: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun RowScope.LibraryShortcut(page: LibraryPage, detail: String, openPage: (LibraryPage) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = { openPage(page) },
        modifier = Modifier.weight(1f),
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(Modifier.size(36.dp), shape = MaterialTheme.shapes.medium,
                color = scheme.secondaryContainer, contentColor = scheme.onSecondaryContainer) {
                Box(contentAlignment = Alignment.Center) { AppIcon(page.icon, modifier = Modifier.size(20.dp)) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(page.label, style = MaterialTheme.typography.labelLarge)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

