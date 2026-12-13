package com.alanbutidk.agemini.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alanbutidk.agemini.LiveViewModel
import com.alanbutidk.agemini.live.LiveSession

@Composable
fun LiveScreen(vm: LiveViewModel, onEnd: () -> Unit, onRetry: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()

    LaunchedEffect(ui.lines.size, ui.lines.lastOrNull()?.text?.length) {
        if (ui.lines.isNotEmpty()) listState.scrollToItem(ui.lines.lastIndex)
    }

    val speaking = ui.state == LiveSession.State.SPEAKING
    val pulse = rememberInfiniteTransition(label = "pulse")
    val scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (speaking) 1.3f else 1.08f,
        animationSpec = infiniteRepeatable(
            tween(if (speaking) 450 else 1400, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "scale",
    )
    val orb = when {
        ui.error != null -> scheme.error
        speaking -> scheme.tertiary
        ui.state == LiveSession.State.LISTENING -> scheme.primary
        else -> scheme.outline
    }
    val status = when {
        ui.error != null -> ui.error!!
        ui.state == LiveSession.State.CONNECTING -> "Connecting\u2026"
        ui.state == LiveSession.State.LISTENING -> if (ui.muted) "Muted" else "Listening"
        ui.state == LiveSession.State.SPEAKING -> "Speaking"
        else -> "Ended"
    }

    // The window is transparent: tapping outside the card ends the session.
    Box(
        modifier = Modifier.fillMaxSize().clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onEnd,
        ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = scheme.surfaceContainer,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (ui.lines.isNotEmpty()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(ui.lines) { line ->
                            Text(
                                text = line.text,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = if (line.fromUser) TextAlign.End else TextAlign.Start,
                                color = if (line.fromUser) scheme.onSurfaceVariant else scheme.onSurface,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(44.dp).scale(scale).background(orb, CircleShape))
                    }
                    Text(
                        text = status,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (ui.error != null) scheme.error else scheme.onSurface,
                        maxLines = 3,
                    )
                    if (ui.state == LiveSession.State.CLOSED) {
                        FilledTonalButton(onClick = onRetry) { Text("Retry") }
                    } else {
                        FilledTonalButton(onClick = { vm.toggleMute() }) {
                            Text(if (ui.muted) "Unmute" else "Mute")
                        }
                    }
                    Button(
                        onClick = onEnd,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.error,
                            contentColor = scheme.onError,
                        ),
                    ) { Text("End") }
                }
            }
        }
    }
}
