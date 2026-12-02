package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livegurbanitv.gurbanidisplay.model.SUPPORTED_MEANING_LANGUAGES
import com.livegurbanitv.gurbanidisplay.model.SyncManifest
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    searchEngine: GurbaniSearchEngine,
    selectedLanguages: List<String>,
    onLanguagesChanged: (List<String>) -> Unit,
    castBridge: PlatformCastBridge
) {
    val scope = rememberCoroutineScope()
    val isServerRunning by castBridge.isServerRunning.collectAsState()
    val serverUrl by castBridge.serverUrl.collectAsState()
    val connectedCount by castBridge.connectedScreensCount.collectAsState()

    var syncUrl by remember {
        mutableStateOf("https://raw.githubusercontent.com/opengranth/open-granth/main/site/data/verses.json")
    }
    var syncStatus by remember {
        mutableStateOf("Offline Database Ready (${searchEngine.corpusSize()} pangtis loaded)")
    }
    var isSyncing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("TV Display, QR Link & Sync", style = MaterialTheme.typography.titleLarge, color = NavyDeep)

        // Card 1: Scan QR Code to Open Big Screen Display
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardWhite)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "1. Scan QR Code on TV / Laptop / Tablet",
                    style = MaterialTheme.typography.titleMedium,
                    color = NavyDeep,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isServerRunning) {
                    QrCodeCardView(url = serverUrl, size = 195.dp)
                    Text(
                        text = serverUrl,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = SaffronPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Connected Screens: $connectedCount",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldLive
                    )
                } else {
                    Text(
                        text = "Start the Big Screen Server below to generate the QR code.",
                        fontSize = 16.sp
                    )
                }

                Button(
                    onClick = {
                        if (isServerRunning) castBridge.stopLocalDisplayServer()
                        else castBridge.startLocalDisplayServer(51430)
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (isServerRunning) "Stop Big Screen Server" else "Start Big Screen Server", fontSize = 18.sp)
                }

                OutlinedButton(
                    onClick = { castBridge.openWifiDirectOrCastSettings() },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Cast, contentDescription = "Wi-Fi Direct")
                    Spacer(Modifier.width(8.dp))
                    Text("Open Wi-Fi Direct / TV Cast Settings", fontSize = 17.sp)
                }
            }
        }

        // Card 2: Meaning Languages Selector (Max 3)
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardWhite)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("2. Meaning Languages on Screen (Max 3)", style = MaterialTheme.typography.titleMedium, color = NavyDeep)
                Text(
                    text = "Shows Gurmukhi line first, followed by your selected meaning languages (${selectedLanguages.size}/3 selected):",
                    fontSize = 15.sp
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SUPPORTED_MEANING_LANGUAGES.forEach { lang ->
                        val isSelected = lang.code in selectedLanguages
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                val updated = if (isSelected) {
                                    selectedLanguages - lang.code
                                } else if (selectedLanguages.size < 3) {
                                    selectedLanguages + lang.code
                                } else {
                                    selectedLanguages
                                }
                                onLanguagesChanged(updated)
                            },
                            label = {
                                Text(
                                    text = lang.label,
                                    fontSize = 15.sp,
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                        )
                    }
                }
            }
        }

        // Card 3: Offline Gurbani Database Sync
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardWhite)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("3. Offline Gurbani Database Sync", style = MaterialTheme.typography.titleMedium, color = NavyDeep)
                Text(
                    text = "App works 100% offline. Tap Sync to download and save verses.json permanently on this phone.",
                    fontSize = 16.sp
                )
                OutlinedTextField(
                    value = syncUrl,
                    onValueChange = { syncUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Sync Server Endpoint") },
                    singleLine = true
                )
                Button(
                    onClick = {
                        scope.launch {
                            isSyncing = true
                            syncStatus = "Downloading Gurbani database..."
                            try {
                                val loadedCount = withContext(Dispatchers.IO) {
                                    val client = HttpClient(CIO)
                                    val body = client.get(syncUrl.trim()).bodyAsText().trim()
                                    client.close()

                                    if (body.startsWith("[")) {
                                        val count = searchEngine.loadFromVersesJson(body)
                                        if (count > 0) {
                                            castBridge.savePersistedVersesJson(body)
                                        }
                                        count
                                    } else {
                                        val json = Json { ignoreUnknownKeys = true; isLenient = true }
                                        val manifest = json.decodeFromString<SyncManifest>(body)
                                        searchEngine.replaceCorpus(manifest.pangtis)
                                        manifest.pangtis.size
                                    }
                                }
                                syncStatus = if (loadedCount > 0) {
                                    "Synced & Saved! $loadedCount verses ready offline."
                                } else {
                                    "No verses found in JSON response."
                                }
                            } catch (e: Exception) {
                                syncStatus = "Sync failed: ${e.message ?: "Check internet connection"}"
                            } finally {
                                isSyncing = false
                            }
                        }
                    },
                    enabled = !isSyncing,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Sync, contentDescription = "Sync")
                    Spacer(Modifier.width(8.dp))
                    Text(if (isSyncing) "Syncing..." else "Sync Gurbani Data Now", fontSize = 18.sp)
                }
                Text(
                    text = syncStatus,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = EmeraldLive
                )
            }
        }
    }
}
