package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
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
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import com.livegurbanitv.gurbanidisplay.search.VoiceMatchResult
import com.livegurbanitv.gurbanidisplay.search.VoiceShabadMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.time.TimeSource

private data class StreamPreset(val name: String, val url: String)

private val KIRTAN_STREAM_PRESETS = listOf(
    StreamPreset("Sri Harmandir Sahib (28 kbps)", "http://live.sgpc.net:4835/;"),
    StreamPreset("Sri Harmandir Sahib (HTTPS 8442)", "https://live.sgpc.net:8442/;nocache=1"),
    StreamPreset("Gurbani Kirtan 24x7 (Zeno)", "https://stream.zeno.fm/0r0xa792kwzuv")
)

@Composable
fun VoiceListenScreen(
    searchEngine: GurbaniSearchEngine,
    activeShabad: Shabad?,
    currentLineId: Long?,
    castBridge: PlatformCastBridge,
    onShabadGuessed: (Pangti, autoProject: Boolean) -> Unit
) {
    val isMicListening by castBridge.isListening.collectAsState()
    val isStreamPlaying by castBridge.isStreamPlaying.collectAsState()
    val spokenText by castBridge.liveRecognizedSpeech.collectAsState()
    val micStatusMsg by castBridge.voiceStatusMessage.collectAsState()
    val streamStatusMsg by castBridge.streamStatusMessage.collectAsState()
    val isStreamMuted by castBridge.isStreamAudioMuted.collectAsState()
    val kirtanState by castBridge.kirtanState.collectAsState()

    var inputMode by remember { mutableStateOf(0) } // 0 = Stage Mic, 1 = Internet Stream URL
    var streamUrl by remember {
        mutableStateOf(
            castBridge.loadLastStreamUrl().ifBlank { KIRTAN_STREAM_PRESETS.first().url }
        )
    }

    var autoProjectEnabled by remember { mutableStateOf(true) }
    var lastAutoProjectedId by remember { mutableStateOf<Long?>(null) }
    var isAnchorLocked by remember { mutableStateOf(false) }
    var mainAnchorLineId by remember { mutableStateOf<Long?>(null) }

    // Confirmation Queue & anti-flicker hold timer
    var queuedCandidateId by remember { mutableStateOf<Long?>(null) }
    var queuedHits by remember { mutableStateOf(0) }
    var lastProjectionMark by remember { mutableStateOf(TimeSource.Monotonic.markNow()) }

    var globalGuesses by remember { mutableStateOf<List<VoiceMatchResult>>(emptyList()) }

    val currentWordCount = remember(spokenText) {
        spokenText.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }

    // Silence detection in AndroidPlatformServices flips state back to GLOBAL_DISCOVERY_LONG
    LaunchedEffect(kirtanState) {
        if (kirtanState == KirtanTrackingState.GLOBAL_DISCOVERY_LONG) {
            isAnchorLocked = false
            mainAnchorLineId = null
            queuedCandidateId = null
            queuedHits = 0
        }
    }

    // 1. INSTANT ±12 PANGTI CHECK (< 0.05 ms) when Shabad is locked
    val localGuesses = remember(spokenText, isAnchorLocked, activeShabad, mainAnchorLineId, currentLineId) {
        if (isAnchorLocked && activeShabad != null) {
            VoiceShabadMatcher.matchLocalWindowFast(
                spokenText = spokenText,
                mainAnchorShabad = activeShabad,
                mainAnchorLineId = mainAnchorLineId ?: currentLineId,
                activeDisplayedLineId = currentLineId
            )
        } else {
            emptyList()
        }
    }

    // 2. FAST INDEXED GLOBAL LOCK (< 2 ms on background thread) on 5–6+ words when unlocked
    LaunchedEffect(spokenText, isAnchorLocked) {
        if (isAnchorLocked) return@LaunchedEffect
        if (spokenText.isBlank() || currentWordCount < 5) {
            globalGuesses = emptyList()
            return@LaunchedEffect
        }
        val found = withContext(Dispatchers.Default) {
            VoiceShabadMatcher.matchGlobalShabad(
                spokenText = spokenText,
                corpus = searchEngine.getAllPangtis(),
                minScore = 0.65f
            )
        }
        globalGuesses = found
    }

    val guesses = if (isAnchorLocked) localGuesses else globalGuesses

    // Confirmation Queue + 1.5s Anti-Flicker Hold + Distant Jump Guard
    LaunchedEffect(guesses, spokenText, autoProjectEnabled) {
        val top = guesses.firstOrNull() ?: return@LaunchedEffect
        if (!autoProjectEnabled || top.pangti.id == lastAutoProjectedId) return@LaunchedEffect

        // Keep current pangti on TV for at least 1.5s to prevent flickering
        if (isAnchorLocked && lastProjectionMark.elapsedNow().inWholeMilliseconds < 1500L) {
            return@LaunchedEffect
        }

        if (top.pangti.id == queuedCandidateId) {
            queuedHits++
        } else {
            queuedCandidateId = top.pangti.id
            queuedHits = 1
        }

        // Check if this is a distant jump (> 2 lines away) inside the locked Shabad
        val isDistantJump = if (isAnchorLocked && activeShabad != null) {
            val curIdx = activeShabad.lines.indexOfFirst { it.id == (mainAnchorLineId ?: currentLineId) }
            val topIdx = activeShabad.lines.indexOfFirst { it.id == top.pangti.id }
            curIdx != -1 && topIdx != -1 && abs(topIdx - curIdx) > 2
        } else {
            false
        }

        val confirmedToShow = when {
            !isAnchorLocked -> top.confidence >= 0.65f && top.matchedWords >= 3
            isDistantJump -> top.confidence >= 0.68f && top.matchedWords >= 2 && queuedHits >= 2
            else -> top.confidence >= 0.65f && top.matchedWords >= 2
        }

        if (confirmedToShow) {
            lastAutoProjectedId = top.pangti.id
            mainAnchorLineId = top.pangti.id
            lastProjectionMark = TimeSource.Monotonic.markNow()
            queuedCandidateId = null
            queuedHits = 0
            castBridge.notifyPangtiMatched()
            if (!isAnchorLocked || !top.isLocalWindowMatch) {
                isAnchorLocked = true
                castBridge.notifyMainShabadLocked(true)
            }
            onShabadGuessed(top.pangti, true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = inputMode == 0,
                onClick = {
                    if (isStreamPlaying) castBridge.stopStreamUrlPlayAndListen()
                    inputMode = 0
                },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = { Icon(Icons.Default.Mic, contentDescription = null) }
            ) {
                Text("Stage Mic", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            SegmentedButton(
                selected = inputMode == 1,
                onClick = {
                    if (isMicListening) castBridge.stopVoiceListening()
                    inputMode = 1
                },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = { Icon(Icons.Default.Radio, contentDescription = null) }
            ) {
                Text("Audio Stream URL", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (inputMode == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (isMicListening) castBridge.stopVoiceListening()
                        else castBridge.startVoiceListening()
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .height(68.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isMicListening) Color(0xFFDC2626) else EmeraldLive
                    )
                ) {
                    Icon(
                        imageVector = if (isMicListening) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = "Mic",
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (isMicListening) "STOP MIC" else "LISTEN TO STAGE MIC",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (isAnchorLocked) {
                    OutlinedButton(
                        onClick = {
                            isAnchorLocked = false
                            mainAnchorLineId = null
                            lastAutoProjectedId = null
                            queuedCandidateId = null
                            queuedHits = 0
                            castBridge.forceNewShabadSearch()
                        },
                        modifier = Modifier
                            .weight(0.85f)
                            .height(68.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.RestartAlt, contentDescription = "New Shabad")
                            Text("New Shabad", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(KIRTAN_STREAM_PRESETS) { preset ->
                    val selected = streamUrl.trim() == preset.url
                    FilterChip(
                        selected = selected,
                        onClick = {
                            streamUrl = preset.url
                            castBridge.saveLastStreamUrl(preset.url)
                        },
                        label = { Text(preset.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    )
                }
            }

            OutlinedTextField(
                value = streamUrl,
                onValueChange = {
                    streamUrl = it
                    castBridge.saveLastStreamUrl(it)
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Live Kirtan Audio Stream URL (MP3 / AAC / M3U8)") },
                placeholder = { Text("http://live.sgpc.net:4835/;") },
                trailingIcon = {
                    if (streamUrl.isNotEmpty()) {
                        IconButton(onClick = { streamUrl = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear URL")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (isStreamPlaying) {
                            castBridge.stopStreamUrlPlayAndListen()
                        } else if (streamUrl.isNotBlank()) {
                            castBridge.saveLastStreamUrl(streamUrl.trim())
                            castBridge.startStreamUrlPlayAndListen(streamUrl.trim())
                        }
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .height(64.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isStreamPlaying) Color(0xFFDC2626) else EmeraldLive
                    )
                ) {
                    Icon(
                        imageVector = if (isStreamPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = "Stream",
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isStreamPlaying) "STOP STREAM" else "PLAY & LISTEN URL",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = { castBridge.toggleStreamAudioMute() },
                    modifier = Modifier
                        .weight(0.75f)
                        .height(64.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = if (isStreamMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Speaker"
                        )
                        Text(if (isStreamMuted) "Muted" else "Speaker On", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (isAnchorLocked) {
                    OutlinedButton(
                        onClick = {
                            isAnchorLocked = false
                            mainAnchorLineId = null
                            lastAutoProjectedId = null
                            queuedCandidateId = null
                            queuedHits = 0
                            castBridge.forceNewShabadSearch()
                        },
                        modifier = Modifier
                            .weight(0.75f)
                            .height(64.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.RestartAlt, contentDescription = "Reset")
                            Text("New Shabad", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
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
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Show Gurbani on Screen & TV", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
                    Text(
                        text = "5–6 words lock • ±12 lines (2–3 words, ≥65%) • Silence resets Shabad",
                        fontSize = 12.sp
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
                        text = if (inputMode == 1) streamStatusMsg else micStatusMsg,
                        color = Color(0xFF4ADE80),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (spokenText.isBlank()) "Waiting for Kirtan vocals..." else "\"$spokenText\"",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Text(
            text = if (guesses.isEmpty())
                if (isAnchorLocked) "Locked Shabad • Listening for 2–3 opening words in ±12 lines..."
                else if (currentWordCount < 5) "Listening (${5 - currentWordCount} more words needed to lock Shabad)..."
                else "Searching Gurbani (≥65% match)..."
            else
                if (queuedCandidateId != null) "Queued / Probable Matches (confirming before display):"
                else "Confirmed Gurbani Matches:",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = NavyDeep
        )

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(guesses, key = { it.pangti.id }) { match ->
                val pct = (match.confidence * 100).toInt()
                val isQueued = match.pangti.id == queuedCandidateId && match.pangti.id != lastAutoProjectedId
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            isAnchorLocked = true
                            mainAnchorLineId = match.pangti.id
                            lastAutoProjectedId = match.pangti.id
                            lastProjectionMark = TimeSource.Monotonic.markNow()
                            queuedCandidateId = null
                            queuedHits = 0
                            castBridge.notifyPangtiMatched()
                            castBridge.notifyMainShabadLocked(true)
                            onShabadGuessed(match.pangti, false)
                        },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(2.dp, if (isQueued) SaffronPrimary else EmeraldLive),
                    colors = CardDefaults.cardColors(containerColor = CardWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = when {
                                    isQueued -> "QUEUED • ${match.matchedWords}w • Ang ${match.pangti.ang}"
                                    match.isLocalWindowMatch -> "SAME SHABAD (±12) • ${match.matchedWords}w • Ang ${match.pangti.ang}"
                                    else -> "${match.pangti.source} • Ang ${match.pangti.ang}"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isQueued) SaffronPrimary else EmeraldLive
                            )
                            Text(
                                text = "$pct%",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isQueued) SaffronPrimary else EmeraldLive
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
