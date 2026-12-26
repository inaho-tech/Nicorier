package jp.nico.client

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
internal fun NicoLaunchSplash(finished: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val onFinished by rememberUpdatedState(finished)
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(durationMillis = NicoMotion.Launch, easing = LinearEasing))
        onFinished()
    }
    val scheme = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxSize().graphicsLayer {
            val remaining = (1f - progress.value) * NicoMotion.Launch
            alpha = (remaining / NicoMotion.LaunchExit).coerceIn(0f, 1f)
        },
        color = scheme.surface,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(194.dp).graphicsLayer {
                    val entrance = progress.value * NicoMotion.Launch / NicoMotion.LaunchBackgroundEnter
                    val motion = NicoMotion.decelerate.transform(entrance.coerceIn(0f, 1f))
                    scaleX = 0.76f + motion * 0.24f
                    scaleY = scaleX
                    alpha = motion
                }.background(scheme.primaryContainer, CircleShape),
            )
            Icon(
                painterResource(R.drawable.ic_nico), null, Modifier.size(112.dp).graphicsLayer {
                    val entrance = progress.value * NicoMotion.Launch / NicoMotion.LaunchIconEnter
                    val motion = NicoMotion.decelerate.transform(entrance.coerceIn(0f, 1f))
                    scaleX = 0.82f + motion * 0.18f
                    scaleY = scaleX
                    alpha = motion
                }, tint = Color.Unspecified,
            )
        }
    }
}

