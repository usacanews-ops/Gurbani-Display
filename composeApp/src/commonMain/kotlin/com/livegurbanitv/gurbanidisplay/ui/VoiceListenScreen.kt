package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RestartAlt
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
import com.livegurbanitv.gurbanidisplay.model.Shabad
import com.livegurbanitv.gurbanidisplay.network.KirtanTrackingState
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import com.livegurbanitv.gurbanidisplay.pdf.OfflinePdfAiEngine
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import com.livegurbanitv.gurbanidisplay.search.VoiceShabadMatcher

@Composable
fun VoiceListenScreen(
    searchEngine: GurbaniSearchEngine,
    pdfAiEngine: OfflinePdfAiEngine,
    activeShabad: Shabad?,
    currentLineId: Long?,
    castBridge: PlatformCastBridge,
    onShabadGuessed: (Pangti, autoProject: Boolean) -> Unit
) {
    val isListening by castBridge.isListening.collectAsState()
    val spokenText by castBridge.liveRecognizedSpeech.collectAsState()
    val statusMsg by castBridge.voiceStatusMessage.collectAsState()
    val kirtanState by castBridge.kirtanState.collectAsState()

    var autoProjectEnabled by remember { mutableStateOf(true) }
    var lastAutoProjectedId by remember { mutableStateOf<Long?>(null) }
    var isAnchorLocked by remember { mutableStateOf(false) }
    var mainAnchorLineId by remember { mutableStateOf<Long?>(null) }

    val currentWordCount = remember(spokenText) {
        spokenText.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }

    LaunchedEffect(kirtanState) {
        if (kirtanState == KirtanTrackingState.GLOBAL_DISCOVERY_LONG) {
            isAnchorLocked = false
            mainAnchorLineId = null
        }
    }

    val effectiveShabad = if (isAnchorLocked) activeShabad else null
    val effectiveAnchorId = if (isAnchorLocked) (mainAnchorLineId ?: currentLineId) else null

    val guesses = remember(spokenText, effectiveShabad, effectiveAnchorId, currentLineId) {
        VoiceShabadMatcher.matchSpokenText(
            spokenText = spokenText,
            corpus = searchEngine.getAllPangtis(),
            pdfLines = pdfAiEngine.getAllIndexedLines(),
            mainAnchorShabad = effectiveShabad,
            mainAnchorLineId = effectiveAnchorId,
            activeDisplayedLineId = currentLineId
        )
    }

    // Strict >= 65% threshold for both New Shabad (6–8 -> 15 words) and Same Shabad Next Pangti (initial 2–3 words)
    LaunchedEffect(guesses, autoProjectEnabled) {
        val top = guesses.firstOrNull()
        if (autoProjectEnabled && top != null && top.confidence >= 0.65f && top.pangti.id != lastAutoProjectedId) {
            lastAutoProjectedId = top.pangti.id
            if (!isAnchorLocked) {
                isAnchorLocked = true
                mainAnchorLineId = top.pangti.id
                castBridge.notifyMainShabadLocked(true)
            }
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
            text = if (isAnchorLocked)
                "Shabad Locked • Initial 2–3 Words (≥65%)"
            else
                "New Shabad Search ($currentWordCount Words • ≥65%)",
            style = MaterialTheme.typography.titleLarge,
            color = NavyDeep
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (isListening) castBridge.stopVoiceListening()
                    else castBridge.startVoiceListening()
                },
                modifier = Modifier
                    .weight(1.4f)
                    .height(74.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isListening) Color(0xFFDC2626) else EmeraldLive
                )
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = "Voice Search",
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (isListening) "STOP" else "LISTEN TO KIRTAN",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (isAnchorLocked) {
                OutlinedButton(
                    onClick = {
                        isAnchorLocked = false
                        mainAnchorLineId = null
                        lastAutoProjectedId = null
                        castBridge.forceNewShabadSearch()
                    },
                    modifier = Modifier
                        .weight(0.85f)
                        .height(74.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.RestartAlt, contentDescription = "New Shabad")
                        Text("New Shabad", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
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
                    Text(
                        text = if (isAnchorLocked)
                            "Matching initial 2–3 words (≥65%) within ±12 pangtis"
                        else
                            "Matching 6–8 words (expands to 15 if needed) at ≥65%",
                        fontSize = 14.sp
                    )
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
                    text = if (spokenText.isBlank()) "Waiting for Raagi vocals..." else "\"$spokenText\"",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Text(
            text = if (guesses.isEmpty())
                if (isAnchorLocked) "Listening for initial 2–3 words of next pangti (≥65% match)..."
                else if (currentWordCount < 6) "Listening (${6 - currentWordCount} more words needed for 6–8 word check)..."
                else "Expanding search up to 15 words for ≥65% match..."
            else
                "Matched Pangtis (≥65%):",
            fontSize = 16.sp,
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
                        .clickable {
                            isAnchorLocked = true
                            mainAnchorLineId = match.pangti.id
                            castBridge.notifyMainShabadLocked(true)
                            onShabadGuessed(match.pangti, false)
                        },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(2.dp, EmeraldLive),
                    colors = CardDefaults.cardColors(containerColor = CardWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (match.isLocalWindowMatch)
                                    "SAME SHABAD (±12) • Ang ${match.pangti.ang}"
                                else
                                    "${match.pangti.source} • Ang ${match.pangti.ang}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (match.isLocalWindowMatch) EmeraldLive else SaffronPrimary
                            )
                            Text(
                                text = "$pct% Match",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldLive
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = match.pangti.gurmukhi,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = DarpanRedGurmukhi,
                            lineHeight = 34.sp
                        )
                        if (match.pangti.transliteration.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = match.pangti.transliteration,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = DarpanBlackPronunciation
                            )
                        }
                        if (match.pangti.englishTranslation.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = match.pangti.englishTranslation,
                                fontSize = 14.sp,
                                color = DarpanBlueMeaning
                            )
                        }
                    }
                }
            }
        }
    }
}
