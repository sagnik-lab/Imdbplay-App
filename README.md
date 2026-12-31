# IMDbPlay — Native Android

A native Kotlin/Jetpack Compose Android recreation of the supplied IMDbPlay website. The catalogue, detail metadata, search, genres, images and provider discovery are fetched from the same TMDB v3 API and use the same public TMDB key found in the supplied website bundle. Request and DMCA forms write to the same Firebase project/Firestore collections used by the site.

## Architecture
- Kotlin + Jetpack Compose + Material 3; no website UI is loaded in a WebView.
- TMDB REST: trending, popular, top-rated, now-playing, upcoming, TV, search/multi, genres, discover/provider, person and detail/credits endpoints.
- Images: `https://image.tmdb.org/t/p/{size}{path}`.
- Firebase Firestore REST: `requests` and `dmca_reports`.
- Local saved list: Android SharedPreferences.
- The only WebView is the VidBolt iframe player. The iframe origin is `https://vidbolt.xyz` and the app's playback URL is restricted to the VidBolt movie/TV routes.

## VidBolt integration
The player uses the documented iframe routes:
- Movie: `https://vidbolt.xyz/movie/{tmdb_id}`
- TV: `https://vidbolt.xyz/tv/{tmdb_id}/{season}/{episode}`

The iframe grants `autoplay`, `encrypted-media`, `picture-in-picture` and fullscreen. The Android Activity supports native Android PiP (API 26+) and the WebChromeClient handles fullscreen custom views. Player URL options use the documented `theme`, `autoPlay` and `landscape` parameters.

Documentation: https://vidbolt.pro/ (Embed, Customize, Playback events and Control sections). Note: PiP availability ultimately depends on Android WebView, the embedded VidBolt player, device firmware and playback stream; an iframe cannot guarantee PiP on every device.

## Build
Open this directory in Android Studio or run:

```bash
gradle :app:assembleDebug
```

A manually triggered GitHub Actions workflow is included at `.github/workflows/android.yml`; it places `IMDbPlay.apk` at the workflow artifact root.

## Source reference
`reference/original-imdbplay-website-source.zip` is the exact supplied website bundle retained for route/content/backend auditing. It is not loaded by the Android app. Website text and route modules are minified production bundles, and the original site may change independently. Some site-only experiences and copy still require parity review; this project is a native implementation, not a guarantee that every web interaction has been exhaustively reproduced.

## Important configuration note
The TMDB and Firebase keys are public client-side keys already present in the supplied website. Restrict them appropriately in their provider consoles. Firestore security rules must remain the authority for writes; never rely on a client-side key as access control.
