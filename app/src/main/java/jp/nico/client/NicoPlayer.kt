package jp.nico.client

import android.animation.ValueAnimator
import android.graphics.Paint
import android.graphics.Rect
import android.text.StaticLayout
import android.text.TextPaint
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.compose.material3.buttons.MuteButton
import androidx.media3.ui.compose.material3.buttons.PlayPauseButton
import androidx.media3.ui.compose.material3.buttons.SeekBackButton
import androidx.media3.ui.compose.material3.buttons.SeekForwardButton
import androidx.media3.ui.compose.material3.indicator.PositionAndDurationText
import androidx.media3.ui.compose.material3.indicator.ProgressSlider
import kotlinx.coroutines.delay

internal class NicoPlayback(val player: ExoPlayer, waiting: Boolean, startPlaying: Boolean) {
    var waitingForComments = waiting
        private set
    private var playAfterComments = waiting && startPlaying

    var pausedForBackground = false
        private set

    fun pauseForBackground() {
        if (player.playWhenReady || playAfterComments) {
            pausedForBackground = true
            player.pause()
        }
    }

    fun clearBackgroundPause() { pausedForBackground = false }

    fun resumeAfterBackgroundPause() {
        clearBackgroundPause()
        if (waitingForComments) playAfterComments = true else player.play()
    }

    fun setCommentWait(waiting: Boolean) {
        if (waiting == waitingForComments) return
        waitingForComments = waiting
        if (waiting) {
            playAfterComments = player.playWhenReady
            player.pause()
        } else {
            val resume = playAfterComments && !pausedForBackground
            playAfterComments = false
            if (resume && player.playerError == null) player.play()
        }
    }

    var positionMs by mutableLongStateOf(player.currentPosition.coerceAtLeast(0))
        private set
    var isPlaying by mutableStateOf(player.isPlaying)
        private set
    var isBuffering by mutableStateOf(false)
        private set
    var pipPlaybackActive by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var qualities by mutableStateOf<List<Int>>(emptyList())
        private set
    var quality by mutableStateOf<Int?>(null)
        private set
    var videoSize by mutableStateOf(VideoSize.UNKNOWN)
        private set

    fun update() {
        positionMs = player.currentPosition.coerceAtLeast(0)
        isPlaying = player.isPlaying
        isBuffering = player.playbackState == Player.STATE_BUFFERING
        failed = player.playerError != null
        pipPlaybackActive = player.playWhenReady && !failed &&
            (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY)
        videoSize = player.videoSize
    }

    fun seek(position: Long) {
        if (!player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) return
        val duration = player.duration
        player.seekTo(if (duration > 0) position.coerceIn(0, duration) else position.coerceAtLeast(0))
        update()
    }

    fun updateTracks(tracks: Tracks) {
        qualities = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
            (0 until group.length).mapNotNull { index ->
                group.getTrackFormat(index).height.takeIf { it > 0 && group.isTrackSupported(index) }
            }
        }.distinct().sortedDescending()
    }

    fun selectQuality(height: Int?) {
        val parameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (height != null) {
            val options = player.currentTracks.groups.asSequence().filter { it.type == C.TRACK_TYPE_VIDEO }
                .map { group -> group to (0 until group.length).filter {
                    group.getTrackFormat(it).height == height && group.isTrackSupported(it)
                } }.firstOrNull { (_, indices) -> indices.isNotEmpty() } ?: return
            parameters.setOverrideForType(TrackSelectionOverride(options.first.mediaTrackGroup, options.second))
        }
        quality = height
        player.trackSelectionParameters = parameters.build()
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun NicoPlayer(
    playback: NicoPlayback, comments: List<VideoComment>, commentDensity: CommentDensity, modifier: Modifier,
    fullscreen: Boolean, panelOpen: Boolean, toggleFullscreen: () -> Unit,
    commentsVisible: Boolean, setCommentsVisible: (Boolean) -> Unit,
    onComments: () -> Unit, onSettings: () -> Unit, onVideoBounds: (Rect) -> Unit,
    backgroundEnabled: Boolean, onBackgroundPlayback: () -> Unit, onEnterPip: (() -> Unit)?,
    waitingForComments: Boolean,
) {
    val player = playback.player
    var controlsVisible by remember { mutableStateOf(true) }
    var touching by remember { mutableStateOf(false) }
    var controlsFocused by remember { mutableStateOf(false) }
    val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        4_000L, containsIcons = true, containsText = true, containsControls = true,
    ) ?: 4_000L
    LaunchedEffect(controlsVisible, playback.isPlaying, touching, controlsFocused, panelOpen, timeout) {
        if (controlsVisible && playback.isPlaying && !touching && !controlsFocused && !panelOpen) {
            delay(timeout)
            controlsVisible = false
        }
    }
    val frame = if (fullscreen) modifier else modifier.aspectRatio(16f / 9f).clip(MaterialTheme.shapes.extraLarge)
    Box(frame.clipToBounds().background(Color.Black).pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                touching = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
            }
        }
    }) {
        PlaybackSurface(playback, Modifier.matchParentSize(), onVideoBounds)
        if (waitingForComments) {
            CommentWaitStatus(Modifier.align(Alignment.Center))
            NicoPlaybackTheme {
                Surface(Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.displayCutout).padding(4.dp),
                    shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row {
                        IconButton(onSettings) { AppIcon(R.drawable.ic_settings, "再生設定") }
                        if (fullscreen) IconButton(toggleFullscreen) {
                        AppIcon(R.drawable.ic_fullscreen_exit, "全画面を終了")
                        }
                    }
                }
            }
            return@Box
        }
        if (commentsVisible && comments.isNotEmpty()) {
            Danmaku(player, comments, commentDensity.lanes, commentDensity == CommentDensity.All, Modifier.matchParentSize())
        }
        Box(Modifier.matchParentSize()
            .semantics {
                onClick(if (controlsVisible) "再生操作を隠す" else "再生操作を表示") {
                    controlsVisible = !controlsVisible
                    true
                }
            }
            .pointerInput(playback) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { point ->
                        val offset = if (point.x < size.width / 2f) -10_000L else 10_000L
                        playback.seek(playback.positionMs + offset)
                    },
                )
            })
        if (playback.isBuffering && !controlsVisible) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = Color.White)
        }
        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.matchParentSize(),
            enter = fadeIn(tween(NicoMotion.Quick)),
            exit = fadeOut(tween(NicoMotion.Quick)),
        ) {
            NicoPlaybackTheme {
                PlayerControls(
                    playback, fullscreen, toggleFullscreen, commentsVisible, setCommentsVisible, onComments, onSettings,
                    Modifier.onFocusChanged { controlsFocused = it.hasFocus }.focusGroup(),
                    backgroundEnabled, onBackgroundPlayback, onEnterPip,
                )
            }
        }
    }
}

@Composable
internal fun CommentWaitStatus(modifier: Modifier = Modifier, compact: Boolean = false) {
    Surface(
        modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            Modifier.padding(horizontal = if (compact) 8.dp else 16.dp, vertical = if (compact) 6.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(if (compact) 14.dp else 24.dp), strokeWidth = 2.dp)
            Column {
                Text("コメントを取得中", style = MaterialTheme.typography.labelLarge)
                if (!compact) {
                    Text("取得が完了すると再生できます", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun PlaybackSurface(playback: NicoPlayback, modifier: Modifier, onVideoBounds: ((Rect) -> Unit)? = null) {
    AndroidView(
        factory = { context -> LayoutInflater.from(context).inflate(R.layout.nico_player, null) as PlayerView },
        update = { it.player = playback.player },
        onRelease = { it.player = null },
        modifier = if (onVideoBounds == null) modifier else modifier.onGloballyPositioned { coordinates ->
            val bounds = coordinates.boundsInWindow()
            if (bounds.width > 1f && bounds.height > 1f) {
                onVideoBounds(Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt()))
            }
        },
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerControls(
    playback: NicoPlayback, fullscreen: Boolean, toggleFullscreen: () -> Unit,
    commentsVisible: Boolean, setCommentsVisible: (Boolean) -> Unit,
    onComments: () -> Unit, onSettings: () -> Unit, modifier: Modifier,
    backgroundEnabled: Boolean, onBackgroundPlayback: () -> Unit, onEnterPip: (() -> Unit)?,
) {
    val player = playback.player
    val scheme = MaterialTheme.colorScheme
    val controlColors = IconButtonDefaults.iconButtonColors(contentColor = scheme.onSurface)
    val playColors = IconButtonDefaults.iconButtonColors(
        containerColor = scheme.primary, contentColor = scheme.onPrimary,
    )
    BoxWithConstraints(
        modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.64f), 0.46f to Color.Black.copy(alpha = 0.23f),
            1f to Color.Black.copy(alpha = 0.88f),
        )).then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier),
    ) {
        val short = maxHeight < 200.dp
        val transportTop = if (short) ((maxHeight - 56.dp) / 2).coerceAtLeast(0.dp)
            else 34.dp + ((maxHeight - 150.dp) / 2).coerceAtLeast(0.dp)
        if (maxWidth >= 256.dp) {
            Row(Modifier.align(Alignment.TopStart).padding(horizontal = 4.dp)) {
                IconToggleButton(
                    checked = backgroundEnabled,
                    onCheckedChange = { onBackgroundPlayback() },
                    enabled = playback.pipPlaybackActive || backgroundEnabled,
                    colors = IconButtonDefaults.iconToggleButtonColors(
                        contentColor = scheme.onSurface, checkedContentColor = scheme.primary,
                    ),
                ) { AppIcon(R.drawable.ic_background_playback, "バックグラウンド再生") }
                if (onEnterPip != null) {
                    IconButton(onEnterPip, enabled = playback.pipPlaybackActive, colors = controlColors) {
                        AppIcon(R.drawable.ic_pip, "小窓で再生")
                    }
                }
            }
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            IconToggleButton(
                checked = commentsVisible, onCheckedChange = setCommentsVisible,
                colors = IconButtonDefaults.iconToggleButtonColors(
                    contentColor = scheme.onSurface, checkedContentColor = scheme.onSurface,
                ),
            ) {
                AppIcon(if (commentsVisible) R.drawable.ic_danmaku else R.drawable.ic_danmaku_off, "流れるコメント")
            }
            MuteButton(player,
                painter = { painterResource(if (showMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_up) },
                contentDescription = { if (showMuted) "ミュートを解除" else "ミュート" },
                colors = controlColors)
            IconButton(onSettings, colors = controlColors) { AppIcon(R.drawable.ic_settings, "再生設定") }
        }
        Row(
            Modifier.align(Alignment.TopCenter)
                .offset(y = transportTop).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (short) 0.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SeekBackButton(player, painter = { painterResource(R.drawable.ic_replay_10) },
                colors = controlColors, contentDescription = { "10秒戻る" })
            if (playback.isBuffering) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(26.dp).semantics { contentDescription = "読み込み中" })
                }
            } else {
                NicoPlayPauseButton(player, Modifier.size(56.dp), colors = playColors)
            }
            SeekForwardButton(player, painter = { painterResource(R.drawable.ic_forward_10) },
                colors = controlColors, contentDescription = { "10秒進む" })
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProvideTextStyle(MaterialTheme.typography.labelMedium) {
                PositionAndDurationText(player, Modifier.padding(start = 4.dp, end = 6.dp), color = scheme.onSurface)
            }
            ProgressSlider(player, Modifier.weight(1f).heightIn(min = 48.dp)
                .semantics { contentDescription = "再生位置" })
            if (fullscreen) {
                IconButton(onComments, colors = controlColors) { AppIcon(R.drawable.ic_comments, "コメント一覧") }
            }
            IconButton(toggleFullscreen, colors = controlColors) {
                AppIcon(if (fullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen,
                    if (fullscreen) "全画面を終了" else "全画面")
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun NicoPlayPauseButton(
    player: Player, modifier: Modifier = Modifier, colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
) {
    PlayPauseButton(
        player, modifier, colors = colors,
        painter = { painterResource(if (showPlay) R.drawable.ic_play else R.drawable.ic_pause) },
        contentDescription = { if (showPlay) "再生" else "一時停止" },
    )
}

@Composable
internal fun RepeatModeButton(mode: PlaybackRepeatMode, changeMode: (PlaybackRepeatMode) -> Unit) {
    TextButton(
        onClick = { changeMode(mode.next) },
        modifier = Modifier.semantics { onClick(label = "${mode.next.label}に変更", action = null) },
    ) {
        AppIcon(mode.icon, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(mode.label)
    }
}

internal val playbackSpeeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

internal fun playbackSpeedLabel(speed: Float): String =
    (if (speed % 1 == 0f) speed.toInt().toString() else speed.toString()) + "×"

@Composable
internal fun PlaybackOptions(
    model: NicoViewModel, playback: NicoPlayback?, enterPip: (() -> Boolean)?, switchBackground: () -> Boolean,
) {
    var playbackModeError by remember { mutableStateOf<String?>(null) }
    var editCommentMultiplier by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("再生設定", style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = {
                    playbackModeError = if (switchBackground()) null else "バックグラウンド再生に切り替えられませんでした"
                },
                enabled = playback?.pipPlaybackActive == true || model.backgroundPlayback,
            ) {
                AppIcon(R.drawable.ic_background_playback, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(if (model.backgroundPlayback) "バックグラウンド再生を終了" else "バックグラウンド再生")
            }
            if (enterPip != null) {
                FilledTonalButton(
                    onClick = { playbackModeError = if (enterPip()) null else "小窓再生に切り替えられませんでした" },
                    enabled = playback?.pipPlaybackActive == true,
                ) {
                    AppIcon(R.drawable.ic_pip, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text("小窓で再生")
                }
            }
        }
        playbackModeError?.let { message ->
            Text(message,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (playback != null && playback.qualities.isNotEmpty()) {
            Text("画質", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(playback.quality == null, { playback.selectQuality(null) }, { Text("自動") })
                playback.qualities.forEach { height ->
                    FilterChip(playback.quality == height, { playback.selectQuality(height) }, { Text("${height}p") })
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("リピート", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            RepeatModeButton(model.repeatMode, model::changeRepeatMode)
        }
        HorizontalDivider()
        Text("再生速度", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            playbackSpeeds.forEach { speed ->
                FilterChip(
                    selected = model.playbackSpeed == speed, onClick = { model.changePlaybackSpeed(speed) },
                    label = { Text(playbackSpeedLabel(speed)) },
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = model.showComments, role = Role.Switch, onValueChange = model::setCommentsVisible,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("流れるコメント", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(checked = model.showComments, onCheckedChange = null)
        }
        if (model.commentDensity == CommentDensity.All) {
            Text("コメント増量", style = MaterialTheme.typography.titleMedium)
            Text(
                if (model.usingSavedComments) "保存済みのコメントを表示しています"
                else "ログイン時に取得するコメントのページ数の上限",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!model.usingSavedComments) {
                OutlinedButton(onClick = { editCommentMultiplier = true }) {
                    Text("倍率を変更 · ${commentMultiplierLabel(model.commentMultiplier)}")
                }
            }
        }
    }
    if (editCommentMultiplier && model.commentDensity == CommentDensity.All && !model.usingSavedComments) {
        CommentMultiplierDialog("この動画のコメント増量倍率", model.commentMultiplier,
            { editCommentMultiplier = false }, model::changeWatchCommentMultiplier)
    }
}

private data class SlottedComment(
    val comment: VideoComment,
    val text: String,
    val lane: Int,
    val travelMs: Long,
    val width: Float,
    val speed: Double?,
)

private fun SlottedComment.canBeFollowedAt(timeMs: Long, nextSpeed: Double?, spacing: Float): Boolean {
    val elapsed = timeMs - comment.timeMs
    if (elapsed >= travelMs) return true
    val previousSpeed = speed ?: return false
    if (nextSpeed == null) return false
    // Keep a gap both at launch and when the preceding comment leaves the screen.
    val gap = previousSpeed * elapsed - width
    val catchUp = (nextSpeed - previousSpeed).coerceAtLeast(0.0) * (travelMs - elapsed)
    return gap - catchUp >= spacing
}

@Composable
internal fun Danmaku(
    player: Player, comments: List<VideoComment>, lanes: Int, showEveryComment: Boolean, modifier: Modifier,
) {
    var position by remember(player) { mutableLongStateOf(0) }
    val animate = ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(player, animate) {
        while (true) {
            position = player.currentPosition
            delay(if (animate && player.isPlaying) 33 else 180)
        }
    }
    Spacer(modifier.drawWithCache {
        if (size.width <= 0f || size.height <= 0f) return@drawWithCache onDrawBehind { }
        val laneHeight = size.height / lanes
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textSize = 17.sp.toPx().coerceAtMost(laneHeight * 0.84f)
            strokeJoin = Paint.Join.ROUND
            strokeWidth = minOf(3.dp.toPx(), textSize * 0.15f)
        }
        val spacing = maxOf(8.dp.toPx(), textPaint.textSize * 0.6f)
        val previousByLane = arrayOfNulls<SlottedComment>(lanes)
        var nextOverlapLane = 0
        val slots = comments.mapNotNull { comment ->
            val text = comment.text.replace('\n', ' ')
            val width = textPaint.measureText(text)
            val travelMs = 4_000L + (text.length - 22).coerceAtLeast(0) * 95L
            val fixed = !animate || (width <= size.width && (comment.placement == "TOP" || comment.placement == "BOTTOM"))
            val speed = if (fixed) null else (size.width.toDouble() + width) / travelMs
            val order = if (comment.placement == "BOTTOM") previousByLane.indices.reversed() else previousByLane.indices
            val available = order.firstOrNull { previousByLane[it]?.canBeFollowedAt(comment.timeMs, speed, spacing) != false }
            val lane = available ?: if (showEveryComment) {
                val overlap = nextOverlapLane
                nextOverlapLane = (nextOverlapLane + 1) % lanes
                if (comment.placement == "BOTTOM") lanes - 1 - overlap else overlap
            } else return@mapNotNull null
            SlottedComment(comment, text, lane, travelMs, width, speed).also { previousByLane[lane] = it }
        }
        val longest = slots.maxOfOrNull { it.travelMs } ?: 4_000L
        onDrawBehind {
            val time = position
            val boundary = time - longest
            val lower = slots.binarySearchBy(boundary) { it.comment.timeMs }
            var index = if (lower < 0) -lower - 1 else lower
            while (index > 0 && slots[index - 1].comment.timeMs == boundary) index--
            while (index < slots.size) {
                val (comment, text, lane, travelMs, width, speed) = slots[index++]
                val elapsed = time - comment.timeMs
                if (elapsed < 0) break
                if (elapsed >= travelMs) continue
                val x = if (speed == null) (size.width - width) / 2f else (size.width - speed * elapsed).toFloat()
                val y = laneHeight * lane + (laneHeight + textPaint.textSize) / 2f
                drawIntoCanvas {
                    val platform = it.nativeCanvas
                    val foreground = if (android.graphics.Color.alpha(comment.color) == 0)
                        android.graphics.Color.WHITE else comment.color
                    if (!animate && width > size.width) {
                        val wrappedPaint = TextPaint(textPaint).apply { style = Paint.Style.FILL; color = foreground }
                        val layout = StaticLayout.Builder.obtain(text, 0, text.length, wrappedPaint,
                            size.width.toInt().coerceAtLeast(1)).build()
                        platform.save()
                        platform.translate(0f, (y - textPaint.textSize).coerceAtMost((size.height - layout.height).coerceAtLeast(0f)))
                        layout.draw(platform)
                        platform.restore()
                        return@drawIntoCanvas
                    }
                    textPaint.style = Paint.Style.STROKE
                    textPaint.color = android.graphics.Color.BLACK
                    platform.drawText(text, x, y, textPaint)
                    textPaint.style = Paint.Style.FILL
                    textPaint.color = foreground
                    platform.drawText(text, x, y, textPaint)
                }
            }
        }
    })
}
