package com.example.mymediaplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.mymediaplayer.shared.ChristmasVisibility
import com.example.mymediaplayer.shared.WorshipVisibility
import com.example.mymediaplayer.shared.MoodRatingStatus
import com.example.mymediaplayer.shared.TtsBackend

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    trackVoiceIntroEnabled: Boolean,
    trackVoiceOutroEnabled: Boolean,
    onToggleTrackVoiceIntro: () -> Unit,
    onToggleTrackVoiceOutro: () -> Unit,
    christmasVisibility: ChristmasVisibility,
    onSetChristmasVisibility: (ChristmasVisibility) -> Unit,
    worshipVisibility: WorshipVisibility,
    onSetWorshipVisibility: (WorshipVisibility) -> Unit,
    moodRatingEnabled: Boolean,
    moodRatingStatus: MoodRatingStatus,
    onSetMoodRatingEnabled: (Boolean) -> Unit,
    cloudAnnouncementKiloKey: String,
    cloudAnnouncementTtsKey: String,
    cloudAnnouncementGeminiKey: String,
    ttsBackend: String,
    debugCloudAnnouncements: Boolean,
    onSetDebugCloudAnnouncements: (Boolean) -> Unit,
    onSaveCloudAnnouncementSettings: (kiloKey: String, ttsKey: String, geminiKey: String, backend: String, onValidated: () -> Unit) -> Unit,
    bluetoothAutoPlayEnabled: Boolean,
    onToggleBluetoothAutoPlay: () -> Unit,
    onAddCurrentBluetoothDevice: () -> Unit,
    trustedBluetoothDevices: List<TrustedBluetoothDevice>,
    bluetoothDiagnostics: String,
    onRemoveTrustedBluetoothDevice: (String) -> Unit,
    onClearTrustedBluetoothDevices: () -> Unit,
    onRefreshBluetoothDiagnostics: () -> Unit,
    onChoosePlaylistSaveFolder: () -> Unit,
    onShareBrowseLog: () -> Unit,
    onBack: () -> Unit
) {
    val (showCloudAnnouncementSettingsDialog, setShowCloudAnnouncementSettingsDialog) = remember { mutableStateOf(false) }
    val (showManageTrustedBluetoothDialog, setShowManageTrustedBluetoothDialog) = remember { mutableStateOf(false) }
    val (showBluetoothDiagnosticsDialog, setShowBluetoothDiagnosticsDialog) = remember { mutableStateOf(false) }

    BackHandler { onBack() }

    Scaffold(
        topBar = { SettingsTopAppBar(onBack = onBack) }
    ) { padding ->
        SettingsScreenContent(
            padding = padding,
            trackVoiceIntroEnabled = trackVoiceIntroEnabled,
            trackVoiceOutroEnabled = trackVoiceOutroEnabled,
            onToggleTrackVoiceIntro = onToggleTrackVoiceIntro,
            onToggleTrackVoiceOutro = onToggleTrackVoiceOutro,
            onShowCloudAnnouncementSettingsDialog = { setShowCloudAnnouncementSettingsDialog(true) },
            christmasVisibility = christmasVisibility,
            onSetChristmasVisibility = onSetChristmasVisibility,
            worshipVisibility = worshipVisibility,
            onSetWorshipVisibility = onSetWorshipVisibility,
            moodRatingEnabled = moodRatingEnabled,
            moodRatingStatus = moodRatingStatus,
            onSetMoodRatingEnabled = onSetMoodRatingEnabled,
            bluetoothAutoPlayEnabled = bluetoothAutoPlayEnabled,
            onToggleBluetoothAutoPlay = onToggleBluetoothAutoPlay,
            onAddCurrentBluetoothDevice = onAddCurrentBluetoothDevice,
            onShowManageTrustedBluetoothDialog = { setShowManageTrustedBluetoothDialog(true) },
            onShowBluetoothDiagnosticsDialog = {
                onRefreshBluetoothDiagnostics()
                setShowBluetoothDiagnosticsDialog(true)
            },
            onChoosePlaylistSaveFolder = onChoosePlaylistSaveFolder,
            onShareBrowseLog = onShareBrowseLog
        )
    }

    if (showCloudAnnouncementSettingsDialog) {
        CloudAnnouncementSettingsDialog(
            cloudAnnouncementKiloKey = cloudAnnouncementKiloKey,
            cloudAnnouncementTtsKey = cloudAnnouncementTtsKey,
            cloudAnnouncementGeminiKey = cloudAnnouncementGeminiKey,
            ttsBackend = ttsBackend,
            debugCloudAnnouncements = debugCloudAnnouncements,
            onSetDebugCloudAnnouncements = onSetDebugCloudAnnouncements,
            onSaveCloudAnnouncementSettings = onSaveCloudAnnouncementSettings,
            onDismissRequest = { setShowCloudAnnouncementSettingsDialog(false) }
        )
    }

    if (showManageTrustedBluetoothDialog) {
        ManageTrustedBluetoothDialog(
            trustedBluetoothDevices = trustedBluetoothDevices,
            onRemoveTrustedBluetoothDevice = onRemoveTrustedBluetoothDevice,
            onClearTrustedBluetoothDevices = onClearTrustedBluetoothDevices,
            onDismissRequest = { setShowManageTrustedBluetoothDialog(false) }
        )
    }

    if (showBluetoothDiagnosticsDialog) {
        BluetoothDiagnosticsDialog(
            bluetoothDiagnostics = bluetoothDiagnostics,
            onRefreshBluetoothDiagnostics = onRefreshBluetoothDiagnostics,
            onDismissRequest = { setShowBluetoothDiagnosticsDialog(false) }
        )
    }
}

@Composable
private fun VoiceAnnouncementsSection(
    trackVoiceIntroEnabled: Boolean,
    trackVoiceOutroEnabled: Boolean,
    onToggleTrackVoiceIntro: () -> Unit,
    onToggleTrackVoiceOutro: () -> Unit,
    onShowCloudAnnouncementSettingsDialog: () -> Unit
) {
    SettingsSection(title = "Voice Announcements") {
        SettingsToggleRow(
            label = "Track Voice Intro",
            checked = trackVoiceIntroEnabled,
            onCheckedChange = { onToggleTrackVoiceIntro() }
        )

        SettingsToggleRow(
            label = "Track Voice Outro",
            checked = trackVoiceOutroEnabled,
            onCheckedChange = { onToggleTrackVoiceOutro() }
        )

        SettingsClickRow(
            label = "AI Announcement Settings",
            onClick = onShowCloudAnnouncementSettingsDialog
        )
    }
}

@Composable
private fun LibrarySection(
    christmasVisibility: ChristmasVisibility,
    onSetChristmasVisibility: (ChristmasVisibility) -> Unit,
    worshipVisibility: WorshipVisibility,
    onSetWorshipVisibility: (WorshipVisibility) -> Unit,
    moodRatingEnabled: Boolean,
    moodRatingStatus: MoodRatingStatus,
    onSetMoodRatingEnabled: (Boolean) -> Unit
) {
    SettingsSection(title = "Library") {
        HiddenSongsChoice(
            title = "Christmas songs in the main lists",
            hint = "Hidden songs stay in the Christmas playlist and in search.",
            options = ChristmasVisibility.entries,
            selected = christmasVisibility,
            label = { it.displayName },
            onSelect = onSetChristmasVisibility
        )

        Spacer(modifier = Modifier.height(12.dp))

        HiddenSongsChoice(
            title = "Hymns and worship songs in the main lists",
            hint = "Hidden songs stay in the Worship playlist and in search.",
            options = WorshipVisibility.entries,
            selected = worshipVisibility,
            label = { it.displayName },
            onSelect = onSetWorshipVisibility
        )

        Spacer(modifier = Modifier.height(12.dp))

        SettingsToggleRow(
            label = "Rate song moods with Gemini",
            checked = moodRatingEnabled,
            onCheckedChange = onSetMoodRatingEnabled
        )
        Text(
            text = "Fills the Energy, Calm, Happy and Mellow playlists. Sends each song's title, artist, album and genre " +
                "to Google once, using the Gemini key in AI Announcement Settings. When off, no " +
                "more songs are sent, and songs without a rating go by genre in Energy and Calm.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
        )
        if (moodRatingEnabled) {
            moodRatingText(moodRatingStatus)?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                )
            }
        }
    }
}

internal fun moodRatingText(status: MoodRatingStatus): String? = when (status) {
    MoodRatingStatus.Idle -> null
    is MoodRatingStatus.Rating -> "Rated ${status.rated} of ${status.total} songs"
    MoodRatingStatus.Done -> "All songs rated"
    is MoodRatingStatus.Partial ->
        "Rated ${status.rated} of ${status.total} songs. The rest will be tried again next time the app opens."
    MoodRatingStatus.NoKey -> "Add a Gemini key in AI Announcement Settings to start"
    MoodRatingStatus.KeyRefused -> "Gemini refused the request. Check your Gemini key."
    MoodRatingStatus.Busy -> "Gemini's limit was reached. Rating carries on when you come back to the app."
    MoodRatingStatus.Offline -> "No connection to Gemini. Rating carries on when you come back to the app."
    MoodRatingStatus.Failed -> "Rating stopped. It will try again when you come back to the app."
}

/** A titled radio group choosing when a kind of song is hidden (#546, #548). */
@Composable
private fun <T> HiddenSongsChoice(
    title: String,
    hint: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp)
    )
    Text(
        text = hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
    options.forEach { option ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(
                    selected = selected == option,
                    onClick = { onSelect(option) },
                    role = Role.RadioButton
                )
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected == option,
                onClick = null
            )
            Text(
                text = label(option),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

@Composable
private fun BluetoothSection(
    bluetoothAutoPlayEnabled: Boolean,
    onToggleBluetoothAutoPlay: () -> Unit,
    onAddCurrentBluetoothDevice: () -> Unit,
    onShowManageTrustedBluetoothDialog: () -> Unit,
    onShowBluetoothDiagnosticsDialog: () -> Unit
) {
    SettingsSection(title = "Bluetooth") {
        SettingsToggleRow(
            label = "Bluetooth Auto-Play",
            checked = bluetoothAutoPlayEnabled,
            onCheckedChange = { onToggleBluetoothAutoPlay() }
        )

        SettingsClickRow(
            label = "Trust Connected Bluetooth",
            onClick = onAddCurrentBluetoothDevice
        )

        SettingsClickRow(
            label = "Manage Trusted Bluetooth",
            onClick = onShowManageTrustedBluetoothDialog
        )

        SettingsClickRow(
            label = "Bluetooth Diagnostics",
            onClick = onShowBluetoothDiagnosticsDialog
        )
    }
}

@Composable
private fun StorageSection(
    onChoosePlaylistSaveFolder: () -> Unit
) {
    SettingsSection(title = "Storage") {
        SettingsClickRow(
            label = "Select Playlist Save Folder",
            onClick = onChoosePlaylistSaveFolder
        )
    }
}

/** A titled group of settings on one rounded card. */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp)
    )
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp), content = content)
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun SettingsClickRow(
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

@Composable
internal fun CloudAnnouncementSettingsDialog(
    cloudAnnouncementKiloKey: String,
    cloudAnnouncementTtsKey: String,
    cloudAnnouncementGeminiKey: String,
    ttsBackend: String,
    debugCloudAnnouncements: Boolean,
    onSetDebugCloudAnnouncements: (Boolean) -> Unit,
    onSaveCloudAnnouncementSettings: (String, String, String, String, () -> Unit) -> Unit,
    onDismissRequest: () -> Unit
) {
    val (kiloKeyInput, setKiloKeyInput) = remember { mutableStateOf(cloudAnnouncementKiloKey) }
    val (ttsKeyInput, setTtsKeyInput) = remember { mutableStateOf(cloudAnnouncementTtsKey) }
    val (geminiKeyInput, setGeminiKeyInput) = remember { mutableStateOf(cloudAnnouncementGeminiKey) }
    val (backendInput, setBackendInput) = remember { mutableStateOf(ttsBackend) }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("AI Announcement Settings") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "API keys for cloud-generated announcements. Kilo works anonymously (no key needed). Google TTS key optional for higher quality.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Voice engine",
                    style = MaterialTheme.typography.titleSmall
                )
                TtsBackend.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = backendInput == option.storageValue,
                                onClick = { setBackendInput(option.storageValue) },
                                role = Role.RadioButton
                            )
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = backendInput == option.storageValue,
                            onClick = null
                        )
                        Text(
                            text = option.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
                TextField(
                    value = kiloKeyInput,
                    onValueChange = setKiloKeyInput,
                    label = { Text("Kilo API key (optional)") },
                    placeholder = { Text("Leave blank for anonymous") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = ttsKeyInput,
                    onValueChange = setTtsKeyInput,
                    label = { Text("Google Cloud TTS key (optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = geminiKeyInput,
                    onValueChange = setGeminiKeyInput,
                    label = { Text("Gemini API key (optional)") },
                    placeholder = { Text("For Gemini API TTS engine") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Debug mode", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Show toast when cloud TTS is used",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = debugCloudAnnouncements,
                        onCheckedChange = onSetDebugCloudAnnouncements
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSaveCloudAnnouncementSettings(
                        kiloKeyInput.trim(),
                        ttsKeyInput.trim(),
                        geminiKeyInput.trim(),
                        backendInput,
                        onDismissRequest
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Cancel")
            }
        }
    )
}

@Composable
internal fun ManageTrustedBluetoothDialog(
    trustedBluetoothDevices: List<TrustedBluetoothDevice>,
    onRemoveTrustedBluetoothDevice: (String) -> Unit,
    onClearTrustedBluetoothDevices: () -> Unit,
    onDismissRequest: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Trusted Bluetooth Devices") },
        text = {
            Column {
                if (trustedBluetoothDevices.isEmpty()) {
                    Text("No trusted devices yet")
                } else {
                    LazyColumn {
                        items(trustedBluetoothDevices) { device ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = device.name?.ifBlank { null } ?: "Unknown device",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = device.address,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(onClick = { onRemoveTrustedBluetoothDevice(device.address) }) {
                                    Text("Remove", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onClearTrustedBluetoothDevices,
                enabled = trustedBluetoothDevices.isNotEmpty()
            ) {
                Text("Clear all", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Close")
            }
        }
    )
}

@Composable
internal fun BluetoothDiagnosticsDialog(
    bluetoothDiagnostics: String,
    onRefreshBluetoothDiagnostics: () -> Unit,
    onDismissRequest: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Bluetooth Diagnostics") },
        text = {
            Text(bluetoothDiagnostics)
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onRefreshBluetoothDiagnostics()
                }
            ) {
                Text("Refresh")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Close")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsTopAppBar(onBack: () -> Unit) {
    TopAppBar(
        title = { Text("Settings") },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
            }
        }
    )
}

@Composable
private fun SettingsScreenContent(
    padding: androidx.compose.foundation.layout.PaddingValues,
    trackVoiceIntroEnabled: Boolean,
    trackVoiceOutroEnabled: Boolean,
    onToggleTrackVoiceIntro: () -> Unit,
    onToggleTrackVoiceOutro: () -> Unit,
    onShowCloudAnnouncementSettingsDialog: () -> Unit,
    christmasVisibility: ChristmasVisibility,
    onSetChristmasVisibility: (ChristmasVisibility) -> Unit,
    worshipVisibility: WorshipVisibility,
    onSetWorshipVisibility: (WorshipVisibility) -> Unit,
    moodRatingEnabled: Boolean,
    moodRatingStatus: MoodRatingStatus,
    onSetMoodRatingEnabled: (Boolean) -> Unit,
    bluetoothAutoPlayEnabled: Boolean,
    onToggleBluetoothAutoPlay: () -> Unit,
    onAddCurrentBluetoothDevice: () -> Unit,
    onShowManageTrustedBluetoothDialog: () -> Unit,
    onShowBluetoothDiagnosticsDialog: () -> Unit,
    onChoosePlaylistSaveFolder: () -> Unit,
    onShareBrowseLog: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        VoiceAnnouncementsSection(
            trackVoiceIntroEnabled = trackVoiceIntroEnabled,
            trackVoiceOutroEnabled = trackVoiceOutroEnabled,
            onToggleTrackVoiceIntro = onToggleTrackVoiceIntro,
            onToggleTrackVoiceOutro = onToggleTrackVoiceOutro,
            onShowCloudAnnouncementSettingsDialog = onShowCloudAnnouncementSettingsDialog
        )

        Spacer(modifier = Modifier.height(16.dp))

        LibrarySection(
            christmasVisibility = christmasVisibility,
            onSetChristmasVisibility = onSetChristmasVisibility,
            worshipVisibility = worshipVisibility,
            onSetWorshipVisibility = onSetWorshipVisibility,
            moodRatingEnabled = moodRatingEnabled,
            moodRatingStatus = moodRatingStatus,
            onSetMoodRatingEnabled = onSetMoodRatingEnabled
        )

        Spacer(modifier = Modifier.height(16.dp))

        BluetoothSection(
            bluetoothAutoPlayEnabled = bluetoothAutoPlayEnabled,
            onToggleBluetoothAutoPlay = onToggleBluetoothAutoPlay,
            onAddCurrentBluetoothDevice = onAddCurrentBluetoothDevice,
            onShowManageTrustedBluetoothDialog = onShowManageTrustedBluetoothDialog,
            onShowBluetoothDiagnosticsDialog = onShowBluetoothDiagnosticsDialog
        )

        Spacer(modifier = Modifier.height(16.dp))

        StorageSection(
            onChoosePlaylistSaveFolder = onChoosePlaylistSaveFolder
        )

        Spacer(modifier = Modifier.height(16.dp))

        SettingsSection(title = "Troubleshooting") {
            SettingsClickRow(
                label = "Share Android Auto Log",
                onClick = onShareBrowseLog
            )
        }
    }
}
