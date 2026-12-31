# KinoHub — Android starter project

Native Android app starter: Kotlin + Jetpack Compose, TMDB metadata/search, favorites/history stored locally, actor filmography lookup, TV season list, and an internal Media3/ExoPlayer view for user-supplied authorized MP4/HLS URLs.

## Build requirements
- Android Studio Ladybug (2024.2.1) or newer
- JDK 17
- Android SDK Platform 35
- Internet access for Gradle dependency resolution

## Open and build
1. Extract this folder.
2. Android Studio → Open → select `KinoHub` folder.
3. Allow Gradle sync and install the required Android SDK components if prompted.
4. Build → Build Bundle(s) / APK(s) → Build APK(s).
5. Debug APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

## TMDB setup
1. Create/sign in to an account at https://www.themoviedb.org/.
2. Request API access in account settings.
3. Open KinoHub → Settings → paste the API key → Save.

TMDB supplies metadata, images and search results, not licensed video streams. To play video, provide an authorized direct HTTP(S) MP4 or HLS URL in a movie's details. The current starter does not scrape or bypass Kinopoisk or other paid services.

## Current starter limitations
- Season names and episode counts are displayed; per-episode browsing is the next implementation step.
- Favorites and history IDs are persisted locally. The current UI resolves visible entries against the currently loaded list; a persistent full local metadata cache is planned.
- Resume position persistence is represented in the data model but player progress callbacks and resume UI are not wired yet.
- Actor search returns credits for the first matching person.
- No TMDB API key is bundled in the project.
