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
        if (query.isBlank()) searchEngine.searchByInitials("s", selectedSource)
        else searchEngine.searchByInitials(query, selectedSource)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "Initial-Letter Shabad Search",
            style = MaterialTheme.typography.titleLarge,
            color = NavyDeep
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Type first letters in Gurmukhi (ਸਗਨ) or English (sgn)",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
        )
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
            placeholder = { Text("Type initial letters...", fontSize = 20.sp) },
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
            listOf("ALL" to "All Bani", "SGGS" to "Guru Granth Sahib", "Dasam" to "Dasam Granth").forEach { (code, label) ->
                FilterChip(
                    selected = selectedSource == code,
                    onClick = { selectedSource = code },
                    label = { Text(label, fontSize = 16.sp, modifier = Modifier.padding(vertical = 6.dp)) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(results, key = { it.id }) { pangti ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPangtiSelected(pangti) },
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    colors = CardDefaults.cardColors(containerColor = CardWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = pangti.gurmukhi,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 34.sp,
                            color = NavyDeep
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = pangti.transliteration,
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${pangti.source} • Ang ${pangti.ang} • ${pangti.raag}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SaffronPrimary
                        )
                    }
                }
            }
        }
    }
}