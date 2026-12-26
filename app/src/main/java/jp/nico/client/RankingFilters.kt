package jp.nico.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun RankingPeriodMenu(period: RankingPeriod, select: (RankingPeriod) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        FilledTonalButton(
            onClick = { expanded = true },
            modifier = Modifier.semantics { contentDescription = "ランキング期間、${period.label}" },
        ) {
            Text(period.label)
            Spacer(Modifier.width(4.dp))
            AppIcon(R.drawable.ic_expand, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            RankingPeriod.entries.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.label) },
                    onClick = { expanded = false; select(item) },
                    modifier = Modifier.semantics { selected = item == period },
                    trailingIcon = if (item == period) ({ AppIcon(R.drawable.ic_check) }) else null,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RankingFilters(
    genres: List<Genre>, selected: Genre, scrollBehavior: TopAppBarScrollBehavior, select: (Genre) -> Unit,
) {
    if (genres.size <= 1) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val quick = remember(genres, selected) {
        val recommended = genres.filter { it.id in setOf("all", "4eet3ca4", "zc49b03a", "dshv5do5", "6mkdo4xd") }
        (recommended + selected).distinctBy { it.id }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(selected.id, quick) {
        val index = quick.indexOfFirst { it.id == selected.id }
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.animateScrollToItem(index)
        }
    }
    TopAppBar(
        navigationIcon = {
            Box(Modifier.padding(start = 12.dp)) {
                FilledTonalIconButton(onClick = { expanded = true }) {
                    AppIcon(R.drawable.ic_explore, "全ジャンルを表示")
                }
            }
        },
        title = {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(end = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(quick, key = { it.id }) { genre ->
                    FilterChip(
                        selected = selected.id == genre.id,
                        onClick = { select(genre) },
                        label = { Text(genre.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { AppIcon(genre.icon(), modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        },
        expandedHeight = 56.dp,
        windowInsets = WindowInsets(0),
        colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
        scrollBehavior = scrollBehavior,
    )
    if (expanded) {
        RankingGenrePickerSheet("ジャンルを選ぶ", genres, selected, { expanded = false }, select)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RankingGenrePickerSheet(
    title: String, genres: List<Genre>, selected: Genre, close: () -> Unit, select: (Genre) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = close) {
        GenrePicker(title, genres, selected) { genre ->
            select(genre)
            close()
        }
    }
}

@Composable
private fun GenrePicker(title: String, genres: List<Genre>, selected: Genre, select: (Genre) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val visible = remember(genres, query) { genres.filter { it.label.contains(query.trim(), ignoreCase = true) } }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(title, Modifier.padding(horizontal = 24.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            label = { Text("ジャンルを検索") }, singleLine = true,
            shape = MaterialTheme.shapes.large,
            leadingIcon = { AppIcon(R.drawable.ic_search) },
        )
        if (visible.isEmpty()) {
            MessageState("該当するジャンルはありません")
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp).selectableGroup()) {
                items(visible, key = { it.id }) { genre ->
                    val checked = selected.id == genre.id
                    ListItem(
                        headlineContent = { Text(genre.label) },
                        leadingContent = { AppIcon(genre.icon()) },
                        trailingContent = if (checked) ({ AppIcon(R.drawable.ic_check) }) else null,
                        modifier = Modifier.selectable(checked, role = Role.RadioButton) { select(genre) },
                    )
                }
            }
        }
    }
}

internal fun Genre.icon(): Int = when (id) {
    "all" -> R.drawable.ic_genre_all
    "4eet3ca4" -> R.drawable.ic_genre_game
    "zc49b03a" -> R.drawable.ic_genre_animation
    "dshv5do5" -> R.drawable.ic_genre_vocaloid
    "wq76qdin" -> R.drawable.ic_genre_music
    "wnm2mhv0" -> R.drawable.ic_genre_talk
    "1ya6bnqd" -> R.drawable.ic_genre_voice
    "8kjl94d9" -> R.drawable.ic_genre_star
    "6yuf530c" -> R.drawable.ic_genre_dance
    "6r5jr8nd" -> R.drawable.ic_genre_piano
    "v6wdx6p5" -> R.drawable.ic_genre_school
    "lq8d5918" -> R.drawable.ic_genre_food
    "k1libcse" -> R.drawable.ic_genre_trip
    "24aa8fkw" -> R.drawable.ic_genre_nature
    "3d8zlls9" -> R.drawable.ic_genre_vehicle
    "n46kcz9u" -> R.drawable.ic_genre_tools
    "lzicx0y6" -> R.drawable.ic_genre_news
    "p1acxuoz" -> R.drawable.ic_genre_cube
    "6mkdo4xd" -> R.drawable.ic_genre_vtuber
    "oxzi6bje" -> R.drawable.ic_genre_radio
    "4w3p65pf" -> R.drawable.ic_genre_sports
    "ne72lua2" -> R.drawable.ic_genre_paw
    else -> R.drawable.ic_genre_more
}

