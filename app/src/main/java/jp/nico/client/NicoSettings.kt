package jp.nico.client

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun AccountDestination(
    model: NicoViewModel, rail: Boolean, settings: Boolean, showSettings: (Boolean) -> Unit,
    openLibraryPage: (LibraryPage) -> Unit,
) {
    LaunchedEffect(Unit) { model.refreshAccount() }
    val state = rememberSaveableStateHolder()
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    AnimatedContent(
        targetState = settings,
        modifier = Modifier.fillMaxSize().clipToBounds(),
        transitionSpec = {
            val step = if (targetState) direction else -direction
            (fadeIn(tween(NicoMotion.Standard)) +
                slideInHorizontally(tween(NicoMotion.Enter, easing = NicoMotion.decelerate)) { it * step / 12 })
                .togetherWith(fadeOut(tween(NicoMotion.Quick)) +
                    slideOutHorizontally(tween(NicoMotion.Standard, easing = NicoMotion.standardEasing)) { -it * step / 12 })
        },
        label = "account page",
    ) { show ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            state.SaveableStateProvider(show) {
                if (show) NicoSettingsScreen(model, rail) { showSettings(false) }
                else AccountScreen(model, rail, openLibraryPage) { showSettings(true) }
            }
        }
    }
}

private enum class SettingsChoice {
    Theme, StartupRankingGenre, StartupRankingPeriod, Speed, CommentDensity, CommentMultiplier, VideoRepeat, PlaylistRepeat,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NicoSettingsScreen(model: NicoViewModel, rail: Boolean, back: () -> Unit) {
    val context = LocalContext.current
    val hasPip = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }
    var choice by remember { mutableStateOf<SettingsChoice?>(null) }
    var notificationError by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val scheme = MaterialTheme.colorScheme
    fun openProjectLink(url: String) {
        if (!context.openInBrowser(url)) {
            Toast.makeText(context, "リンクをブラウザで開けませんでした", Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.widthIn(max = 660.dp).fillMaxSize()) {
        TopAppBar(
            title = { Text("設定", Modifier.semantics { heading() }) },
            navigationIcon = { IconButton(back) { AppIcon(R.drawable.ic_back, "マイページに戻る") } },
            windowInsets = WindowInsets(0),
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)
                .padding(start = 20.dp, end = 20.dp, top = 12.dp,
                    bottom = (if (rail) 24.dp else 92.dp) + LocalMiniPlayerInset.current),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            SettingsGroup("外観") {
                SettingsLink("テーマ", R.drawable.ic_theme, model.themeMode.label) { choice = SettingsChoice.Theme }
            }
            SettingsGroup("アプリ情報") {
                SettingsLink("アップデートを確認", R.drawable.ic_refresh, "GitHub Releases", model::checkForUpdates)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SettingsLink("リポジトリ", R.drawable.ic_link, "inaho-tech/Nicorier") {
                    openProjectLink("https://github.com/inaho-tech/Nicorier")
                }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.developer_name)) },
                    supportingContent = { Text("開発者 · GitHub") },
                    leadingContent = {
                        Image(painterResource(R.drawable.inaho_tech_logo), contentDescription = null,
                            modifier = Modifier.size(40.dp).clip(CircleShape))
                    },
                    trailingContent = { SettingsChevron() },
                    modifier = Modifier.clickable(role = Role.Button, onClickLabel = "開発者の GitHub を開く") {
                        openProjectLink("https://github.com/inaho-tech")
                    },
                    colors = ListItemDefaults.colors(containerColor = scheme.surfaceContainerLow),
                )
                SettingsLink("X", R.drawable.ic_link, "@inaho_tech") {
                    openProjectLink("https://x.com/inaho_tech")
                }
            }
            SettingsGroup("システムバー") {
                SettingsSwitch("ステータスバーを隠す", R.drawable.ic_status_bar,
                    model.hideStatusBar, model::changeHideStatusBar)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SettingsSwitch("ナビゲーションバーを隠す", R.drawable.ic_navigation_bar,
                    model.hideNavigationBar, model::changeHideNavigationBar)
                if (model.hideStatusBar || model.hideNavigationBar) {
                    Text("画面の端からスワイプすると一時的に表示できます",
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            SettingsGroup("ランキング") {
                val startupGenre = model.startupRankingGenre
                SettingsLink("起動時のジャンル", startupGenre.icon(), startupGenre.label) {
                    choice = SettingsChoice.StartupRankingGenre
                }
                SettingsLink("起動時のランキング期間", R.drawable.ic_history, model.startupRankingPeriod.label) {
                    choice = SettingsChoice.StartupRankingPeriod
                }
            }
            SettingsGroup("再生") {
                SettingsLink("再生速度", R.drawable.ic_speed, playbackSpeedLabel(model.playbackSpeed)) {
                    choice = SettingsChoice.Speed
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SettingsSwitch("流れるコメント", R.drawable.ic_danmaku, model.showComments, model::setCommentsVisible)
                SettingsLink("コメント量", R.drawable.ic_comments, model.commentDensity.label) {
                    choice = SettingsChoice.CommentDensity
                }
                SettingsLink("コメント増量の初期倍率", R.drawable.ic_danmaku,
                    commentMultiplierLabel(model.defaultCommentMultiplier)) {
                    choice = SettingsChoice.CommentMultiplier
                }
                SettingsLink("単体動画のリピート", model.videoRepeatMode.icon, model.videoRepeatMode.label) {
                    choice = SettingsChoice.VideoRepeat
                }
                SettingsLink("再生リストのリピート", model.playlistRepeatMode.icon, model.playlistRepeatMode.label) {
                    choice = SettingsChoice.PlaylistRepeat
                }
                if (hasPip) {
                    SettingsSwitch("小窓再生（PiP）", R.drawable.ic_pip, model.pictureInPicture,
                        model::changePictureInPicture, "アプリを離れても小窓で再生を続ける")
                }
            }
            SettingsGroup("ダウンロード") {
                SettingsSwitch("コメントも保存", R.drawable.ic_comments, model.saveOfflineComments,
                    model::changeSaveOfflineComments, "新しく保存する動画のコメントをオフラインでも表示")
                SettingsLink("通知", R.drawable.ic_notifications, "Android の通知設定") {
                    try {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    } catch (_: ActivityNotFoundException) {
                        notificationError = true
                    }
                }
                if (notificationError) {
                    Text("通知設定を開けませんでした", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium, color = scheme.error)
                }
            }
        }
    }

    val close = { choice = null }
    when (choice) {
        SettingsChoice.Theme -> SettingsPicker("テーマ", NicoThemeMode.entries, model.themeMode,
            { it.label }, close, model::changeThemeMode)
        SettingsChoice.StartupRankingGenre -> RankingGenrePickerSheet(
            "起動時のジャンル", model.genres, model.startupRankingGenre, close, model::changeStartupRankingGenre,
        )
        SettingsChoice.StartupRankingPeriod -> SettingsPicker("起動時のランキング期間", RankingPeriod.entries,
            model.startupRankingPeriod, RankingPeriod::label, close, model::changeStartupRankingPeriod)
        SettingsChoice.Speed -> SettingsPicker("再生速度", playbackSpeeds, model.playbackSpeed,
            ::playbackSpeedLabel, close, model::changePlaybackSpeed)
        SettingsChoice.CommentDensity -> SettingsPicker("コメント量", CommentDensity.entries, model.commentDensity,
            { if (it == CommentDensity.All) "${it.label}（重なりを許可）" else "${it.label}（${it.lanes}レーン）" },
            close, model::changeCommentDensity)
        SettingsChoice.CommentMultiplier -> CommentMultiplierDialog("コメント増量の初期倍率",
            model.defaultCommentMultiplier, close, model::changeDefaultCommentMultiplier)
        SettingsChoice.VideoRepeat -> SettingsPicker("単体動画のリピート", PlaybackRepeatMode.entries,
            model.videoRepeatMode, PlaybackRepeatMode::label, close, model::changeVideoRepeatMode)
        SettingsChoice.PlaylistRepeat -> SettingsPicker("再生リストのリピート", PlaybackRepeatMode.entries,
            model.playlistRepeatMode, PlaybackRepeatMode::label, close, model::changePlaylistRepeatMode)
        null -> Unit
    }
}

@Composable
internal fun CommentMultiplierDialog(title: String, current: Int, close: () -> Unit, apply: (Int) -> Unit) {
    var input by rememberSaveable(current) { mutableStateOf(current.toString()) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    fun submit() {
        val normalized = input.trim().map { digit -> digit.digitToIntOrNull()?.digitToChar() ?: digit }
            .joinToString("")
        val value = normalized.takeIf { it.all { digit -> digit in '0'..'9' } }?.toIntOrNull()
        if (value == null || value < 1) {
            invalid = true
            return
        }
        apply(value)
        close()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it; invalid = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("倍率") },
                suffix = { Text("倍") },
                supportingText = { Text(if (invalid) "1〜2,147,483,647の整数を入力してください"
                    else "1以上の整数を入力してください") },
                isError = invalid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
        },
        confirmButton = { TextButton(onClick = ::submit) { Text("適用") } },
        dismissButton = { TextButton(close) { Text("キャンセル") } },
    )
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.padding(start = 16.dp).semantics { heading() },
            color = scheme.primary, style = MaterialTheme.typography.titleSmall)
        Surface(shape = MaterialTheme.shapes.extraLarge, color = scheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
internal fun SettingsLink(title: String, icon: Int, detail: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        leadingContent = { AppIcon(icon) },
        trailingContent = { SettingsChevron() },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    )
}

@Composable
internal fun SettingsChevron() {
    val angle = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -90f else 90f
    AppIcon(R.drawable.ic_expand, modifier = Modifier.rotate(angle))
}

@Composable
private fun SettingsSwitch(
    title: String, icon: Int, checked: Boolean, setChecked: (Boolean) -> Unit, detail: String? = null,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { AppIcon(icon) },
        trailingContent = { Switch(checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = setChecked),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    )
}

@Composable
private fun <T> SettingsPicker(
    title: String, options: List<T>, selected: T, label: (T) -> String, close: () -> Unit, select: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                options.forEach { option ->
                    val checked = option == selected
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(checked, role = Role.RadioButton, onClick = { select(option); close() }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val scheme = MaterialTheme.colorScheme
                        AppIcon(if (checked) R.drawable.ic_radio_checked else R.drawable.ic_radio_unchecked,
                            tint = if (checked) scheme.primary else scheme.onSurfaceVariant)
                        Text(label(option))
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("閉じる") } },
    )
}
