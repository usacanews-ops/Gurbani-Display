@echo off
setlocal
title Generating Live Gurbani TV Display Project...

echo Creating project directories...
mkdir ".github\workflows" 2>nul
mkdir "gradle\wrapper" 2>nul
mkdir "composeApp\src\commonMain\kotlin\com\livegurbanitv\gurbanidisplay\model" 2>nul
mkdir "composeApp\src\commonMain\kotlin\com\livegurbanitv\gurbanidisplay\search" 2>nul
mkdir "composeApp\src\commonMain\kotlin\com\livegurbanitv\gurbanidisplay\pdf" 2>nul
mkdir "composeApp\src\commonMain\kotlin\com\livegurbanitv\gurbanidisplay\network" 2>nul
mkdir "composeApp\src\commonMain\kotlin\com\livegurbanitv\gurbanidisplay\ui" 2>nul
mkdir "composeApp\src\androidMain\kotlin\com\livegurbanitv\gurbanidisplay\platform" 2>nul
mkdir "composeApp\src\androidMain\kotlin\com\livegurbanitv\gurbanidisplay\network" 2>nul
mkdir "composeApp\src\iosMain\kotlin\com\livegurbanitv\gurbanidisplay\platform" 2>nul
mkdir "composeApp\src\iosMain\kotlin\com\livegurbanitv\gurbanidisplay\network" 2>nul

echo Writing all Kotlin, Gradle, and GitHub Actions files in UTF-8...
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$utf8NoBom = New-Object System.Text.UTF8Encoding $false; " ^
  "$scriptContent = Get-Content -Raw -LiteralPath '%~f0' -Encoding UTF8; " ^
  "$marker = '###__PS_PAYLOAD_START__###'; " ^
  "$idx = $scriptContent.IndexOf($marker); " ^
  "$psCode = $scriptContent.Substring($idx + $marker.Length); " ^
  "Invoke-Expression $psCode"

echo Downloading Gradle 8.9 Wrapper files for GitHub Actions...
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; " ^
  "Invoke-WebRequest -Uri 'https://raw.githubusercontent.com/gradle/gradle/v8.9.0/gradlew' -OutFile 'gradlew'; " ^
  "Invoke-WebRequest -Uri 'https://raw.githubusercontent.com/gradle/gradle/v8.9.0/gradlew.bat' -OutFile 'gradlew.bat'; " ^
  "Invoke-WebRequest -Uri 'https://raw.githubusercontent.com/gradle/gradle/v8.9.0/gradle/wrapper/gradle-wrapper.jar' -OutFile 'gradle\wrapper\gradle-wrapper.jar'"

echo.
echo ============================================================================
echo SUCCESS! Live Gurbani TV Display project generated cleanly.
echo Next Steps:
echo   1. Push this folder to your GitHub repository.
echo   2. Open GitHub -^> Actions -^> Build Live Gurbani TV Display -^> Run workflow.
echo ============================================================================
pause
exit /b 0

###__PS_PAYLOAD_START__###
function Write-Utf8File($Path, $Content) {
    $dir = Split-Path -Parent $Path
    if ($dir -and !(Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    [System.IO.File]::WriteAllText((Join-Path (Get-Location) $Path), $Content.TrimStart("`r", "`n"), $utf8NoBom)
    Write-Host "  [OK] $Path"
}

# 1. GitHub Actions Manual Workflow
Write-Utf8File ".github/workflows/build-manual.yml" @'
name: Build Live Gurbani TV Display

on:
  workflow_dispatch:
    inputs:
      release_version:
        description: 'Version tag (e.g., v1.0.0)'
        required: true
        default: 'v1.0.0'
      build_type:
        description: 'Build target'
        type: choice
        options:
          - debug-apk
          - release-apk-and-aab
        default: 'debug-apk'

jobs:
  build-android:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          java-version: '17'
          distribution: 'temurin'

      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Make gradlew executable
        run: chmod +x gradlew

      - name: Build Debug APK
        if: github.event.inputs.build_type == 'debug-apk'
        run: ./gradlew :composeApp:assembleDebug

      - name: Build Release APK and AAB
        if: github.event.inputs.build_type == 'release-apk-and-aab'
        run: ./gradlew :composeApp:assembleRelease :composeApp:bundleRelease

      - name: Upload Build Artifacts
        uses: actions/upload-artifact@v4
        with:
          name: LiveGurbaniTV-${{ github.event.inputs.release_version }}
          path: |
            composeApp/build/outputs/apk/**/*.apk
            composeApp/build/outputs/bundle/**/*.aab

      - name: Create GitHub Release
        uses: softprops/action-gh-release@v2
        with:
          tag_name: ${{ github.event.inputs.release_version }}
          name: Live Gurbani TV Display ${{ github.event.inputs.release_version }}
          files: |
            composeApp/build/outputs/apk/**/*.apk
            composeApp/build/outputs/bundle/**/*.aab
        env:
          GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
'@

# 2. Gradle Wrapper & Root Config
Write-Utf8File "gradle/wrapper/gradle-wrapper.properties" @'
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.9-bin.zip
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
'@

Write-Utf8File "gradle/libs.versions.toml" @'
[versions]
agp = "8.5.2"
kotlin = "2.0.21"
compose-multiplatform = "1.7.0"
androidx-activityCompose = "1.9.3"
ktor = "3.0.1"
kotlinx-serialization = "1.7.3"
kotlinx-coroutines = "1.9.0"
pdfbox-android = "2.0.27.0"

[libraries]
androidx-activity-compose = { module = "androidx.activity:activity-compose", version.ref = "androidx-activityCompose" }
ktor-server-core = { module = "io.ktor:ktor-server-core", version.ref = "ktor" }
ktor-server-cio = { module = "io.ktor:ktor-server-cio", version.ref = "ktor" }
ktor-server-websockets = { module = "io.ktor:ktor-server-websockets", version.ref = "ktor" }
ktor-client-core = { module = "io.ktor:ktor-client-core", version.ref = "ktor" }
ktor-client-cio = { module = "io.ktor:ktor-client-cio", version.ref = "ktor" }
kotlinx-serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "kotlinx-serialization" }
kotlinx-coroutines-core = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-core", version.ref = "kotlinx-coroutines" }
pdfbox-android = { module = "com.tom-roush:pdfbox-android", version.ref = "pdfbox-android" }

[plugins]
androidApplication = { id = "com.android.application", version.ref = "agp" }
kotlinMultiplatform = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "compose-multiplatform" }
composeCompiler = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlinSerialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
'@

Write-Utf8File "settings.gradle.kts" @'
rootProject.name = "LiveGurbaniTVDisplay"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":composeApp")
'@

Write-Utf8File "build.gradle.kts" @'
plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinSerialization) apply false
}
'@

Write-Utf8File "gradle.properties" @'
org.gradle.jvmargs=-Xmx4096m -Dfile.encoding=UTF-8
kotlin.code.style=official
android.useAndroidX=true
kotlin.mpp.enableCInteropCommonization=true
'@

Write-Utf8File "composeApp/build.gradle.kts" @'
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    androidTarget {
        compilations.all {
            kotlinOptions {
                jvmTarget = "17"
            }
        }
    }

    listOf(
        iosX64(),
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.materialIconsExtended)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.cio)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
            implementation(libs.pdfbox.android)
        }
    }
}

android {
    namespace = "com.livegurbanitv.gurbanidisplay"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.livegurbanitv.gurbanidisplay"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "/META-INF/io.netty.versions.properties"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
'@

# 3. Models
Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/model/Models.kt" @'
package com.livegurbanitv.gurbanidisplay.model

import kotlinx.serialization.Serializable

@Serializable
data class Pangti(
    val id: Long,
    val shabadId: Int,
    val ang: Int,
    val source: String,
    val raag: String,
    val gurmukhi: String,
    val transliteration: String,
    val englishTranslation: String,
    val punjabiTranslation: String,
    val gurmukhiInitials: String,
    val romanInitials: String
)

@Serializable
data class Shabad(
    val shabadId: Int,
    val ang: Int,
    val source: String,
    val raag: String,
    val lines: List<Pangti>
)

@Serializable
data class BroadcastPayload(
    val isBlankScreen: Boolean = false,
    val gurmukhi: String = "",
    val transliteration: String = "",
    val translation: String = "",
    val sourceInfo: String = "",
    val fontScale: Float = 1.0f,
    val themeMode: String = "DARK_STAGE"
)

@Serializable
data class PdfIndexedLine(
    val docTitle: String,
    val pageNumber: Int,
    val text: String,
    val normalizedTokens: List<String>
)

@Serializable
data class SyncManifest(
    val version: String,
    val lastUpdated: String,
    val totalShabads: Int,
    val pangtis: List<Pangti>
)
'@

# 4. Initial-Letter Search Engine
Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/search/GurbaniSearchEngine.kt" @'
package com.livegurbanitv.gurbanidisplay.search

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.Shabad

class GurbaniSearchEngine(initialPangtis: List<Pangti> = defaultSampleCorpus()) {

    private var corpus: List<Pangti> = initialPangtis

    fun replaceCorpus(newPangtis: List<Pangti>) {
        if (newPangtis.isNotEmpty()) {
            corpus = newPangtis
        }
    }

    fun corpusSize(): Int = corpus.size

    fun getAllPangtis(): List<Pangti> = corpus

    fun searchByInitials(query: String, sourceFilter: String = "ALL"): List<Pangti> {
        val clean = query.trim().replace(" ", "")
        if (clean.isEmpty()) return emptyList()

        val isGurmukhi = clean.any { it in '\u0A00'..'\u0A7F' }
        val normalizedQuery = if (isGurmukhi) normalizeGurmukhi(clean) else clean.lowercase()

        return corpus.asSequence()
            .filter { sourceFilter == "ALL" || it.source.equals(sourceFilter, ignoreCase = true) }
            .filter { pangti ->
                if (isGurmukhi) {
                    normalizeGurmukhi(pangti.gurmukhiInitials).startsWith(normalizedQuery)
                } else {
                    pangti.romanInitials.lowercase().startsWith(normalizedQuery)
                }
            }
            .take(60)
            .toList()
    }

    fun getShabadById(shabadId: Int): Shabad? {
        val lines = corpus.filter { it.shabadId == shabadId }.sortedBy { it.id }
        if (lines.isEmpty()) return null
        val first = lines.first()
        return Shabad(
            shabadId = shabadId,
            ang = first.ang,
            source = first.source,
            raag = first.raag,
            lines = lines
        )
    }

    companion object {
        fun normalizeGurmukhi(input: String): String {
            val stripChars = setOf(
                '\u0A01', '\u0A02', '\u0A3C', '\u0A3E', '\u0A3F', '\u0A40',
                '\u0A41', '\u0A42', '\u0A47', '\u0A48', '\u0A4B', '\u0A4C',
                '\u0A4D', '\u0A70', '\u0A71'
            )
            return input.filterNot { it in stripChars }
        }

        fun extractGurmukhiInitials(line: String): String {
            return line.split(" ", "॥", "।")
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.all { ch -> ch.isDigit() || ch in '\u0A66'..'\u0A6F' } }
                .mapNotNull { word -> word.firstOrNull { it in '\u0A05'..'\u0A39' || it in '\u0A59'..'\u0A5E' } }
                .joinToString("")
        }

        fun extractRomanInitials(transliteration: String): String {
            return transliteration.split(" ", "-", "||")
                .map { it.trim().filter { c -> c.isLetter() } }
                .filter { it.isNotEmpty() }
                .map { it.first().lowercaseChar() }
                .joinToString("")
        }

        fun defaultSampleCorpus(): List<Pangti> {
            val raw = listOf(
                Triple(1, 1, "ੴ ਸਤਿ ਨਾਮੁ ਕਰਤਾ ਪੁਰਖੁ ਨਿਰਭਉ ਨਿਰਵੈਰੁ ਅਕਾਲ ਮੂਰਤਿ ਅਜੂਨੀ ਸੈਭੰ ਗੁਰ ਪ੍ਰਸਾਦਿ ॥") to
                    Triple("ik-oankaar sat naam kartaa purakh nirbha-o nirvair akaal moorat ajoonee saibhan gur parsaad.",
                        "One Universal Creator God. The Name Is Truth. Creative Being Personified.",
                        "ਇੱਕ ਅਕਾਲ ਪੁਰਖ ਹੈ, ਜਿਸ ਦਾ ਨਾਮ ਸਦਾ-ਥਿਰ ਰਹਿਣ ਵਾਲਾ ਹੈ।"),
                Triple(2, 13, "ਸੋ ਦਰੁ ਕੇਹਾ ਸੋ ਘਰੁ ਕੇਹਾ ਜਿਤੁ ਬਹਿ ਸਰਬ ਸਮਾਲੇ ॥") to
                    Triple("so dar kehaa so ghar kehaa jit bahi sarab samaale.",
                        "What is that gate, and what is that mansion, where You sit and take care of all?",
                        "ਉਹ ਦਰਵਾਜ਼ਾ ਕਿਹੋ ਜਿਹਾ ਹੈ ਅਤੇ ਉਹ ਘਰ ਕਿਹੋ ਜਿਹਾ ਹੈ, ਜਿੱਥੇ ਬੈਠ ਕੇ ਤੂੰ ਸਭ ਦੀ ਸੰਭਾਲ ਕਰਦਾ ਹੈਂ?"),
                Triple(3, 611, "ਸਤਿਗੁਰ ਕੀ ਬਾਣੀ ਸਤਿ ਸਤਿ ਕਰਿ ਜਾਣਹੁ ਗੁਰਸਿਖਹੁ ਹਰਿ ਕਰਤਾ ਆਪਿ ਮੁਹਹੁ ਕਢਾਏ ॥") to
                    Triple("satgur kee banee sat sat kar jaanhu gursikhahu har kartaa aap muhahu kadhaa-ay.",
                        "O GurSikhs, know that the Bani, the Word of the True Guru, is true, absolutely true.",
                        "ਹੇ ਗੁਰਸਿੱਖੋ! ਸਤਿਗੁਰੂ ਦੀ ਬਾਣੀ ਨੂੰ ਸਦਾ ਸੱਚ ਕਰਕੇ ਜਾਣੋ, ਪਰਮਾਤਮਾ ਆਪ ਗੁਰੂ ਦੇ ਮੂੰਹੋਂ ਉਚਾਰਦਾ ਹੈ।"),
                Triple(4, 722, "ਤਿਲੰਗ ਮਹਲਾ ੧ ॥ ਯਕ ਅਰਜ ਗੁਫਤਮ ਪੇਸਿ ਤੋ ਦਰ ਗੋਸ ਕੁਨ ਕਰਤਾਰ ॥") to
                    Triple("tilang mehlaa 1. yak araj guftam pes to dar gos kun kartaar.",
                        "Tilang, First Mehl: I offer this one prayer to You; please listen to it, O Creator Lord.",
                        "ਹੇ ਕਰਤਾਰ! ਮੈਂ ਤੇਰੇ ਅੱਗੇ ਇੱਕ ਬੇਨਤੀ ਕਰਦਾ ਹਾਂ, ਤੂੰ ਧਿਆਨ ਨਾਲ ਸੁਣ।"),
                Triple(5, 1426, "ਸਲੋਕ ਮਹਲਾ ੯ ॥ ਗੁਨ ਗੋਬਿੰਦ ਗਾਇਓ ਨਹੀ ਜਨਮੁ ਅਕਾਰਥ ਕੀਨੁ ॥") to
                    Triple("salok mehlaa 9. gun gobind gaa-i-o nahee janam akaarath keen.",
                        "Shalok, Ninth Mehl: If you do not sing the Praises of the Lord, your life is rendered useless.",
                        "ਜਿਸ ਮਨੁੱਖ ਨੇ ਪਰਮਾਤਮਾ ਦੇ ਗੁਣ ਨਹੀਂ ਗਾਏ, ਉਸ ਨੇ ਆਪਣਾ ਮਨੁੱਖਾ ਜਨਮ ਵਿਅਰਥ ਗਵਾ ਲਿਆ ਹੈ।")
            )

            return raw.mapIndexed { idx, (meta, text) ->
                val (shabadId, ang, gurmukhi) = meta
                val (translit, eng, punj) = text
                Pangti(
                    id = (idx + 1).toLong(),
                    shabadId = shabadId,
                    ang = ang,
                    source = "SGGS",
                    raag = if (ang == 1) "Japji Sahib" else if (ang == 611) "Sorath" else "Gurbani",
                    gurmukhi = gurmukhi,
                    transliteration = translit,
                    englishTranslation = eng,
                    punjabiTranslation = punj,
                    gurmukhiInitials = extractGurmukhiInitials(gurmukhi),
                    romanInitials = extractRomanInitials(translit)
                )
            }
        }
    }
}
'@

# 5. Kirtan Voice Shabad Matcher
Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/search/VoiceShabadMatcher.kt" @'
package com.livegurbanitv.gurbanidisplay.search

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import kotlin.math.max
import kotlin.math.min

data class VoiceMatchResult(
    val pangti: Pangti,
    val confidence: Float,
    val matchedFromPdf: Boolean = false
)

object VoiceShabadMatcher {

    fun matchSpokenText(
        spokenText: String,
        corpus: List<Pangti>,
        pdfLines: List<PdfIndexedLine> = emptyList(),
        topK: Int = 5
    ): List<VoiceMatchResult> {
        val spokenSkeleton = toPhoneticSkeleton(spokenText)
        if (spokenSkeleton.length < 3) return emptyList()

        val results = mutableListOf<VoiceMatchResult>()

        for (pangti in corpus) {
            val targetGurmukhi = toPhoneticSkeleton(pangti.gurmukhi)
            val targetRoman = toPhoneticSkeleton(pangti.transliteration)
            val score = max(
                slidingSimilarity(spokenSkeleton, targetGurmukhi),
                slidingSimilarity(spokenSkeleton, targetRoman)
            )
            if (score >= 0.42f) {
                results.add(VoiceMatchResult(pangti = pangti, confidence = score, matchedFromPdf = false))
            }
        }

        pdfLines.forEachIndexed { idx, pdfLine ->
            val targetSkeleton = toPhoneticSkeleton(pdfLine.text)
            val score = slidingSimilarity(spokenSkeleton, targetSkeleton)
            if (score >= 0.45f) {
                val syntheticPangti = Pangti(
                    id = 800000L + idx,
                    shabadId = 800000 + idx,
                    ang = pdfLine.pageNumber,
                    source = pdfLine.docTitle,
                    raag = "PDF Voice Match",
                    gurmukhi = pdfLine.text,
                    transliteration = "",
                    englishTranslation = "Matched from ${pdfLine.docTitle} (Page ${pdfLine.pageNumber})",
                    punjabiTranslation = "",
                    gurmukhiInitials = "",
                    romanInitials = ""
                )
                results.add(VoiceMatchResult(pangti = syntheticPangti, confidence = score, matchedFromPdf = true))
            }
        }

        return results.sortedByDescending { it.confidence }.take(topK)
    }

    fun toPhoneticSkeleton(input: String): String {
        val sb = StringBuilder()
        var prevChar = '\u0000'

        for (rawCh in input.lowercase()) {
            val mapped = when (rawCh) {
                'ਸ', 'ਸ਼' -> 's'
                'ਹ' -> 'h'
                'ਕ', 'ਖ', 'ਖ਼' -> 'k'
                'ਗ', 'ਘ', 'ਗ਼' -> 'g'
                'ਚ', 'ਛ' -> 'c'
                'ਜ', 'ਝ', 'ਜ਼' -> 'j'
                'ਟ', 'ਠ', 'ਤ', 'ਥ' -> 't'
                'ਡ', 'ਢ', 'ਦ', 'ਧ' -> 'd'
                'ਣ', 'ਨ', 'ਞ', 'ਙ' -> 'n'
                'ਪ', 'ਫ', 'ਫ਼' -> 'p'
                'ਬ', 'ਭ', 'ਵ' -> 'b'
                'ਮ' -> 'm'
                'ਯ' -> 'y'
                'ਰ', 'ੜ' -> 'r'
                'ਲ', 'ਲ਼' -> 'l'
                'v', 'w' -> 'b'
                'q' -> 'k'
                'z' -> 'j'
                in 'b'..'z' -> if (rawCh in listOf('e', 'i', 'o', 'u')) '\u0000' else rawCh
                else -> '\u0000'
            }
            if (mapped != '\u0000' && mapped != prevChar) {
                sb.append(mapped)
                prevChar = mapped
            }
        }
        return sb.toString()
    }

    private fun slidingSimilarity(query: String, target: String): Float {
        if (query.isEmpty() || target.isEmpty()) return 0f
        if (target.contains(query)) return 0.96f

        val qLen = query.length
        if (target.length <= qLen + 3) {
            return normalizedLevenshtein(query, target)
        }

        var best = 0f
        val step = max(1, qLen / 4)
        var i = 0
        while (i <= target.length - qLen) {
            val window = target.substring(i, min(target.length, i + qLen + 2))
            val sim = normalizedLevenshtein(query, window)
            if (sim > best) best = sim
            i += step
        }
        return best
    }

    private fun normalizedLevenshtein(a: String, b: String): Float {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1f
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return 1f - (dp[b.length].toFloat() / maxLen.toFloat())
    }
}
'@

# 6. Offline PDF AI Engine
Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/pdf/OfflinePdfAiEngine.kt" @'
package com.livegurbanitv.gurbanidisplay.pdf

import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import kotlin.math.ln
import kotlin.math.sqrt

class OfflinePdfAiEngine {

    private val indexedLines = mutableListOf<PdfIndexedLine>()
    private val idfWeights = mutableMapOf<String, Double>()

    fun clearIndex() {
        indexedLines.clear()
        idfWeights.clear()
    }

    fun getIndexedCount(): Int = indexedLines.size

    fun getAllIndexedLines(): List<PdfIndexedLine> = indexedLines.toList()

    fun indexDocumentPages(docTitle: String, pagesText: List<String>) {
        pagesText.forEachIndexed { pageIdx, rawPage ->
            val lines = rawPage.lines()
                .map { it.trim() }
                .filter { it.length >= 6 }

            for (line in lines) {
                val tokens = buildSemanticNGrams(line)
                if (tokens.isNotEmpty()) {
                    indexedLines.add(
                        PdfIndexedLine(
                            docTitle = docTitle,
                            pageNumber = pageIdx + 1,
                            text = line,
                            normalizedTokens = tokens
                        )
                    )
                }
            }
        }
        rebuildIdf()
    }

    fun semanticSearch(query: String, topK: Int = 20): List<Pair<PdfIndexedLine, Float>> {
        if (query.isBlank() || indexedLines.isEmpty()) return emptyList()
        val queryTokens = buildSemanticNGrams(query)
        val queryVec = toTfIdfVector(queryTokens)
        if (queryVec.isEmpty()) return emptyList()

        return indexedLines.mapNotNull { line ->
            val docVec = toTfIdfVector(line.normalizedTokens)
            val score = cosineSimilarity(queryVec, docVec)
            if (score > 0.08f) line to score else null
        }
            .sortedByDescending { it.second }
            .take(topK)
    }

    private fun buildSemanticNGrams(text: String): List<String> {
        val cleaned = GurbaniSearchEngine.normalizeGurmukhi(text.lowercase())
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .trim()
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val grams = mutableListOf<String>()

        words.forEach { w ->
            grams.add("W:$w")
            if (w.length >= 3) {
                for (i in 0..w.length - 3) {
                    grams.add("G:${w.substring(i, i + 3)}")
                }
            }
        }
        val initials = words.mapNotNull { it.firstOrNull() }.joinToString("")
        if (initials.length >= 2) {
            grams.add("INIT:$initials")
        }
        return grams
    }

    private fun rebuildIdf() {
        idfWeights.clear()
        val totalDocs = indexedLines.size.toDouble().coerceAtLeast(1.0)
        val docFreq = mutableMapOf<String, Int>()
        indexedLines.forEach { line ->
            line.normalizedTokens.toSet().forEach { token ->
                docFreq[token] = (docFreq[token] ?: 0) + 1
            }
        }
        docFreq.forEach { (token, freq) ->
            idfWeights[token] = ln((totalDocs + 1.0) / (freq + 1.0)) + 1.0
        }
    }

    private fun toTfIdfVector(tokens: List<String>): Map<String, Double> {
        val tf = mutableMapOf<String, Int>()
        tokens.forEach { tf[it] = (tf[it] ?: 0) + 1 }
        return tf.mapValues { (token, count) ->
            (1.0 + ln(count.toDouble())) * (idfWeights[token] ?: 1.0)
        }
    }

    private fun cosineSimilarity(v1: Map<String, Double>, v2: Map<String, Double>): Float {
        var dot = 0.0
        var norm1 = 0.0
        var norm2 = 0.0
        v1.forEach { (k, w1) ->
            norm1 += w1 * w1
            v2[k]?.let { w2 -> dot += w1 * w2 }
        }
        v2.values.forEach { w2 -> norm2 += w2 * w2 }
        val denom = sqrt(norm1) * sqrt(norm2)
        return if (denom == 0.0) 0f else (dot / denom).toFloat()
    }
}
'@

# 7. Cast & Voice Bridge
Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/network/CastServerBridge.kt" @'
package com.livegurbanitv.gurbanidisplay.network

import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import kotlinx.coroutines.flow.StateFlow

interface PlatformCastBridge {
    val isServerRunning: StateFlow<Boolean>
    val serverUrl: StateFlow<String>
    val connectedScreensCount: StateFlow<Int>

    val isListening: StateFlow<Boolean>
    val liveRecognizedSpeech: StateFlow<String>
    val voiceStatusMessage: StateFlow<String>

    fun startLocalDisplayServer(port: Int = 8080)
    fun stopLocalDisplayServer()
    fun broadcastPangti(payload: BroadcastPayload)
    fun openWifiDirectOrCastSettings()
    fun pickAndExtractPdfPages(onExtracted: (title: String, pages: List<String>) -> Unit)

    fun startVoiceListening()
    fun stopVoiceListening()
}

expect fun providePlatformCastBridge(): PlatformCastBridge
'@

# 8. UI Screens
Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/ui/Theme.kt" @'
package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val SaffronPrimary = Color(0xFFD96B00)
val NavyDeep = Color(0xFF0F2942)
val CreamSurface = Color(0xFFFFFBF4)
val CardWhite = Color(0xFFFFFFFF)
val EmeraldLive = Color(0xFF15803D)

private val AppColorScheme = lightColorScheme(
    primary = SaffronPrimary,
    onPrimary = Color.White,
    secondary = NavyDeep,
    onSecondary = Color.White,
    background = CreamSurface,
    surface = CardWhite,
    onSurface = Color(0xFF111827)
)

val SeniorFriendlyTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp),
    titleMedium = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    bodyLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Normal, lineHeight = 30.sp),
    bodyMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Normal, lineHeight = 24.sp),
    labelLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)
)

@Composable
fun LiveGurbaniTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColorScheme,
        typography = SeniorFriendlyTypography,
        content = content
    )
}
'@

Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/ui/VoiceListenScreen.kt" @'
package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import com.livegurbanitv.gurbanidisplay.pdf.OfflinePdfAiEngine
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import com.livegurbanitv.gurbanidisplay.search.VoiceShabadMatcher

@Composable
fun VoiceListenScreen(
    searchEngine: GurbaniSearchEngine,
    pdfAiEngine: OfflinePdfAiEngine,
    castBridge: PlatformCastBridge,
    onShabadGuessed: (Pangti, autoProject: Boolean) -> Unit
) {
    val isListening by castBridge.isListening.collectAsState()
    val spokenText by castBridge.liveRecognizedSpeech.collectAsState()
    val statusMsg by castBridge.voiceStatusMessage.collectAsState()
    var autoProjectEnabled by remember { mutableStateOf(true) }
    var lastAutoProjectedId by remember { mutableStateOf<Long?>(null) }

    val guesses = remember(spokenText) {
        VoiceShabadMatcher.matchSpokenText(
            spokenText = spokenText,
            corpus = searchEngine.getAllPangtis(),
            pdfLines = pdfAiEngine.getAllIndexedLines()
        )
    }

    LaunchedEffect(guesses, autoProjectEnabled) {
        val top = guesses.firstOrNull()
        if (autoProjectEnabled && top != null && top.confidence >= 0.78f && top.pangti.id != lastAutoProjectedId) {
            lastAutoProjectedId = top.pangti.id
            onShabadGuessed(top.pangti, true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Listen & Guess Shabad (Live Kirtan)",
            style = MaterialTheme.typography.titleLarge,
            color = NavyDeep
        )

        Button(
            onClick = {
                if (isListening) castBridge.stopVoiceListening()
                else castBridge.startVoiceListening()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isListening) Color(0xFFDC2626) else EmeraldLive
            )
        ) {
            Icon(
                imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                contentDescription = "Microphone",
                modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (isListening) "STOP LISTENING" else "TAP TO LISTEN TO SHABAD",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = CardWhite)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Show on Big TV", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
                    Text("Automatically display top match when 78%+ sure", fontSize = 14.sp)
                }
                Switch(
                    checked = autoProjectEnabled,
                    onCheckedChange = { autoProjectEnabled = it }
                )
            }
        }

        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F2942))
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color(0xFF4ADE80))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = statusMsg,
                        color = Color(0xFF4ADE80),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (spokenText.isBlank()) "Heard words will appear here..." else "\"$spokenText\"",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Text(
            text = if (guesses.isEmpty()) "Listening for Shabad lines..." else "Top Guessed Shabads (Tap to Display):",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = NavyDeep
        )

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(guesses, key = { it.pangti.id }) { match ->
                val pct = (match.confidence * 100).toInt()
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onShabadGuessed(match.pangti, false) },
                    shape = RoundedCornerShape(16.dp),
                    border = if (pct >= 75) BorderStroke(2.dp, EmeraldLive) else null,
                    colors = CardDefaults.cardColors(containerColor = CardWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${match.pangti.source} • Ang ${match.pangti.ang}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = SaffronPrimary
                            )
                            Text(
                                text = "$pct% Match",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (pct >= 75) EmeraldLive else NavyDeep
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = match.pangti.gurmukhi,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = NavyDeep,
                            lineHeight = 32.sp
                        )
                        if (match.pangti.englishTranslation.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = match.pangti.englishTranslation,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }
        }
    }
}
'@

Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/ui/SearchScreen.kt" @'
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
'@

Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/ui/LiveStageScreen.kt" @'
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
'@

Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/ui/PdfAiScreen.kt" @'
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
                castBridge.pickAndExtractPdfPages { title, pages ->
                    pdfAiEngine.indexDocumentPages(title, pages)
                    loadedDocName = title
                    indexedCount = pdfAiEngine.getIndexedCount()
                }
            },
            modifier = Modifier.fillMaxWidth().height(58.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.PictureAsPdf, contentDescription = "Import PDF")
            Spacer(Modifier.width(10.dp))
            Text("Select PDF File (Offline AI Index)", fontSize = 18.sp)
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Loaded: $loadedDocName ($indexedCount lines indexed)",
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
'@

Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/ui/SettingsScreen.kt" @'
package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livegurbanitv.gurbanidisplay.model.SyncManifest
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

@Composable
fun SettingsScreen(
    searchEngine: GurbaniSearchEngine,
    castBridge: PlatformCastBridge
) {
    val scope = rememberCoroutineScope()
    val isServerRunning by castBridge.isServerRunning.collectAsState()
    val serverUrl by castBridge.serverUrl.collectAsState()
    val connectedCount by castBridge.connectedScreensCount.collectAsState()

    var syncUrl by remember { mutableStateOf("https://www.searchgurbani.com/api/gurbani_sync.json") }
    var syncStatus by remember { mutableStateOf("Offline Database Ready (${searchEngine.corpusSize()} pangtis loaded)") }
    var isSyncing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("TV Connection & Database Sync", style = MaterialTheme.typography.titleLarge, color = NavyDeep)

        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardWhite)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. Large Screen / Projector Link", style = MaterialTheme.typography.titleMedium, color = NavyDeep)
                Text(
                    text = if (isServerRunning)
                        "Active! Open this address on the Projector PC or Smart TV browser:\n$serverUrl\nConnected Screens: $connectedCount"
                    else
                        "Start the local wireless screen server to project Gurbani without internet.",
                    fontSize = 17.sp
                )
                Button(
                    onClick = {
                        if (isServerRunning) castBridge.stopLocalDisplayServer()
                        else castBridge.startLocalDisplayServer(8080)
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (isServerRunning) "Stop Big Screen Server" else "Start Big Screen Server", fontSize = 18.sp)
                }

                OutlinedButton(
                    onClick = { castBridge.openWifiDirectOrCastSettings() },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Cast, contentDescription = "Wi-Fi Direct")
                    Spacer(Modifier.width(8.dp))
                    Text("Open Wi-Fi Direct / TV Cast Settings", fontSize = 17.sp)
                }
            }
        }

        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardWhite)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("2. Offline Gurbani Database Sync", style = MaterialTheme.typography.titleMedium, color = NavyDeep)
                Text(
                    text = "App works 100% offline. Tap Sync only when you want to download new Bani updates.",
                    fontSize = 16.sp
                )
                OutlinedTextField(
                    value = syncUrl,
                    onValueChange = { syncUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Sync Server Endpoint") },
                    singleLine = true
                )
                Button(
                    onClick = {
                        scope.launch {
                            isSyncing = true
                            syncStatus = "Checking for updates..."
                            try {
                                val client = HttpClient(CIO)
                                val body = client.get(syncUrl).bodyAsText()
                                val json = Json { ignoreUnknownKeys = true }
                                val manifest = json.decodeFromString<SyncManifest>(body)
                                searchEngine.replaceCorpus(manifest.pangtis)
                                syncStatus = "Synced v${manifest.version} (${manifest.pangtis.size} pangtis)"
                                client.close()
                            } catch (e: Exception) {
                                syncStatus = "Offline mode active (Sync skipped: ${e.message ?: "No network"})"
                            } finally {
                                isSyncing = false
                            }
                        }
                    },
                    enabled = !isSyncing,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Sync, contentDescription = "Sync")
                    Spacer(Modifier.width(8.dp))
                    Text(if (isSyncing) "Syncing..." else "Sync Gurbani Data Now", fontSize = 18.sp)
                }
                Text(
                    text = syncStatus,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = EmeraldLive
                )
            }
        }
    }
}
'@

# 9. Main App Entry (Voice Listen as Tab 0)
Write-Utf8File "composeApp/src/commonMain/kotlin/com/livegurbanitv/gurbanidisplay/App.kt" @'
package com.livegurbanitv.gurbanidisplay

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.Shabad
import com.livegurbanitv.gurbanidisplay.network.providePlatformCastBridge
import com.livegurbanitv.gurbanidisplay.pdf.OfflinePdfAiEngine
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import com.livegurbanitv.gurbanidisplay.ui.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val searchEngine = remember { GurbaniSearchEngine() }
    val pdfAiEngine = remember { OfflinePdfAiEngine() }
    val castBridge = remember { providePlatformCastBridge() }

    val isServerRunning by castBridge.isServerRunning.collectAsState()
    var activeTab by remember { mutableStateOf(0) }
    var activeShabad by remember { mutableStateOf<Shabad?>(null) }
    var selectedLineId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(Unit) {
        castBridge.startLocalDisplayServer(8080)
    }

    LiveGurbaniTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Live Gurbani TV Display", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (isServerRunning) "TV Link Ready" else "TV Link Off",
                                fontSize = 13.sp,
                                color = if (isServerRunning) EmeraldLive else MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    actions = {
                        FilledTonalButton(
                            onClick = { castBridge.openWifiDirectOrCastSettings() },
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Icon(Icons.Default.WifiTethering, contentDescription = "Wi-Fi Direct")
                            Spacer(Modifier.width(6.dp))
                            Text("Wi-Fi Direct", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar(tonalElevation = 8.dp) {
                    NavigationBarItem(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        icon = { Icon(Icons.Default.Mic, contentDescription = "Listen", modifier = Modifier.size(26.dp)) },
                        label = { Text("Listen", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    NavigationBarItem(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        icon = { Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.size(26.dp)) },
                        label = { Text("Search", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    NavigationBarItem(
                        selected = activeTab == 2,
                        onClick = { activeTab = 2 },
                        icon = { Icon(Icons.Default.Tv, contentDescription = "Live Stage", modifier = Modifier.size(26.dp)) },
                        label = { Text("Live TV", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    NavigationBarItem(
                        selected = activeTab == 3,
                        onClick = { activeTab = 3 },
                        icon = { Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF AI", modifier = Modifier.size(26.dp)) },
                        label = { Text("PDF AI", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    NavigationBarItem(
                        selected = activeTab == 4,
                        onClick = { activeTab = 4 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "Settings", modifier = Modifier.size(26.dp)) },
                        label = { Text("Sync & TV", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (activeTab) {
                    0 -> VoiceListenScreen(
                        searchEngine = searchEngine,
                        pdfAiEngine = pdfAiEngine,
                        castBridge = castBridge,
                        onShabadGuessed = { pangti, autoProject ->
                            val shabad = searchEngine.getShabadById(pangti.shabadId) ?: Shabad(
                                shabadId = pangti.shabadId,
                                ang = pangti.ang,
                                source = pangti.source,
                                raag = pangti.raag,
                                lines = listOf(pangti)
                            )
                            activeShabad = shabad
                            selectedLineId = pangti.id
                            if (autoProject) {
                                castBridge.broadcastPangti(
                                    BroadcastPayload(
                                        gurmukhi = pangti.gurmukhi,
                                        transliteration = pangti.transliteration,
                                        translation = pangti.englishTranslation,
                                        sourceInfo = "${pangti.source} • Ang ${pangti.ang}"
                                    )
                                )
                            } else {
                                activeTab = 2
                            }
                        }
                    )
                    1 -> SearchScreen(
                        searchEngine = searchEngine,
                        onPangtiSelected = { pangti ->
                            activeShabad = searchEngine.getShabadById(pangti.shabadId)
                            selectedLineId = pangti.id
                            activeTab = 2
                        }
                    )
                    2 -> LiveStageScreen(
                        shabad = activeShabad,
                        initialLineId = selectedLineId,
                        castBridge = castBridge
                    )
                    3 -> PdfAiScreen(
                        pdfAiEngine = pdfAiEngine,
                        castBridge = castBridge,
                        onSelectPdfLine = { pdfLine ->
                            val customPangti = Pangti(
                                id = 99999L,
                                shabadId = 99999,
                                ang = pdfLine.pageNumber,
                                source = pdfLine.docTitle,
                                raag = "PDF Gutka",
                                gurmukhi = pdfLine.text,
                                transliteration = "",
                                englishTranslation = "",
                                punjabiTranslation = "",
                                gurmukhiInitials = "",
                                romanInitials = ""
                            )
                            activeShabad = Shabad(
                                shabadId = 99999,
                                ang = pdfLine.pageNumber,
                                source = pdfLine.docTitle,
                                raag = "PDF Gutka",
                                lines = listOf(customPangti)
                            )
                            selectedLineId = 99999L
                            activeTab = 2
                        }
                    )
                    4 -> SettingsScreen(
                        searchEngine = searchEngine,
                        castBridge = castBridge
                    )
                }
            }
        }
    }
}
'@

# 10. Android Platform Files
Write-Utf8File "composeApp/src/androidMain/AndroidManifest.xml" @'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />
    <uses-permission android:name="android.permission.CHANGE_WIFI_STATE" />
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.NEARBY_WIFI_DEVICES" android:usesPermissionFlags="neverForLocation" />

    <application
        android:allowBackup="true"
        android:label="Live Gurbani TV Display"
        android:supportsRtl="true"
        android:theme="@android:style/Theme.Material.Light.NoActionBar">
        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
'@

Write-Utf8File "composeApp/src/androidMain/kotlin/com/livegurbanitv/gurbanidisplay/MainActivity.kt" @'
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
'@

Write-Utf8File "composeApp/src/androidMain/kotlin/com/livegurbanitv/gurbanidisplay/platform/AndroidPlatformServices.kt" @'
package com.livegurbanitv.gurbanidisplay.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.time.Duration.Companion.seconds

object AndroidPlatformServices : PlatformCastBridge {

    private var activityRef: WeakReference<Activity>? = null
    private var pdfPickerInvoker: (((String, List<String>) -> Unit) -> Unit)? = null
    private var micRequester: (() -> Unit)? = null

    private val _isServerRunning = MutableStateFlow(false)
    override val isServerRunning: StateFlow<Boolean> = _isServerRunning

    private val _serverUrl = MutableStateFlow("http://192.168.43.1:8080")
    override val serverUrl: StateFlow<String> = _serverUrl

    private val _connectedScreensCount = MutableStateFlow(0)
    override val connectedScreensCount: StateFlow<Int> = _connectedScreensCount

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening

    private val _liveRecognizedSpeech = MutableStateFlow("")
    override val liveRecognizedSpeech: StateFlow<String> = _liveRecognizedSpeech

    private val _voiceStatusMessage = MutableStateFlow("Tap the green microphone button to listen")
    override val voiceStatusMessage: StateFlow<String> = _voiceStatusMessage

    private var serverEngine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val sessions = CopyOnWriteArraySet<DefaultWebSocketServerSession>()
    private var latestPayloadJson: String = Json.encodeToString(BroadcastPayload())
    private val serverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var speechRecognizer: SpeechRecognizer? = null
    private var keepListeningLoop = false

    fun attachActivity(
        activity: Activity,
        launchPicker: ((String, List<String>) -> Unit) -> Unit,
        requestMic: () -> Unit
    ) {
        activityRef = WeakReference(activity)
        pdfPickerInvoker = launchPicker
        micRequester = requestMic
    }

    fun onMicPermissionGranted() {
        startRecognitionInternal()
    }

    override fun startVoiceListening() {
        val act = activityRef?.get() ?: return
        val hasPerm = act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            micRequester?.invoke()
            return
        }
        startRecognitionInternal()
    }

    override fun stopVoiceListening() {
        keepListeningLoop = false
        _isListening.value = false
        _voiceStatusMessage.value = "Listening stopped"
        activityRef?.get()?.runOnUiThread {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
            speechRecognizer = null
        }
    }

    private fun startRecognitionInternal() {
        val act = activityRef?.get() ?: return
        keepListeningLoop = true
        _isListening.value = true
        _voiceStatusMessage.value = "Listening in Punjabi (pa-IN)..."

        act.runOnUiThread {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(act).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _voiceStatusMessage.value = "Listening to Raagi / Voice..."
                    }
                    override fun onBeginningOfSpeech() {
                        _voiceStatusMessage.value = "Hearing Shabad..."
                    }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}

                    override fun onPartialResults(partialResults: Bundle?) {
                        val best = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!best.isNullOrBlank()) {
                            _liveRecognizedSpeech.value = best
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!best.isNullOrBlank()) {
                            _liveRecognizedSpeech.value = best
                        }
                        if (keepListeningLoop) restartCycle()
                    }

                    override fun onError(error: Int) {
                        if (keepListeningLoop) restartCycle()
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                startListening(buildPunjabiSpeechIntent())
            }
        }
    }

    private fun restartCycle() {
        activityRef?.get()?.runOnUiThread {
            try {
                speechRecognizer?.startListening(buildPunjabiSpeechIntent())
            } catch (_: Exception) { }
        }
    }

    private fun buildPunjabiSpeechIntent(): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pa-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
    }

    override fun startLocalDisplayServer(port: Int) {
        if (_isServerRunning.value) return
        _serverUrl.value = "http://${getLocalIpAddress()}:$port"

        serverScope.launch {
            try {
                serverEngine = embeddedServer(CIO, port = port, host = "0.0.0.0") {
                    install(WebSockets) {
                        pingPeriod = 15.seconds
                        timeout = 30.seconds
                    }
                    routing {
                        get("/") {
                            call.respondText(PROJECTOR_RECEIVER_HTML, ContentType.Text.Html)
                        }
                        webSocket("/live") {
                            sessions.add(this)
                            _connectedScreensCount.value = sessions.size
                            try {
                                send(Frame.Text(latestPayloadJson))
                                for (frame in incoming) { }
                            } finally {
                                sessions.remove(this)
                                _connectedScreensCount.value = sessions.size
                            }
                        }
                    }
                }.start(wait = false)
                _isServerRunning.value = true
            } catch (_: Exception) {
                _isServerRunning.value = false
            }
        }
    }

    override fun stopLocalDisplayServer() {
        serverEngine?.stop(500, 1000)
        serverEngine = null
        sessions.clear()
        _connectedScreensCount.value = 0
        _isServerRunning.value = false
    }

    override fun broadcastPangti(payload: BroadcastPayload) {
        latestPayloadJson = Json.encodeToString(payload)
        serverScope.launch {
            sessions.forEach { session ->
                try {
                    session.send(Frame.Text(latestPayloadJson))
                } catch (_: Exception) { }
            }
        }
    }

    override fun openWifiDirectOrCastSettings() {
        val act = activityRef?.get() ?: return
        try {
            act.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            act.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun pickAndExtractPdfPages(onExtracted: (title: String, pages: List<String>) -> Unit) {
        pdfPickerInvoker?.invoke(onExtracted)
    }

    fun extractPdfFromUri(context: Context, uri: Uri): Pair<String, List<String>> {
        val pages = mutableListOf<String>()
        val title = uri.lastPathSegment ?: "Imported_Gurbani.pdf"
        context.contentResolver.openInputStream(uri)?.use { stream ->
            PDDocument.load(stream).use { doc ->
                val stripper = PDFTextStripper()
                for (p in 1..doc.numberOfPages) {
                    stripper.startPage = p
                    stripper.endPage = p
                    pages.add(stripper.getText(doc))
                }
            }
        }
        return title to pages
    }

    private fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress ?: "192.168.43.1"
                    }
                }
            }
        } catch (_: Exception) { }
        return "192.168.43.1"
    }

    private const val PROJECTOR_RECEIVER_HTML = """
<!DOCTYPE html>
<html lang="pa">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>Live Gurbani TV Display</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    background: #060D1A;
    color: #FFFFFF;
    font-family: 'Noto Sans Gurmukhi', system-ui, sans-serif;
    height: 100vh;
    display: flex;
    flex-direction: column;
    justify-content: center;
    align-items: center;
    text-align: center;
    padding: 4vw;
    overflow: hidden;
  }
  #gurmukhi {
    color: #FFD166;
    font-size: 5.2vw;
    font-weight: 700;
    line-height: 1.45;
    margin-bottom: 2.5vh;
    text-shadow: 0 4px 20px rgba(0,0,0,0.8);
  }
  #translit {
    color: #A5F3FC;
    font-size: 2.3vw;
    margin-bottom: 2vh;
  }
  #translation {
    color: #F8FAFC;
    font-size: 2.5vw;
    line-height: 1.4;
    max-width: 88vw;
  }
  #meta {
    position: fixed;
    bottom: 2vh;
    right: 3vw;
    font-size: 1.3vw;
    color: #94A3B8;
  }
</style>
</head>
<body>
  <div id="stage">
    <div id="gurmukhi">ੴ ਸਤਿਗੁਰ ਪ੍ਰਸਾਦਿ ॥</div>
    <div id="translit">Live Gurbani TV Display Connected</div>
    <div id="translation">Waiting for Shabad selection...</div>
  </div>
  <div id="meta">Live Gurbani TV</div>
<script>
  function connect() {
    const ws = new WebSocket('ws://' + location.host + '/live');
    ws.onmessage = (event) => {
      const data = JSON.parse(event.data);
      const stage = document.getElementById('stage');
      if (data.isBlankScreen) {
        stage.style.opacity = '0';
        return;
      }
      stage.style.opacity = '1';
      document.getElementById('gurmukhi').textContent = data.gurmukhi || '';
      document.getElementById('gurmukhi').style.fontSize = (5.2 * (data.fontScale || 1)) + 'vw';
      document.getElementById('translit').textContent = data.transliteration || '';
      document.getElementById('translation').textContent = data.translation || '';
      document.getElementById('meta').textContent = data.sourceInfo || '';
    };
    ws.onclose = () => setTimeout(connect, 1500);
  }
  connect();
</script>
</body>
</html>
"""
}
'@

Write-Utf8File "composeApp/src/androidMain/kotlin/com/livegurbanitv/gurbanidisplay/network/CastServerBridge.android.kt" @'
package com.livegurbanitv.gurbanidisplay.network

import com.livegurbanitv.gurbanidisplay.platform.AndroidPlatformServices

actual fun providePlatformCastBridge(): PlatformCastBridge = AndroidPlatformServices
'@

# 11. iOS Platform Stubs
Write-Utf8File "composeApp/src/iosMain/kotlin/com/livegurbanitv/gurbanidisplay/platform/IosPlatformServices.kt" @'
package com.livegurbanitv.gurbanidisplay.platform

import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString

object IosPlatformServices : PlatformCastBridge {
    private val _isServerRunning = MutableStateFlow(false)
    override val isServerRunning: StateFlow<Boolean> = _isServerRunning

    private val _serverUrl = MutableStateFlow("http://iphone-local.local:8080")
    override val serverUrl: StateFlow<String> = _serverUrl

    private val _connectedScreensCount = MutableStateFlow(0)
    override val connectedScreensCount: StateFlow<Int> = _connectedScreensCount

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening

    private val _liveRecognizedSpeech = MutableStateFlow("")
    override val liveRecognizedSpeech: StateFlow<String> = _liveRecognizedSpeech

    private val _voiceStatusMessage = MutableStateFlow("Tap Listen to start SFSpeechRecognizer")
    override val voiceStatusMessage: StateFlow<String> = _voiceStatusMessage

    override fun startLocalDisplayServer(port: Int) {
        _isServerRunning.value = true
    }

    override fun stopLocalDisplayServer() {
        _isServerRunning.value = false
    }

    override fun broadcastPangti(payload: BroadcastPayload) {
    }

    override fun openWifiDirectOrCastSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString)
        if (url != null) {
            UIApplication.sharedApplication.openURL(url)
        }
    }

    override fun pickAndExtractPdfPages(onExtracted: (title: String, pages: List<String>) -> Unit) {
    }

    override fun startVoiceListening() {
        _isListening.value = true
        _voiceStatusMessage.value = "Listening on iOS..."
    }

    override fun stopVoiceListening() {
        _isListening.value = false
        _voiceStatusMessage.value = "Stopped"
    }
}
'@

Write-Utf8File "composeApp/src/iosMain/kotlin/com/livegurbanitv/gurbanidisplay/network/CastServerBridge.ios.kt" @'
package com.livegurbanitv.gurbanidisplay.network

import com.livegurbanitv.gurbanidisplay.platform.IosPlatformServices

actual fun providePlatformCastBridge(): PlatformCastBridge = IosPlatformServices
'@