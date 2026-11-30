package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine

@Composable
fun SearchScreen(
    searchEngine: GurbaniSearchEngine,
    onPangtiSelected: (Pangti) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedSource by remember { mutableStateOf("ALL") }
    val results = remember(query, selectedSource) {
        searchEngine.searchByInitials(query, selectedSource)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "Gurbani Shabad Search (${searchEngine.corpusSize()} Verses)",
            style = MaterialTheme.typography.titleLarge,
            color = NavyDeep
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Type 1st letters in Gurmukhi (ਮਜਪਭ), English (ssj), words, or Ang number",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
            placeholder = { Text("Type initials, words, or Ang...", fontSize = 19.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.size(28.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear", modifier = Modifier.size(28.dp))
                    }
                }
            },
            shape = RoundedCornerShape(14.dp),
            singleLine = true
        )

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ALL" to "All Angs", "Guru Nanak" to "Guru Nanak", "Guru Amardas" to "Guru Amardas", "Guru Ramdas" to "Guru Ramdas").forEach { (code, label) ->
                FilterChip(
                    selected = selectedSource == code,
                    onClick = { selectedSource = code },
                    label = { Text(label, fontSize = 14.sp, modifier = Modifier.padding(vertical = 4.dp)) }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(results, key = { it.id }) { pangti ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPangtiSelected(pangti) },
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    colors = CardDefaults.cardColors(containerColor = CardWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        // 1. RED: Gurmukhi
                        Text(
                            text = pangti.gurmukhi,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 33.sp,
                            color = DarpanRedGurmukhi
                        )
                        // 2. BLACK: Transliteration
                        if (pangti.transliteration.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = pangti.transliteration,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = DarpanBlackPronunciation
                            )
                        }
                        // 3. BLUE: Translation
                        if (pangti.englishTranslation.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = pangti.englishTranslation,
                                fontSize = 15.sp,
                                color = DarpanBlueMeaning
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${pangti.source} • ${pangti.raag}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SaffronPrimary
                        )
                    }
                }
            }
        }
    }
}
