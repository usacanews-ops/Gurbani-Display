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
    var loadedDocName by remember { mutableStateOf("No PDF loaded yet") }
    var isIndexing by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var aiQuery by remember { mutableStateOf("") }
    val matches = remember(aiQuery, indexedCount) {
        pdfAiEngine.semanticSearch(aiQuery)
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "Offline AI PDF Shabad Finder",
            style = MaterialTheme.typography.titleLarge,
            color = NavyDeep
        )
        Text(
            text = "Import any Gutka, Amrit Keertan, or custom Pothi PDF to search shabads offline (by voice or text).",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(12.dp))

        Button(
            onClick = {
                isIndexing = true
                progressText = "Opening PDF..."
                castBridge.startStreamingPdfPicker(
                    onProgress = { cur, tot ->
                        progressText = "Indexing Page $cur of $tot..."
                        indexedCount = pdfAiEngine.getIndexedCount()
                    },
                    onPageExtracted = { title, pageNum, text ->
                        pdfAiEngine.addSinglePage(title, pageNum, text)
                    },
                    onComplete = { title ->
                        isIndexing = false
                        loadedDocName = title
                        indexedCount = pdfAiEngine.getIndexedCount()
                        progressText = "Ready! $indexedCount lines searchable by Voice & Text."
                    }
                )
            },
            enabled = !isIndexing,
            modifier = Modifier.fillMaxWidth().height(58.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.PictureAsPdf, contentDescription = "Import PDF")
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (isIndexing) progressText else "Select PDF File (Offline AI Index)",
                fontSize = 17.sp
            )
        }

        if (isIndexing) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = if (progressText.isNotBlank() && !isIndexing) "$loadedDocName • $progressText"
            else "Loaded: $loadedDocName ($indexedCount lines indexed)",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = SaffronPrimary
        )

        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = aiQuery,
            onValueChange = { aiQuery = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 20.sp),
            placeholder = { Text("Search meaning, words, or initials in PDF...", fontSize = 18.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "AI Search") },
            shape = RoundedCornerShape(14.dp),
            singleLine = true
        )

        Spacer(Modifier.height(12.dp))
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
                            color = NavyDeep
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${line.docTitle} • Page ${line.pageNumber} • AI Match ${(score * 100).toInt()}%",
                            fontSize = 14.sp,
                            color = SaffronPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
