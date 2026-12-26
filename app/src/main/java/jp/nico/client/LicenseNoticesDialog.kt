package jp.nico.client

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class LicenseDocument(
    val title: String,
    val license: String,
    vararg val files: String,
) {
    Nico("Nicorier・PipePipeExtractor", "GNU GPL v3", "nico-components.txt", "gpl-3.0.txt"),
    Apache("AndroidX など", "Apache License 2.0", "apache-components.txt", "material-symbols.txt"),
    Desugaring("Android desugar_jdk_libs", "GNU GPL v2 + Classpath Exception", "desugar-jdk-libs.txt"),
    SpotBugs("SpotBugs Annotations", "GNU LGPL v2.1", "spotbugs-annotations.txt"),
    CommentZouryou("comment-zouryou（コメント増量）", "MIT License", "comment-zouryou.txt"),
    Other("その他の同梱ライブラリ", "MIT・BSD など", "license-permissive.txt", "runtime-notices.txt"),
}

@Composable
internal fun LicenseNoticesDialog(close: () -> Unit) {
    val assets = LocalContext.current.assets
    var selected by rememberSaveable { mutableStateOf<LicenseDocument?>(null) }
    val document = selected
    val back = { if (document == null) close() else selected = null }
    AlertDialog(
        onDismissRequest = back,
        title = { Text(document?.title ?: "ライセンス") },
        text = {
            key(document) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (document == null) {
                        LicenseDocument.entries.forEach { entry ->
                            ListItem(
                                headlineContent = { Text(entry.title) },
                                supportingContent = { Text(entry.license) },
                                colors = ListItemDefaults.colors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ),
                                modifier = Modifier.clickable(role = Role.Button) { selected = entry },
                            )
                        }
                    } else {
                        val body by produceState<String?>(null, document, assets) {
                            value = withContext(Dispatchers.IO) {
                                try {
                                    document.files.joinToString("\n\n") { name ->
                                        assets.open("licenses/$name").bufferedReader().use { it.readText().trimEnd() }
                                    }
                                } catch (_: IOException) {
                                    "ライセンスを読み込めませんでした"
                                }
                            }
                        }
                        SelectionContainer {
                            Text(body ?: "読み込み中", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = back) { Text(if (document == null) "閉じる" else "戻る") } },
    )
}
