package jp.nico.client

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
internal fun SearchScreen(model: NicoViewModel, wide: Boolean) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var fieldFocused by remember { mutableStateOf(false) }
    val type = model.searchType
    val query = model.query.trim()
    val candidateQuery = query.takeIf {
        fieldFocused && type != SearchType.Direct && it.isNotEmpty() &&
            it != model.submittedSearch?.query && (type == SearchType.Tag || Video.fromInput(it) == null)
    }
    var remoteCandidates by remember(candidateQuery, type) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(candidateQuery, type) {
        if (candidateQuery != null) {
            delay(275)
            remoteCandidates = model.searchCandidates(candidateQuery)
        }
    }
    val submit: () -> Unit = {
        if (model.query.isNotBlank()) {
            model.search()
            if (!model.searchInputError) {
                keyboard?.hide()
                focus.clearFocus()
            }
        }
    }
    val runSearch: (SearchRequest) -> Unit = {
        keyboard?.hide()
        focus.clearFocus()
        model.searchAgain(it)
    }
    Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp),
        contentAlignment = Alignment.TopCenter) {
        SearchForm(model, submit, { fieldFocused = it }, Modifier.widthIn(max = 600.dp).fillMaxWidth())
    }
    Spacer(Modifier.height(16.dp))
    if (candidateQuery != null) {
        val history = model.recentSearches.asSequence()
            .filter { it.type == type && it.query.startsWith(candidateQuery, ignoreCase = true) }
            .take(3).map { SearchCandidate(it.query, history = it) }
        val candidates = (history + remoteCandidates.asSequence().map { SearchCandidate(it) })
            .distinctBy { it.text.lowercase(Locale.ROOT) }.take(8).toList()
        if (candidates.isNotEmpty()) {
            SearchCandidateList(candidates, wide, model::removeSearchHistory) { text ->
                runSearch(SearchRequest(text, type, model.searchSort))
            }
            return
        }
    }
    if (model.submittedSearch != null && model.searchType != SearchType.Direct) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.CenterEnd) {
            SortMenu(model.searchSort, SearchSort.entries, SearchSort::label, model::changeSearchSort)
        }
    }
    when (val result = model.results) {
        Load.Idle -> if (model.searchType != SearchType.Direct) SearchSuggestions(model, wide, runSearch)
        Load.Loading -> LoadingState("動画を検索中")
        Load.Failed -> MessageState("検索できませんでした", action = "再試行", onAction = model::retrySearch)
        is Load.Ready -> if (result.value.isEmpty()) {
            MessageState("動画が見つかりませんでした")
        } else {
            key(model.submittedSearch) {
                VideoGrid(result.value, wide, open = model::open, footer = if (model.hasNext) ({
                    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                        when {
                            model.loadingMore -> CircularProgressIndicator(Modifier.size(26.dp))
                            model.pageFailed -> TextButton(model::more) { Text("続きの取得を再試行") }
                            else -> OutlinedButton(model::more) { Text("もっと見る") }
                        }
                    }
                }) else null)
            }
        }
    }
}

@Composable
private fun SearchForm(model: NicoViewModel, submit: () -> Unit, onFocus: (Boolean) -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val hint = when (model.searchType) {
        SearchType.Keyword -> "キーワードを入力"
        SearchType.Tag -> "タグを入力"
        SearchType.Direct -> "動画IDまたはURL"
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextField(
            value = model.query, onValueChange = model::changeQuery,
            modifier = Modifier.fillMaxWidth().onFocusChanged { onFocus(it.isFocused) }
                .semantics { contentDescription = hint },
            placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = scheme.secondaryContainer, unfocusedContainerColor = scheme.surfaceContainerHigh,
                errorContainerColor = scheme.errorContainer, focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
            ),
            leadingIcon = {
                IconButton(submit, enabled = model.query.isNotBlank()) { AppIcon(R.drawable.ic_search, "検索する") }
            },
            trailingIcon = if (model.query.isNotEmpty()) ({
                IconButton({ model.changeQuery("") }) { AppIcon(R.drawable.ic_clear, "入力を消去") }
            }) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            isError = model.searchInputError,
            supportingText = if (model.searchInputError) ({
                Text("ニコニコ動画の動画IDまたはURLを入力してください")
            }) else null,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SearchType.entries.forEachIndexed { index, type ->
                val icon = when (type) {
                    SearchType.Keyword -> R.drawable.ic_search
                    SearchType.Tag -> R.drawable.ic_tag
                    SearchType.Direct -> R.drawable.ic_video_id
                }
                SegmentedButton(
                    selected = model.searchType == type,
                    onClick = { model.changeSearchType(type) },
                    shape = SegmentedButtonDefaults.itemShape(index, SearchType.entries.size),
                    icon = {}, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                ) { SegmentedIconLabel(type.label, icon) }
            }
        }
    }
}

private data class SearchCandidate(val text: String, val history: SearchRequest? = null)

@Composable
private fun SearchCandidateList(
    candidates: List<SearchCandidate>, wide: Boolean, removeHistory: (SearchRequest) -> Unit,
    search: (String) -> Unit,
) {
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val bottom = if (keyboardVisible) 0.dp else (if (wide) 20.dp else 92.dp) + LocalMiniPlayerInset.current
    Box(
        Modifier.fillMaxWidth().imePadding().padding(start = 20.dp, end = 20.dp, bottom = bottom),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            Modifier.widthIn(max = 600.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                items(candidates, key = { it.text }) { candidate ->
                    SearchEntryRow(candidate.text, candidate.history, removeHistory = removeHistory) { search(candidate.text) }
                }
            }
        }
    }
}

@Composable
internal fun <T> SortMenu(selected: T, options: List<T>, label: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) {
            AppIcon(R.drawable.ic_sort, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label(selected), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(label(sort)) },
                    trailingIcon = if (sort == selected) ({ AppIcon(R.drawable.ic_check, "選択中") }) else null,
                    onClick = {
                        open = false
                        onSelect(sort)
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchSuggestions(model: NicoViewModel, wide: Boolean, search: (SearchRequest) -> Unit) {
    val quickTags = listOf("初音ミク", "ゲーム", "料理", "歌ってみた")
    var confirmClearHistory by rememberSaveable { mutableStateOf(false) }
    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("検索履歴を消去しますか？") },
            text = { Text("最近の検索をすべて消去します。") },
            dismissButton = { TextButton({ confirmClearHistory = false }) { Text("キャンセル") } },
            confirmButton = {
                TextButton({
                    model.clearSearchHistory()
                    confirmClearHistory = false
                }) { Text("消去") }
            },
        )
    }
    NicoEntrance {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp,
                bottom = (if (wide) 20.dp else 92.dp) + LocalMiniPlayerInset.current),
        ) {
            item("tags") {
                Surface(
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge,
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("タグから探す", Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            quickTags.forEach { tag ->
                                SuggestionChip(
                                    onClick = { search(SearchRequest(tag, SearchType.Tag, model.searchSort)) },
                                    label = { Text(tag) },
                                )
                            }
                        }
                    }
                }
            }
            if (model.recentSearches.isNotEmpty()) {
                item("history-heading") {
                    Row(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("最近の検索", Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        TextButton({ confirmClearHistory = true }) { Text("消去") }
                    }
                }
                items(model.recentSearches, key = { it.type.name + ":" + it.query }) { request ->
                    SearchEntryRow(
                        request.query, request, Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                        showType = true, removeHistory = model::removeSearchHistory,
                        search = { search(request) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchEntryRow(
    text: String, history: SearchRequest?, modifier: Modifier = Modifier, showType: Boolean = false,
    removeHistory: (SearchRequest) -> Unit, search: () -> Unit,
) {
    var menuOpen by remember(history) { mutableStateOf(false) }
    Box(modifier) {
        ListItem(
            headlineContent = { Text(text, maxLines = if (showType) 1 else 2, overflow = TextOverflow.Ellipsis) },
            leadingContent = { AppIcon(if (history == null) R.drawable.ic_search else R.drawable.ic_history) },
            trailingContent = if (showType && history != null) ({
                Text(history.type.label, style = MaterialTheme.typography.labelMedium)
            }) else null,
            modifier = if (history == null) Modifier.clickable(role = Role.Button, onClick = search)
                else Modifier.combinedClickable(
                    role = Role.Button, onClick = search, onLongClickLabel = "検索履歴のオプション",
                    onLongClick = { menuOpen = true },
                ),
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
        if (history != null) {
            DropdownMenu(
                expanded = menuOpen, onDismissRequest = { menuOpen = false },
                properties = PopupProperties(focusable = showType),
            ) {
                DropdownMenuItem(
                    text = { Text("検索履歴から削除") },
                    leadingIcon = { AppIcon(R.drawable.ic_delete) },
                    onClick = {
                        menuOpen = false
                        removeHistory(history)
                    },
                )
            }
        }
    }
}

