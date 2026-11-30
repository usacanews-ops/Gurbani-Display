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

@Composable
fun LiveStageScreen(
    shabad: Shabad?,
    initialLineId: Long?,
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

    LaunchedEffect(currentIndex) {
        if (currentIndex in shabad.lines.indices) {
            listState.animateScrollToItem(currentIndex)
        }
    }

    LaunchedEffect(activePangti, isBlankScreen, fontScale) {
        castBridge.broadcastPangti(
            BroadcastPayload(
                isBlankScreen = isBlankScreen,
                gurmukhi = activePangti.gurmukhi,
                transliteration = activePangti.transliteration,
                translation = activePangti.englishTranslation,
                sourceInfo = "${activePangti.source} • Ang/Page ${activePangti.ang}",
                fontScale = fontScale
            )
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        // Live Projector Preview Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1628)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isBlankScreen) "SCREEN PAUSED (BLANK)" else "LIVE ON BIG SCREEN",
                        color = if (isBlankScreen) Color(0xFFFBBF24) else Color(0xFF4ADE80),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Page/Ang ${activePangti.ang}",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 15.sp
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = activePangti.gurmukhi,
                    color = Color(0xFFFFD166),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 34.sp
                )
                if (activePangti.englishTranslation.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = activePangti.englishTranslation,
                        color = Color.White,
                        fontSize = 15.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Primary 3-Button Shabad Navigation: Previous | Main Shabad | Next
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
                modifier = Modifier.weight(1f).height(62.dp),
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
                modifier = Modifier.weight(1.15f).height(62.dp),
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
                modifier = Modifier.weight(1f).height(62.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NavyDeep)
            ) {
                Text("Next", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next")
            }
        }

        Spacer(Modifier.height(8.dp))

        // Secondary TV Display Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { isBlankScreen = !isBlankScreen },
                modifier = Modifier.weight(1.3f).height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.VisibilityOff, contentDescription = "Blank Screen")
                Spacer(Modifier.width(6.dp))
                Text(if (isBlankScreen) "Resume TV" else "Blank TV", fontSize = 16.sp)
            }
            OutlinedButton(
                onClick = { fontScale = (fontScale - 0.1f).coerceAtLeast(0.7f) },
                modifier = Modifier.weight(0.7f).height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Smaller")
                Text("A-", fontSize = 16.sp)
            }
            OutlinedButton(
                onClick = { fontScale = (fontScale + 0.1f).coerceAtMost(1.8f) },
                modifier = Modifier.weight(0.7f).height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Larger")
                Text("A+", fontSize = 16.sp)
            }
        }

        Spacer(Modifier.height(10.dp))

        // Scrollable PDF / Shabad Pangti List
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
                                isSelected -> SaffronPrimary.copy(alpha = 0.16f)
                                isMain -> EmeraldLive.copy(alpha = 0.08f)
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
                            fontWeight = if (isSelected || isMain) FontWeight.Bold else FontWeight.Normal,
                            color = NavyDeep
                        )
                    }
                }
            }
        }
    }
}
