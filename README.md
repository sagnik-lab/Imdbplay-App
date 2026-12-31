# IMDBPlay for Android

A native Android client for IMDbPlay, built with Kotlin, Jetpack Compose and Material 3. Catalogue metadata and artwork come from TMDB. App navigation and content screens are native; an Android WebView is reserved for Vidbolt playback.

## Project details
- App name: IMDBPlay
- Application ID: com.sagnik.imdbplay
- Minimum Android: Android 6.0 (API 23)
- Compile SDK / target SDK: Android 17 (API 37)
- Language: Kotlin
- UI: Jetpack Compose + Material 3
- Playback provider: vidbolt.xyz only
- Catalogue API: TMDB v3
- DMCA and title requests: existing IMDbPlay Firebase / Firestore integration

## Features
- Home, movie, TV and Bollywood discovery
- TMDB-powered search and title details
- Posters, backdrops and title metadata
- TV season and episode browsing
- Vidbolt-only movie and TV playback
- Watchlist
- Title requests and support screens
- DMCA report screen intended to preserve the website's existing submission behavior

## Native app approach
Browsing, navigation, search, detail pages, TV season and episode browsing, and library screens use native Android UI. WebView is used only for the Vidbolt player.

## Build locally
Open this repository in Android Studio, install Android SDK Platform 37, sync Gradle, and run the app configuration. With Gradle and the Android SDK configured, build a debug APK using:

    gradle --no-daemon assembleDebug

The APK is generated at app/build/outputs/apk/debug/app-debug.apk.

## GitHub Actions
The workflow at .github/workflows/android.yml is manually triggered. Open Actions, select Build IMDBPlay Android, choose Run workflow, and select debug or release. The resulting APK is uploaded as the IMDBPlay-APK artifact. The release APK is currently unsigned; configure signing before distribution.

## DMCA behavior
The Android DMCA implementation is intended to preserve the website's existing form and Firestore submission semantics, including its report fields, lookup and confirmation behavior, collection/document naming, status and timestamp behavior. No replacement DMCA workflow is introduced. Verify against the live website and Firestore rules before production use.

## Configuration and security
TMDB and Firebase client configuration is client-side configuration, not a substitute for backend authorization. Keep Firestore security rules restrictive. Never place service-account credentials or private server secrets in the Android app. Rotate credentials if they have been unintentionally exposed.

## Compatibility and testing
The project declares API 23 as its minimum and API 37 as its target. Android 10 compatibility is a priority, but compilation and runtime behavior still need verification on Android 10 and other supported versions. Android SDK Platform 37 is required for the configured build.

## Project status
This is an initial native implementation. Some website features and visual details may still need parity work. Test the app on target devices before release.

## License
See LICENSE.