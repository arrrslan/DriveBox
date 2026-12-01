package com.arslan.drivebox.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arslan.drivebox.AppContainer
import com.arslan.drivebox.data.local.UserPreferences
import com.arslan.drivebox.domain.model.PlayerEngineType
import com.arslan.drivebox.domain.model.QualityPreference
import com.arslan.drivebox.ui.components.formatFileSize
import com.arslan.drivebox.ui.theme.DriveBoxColors
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    container: AppContainer,
    onSignOut: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val prefs by container.preferencesStore.preferencesFlow.collectAsState(initial = UserPreferences())
    var tmdbInput by remember(prefs.tmdbKey) { mutableStateOf(prefs.tmdbKey) }
    var proxyInput by remember(prefs.transcoderProxyBaseUrl) { mutableStateOf(prefs.transcoderProxyBaseUrl) }
    var cacheUsedBytes by remember { mutableLongStateOf(container.cacheManager.getUsedBytes()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DriveBoxColors.Background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Settings",
                color = DriveBoxColors.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold
            )
            statusMessage?.let { msg ->
                Spacer(Modifier.height(6.dp))
                Text(text = msg, color = DriveBoxColors.Success, style = MaterialTheme.typography.bodySmall)
            }
        }

        // Google Account
        item {
            SettingsCard(title = "Google Account") {
                Text(
                    text = prefs.signedInEmail ?: "Not signed in",
                    color = DriveBoxColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Cloud Progress Sync", color = DriveBoxColors.TextPrimary, fontSize = 14.sp)
                    Switch(
                        checked = prefs.autoSyncAppData,
                        onCheckedChange = { scope.launch { container.preferencesStore.setAutoSyncAppData(it) } }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.mediaRepository.syncCloudProgress()
                                    .onSuccess { statusMessage = "Synced" }
                                    .onFailure { statusMessage = it.localizedMessage }
                            }
                        }
                    ) { Text("Sync Now") }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.authManager.signOut()
                                onSignOut()
                            }
                        }
                    ) {
                        Text("Sign Out", color = DriveBoxColors.Danger)
                    }
                }
            }
        }

        // TMDB Key (minimal: only key input + save)
        item {
            SettingsCard(title = "TMDB Key") {
                OutlinedTextField(
                    value = tmdbInput,
                    onValueChange = { tmdbInput = it },
                    label = { Text("TMDB Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        scope.launch {
                            container.preferencesStore.setTmdbKey(tmdbInput)
                            if (tmdbInput.isNotBlank()) {
                                statusMessage = "Updating metadata..."
                                container.mediaRepository.enrichLibraryWithTmdb()
                                    .onSuccess { count ->
                                        statusMessage = if (count > 0) "Saved • Updated $count titles" else "Saved"
                                    }
                                    .onFailure { statusMessage = "Saved" }
                            } else {
                                statusMessage = "Saved"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DriveBoxColors.Primary)
                ) { Text("Save") }
            }
        }

        // Video Player Engine & Hardware Decoding
        item {
            SettingsCard(title = "Player") {
                PlayerEngineType.entries.forEach { engine ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { scope.launch { container.preferencesStore.setPlayerEngine(engine) } }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = prefs.defaultPlayerEngine == engine,
                            onClick = { scope.launch { container.preferencesStore.setPlayerEngine(engine) } }
                        )
                        Text(
                            text = if (engine == PlayerEngineType.MEDIA3_FFMPEG) "Media3 + FFmpeg" else "libmpv",
                            color = DriveBoxColors.TextPrimary,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Hardware Decoding", color = DriveBoxColors.TextPrimary, fontSize = 14.sp)
                    Switch(
                        checked = prefs.preferHardwareDecoding,
                        onCheckedChange = { scope.launch { container.preferencesStore.setPreferHardwareDecoding(it) } }
                    )
                }
            }
        }

        // Default Streaming Quality
        item {
            SettingsCard(title = "Default Quality") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QualityPreference.entries.forEach { q ->
                        FilterChip(
                            selected = prefs.preferredQuality == q,
                            onClick = { scope.launch { container.preferencesStore.setPreferredQuality(q) } },
                            label = {
                                Text(
                                    text = if (q == QualityPreference.ORIGINAL) "Max" else q.label,
                                    fontSize = 11.sp
                                )
                            }
                        )
                    }
                }
            }
        }

        // Cache & Library
        item {
            SettingsCard(title = "Cache & Library") {
                Text(
                    text = "${formatFileSize(cacheUsedBytes)} / 512 MB",
                    color = DriveBoxColors.TextSecondary,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            container.cacheManager.clearCache()
                            cacheUsedBytes = container.cacheManager.getUsedBytes()
                            statusMessage = "Cache cleared"
                        }
                    ) { Text("Clear Cache") }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                statusMessage = "Scanning..."
                                container.mediaRepository.syncDriveLibrary(forceFullScan = true)
                                    .onSuccess { statusMessage = "Synced $it videos" }
                                    .onFailure { statusMessage = it.localizedMessage }
                            }
                        }
                    ) { Text("Rescan Drive") }
                }
            }
        }

        // Optional Transcoder URL
        item {
            SettingsCard(title = "Transcoder URL") {
                OutlinedTextField(
                    value = proxyInput,
                    onValueChange = { proxyInput = it },
                    label = { Text("https://...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            container.preferencesStore.setTranscoderProxyUrl(proxyInput)
                            statusMessage = "Saved"
                        }
                    }
                ) { Text("Save") }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(DriveBoxColors.Surface)
            .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Text(
            text = title,
            color = DriveBoxColors.Primary,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(10.dp))
        content()
    }
}
