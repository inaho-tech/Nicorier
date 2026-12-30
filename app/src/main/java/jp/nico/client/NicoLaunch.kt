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
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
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
        BoxWithConstraints(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            val logoSize = (maxHeight * 0.42f).coerceIn(64.dp, 194.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(logoSize), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.matchParentSize().graphicsLayer {
                            val entrance = progress.value * NicoMotion.Launch / NicoMotion.LaunchBackgroundEnter
                            val motion = NicoMotion.decelerate.transform(entrance.coerceIn(0f, 1f))
                            scaleX = 0.76f + motion * 0.24f
                            scaleY = scaleX
                            alpha = motion
                        }.background(scheme.primaryContainer, CircleShape),
                    )
                    Icon(
                        painterResource(R.drawable.ic_nico), null, Modifier.size(logoSize * (112f / 194f)).graphicsLayer {
                            val entrance = progress.value * NicoMotion.Launch / NicoMotion.LaunchIconEnter
                            val motion = NicoMotion.decelerate.transform(entrance.coerceIn(0f, 1f))
                            scaleX = 0.82f + motion * 0.18f
                            scaleY = scaleX
                            alpha = motion
                        }, tint = Color.Unspecified,
                    )
                }
                Spacer(Modifier.height(18.dp))
                Column(
                    Modifier.graphicsLayer {
                        val entrance = progress.value * NicoMotion.Launch / NicoMotion.LaunchIconEnter
                        alpha = NicoMotion.decelerate.transform(entrance.coerceIn(0f, 1f))
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium,
                        color = scheme.onSurface, textAlign = TextAlign.Center)
                    Text(stringResource(R.string.developer_name), style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

