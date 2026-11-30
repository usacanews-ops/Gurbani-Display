package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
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
                text = "Tap Listen or select any Shabad to project it live onto the TV / Projector.",
                style = MaterialTheme.typography.titleLarge,
                color = NavyDeep
            )
        }
        return
    }

    var currentIndex by remember(shabad.shabadId, initialLineId) {
        val idx = shabad.lines.indexOfFirst { it.id == initialLineId }
        mutableStateOf(if (idx >= 0) idx else 0)
    }
    var isBlankScreen by remember { mutableStateOf(false) }
    var fontScale by remember { mutableStateOf(1.0f) }

    val activePangti = shabad.lines.getOrNull(currentIndex) ?: shabad.lines.first()

    LaunchedEffect(activePangti, isBlankScreen, fontScale) {
        castBridge.broadcastPangti(
            BroadcastPayload(
                isBlankScreen = isBlankScreen,
                gurmukhi = activePangti.gurmukhi,
                transliteration = activePangti.transliteration,
                translation = activePangti.englishTranslation,
                sourceInfo = "${shabad.source} • Ang ${shabad.ang} • ${shabad.raag}",
                fontScale = fontScale
            )
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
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
                        text = "Ang ${shabad.ang}",
                        color = Color.White.copy(alpha = 0.8f),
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
                Spacer(Modifier.height(6.dp))
                Text(
                    text = activePangti.englishTranslation,
                    color = Color.White,
                    fontSize = 16.sp
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { if (currentIndex > 0) currentIndex-- },
                enabled = currentIndex > 0,
                modifier = Modifier.weight(1f).height(60.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous")
                Spacer(Modifier.width(6.dp))
                Text("Previous", fontSize = 18.sp)
            }

            Button(
                onClick = { if (currentIndex < shabad.lines.lastIndex) currentIndex++ },
                enabled = currentIndex < shabad.lines.lastIndex,
                modifier = Modifier.weight(1f).height(60.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Next Line", fontSize = 18.sp)
                Spacer(Modifier.width(6.dp))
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
                modifier = Modifier.weight(1.3f).height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.VisibilityOff, contentDescription = "Blank Screen")
                Spacer(Modifier.width(6.dp))
                Text(if (isBlankScreen) "Resume TV" else "Blank TV", fontSize = 16.sp)
            }
            OutlinedButton(
                onClick = { fontScale = (fontScale - 0.1f).coerceAtLeast(0.7f) },
                modifier = Modifier.weight(0.7f).height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Smaller")
                Text("A-", fontSize = 17.sp)
            }
            OutlinedButton(
                onClick = { fontScale = (fontScale + 0.1f).coerceAtMost(1.8f) },
                modifier = Modifier.weight(0.7f).height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Larger")
                Text("A+", fontSize = 17.sp)
            }
        }

        Spacer(Modifier.height(12.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(shabad.lines) { idx, line ->
                val isSelected = idx == currentIndex
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isSelected) SaffronPrimary.copy(alpha = 0.15f) else CardWhite,
                            RoundedCornerShape(12.dp)
                        )
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) SaffronPrimary else Color.LightGray,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            currentIndex = idx
                            isBlankScreen = false
                        }
                        .padding(14.dp)
                ) {
                    Text(
                        text = line.gurmukhi,
                        fontSize = 21.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = NavyDeep
                    )
                }
            }
        }
    }
}