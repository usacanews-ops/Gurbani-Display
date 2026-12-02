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

    var autoProjectEnabled by remember { mutableStateOf(true) }
    var lastAutoProjectedId by remember { mutableStateOf<Long?>(null) }

    val guesses = remember(spokenText, activeShabad, currentLineId) {
        VoiceShabadMatcher.matchSpokenText(
            spokenText = spokenText,
            corpus = searchEngine.getAllPangtis(),
            pdfLines = pdfAiEngine.getAllIndexedLines(),
            activeShabad = activeShabad,
            currentLineId = currentLineId
        )
    }

    // Fast 2-3 word auto-advance onto Big TV (64%+ threshold with active Shabad boost)
    LaunchedEffect(guesses, autoProjectEnabled) {
        val top = guesses.firstOrNull()
        if (autoProjectEnabled && top != null && top.confidence >= 0.64f && top.pangti.id != lastAutoProjectedId) {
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
            text = "Voice Shabad Search (2–3 Word Fast Predict)",
            style = MaterialTheme.typography.titleLarge,
            color = NavyDeep
        )

        Button(
            onClick = {
                if (isListening) castBridge.stopVoiceListening()
                else castBridge.startVoiceListening()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isListening) Color(0xFFDC2626) else EmeraldLive
            )
        ) {
            Icon(
                imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                contentDescription = "Voice Search",
                modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (isListening) "STOP LISTENING" else "TAP TO SPEAK / SING SHABAD",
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
                    Text("Auto-Show Next Line on Big TV", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
                    Text("Predicts next pangti from 2–3 spoken words", fontSize = 14.sp)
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
                    text = if (spokenText.isBlank()) "Speak or sing 2–3 words of any pangti..." else "\"$spokenText\"",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Text(
            text = if (guesses.isEmpty()) "Predicted Shabads will appear below:" else "Predicted Pangtis (Tap to Display):",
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
                    border = if (pct >= 64) BorderStroke(2.dp, EmeraldLive) else null,
                    colors = CardDefaults.cardColors(containerColor = CardWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (match.isNextLinePrediction)
                                    "NEXT IN SHABAD • Ang ${match.pangti.ang}"
                                else
                                    "${match.pangti.source} • Ang ${match.pangti.ang}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (match.isNextLinePrediction) EmeraldLive else SaffronPrimary
                            )
                            Text(
                                text = "$pct% Match",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (pct >= 64) EmeraldLive else NavyDeep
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
