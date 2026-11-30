package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import com.livegurbanitv.gurbanidisplay.pdf.OfflinePdfAiEngine

@Composable
fun PdfAiScreen(
    pdfAiEngine: OfflinePdfAiEngine,
    castBridge: PlatformCastBridge,
    onSelectPdfLine: (PdfIndexedLine) -> Unit
) {
    var indexedCount by remember { mutableStateOf(pdfAiEngine.getIndexedCount()) }
    var loadedDocName by remember { mutableStateOf(pdfAiEngine.getLoadedDocTitle()) }
    var isIndexing by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var aiQuery by remember { mutableStateOf("") }
    val matches = remember(aiQuery, indexedCount) {
        pdfAiEngine.semanticSearch(aiQuery)
    }

    LaunchedEffect(Unit) {
        indexedCount = pdfAiEngine.getIndexedCount()
        loadedDocName = pdfAiEngine.getLoadedDocTitle()
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "Sri Guru Granth Sahib Ji Darpan & PDF AI",
            style = MaterialTheme.typography.titleLarge,
            color = NavyDeep
        )
        Text(
            text = "Search by 1st letter of each word (e.g. ਮਜਪਭ), Gurmukhi, or English pronunciation.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))

        Button(
            onClick = {
                isIndexing = true
                progressText = "Opening PDF..."
                var clearedForNewFile = false
                castBridge.startStreamingPdfPicker(
                    onProgress = { cur, tot ->
                        progressText = "Indexing Page $cur of $tot..."
                        indexedCount = pdfAiEngine.getIndexedCount()
                    },
                    onPageExtracted = { title, pageNum, text ->
                        if (!clearedForNewFile) {
                            pdfAiEngine.clearIndex()
                            clearedForNewFile = true
                        }
                        pdfAiEngine.addSinglePage(title, pageNum, text)
                    },
                    onComplete = { _ ->
                        isIndexing = false
                        if (pdfAiEngine.getIndexedCount() > 0) {
                            loadedDocName = pdfAiEngine.getLoadedDocTitle()
                            indexedCount = pdfAiEngine.getIndexedCount()
                            progressText = "Saved! $indexedCount lines ready."
                            castBridge.savePersistedPdfCache(pdfAiEngine.serializeToStorage())
                        } else {
                            progressText = "No text extracted."
                        }
                    }
                )
            },
            enabled = !isIndexing,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.PictureAsPdf, contentDescription = "Import PDF")
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (isIndexing) progressText else "Load Custom PDF (Optional)",
                fontSize = 16.sp
            )
        }

        if (isIndexing) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Active Database: $loadedDocName ($indexedCount lines)",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = SaffronPrimary
        )

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = aiQuery,
            onValueChange = { aiQuery = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 62.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 20.sp),
            placeholder = { Text("Type 1st letters (ਮਜਪਭ) or words...", fontSize = 18.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
            shape = RoundedCornerShape(14.dp),
            singleLine = true
        )

        Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(matches) { (line, score) ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectPdfLine(line) },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = CardWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = line.text,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = DarpanRedGurmukhi
                        )
                        if (line.pronunciation.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = line.pronunciation,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = DarpanBlackPronunciation
                            )
                        }
                        if (line.meaning.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = line.meaning,
                                fontSize = 15.sp,
                                color = DarpanBlueMeaning
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${line.docTitle} • Ang/Page ${line.pageNumber} • Match ${(score * 100).toInt()}%",
                            fontSize = 13.sp,
                            color = SaffronPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
