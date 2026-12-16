package com.livegurbanitv.gurbanidisplay

import android.Manifest
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import com.livegurbanitv.gurbanidisplay.platform.AndroidPlatformServices

class MainActivity : ComponentActivity() {

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                AndroidPlatformServices.onMicPermissionGranted()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        AndroidPlatformServices.attachActivity(
            activity = this,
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
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        AndroidPlatformServices.refreshServerIpAddress()
    }
}
