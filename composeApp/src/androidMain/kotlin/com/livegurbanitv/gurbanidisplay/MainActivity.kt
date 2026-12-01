package com.livegurbanitv.gurbanidisplay

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import com.livegurbanitv.gurbanidisplay.platform.AndroidPlatformServices
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class MainActivity : ComponentActivity() {

    private var onPdfProgress: ((Int, Int) -> Unit)? = null
    private var onPdfPage: ((String, Int, String) -> Unit)? = null
    private var onPdfComplete: ((String) -> Unit)? = null

    private val pdfPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) {
                AndroidPlatformServices.streamPdfFromUri(
                    context = this,
                    uri = uri,
                    onProgress = { cur, tot -> onPdfProgress?.invoke(cur, tot) },
                    onPageExtracted = { title, page, text -> onPdfPage?.invoke(title, page, text) },
                    onComplete = { title -> onPdfComplete?.invoke(title) }
                )
            } else {
                onPdfComplete?.invoke("No PDF selected")
            }
        }

    // Native Google Voice Search Dialog (exact same engine as YouTube Voice Search)
    private val voiceSearchLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty()
                AndroidPlatformServices.onNativeVoiceSearchResult(matches)
            } else {
                AndroidPlatformServices.onNativeVoiceSearchCancelled()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)

        AndroidPlatformServices.attachActivity(
            activity = this,
            launchPicker = { progressCb, pageCb, completeCb ->
                onPdfProgress = progressCb
                onPdfPage = pageCb
                onPdfComplete = completeCb
                pdfPickerLauncher.launch(arrayOf("application/pdf"))
            },
            launchVoiceDialog = { intent ->
                voiceSearchLauncher.launch(intent)
            }
        )

        setContent {
            App()
        }
    }

    override fun onResume() {
        super.onResume()
        AndroidPlatformServices.refreshServerIpAddress()
    }
}
