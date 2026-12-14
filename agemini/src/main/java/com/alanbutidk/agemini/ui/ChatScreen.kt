package com.alanbutidk.agemini.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alanbutidk.agemini.ChatViewModel
import com.alanbutidk.agemini.data.AuthMode
import com.alanbutidk.agemini.data.Config

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: ChatViewModel, onLive: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val cfg by vm.config.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(ui.messages.size, ui.messages.lastOrNull()?.text?.length) {
        if (ui.messages.isNotEmpty()) listState.scrollToItem(ui.messages.lastIndex)
    }
    LaunchedEffect(ui.error) {
        ui.error?.let {
            snackbar.showSnackbar(it)
            vm.dismissError()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("AGemini") },
                actions = {
                    FilledTonalButton(onClick = onLive) { Text("Live") }
                    TextButton(onClick = { vm.newChat() }) { Text("New") }
                    IconButton(onClick = { showSettings = true }) { Text("\u2699") }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Message Gemini") },
                        maxLines = 5,
                        shape = RoundedCornerShape(24.dp),
                    )
                    if (ui.busy) {
                        OutlinedButton(onClick = { vm.stop() }) { Text("Stop") }
                    } else {
                        Button(
                            onClick = {
                                vm.send(input)
                                input = ""
                            },
                            enabled = input.isNotBlank(),
                        ) { Text("Send") }
                    }
                }
            }
        },
    ) { inner ->
        if (ui.messages.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) {
                Text(
                    "Ask Gemini anything",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(inner),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(ui.messages) { Bubble(it) }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            cfg = cfg,
            onSave = {
                vm.saveConfig(it)
                showSettings = false
            },
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun Bubble(m: ChatViewModel.Msg) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (m.fromUser) scheme.primaryContainer else scheme.surfaceContainerHigh,
            modifier = Modifier.widthIn(max = 340.dp),
        ) {
            SelectionContainer {
                Text(
                    text = m.text.ifEmpty { "\u2026" },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    color = if (m.fromUser) scheme.onPrimaryContainer else scheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun SettingsDialog(cfg: Config, onSave: (Config) -> Unit, onDismiss: () -> Unit) {
    var mode by remember { mutableStateOf(cfg.authMode) }
    var key by remember { mutableStateOf(cfg.apiKey) }
    var chat by remember { mutableStateOf(cfg.chatModel) }
    var live by remember { mutableStateOf(cfg.liveModel) }
    var voice by remember { mutableStateOf(cfg.voice) }
    var system by remember { mutableStateOf(cfg.system) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Sign in with", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = mode == AuthMode.API_KEY,
                        onClick = { mode = AuthMode.API_KEY },
                        label = { Text("API key") },
                    )
                    FilterChip(
                        selected = mode == AuthMode.GOOGLE,
                        onClick = { mode = AuthMode.GOOGLE },
                        label = { Text("Google account") },
                    )
                    FilterChip(
                        selected = mode == AuthMode.AUTO_KEY,
                        onClick = { mode = AuthMode.AUTO_KEY },
                        label = { Text("Auto key") },
                    )
                }
                if (mode == AuthMode.API_KEY) {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        singleLine = true,
                        label = { Text("API key") },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                } else {
                    Text(
                        if (mode == AuthMode.AUTO_KEY) {
                            "Sign in once with Google. AGemini creates a Gemini key in your AI Studio project, " +
                                "keeps it encrypted on this phone and fetches it again after a reinstall."
                        } else {
                            "Uses Google sign-in through Play services. Needs an Android OAuth client " +
                                "for com.alanbutidk.agemini in your Google Cloud project (see agemini/README.md)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedTextField(
                    value = chat,
                    onValueChange = { chat = it },
                    singleLine = true,
                    label = { Text("Chat model") },
                )
                OutlinedTextField(
                    value = live,
                    onValueChange = { live = it },
                    singleLine = true,
                    label = { Text("Live model") },
                )
                OutlinedTextField(
                    value = voice,
                    onValueChange = { voice = it },
                    singleLine = true,
                    label = { Text("Live voice") },
                )
                OutlinedTextField(
                    value = system,
                    onValueChange = { system = it },
                    minLines = 2,
                    label = { Text("System prompt") },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        Config(
                            authMode = mode,
                            apiKey = key.trim(),
                            chatModel = chat.trim(),
                            liveModel = live.trim(),
                            voice = voice.trim(),
                            system = system.trim(),
                        ),
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
