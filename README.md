# Musify

An Android music streaming app built as a personal learning project. Musify gets its catalog from the public Deezer API, finds full-length audio by matching each track to a YouTube stream with [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor), and plays it with Media3. User libraries sync through Firebase.

<p align="center">
  <img src="screenshots/search.png" width="25%" alt="Search screen" />
</p>

> **Disclaimer:** this is a non-commercial, educational project, written to practice modern Android development. It is not meant for distribution, and it does not host or redistribute any content.

## Features

- **Search** tracks, albums and artists, with autocomplete, search history, genres and trending artists
- **Stream full tracks**: audio URLs are resolved on demand and cached until they expire
- **30-second previews** from Deezer, without touching the main queue
- **Player**: play/pause, seek, skip, shuffle, repeat (off/one/all), and system media notification and lock-screen controls through a `MediaSession`
- **Queue**: view upcoming tracks, drag to reorder, play next, and swipe a track to add it to the queue
- **Library**: playlists, liked tracks, followed artists, saved albums and recently played
- **Playlists**: create, delete, add or remove tracks, and import from a CSV file (each row is matched to a Deezer track, and a cover collage is generated)
- **Accounts**: email/password sign-up and sign-in with Firebase Auth, with the library synced to Firestore
- Playback pauses automatically when an audio output device (for example Bluetooth headphones) disconnects

## How it works

```
             ┌──────────────┐   metadata    ┌─────────────────┐
  UI ──────▶ │  ViewModels  │ ◀───────────▶ │  Deezer API     │
 (Fragments) └──────┬───────┘               └─────────────────┘
                    │                       ┌─────────────────┐
                    │      user library     │  Firestore      │
                    ├─────────────────────▶ │  users/{uid}/…  │
                    ▼                       └─────────────────┘
          ┌───────────────────┐  URLs for the  ┌──────────────────────┐  cache  ┌──────────┐
          │   QueueManager    │ ─────────────▶ │ AudioUrlRepository   │ ◀─────▶ │   Room   │
          │ (windowed resolve)│  next 5 tracks │  → TrackUrlResolver  │         └──────────┘
          └────────┬──────────┘                │  → NewPipe (YouTube) │
                   │ ready batches             └──────────────────────┘
                   ▼
          ┌───────────────────┐  MediaController  ┌──────────────────────────┐
          │ PlayerController  │ ────────────────▶ │ MusicService (ExoPlayer) │
          └───────────────────┘                   └──────────────────────────┘
```

**Metadata vs. audio.** Deezer provides everything you see (titles, artwork, albums, artists), and every track is identified by its Deezer ID. Firestore stores only these IDs, and track metadata is cached locally in Room.

**Resolving streams.** When a track has to play, `TrackUrlResolver` checks the Room cache first. If the cached URL is missing or about to expire, it searches YouTube for `artist - title` through NewPipe Extractor, or reuses the YouTube source URL it found earlier. Then it stores the new stream URL together with its expiry time. A periodic `WorkManager` job (`UrlRefreshWorker`) refreshes cached URLs before they expire.

**Lazy queue.** Resolving a stream is slow, so `QueueManager` doesn't resolve a whole playlist up front. It resolves tracks in windows of 5 and fetches the next window when playback gets close to the end of the current one. Resolved tracks are handed to the player in order, so ExoPlayer only ever holds the current track and the resolved tracks after it. Whenever the queue changes (reorder, shuffle, play next), the not-yet-played part of ExoPlayer's queue is rebuilt. A generation counter discards lookups that finish after such a change.

**Playback.** `MusicService` is a Media3 `MediaSessionService` that owns the `ExoPlayer`. The app talks to it only through `PlayerController`, a singleton `MediaController` wrapper that exposes player state as `StateFlow`s.

## Tech stack

| Area | Library |
|---|---|
| Language | Kotlin, Coroutines & Flow |
| UI | Fragments, View Binding, Material Components, Navigation Component (Safe Args) |
| Architecture | MVVM, repository pattern, unidirectional `UiState` per screen |
| DI | Hilt |
| Playback | Media3 ExoPlayer + MediaSession |
| Stream extraction | NewPipe Extractor |
| Networking | Retrofit, OkHttp, kotlinx.serialization |
| Local storage | Room, DataStore |
| Cloud | Firebase Auth, Cloud Firestore, Cloud Functions |
| Background work | WorkManager |
| Images | Glide |

## Project structure

```
app/src/main/java/com/rimaro/musify/
├── data/
│   ├── local/
│   │   ├── db/           # Room database, DAOs, entities
│   │   ├── extractor/    # NewPipe integration and URL resolution
│   │   └── preferences/  # search history (DataStore)
│   ├── remote/
│   │   ├── deezer/       # Retrofit service and DTOs
│   │   └── firestore/    # playlists, liked tracks, followed artists and albums
│   └── repository/       # Deezer, track metadata, audio URLs, recent plays
├── di/                   # Hilt modules, app coroutine scope
├── domain/model/         # Track and UI models
├── player/
│   ├── controller/       # PlayerController, PreviewPlayerController
│   ├── queue_manager/    # QueueManager
│   └── service/          # MusicService
├── ui/                   # one package per screen (Fragment + ViewModel + UiState)
├── util/                 # MediaItem mapping, CSV import, thumbnails
└── worker/               # periodic URL refresh

functions/                # Firebase Cloud Function: creates users/{uid} on sign-up
```

## Building

### Requirements

- Android Studio (recent version, AGP 9) or the Android SDK command-line tools
- Android SDK platform 36
- A device or emulator running Android 10 (API 29) or newer
- A Firebase project with **Authentication** (email/password) and **Cloud Firestore** enabled

### Setup

1. Clone the repository:
   ```bash
   git clone https://github.com/Rimaro03/musify.git
   cd musify
   ```
2. Register an Android app with package name `com.rimaro.musify` in your Firebase project, then put the downloaded `google-services.json` in `app/`. The file is gitignored.
3. Point Gradle at your SDK, either through `ANDROID_HOME` or with a `local.properties` file:
   ```properties
   sdk.dir=/path/to/android-sdk
   ```
4. Build and install:
   ```bash
   ./gradlew assembleDebug     # APK in app/build/outputs/apk/debug/
   ./gradlew installDebug      # install on a connected device
   ```

### Cloud Function (optional)

`functions/` contains one function that creates a `users/{uid}` document when an account is created. It needs Node 20 and the Firebase CLI:

```bash
cd functions
npm install
npm run deploy
```

### CSV import format

The first row is treated as a header and skipped. Each following row is read as comma-separated columns, where column 2 is the **track name**, column 3 the **album**, and column 4 the **artist** (counting from 1). Every row is matched to the top Deezer search result for `title - artist`.
