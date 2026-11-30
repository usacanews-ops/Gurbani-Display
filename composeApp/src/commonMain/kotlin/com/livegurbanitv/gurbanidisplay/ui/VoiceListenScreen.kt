package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import com.livegurbanitv.gurbanidisplay.pdf.OfflinePdfAiEngine
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import com.livegurbanitv.gurbanidisplay.search.VoiceShabadMatcher

@Composable
fun VoiceListenScreen(
    searchEngine: GurbaniSearchEngine,
    pdfAiEngine: OfflinePdfAiEngine,
    castBridge: PlatformCastBridge,
    onShabadGuessed: (Pangti, autoProject: Boolean) -> Unit
) {
    val isListening by castBridge.isListening.collectAsState()
    val spokenText by castBridge.liveRecognizedSpeech.collectAsState()
    val statusMsg by castBridge.voiceStatusMessage.collectAsState()
    val isModelReady by castBridge.isOfflineVoiceModelReady.collectAsState()
    val downloadProgress by castBridge.voiceModelDownloadProgress.collectAsState()

    var autoProjectEnabled by remember { mutableStateOf(true) }
    var lastAutoProjectedId by remember { mutableStateOf<Long?>(null) }

    val guesses = remember(spokenText) {
        VoiceShabadMatcher.matchSpokenText(
            spokenText = spokenText,
            corpus = searchEngine.getAllPangtis(),
            pdfLines = pdfAiEngine.getAllIndexedLines()
        )
    }

    LaunchedEffect(guesses, autoProjectEnabled) {
        val top = guesses.firstOrNull()
        if (autoProjectEnabled && top != null && top.confidence >= 0.72f && top.pangti.id != lastAutoProjectedId) {
            lastAutoProjectedId = top.pangti.id
            onShabadGuessed(top.pangti, true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Listen & Guess Shabad (Live Kirtan)",
            style = MaterialTheme.typography.titleLarge,
            color = NavyDeep
        )

        // One-Time Offline Neural Voice Model Setup Banner (Zero Beeps, 100% Offline)
        if (!isModelReady) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3CD))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "One-Time Setup: Download Offline Kirtan Voice Engine (42 MB)",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = NavyDeep
                    )
                    Text(
                        text = "Eliminates system beeps and listens continuously offline during Kirtan.",
                        fontSize = 14.sp
                    )
                    if (downloadProgress > 0f && downloadProgress < 1f) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Button(
                        onClick = { castBridge.downloadOfflineVoiceModel() },
                        enabled = downloadProgress == 0f,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = "Download")
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (downloadProgress > 0f) "Downloading ${(downloadProgress * 100).toInt()}%..." else "Download Offline Voice Engine Now",
                            fontSize = 16.sp
                        )
                    }
                }
            }
        }

        Button(
            onClick = {
                if (isListening) castBridge.stopVoiceListening()
                else castBridge.startVoiceListening()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(76.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isListening) Color(0xFFDC2626) else EmeraldLive
            )
        ) {
            Icon(
                imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                contentDescription = "Microphone",
                modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (isListening) "STOP LISTENING" else "TAP TO LISTEN TO SHABAD",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = CardWhite)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Show on Big TV", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
                    Text("Automatically display top match when 72%+ sure", fontSize = 14.sp)
                }
                Switch(
                    checked = autoProjectEnabled,
                    onCheckedChange = { autoProjectEnabled = it }
                )
            }
        }

        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F2942))
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color(0xFF4ADE80))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = statusMsg,
                        color = Color(0xFF4ADE80),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (spokenText.isBlank()) "Heard Gurbani words will stream here..." else "\"$spokenText\"",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Text(
            text = if (guesses.isEmpty()) "Waiting for Shabad audio..." else "Top Guessed Shabads (Tap to Display):",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = NavyDeep
        )

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(guesses, key = { it.pangti.id }) { match ->
                val pct = (match.confidence * 100).toInt()
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onShabadGuessed(match.pangti, false) },
                    shape = RoundedCornerShape(16.dp),
                    border = if (pct >= 72) BorderStroke(2.dp, EmeraldLive) else null,
                    colors = CardDefaults.cardColors(containerColor = CardWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${match.pangti.source} • Page/Ang ${match.pangti.ang}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = SaffronPrimary
                            )
                            Text(
                                text = "$pct% Match",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (pct >= 72) EmeraldLive else NavyDeep
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = match.pangti.gurmukhi,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = NavyDeep,
                            lineHeight = 34.sp
                        )
                    }
                }
            }
        }
    }
}
