package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.model.Shabad
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge

val DarpanRedGurmukhi = Color(0xFFC8102E)
val DarpanBlackPronunciation = Color(0xFF111827)
val DarpanBlueMeaning = Color(0xFF0B5394)

@Composable
fun LiveStageScreen(
    shabad: Shabad?,
    initialLineId: Long?,
    selectedMeaningLanguages: List<String>,
    castBridge: PlatformCastBridge
) {
    if (shabad == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "Tap Listen or select any Shabad from Search / PDF AI to project it live onto the TV / Projector.",
                style = MaterialTheme.typography.titleLarge,
                color = NavyDeep
            )
        }
        return
    }

    val mainShabadIndex = remember(shabad.shabadId, initialLineId) {
        val idx = shabad.lines.indexOfFirst { it.id == initialLineId }
        if (idx >= 0) idx else 0
    }

    var currentIndex by remember(shabad.shabadId, initialLineId) {
        mutableStateOf(mainShabadIndex)
    }
    var isBlankScreen by remember { mutableStateOf(false) }
    var fontScale by remember { mutableStateOf(1.0f) }
    val listState = rememberLazyListState()

    val activePangti = shabad.lines.getOrNull(currentIndex) ?: shabad.lines.first()

    val orderedMeaningTexts = remember(activePangti, selectedMeaningLanguages) {
        val list = selectedMeaningLanguages
            .take(3)
            .map { code -> activePangti.getMeaningFor(code) }
            .filter { it.isNotBlank() }
        if (list.isEmpty() && activePangti.englishTranslation.isNotBlank()) {
            listOf(activePangti.englishTranslation)
        } else {
            list
        }
    }

    LaunchedEffect(currentIndex) {
        if (currentIndex in shabad.lines.indices) {
            listState.animateScrollToItem(currentIndex)
        }
    }

    LaunchedEffect(activePangti, isBlankScreen, fontScale, orderedMeaningTexts) {
        castBridge.broadcastPangti(
            BroadcastPayload(
                isBlankScreen = isBlankScreen,
                gurmukhi = activePangti.gurmukhi,
                transliteration = activePangti.transliteration,
                translation = orderedMeaningTexts.joinToString("\n"),
                orderedMeanings = orderedMeaningTexts,
                sourceInfo = "${activePangti.source} • Ang/Page ${activePangti.ang}",
                fontScale = fontScale
            )
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        // Live Projector Preview Card in Darpan Colors (White Background: Red Gurmukhi, Black Pronunciation, Blue Meaning)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = androidx.compose.foundation.BorderStroke(2.dp, NavyDeep),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isBlankScreen) "SCREEN PAUSED (BLANK)" else "LIVE ON BIG SCREEN",
                        color = if (isBlankScreen) SaffronPrimary else EmeraldLive,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Ang/Page ${activePangti.ang}",
                        color = NavyDeep,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(8.dp))
                // 1. RED: Gurmukhi Line
                Text(
                    text = activePangti.gurmukhi,
                    color = DarpanRedGurmukhi,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 34.sp
                )
                // 2. BLACK: English Pronunciation
                if (activePangti.transliteration.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = activePangti.transliteration,
                        color = DarpanBlackPronunciation,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 24.sp
                    )
                }
                // 3. BLUE: Meaning(s)
                orderedMeaningTexts.forEach { meaning ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = meaning,
                        color = DarpanBlueMeaning,
                        fontSize = 16.sp,
                        lineHeight = 22.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Previous | Main Shabad | Next Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (currentIndex > 0) {
                        currentIndex--
                        isBlankScreen = false
                    }
                },
                enabled = currentIndex > 0,
                modifier = Modifier.weight(1f).height(60.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NavyDeep)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous")
                Spacer(Modifier.width(4.dp))
                Text("Previous", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = {
                    currentIndex = mainShabadIndex
                    isBlankScreen = false
                },
                modifier = Modifier.weight(1.15f).height(60.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (currentIndex == mainShabadIndex) EmeraldLive else SaffronPrimary
                )
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Main Shabad", modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("Main Shabad", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = {
                    if (currentIndex < shabad.lines.lastIndex) {
                        currentIndex++
                        isBlankScreen = false
                    }
                },
                enabled = currentIndex < shabad.lines.lastIndex,
                modifier = Modifier.weight(1f).height(60.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NavyDeep)
            ) {
                Text("Next", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next")
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { isBlankScreen = !isBlankScreen },
                modifier = Modifier.weight(1.3f).height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.VisibilityOff, contentDescription = "Blank Screen")
                Spacer(Modifier.width(6.dp))
                Text(if (isBlankScreen) "Resume TV" else "Blank TV", fontSize = 15.sp)
            }
            OutlinedButton(
                onClick = { fontScale = (fontScale - 0.1f).coerceAtLeast(0.7f) },
                modifier = Modifier.weight(0.7f).height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Smaller")
                Text("A-", fontSize = 15.sp)
            }
            OutlinedButton(
                onClick = { fontScale = (fontScale + 0.1f).coerceAtMost(1.8f) },
                modifier = Modifier.weight(0.7f).height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Larger")
                Text("A+", fontSize = 15.sp)
            }
        }

        Spacer(Modifier.height(8.dp))

        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(shabad.lines) { idx, line ->
                val isSelected = idx == currentIndex
                val isMain = idx == mainShabadIndex
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            when {
                                isSelected -> Color(0xFFFFF7ED)
                                isMain -> Color(0xFFF0FDF4)
                                else -> CardWhite
                            },
                            RoundedCornerShape(12.dp)
                        )
                        .border(
                            width = if (isSelected || isMain) 2.dp else 1.dp,
                            color = when {
                                isSelected -> SaffronPrimary
                                isMain -> EmeraldLive
                                else -> Color.LightGray
                            },
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            currentIndex = idx
                            isBlankScreen = false
                        }
                        .padding(14.dp)
                ) {
                    Column {
                        if (isMain) {
                            Text(
                                text = "★ MAIN SEARCHED SHABAD",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldLive
                            )
                            Spacer(Modifier.height(2.dp))
                        }
                        Text(
                            text = line.gurmukhi,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = DarpanRedGurmukhi
                        )
                        if (line.transliteration.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = line.transliteration,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = DarpanBlackPronunciation
                            )
                        }
                        if (line.englishTranslation.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = line.englishTranslation,
                                fontSize = 15.sp,
                                color = DarpanBlueMeaning
                            )
                        }
                    }
                }
            }
        }
    }
}
