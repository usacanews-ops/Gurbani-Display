# Live Gurbani TV Display (`com.livegurbanitv.gurbanidisplay`)

Commercial-grade Compose Multiplatform (Android + iOS ready) application for displaying Gurbani on large TVs and projectors during Kirtan.

## Features
- **Live Voice Shabad Recognition (`pa-IN`)**: Listens continuously to Kirtan/voice and matches Gurbani pangtis in real time using phonetic consonant-skeleton alignment.
- **Initial-Letter (Akhar) Search**: Instant offline search using Gurmukhi first letters (`ਸਗਨ`) or Romanized initials (`sgn`).
- **Offline AI PDF Shabad Finder**: Load any local Gutka, Amrit Keertan, or custom Pothi PDF and search by voice or semantic TF-IDF + N-gram matching 100% offline.
- **Dual-Mode Large Screen Casting**: Built-in Ktor WebSocket & HTTP display server (`http://<phone-ip>:8080`) for any Smart TV, Windows/Mac projector PC, plus quick-launch Wi-Fi Direct / Wireless Cast settings.
- **Offline Database + Optional Sync**: Works 100% offline with a manual Sync button in Settings.
- **Manual-Only GitHub Actions Builds**: Compiles APK and AAB only when manually triggered via **Actions -> Build Live Gurbani TV Display -> Run workflow**.