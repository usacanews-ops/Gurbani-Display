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

    private var pendingPdfCallback: ((String, List<String>) -> Unit)? = null

    private val pdfPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) {
                val (title, pages) = AndroidPlatformServices.extractPdfFromUri(this, uri)
                pendingPdfCallback?.invoke(title, pages)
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
            launchPicker = { callback ->
                pendingPdfCallback = callback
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
}