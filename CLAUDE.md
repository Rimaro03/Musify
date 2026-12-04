# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

Musify is a single-module Android music streaming app (Kotlin, Fragments + View Binding, MVVM, Hilt). Package: `com.rimaro.musify`, minSdk 29, targetSdk/compileSdk 36, Java 11 target. Dependency versions live in `gradle/libs.versions.toml`. NewPipe Extractor comes from JitPack.

The build needs `app/google-services.json` (Firebase). It is gitignored and not in the repo, so a fresh checkout will not build without it.

The README's "Architecture" tree is aspirational and does not match the real package layout described below.

## Commands

```bash
./gradlew assembleDebug                 # build debug APK
./gradlew installDebug                  # install on connected device/emulator
./gradlew lint                          # Android lint
./gradlew test                          # JVM unit tests (app/src/test)
./gradlew connectedAndroidTest          # instrumented tests (needs device)
./gradlew test --tests "com.rimaro.musify.ExampleUnitTest"   # single test class
```

Only the template example tests exist so far.

Firebase Cloud Functions (`functions/`, TypeScript, Node 20):
```bash
cd functions && npm run lint && npm run build
npm run serve     # functions emulator
npm run deploy
```
The only function, `createUserDocument`, creates `users/{uid}` in Firestore when a user signs up through Auth.

## Architecture

### Data sources (three separate backends)
- **Deezer REST API** (`data/remote/deezer`, Retrofit + kotlinx.serialization) provides all catalog metadata: search, tracks, albums, artists, genres, charts. Track IDs everywhere (`Track.id: Long`) are Deezer IDs.
- **Firestore** (`data/remote/firestore`) stores per-user data under `users/{uid}/...`: playlists, liked tracks, followed artists, followed albums. The repos read `Firebase.auth.currentUser` directly and throw `NotSignedInException` (`data/remote/firestore/Exceptions.kt`) if no user is signed in. Playlists store lists of Deezer track IDs, and `TrackMetadataRepository` turns those IDs back into `Track`s.
- **Room** (`data/local/db`, `AppDatabase`) is a local cache for track metadata, resolved audio URLs (`TrackAudioUrl`) and recent plays. It uses `fallbackToDestructiveMigration`, so a schema change requires bumping `version` in `AppDatabase`, and existing data is wiped on upgrade.
- **DataStore Preferences** (`data/local/preferences/SearchHistoryManager`) stores search history.

### Audio URL resolution (the core non-obvious flow)
Deezer gives only metadata and previews. Full-length audio is resolved at runtime from YouTube with NewPipe Extractor:

`AudioUrlRepository` (in-memory `resolutionState` per track ID, observed by the UI for loading/error state) → `TrackUrlResolver` (Room cache check; a URL counts as valid if it expires more than 5 min from now; it re-extracts from the cached YouTube `sourceUrl` when possible, otherwise searches "artist - title") → `TrackExtractor` / `NewPipeExtractor`.

`worker/UrlRefreshWorker`, scheduled by `WorkScheduler` (unique work `url_refresh`, every 30 min), refreshes cached URLs before they expire.

### Playback pipeline
- `player/service/MusicService` is a Media3 `MediaSessionService` that owns the `ExoPlayer`. It adds custom session commands (like track, shuffle).
- `player/controller/PlayerController` (singleton) is the app-side `MediaController` wrapper. It exposes player state as `StateFlow`s and is the only thing the UI should talk to for playback. `PreviewPlayerController` is a separate player for Deezer 30s previews.
- `player/queue_manager/QueueManager` (singleton) owns the logical queue: original and shuffled lists. It resolves URLs **lazily in windows** (`WINDOW_SIZE = 5`, and the next window is fetched when the current track is `REFETCH_TRIGGER = 3` into the window). It pushes contiguous resolved tracks to `PlayerController` as `ReadyBatch`es through a `Channel`. ExoPlayer therefore holds only the current track plus the resolved tail, not the whole queue.
- Any queue change (reorder, enqueue, play-next, shuffle) causes `PlayerController` to drop ExoPlayer's items after the current one and call `resetAddedUpToCount`. That call increments `generation`, and batches carrying a stale generation are discarded. Keep this invariant when touching queue code.
- Shuffle is implemented in `QueueManager` (its own shuffled list), not in ExoPlayer's shuffle order.
- `util/MediaItemMapper` converts `Track` ⇄ `MediaItem`, and `mediaId` is the Deezer track ID as a string.

### DI and scopes
Only `AppModule` (provides the `@AppScope` app-wide `CoroutineScope`, `SupervisorJob + Dispatchers.Default`) and `NetworkModule` live in `di/`. The other Hilt modules sit next to the code they provide: `DeezerApiModule` (`data/remote/deezer`), `FirestoreModule` (`data/remote/firestore`), `DatabaseModule` (`data/local/db`) and `ExtractorModule` (`data/local/extractor`). Long-lived singletons (`QueueManager`, `PlayerController`, Firestore repos) launch work in `@AppScope`, not in `viewModelScope`.

### UI
A single activity (`MainActivity`) hosts the Navigation Component graph (`res/navigation/nav_graph.xml`, Safe Args), the bottom nav, a global search bar (`SearchbarViewModel`) and the mini player. The app is forced into dark mode. Each feature under `ui/<feature>/` usually has a Fragment, a `@HiltViewModel`, a `*UiState` sealed/data class and RecyclerView adapters. The Library screen has tabs (playlists, liked tracks, artists, albums) implemented as child fragments. Shared bottom sheets (add to playlist, track options, playlist options) live in `ui/common/`. Auth flow: `auth_check` → `signin` / `signup` (Firebase Auth, including Google sign-in).

Playlist CSV import is handled in `util/playlist_import`, and playlist thumbnails in `util/thumbnail`.
