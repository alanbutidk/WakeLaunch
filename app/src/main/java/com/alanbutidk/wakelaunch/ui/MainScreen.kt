package com.alanbutidk.wakelaunch.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.alanbutidk.wakelaunch.data.AppEntry
import com.alanbutidk.wakelaunch.data.Apps
import com.alanbutidk.wakelaunch.data.Binding
import com.alanbutidk.wakelaunch.data.BuiltinActions
import com.alanbutidk.wakelaunch.data.ModelStore
import com.alanbutidk.wakelaunch.data.SettingsStore
import com.alanbutidk.wakelaunch.data.WakeSettings
import com.alanbutidk.wakelaunch.data.Word
import com.alanbutidk.wakelaunch.service.ListenService
import com.alanbutidk.wakelaunch.service.ListenState
import com.alanbutidk.wakelaunch.shizuku.AutoStart
import rikka.shizuku.Shizuku
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Perms(val mic: Boolean, val notifications: Boolean, val overlay: Boolean) {
    val all get() = mic && notifications && overlay

    companion object {
        fun read(context: Context) = Perms(
            mic = granted(context, Manifest.permission.RECORD_AUDIO),
            notifications = Build.VERSION.SDK_INT < 33 ||
                granted(context, Manifest.permission.POST_NOTIFICATIONS),
            overlay = Settings.canDrawOverlays(context),
        )

        private fun granted(context: Context, permission: String) =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    val settings by store.flow.collectAsState(initial = WakeSettings())
    val running by ListenState.running.collectAsState()
    val last by ListenState.last.collectAsState()
    val scope = rememberCoroutineScope()

    var perms by remember { mutableStateOf(Perms.read(context)) }
    var words by remember { mutableStateOf(ModelStore.words(context)) }
    var picking by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    val apps by produceState(emptyList<AppEntry>()) {
        value = withContext(Dispatchers.Default) { Apps.launchable(context) }
    }

    LifecycleResumeEffect(Unit) {
        perms = Perms.read(context)
        onPauseOrDispose {}
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms = Perms.read(context) }

    val importer = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && ModelStore.importCustom(context, uri)) {
            words = ModelStore.words(context)
        }
    }

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeTopAppBar(title = { Text("WakeLaunch") }, scrollBehavior = scroll) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                StatusCard(
                    running = running,
                    last = last,
                    canStart = perms.mic,
                    hasBindings = settings.bindings.isNotEmpty(),
                    onToggle = {
                        val intent = Intent(context, ListenService::class.java)
                        if (running) {
                            context.stopService(intent)
                        } else {
                            ContextCompat.startForegroundService(context, intent)
                        }
                    },
                )
            }

            if (!perms.all) {
                item {
                    PermissionCard(
                        perms = perms,
                        onMic = { permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) },
                        onNotifications = {
                            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        },
                        onOverlay = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}"),
                                )
                            )
                        },
                    )
                }
            }

            item { AutoStartCard() }

            item {
                ThresholdCard(
                    value = settings.threshold,
                    onChange = { scope.launch { store.setThreshold(it) } },
                )
            }

            item {
                Text(
                    "Wake words",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }

            items(words, key = { it.id }) { word ->
                val binding = settings.bindings[word.id]
                WordRow(
                    word = word,
                    binding = binding,
                    app = apps.firstOrNull { it.pkg == binding?.pkg },
                    onClick = { picking = word.id },
                    onIntent = { editing = word.id },
                    onClear = { scope.launch { store.clear(word.id) } },
                )
            }

            item {
                OutlinedButton(
                    onClick = { importer.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Import custom model") }
            }
        }
    }

    picking?.let { id ->
        AppPicker(
            apps = apps,
            onPick = { pkg ->
                scope.launch { store.setApp(id, pkg) }
                picking = null
            },
            onDismiss = { picking = null },
        )
    }

    editing?.let { id ->
        IntentDialog(
            initial = settings.bindings[id] ?: Binding(),
            onSave = { action, data, cls, builtin ->
                scope.launch { store.setIntent(id, action, data, cls, builtin) }
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun StatusCard(
    running: Boolean,
    last: String?,
    canStart: Boolean,
    hasBindings: Boolean,
    onToggle: () -> Unit,
) {
    val container = if (running) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = container),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (running) "Listening" else "Idle",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                when {
                    running && last != null -> "Last: $last"
                    running -> "Say one of your wake words"
                    !hasBindings -> "Pick an app for at least one wake word"
                    !canStart -> "Microphone permission needed"
                    else -> "Not listening"
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(onClick = onToggle, enabled = running || (canStart && hasBindings)) {
                Text(if (running) "Stop" else "Start")
            }
        }
    }
}

@Composable
private fun PermissionCard(
    perms: Perms,
    onMic: () -> Unit,
    onNotifications: () -> Unit,
    onOverlay: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            if (!perms.mic) PermissionRow("Microphone", "Needed to hear the wake word", onMic)
            if (!perms.notifications) PermissionRow("Notifications", "Shows the listening status", onNotifications)
            if (!perms.overlay) {
                PermissionRow(
                    "Display over other apps",
                    "Needed to open apps while you are in another app or the screen is off",
                    onOverlay,
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(title: String, body: String, onAllow: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        trailingContent = { FilledTonalButton(onClick = onAllow) { Text("Allow") } },
    )
}

@Composable
private fun AutoStartCard() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(AutoStart.isEnabled(context)) }
    var message by remember { mutableStateOf<String?>(null) }

    fun set(value: Boolean) {
        enabled = value
        AutoStart.setEnabled(context, value)
    }

    DisposableEffect(Unit) {
        val listener = Shizuku.OnRequestPermissionResultListener { _, result ->
            if (result == PackageManager.PERMISSION_GRANTED) {
                set(true)
                message = null
            } else {
                message = "Shizuku permission denied. Allow WakeLaunch in the Shizuku app."
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        onDispose { Shizuku.removeRequestPermissionResultListener(listener) }
    }

    Card(shape = MaterialTheme.shapes.extraLarge) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text("Start at boot with Shizuku") },
            supportingContent = {
                Text(message ?: "Turn on start on boot in Shizuku or Shizuku Next too")
            },
            trailingContent = {
                Switch(
                    checked = enabled,
                    onCheckedChange = { on ->
                        message = null
                        when {
                            !on -> set(false)
                            !AutoStart.shizukuRunning() -> message = "Start Shizuku first, then try again"
                            AutoStart.hasPermission() -> set(true)
                            else -> Shizuku.requestPermission(1)
                        }
                    },
                )
            },
        )
    }
}

@Composable
private fun ThresholdCard(value: Float, onChange: (Float) -> Unit) {
    var local by remember(value) { mutableFloatStateOf(value) }
    Card(shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(20.dp)) {
            Text("Detection threshold", style = MaterialTheme.typography.titleMedium)
            Text(
                "%.2f  lower triggers easier, higher is stricter".format(local),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = local,
                onValueChange = { local = it },
                onValueChangeFinished = { onChange(local) },
                valueRange = 0.3f..0.95f,
            )
        }
    }
}

@Composable
private fun WordRow(
    word: Word,
    binding: Binding?,
    app: AppEntry?,
    onClick: () -> Unit,
    onIntent: () -> Unit,
    onClear: () -> Unit,
) {
    OutlinedCard(onClick = onClick) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(word.title) },
            supportingContent = {
                val target = app?.label ?: binding?.pkg?.takeIf { it.isNotBlank() }
                val builtin = binding?.builtin?.takeIf { it.isNotBlank() }?.let(BuiltinActions::title)
                val action = binding?.action?.takeIf { it.isNotBlank() }
                Text(
                    listOfNotNull(target, builtin, action).joinToString("  ·  ").ifEmpty {
                        if (word.custom) "Custom model, no app set" else "No app set"
                    }
                )
            },
            leadingContent = {
                if (app != null) {
                    Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp))
                } else {
                    Box(
                        Modifier
                            .size(40.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                    )
                }
            },
            trailingContent = {
                Row {
                    TextButton(onClick = onIntent) { Text("Intent") }
                    if (binding != null) TextButton(onClick = onClear) { Text("Clear") }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IntentDialog(
    initial: Binding,
    onSave: (String, String, String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var action by remember { mutableStateOf(initial.action) }
    var data by remember { mutableStateOf(initial.data) }
    var cls by remember { mutableStateOf(initial.cls) }
    var builtin by remember { mutableStateOf(initial.builtin) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Launch action") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Built-in action", style = MaterialTheme.typography.titleSmall)
                BuiltinActions.all.forEach { item ->
                    FilterChip(
                        selected = builtin == item.id,
                        onClick = { builtin = if (builtin == item.id) "" else item.id },
                        label = { Text(item.title) },
                    )
                    Text(item.summary, style = MaterialTheme.typography.bodySmall)
                }
                Text("Custom intent", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Used when no built-in action is selected. Leave empty to open the app normally. " +
                        "If the chosen app cannot handle the action, its launcher activity is opened instead.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = action,
                    onValueChange = { action = it },
                    singleLine = true,
                    enabled = builtin.isBlank(),
                    label = { Text("Action") },
                    placeholder = { Text("android.intent.action.VIEW") },
                )
                OutlinedTextField(
                    value = data,
                    onValueChange = { data = it },
                    singleLine = true,
                    enabled = builtin.isBlank(),
                    label = { Text("Data URI") },
                    placeholder = { Text("https://example.com") },
                )
                OutlinedTextField(
                    value = cls,
                    onValueChange = { cls = it },
                    singleLine = true,
                    enabled = builtin.isBlank(),
                    label = { Text("Activity class (optional)") },
                    placeholder = { Text("com.example.app.SomeActivity") },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(action.trim(), data.trim(), cls.trim(), builtin) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppPicker(apps: List<AppEntry>, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) { apps.filter { it.label.contains(query, ignoreCase = true) } }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text("Search apps") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
        ) {
            items(filtered, key = { it.pkg }) { app ->
                ListItem(
                    modifier = Modifier.clickable { onPick(app.pkg) },
                    headlineContent = { Text(app.label) },
                    leadingContent = {
                        Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp))
                    },
                )
            }
        }
    }
}
