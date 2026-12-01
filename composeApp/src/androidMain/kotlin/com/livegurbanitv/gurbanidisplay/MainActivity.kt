package com.livegurbanitv.gurbanidisplay

import android.Manifest
import android.net.Uri
import android.os.Bundle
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

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                AndroidPlatformServices.onMicPermissionGranted()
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
            requestMic = {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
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
