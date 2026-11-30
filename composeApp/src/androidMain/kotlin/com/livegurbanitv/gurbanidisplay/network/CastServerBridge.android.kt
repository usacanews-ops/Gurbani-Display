package com.livegurbanitv.gurbanidisplay.network

import com.livegurbanitv.gurbanidisplay.platform.AndroidPlatformServices

actual fun providePlatformCastBridge(): PlatformCastBridge = AndroidPlatformServices