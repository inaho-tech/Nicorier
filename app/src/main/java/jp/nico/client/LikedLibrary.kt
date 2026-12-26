package jp.nico.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LikedLibrary(model: NicoViewModel, bottom: Dp) {
    val state = model.likedVideos
    val needsLogin = model.likesNeedLogin
    val canLoad = state == Load.Idle && !needsLogin && !model.watchExpanded
    LaunchedEffect(canLoad) {
        if (canLoad) model.loadLikedVideos()
    }
    if (needsLogin) {
        MessageState("いいねした動画を見るにはログインしてください", action = "ログイン", onAction = { model.openLogin() })
        return
    }
    PullToRefreshBox(
        isRefreshing = state == Load.Loading,
        onRefresh = { model.loadLikedVideos() },
        modifier = Modifier.fillMaxSize(),
    ) {
        when (state) {
            Load.Idle, Load.Loading -> Box(Modifier.fillMaxSize())
            Load.Failed -> MessageState("いいねした動画を取得できませんでした", action = "再試行",
                onAction = { model.loadLikedVideos() })
            is Load.Ready -> {
                val page = state.value
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom),
                ) {
                    if (page.videos.isEmpty() && page.next == null) {
                        item { MessageState("いいねした動画はありません") }
                    }
                    items(page.videos, key = { it.id }) { video ->
                        Column(Modifier.animateItem()) {
                            RowVideo(video) { model.openLikedVideo(video) }
                            HorizontalDivider()
                        }
                    }
                    if (page.next != null) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                if (model.loadingMoreLikes) CircularProgressIndicator(Modifier.size(24.dp))
                                else OutlinedButton(onClick = { model.loadLikedVideos(more = true) }) {
                                    Text(if (model.moreLikesFailed) "再試行" else "もっと見る")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
