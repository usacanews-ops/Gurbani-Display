package com.livegurbanitv.gurbanidisplay

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import com.livegurbanitv.gurbanidisplay.model.Shabad
import com.livegurbanitv.gurbanidisplay.network.providePlatformCastBridge
import com.livegurbanitv.gurbanidisplay.pdf.OfflinePdfAiEngine
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import com.livegurbanitv.gurbanidisplay.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val searchEngine = remember { GurbaniSearchEngine() }
    val pdfAiEngine = remember { OfflinePdfAiEngine() }
    val castBridge = remember { providePlatformCastBridge() }

    val isServerRunning by castBridge.isServerRunning.collectAsState()
    var activeTab by remember { mutableStateOf(0) }
    var activeShabad by remember { mutableStateOf<Shabad?>(null) }
    var selectedLineId by remember { mutableStateOf<Long?>(null) }
    var selectedMeaningLanguages by remember {
        mutableStateOf(castBridge.loadSelectedMeaningLanguages())
    }

    LaunchedEffect(Unit) {
        castBridge.startLocalDisplayServer(8080)
        withContext(Dispatchers.Default) {
            val savedPdf = castBridge.loadPersistedPdfCache()
            if (savedPdf.isNotBlank()) {
                pdfAiEngine.restoreFromStorage(savedPdf)
            } else {
                castBridge.extractEmbeddedDarpanPdf(
                    onEntryExtracted = { title, pageNum, gurmukhi, pron, mean ->
                        pdfAiEngine.addStructuredEntry(title, pageNum, gurmukhi, pron, mean)
                    },
                    onComplete = {
                        if (pdfAiEngine.getIndexedCount() > 0) {
                            castBridge.savePersistedPdfCache(pdfAiEngine.serializeToStorage())
                        }
                    }
                )
            }
        }
    }

    LiveGurbaniTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Live Gurbani TV Display", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (isServerRunning) "TV Link Ready" else "TV Link Off",
                                fontSize = 13.sp,
                                color = if (isServerRunning) EmeraldLive else MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    actions = {
                        FilledTonalButton(
                            onClick = { castBridge.openWifiDirectOrCastSettings() },
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Icon(Icons.Default.WifiTethering, contentDescription = "Wi-Fi Direct")
                            Spacer(Modifier.width(6.dp))
                            Text("Wi-Fi Direct", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar(tonalElevation = 8.dp) {
                    NavigationBarItem(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        icon = { Icon(Icons.Default.Mic, contentDescription = "Listen", modifier = Modifier.size(26.dp)) },
                        label = { Text("Listen", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    NavigationBarItem(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        icon = { Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.size(26.dp)) },
                        label = { Text("Search", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    NavigationBarItem(
                        selected = activeTab == 2,
                        onClick = { activeTab = 2 },
                        icon = { Icon(Icons.Default.Tv, contentDescription = "Live Stage", modifier = Modifier.size(26.dp)) },
                        label = { Text("Live TV", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    NavigationBarItem(
                        selected = activeTab == 3,
                        onClick = { activeTab = 3 },
                        icon = { Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF AI", modifier = Modifier.size(26.dp)) },
                        label = { Text("Darpan PDF", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    NavigationBarItem(
                        selected = activeTab == 4,
                        onClick = { activeTab = 4 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "Settings", modifier = Modifier.size(26.dp)) },
                        label = { Text("Sync & TV", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (activeTab) {
                    0 -> VoiceListenScreen(
                        searchEngine = searchEngine,
                        pdfAiEngine = pdfAiEngine,
                        castBridge = castBridge,
                        onShabadGuessed = { pangti, autoProject ->
                            if (pangti.id >= 800000L) {
                                val (pdfShabad, mainId) = pdfAiEngine.buildShabadAroundPdfLine(
                                    PdfIndexedLine(
                                        docTitle = pangti.source,
                                        pageNumber = pangti.ang,
                                        text = pangti.gurmukhi,
                                        pronunciation = pangti.transliteration,
                                        meaning = pangti.englishTranslation
                                    )
                                )
                                activeShabad = pdfShabad
                                selectedLineId = mainId
                            } else {
                                activeShabad = searchEngine.getShabadById(pangti.shabadId) ?: Shabad(
                                    shabadId = pangti.shabadId,
                                    ang = pangti.ang,
                                    source = pangti.source,
                                    raag = pangti.raag,
                                    lines = listOf(pangti)
                                )
                                selectedLineId = pangti.id
                            }

                            val orderedMeanings = selectedMeaningLanguages
                                .take(3)
                                .map { code -> pangti.getMeaningFor(code) }
                                .filter { it.isNotBlank() }

                            if (autoProject) {
                                castBridge.broadcastPangti(
                                    BroadcastPayload(
                                        gurmukhi = pangti.gurmukhi,
                                        transliteration = pangti.transliteration,
                                        translation = orderedMeanings.joinToString("\n"),
                                        orderedMeanings = orderedMeanings,
                                        sourceInfo = "${pangti.source} • Ang/Page ${pangti.ang}"
                                    )
                                )
                            } else {
                                activeTab = 2
                            }
                        }
                    )
                    1 -> SearchScreen(
                        searchEngine = searchEngine,
                        onPangtiSelected = { pangti ->
                            activeShabad = searchEngine.getShabadById(pangti.shabadId)
                            selectedLineId = pangti.id
                            activeTab = 2
                        }
                    )
                    2 -> LiveStageScreen(
                        shabad = activeShabad,
                        initialLineId = selectedLineId,
                        selectedMeaningLanguages = selectedMeaningLanguages,
                        castBridge = castBridge
                    )
                    3 -> PdfAiScreen(
                        pdfAiEngine = pdfAiEngine,
                        castBridge = castBridge,
                        onSelectPdfLine = { pdfLine ->
                            val (pdfShabad, mainLineId) = pdfAiEngine.buildShabadAroundPdfLine(pdfLine)
                            activeShabad = pdfShabad
                            selectedLineId = mainLineId
                            activeTab = 2
                        }
                    )
                    4 -> SettingsScreen(
                        searchEngine = searchEngine,
                        selectedLanguages = selectedMeaningLanguages,
                        onLanguagesChanged = { updated ->
                            selectedMeaningLanguages = updated
                            castBridge.saveSelectedMeaningLanguages(updated)
                        },
                        castBridge = castBridge
                    )
                }
            }
        }
    }
}
