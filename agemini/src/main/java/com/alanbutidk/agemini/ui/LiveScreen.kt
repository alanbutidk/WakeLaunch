package com.alanbutidk.agemini.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
        targetValue = if (speaking) 1.25f else 1.07f,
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

    Surface(modifier = Modifier.fillMaxSize(), color = scheme.surface) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
            Box(Modifier.height(200.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(120.dp).scale(scale).background(orb, CircleShape))
            }
            Text(
                text = status,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                color = if (ui.error != null) scheme.error else scheme.onSurface,
            )
            Row(
                modifier = Modifier.padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
