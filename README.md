# PleksAmp — TV-First Plexamp Client for Google TV (v3.2.0)

A native Android TV (**Kotlin + Jetpack Compose + Media3 ExoPlayer + Jellyfin FFmpeg decoder**) Plex music client built for crisp 10-foot living-room presentation, bit-perfect audio playback, and rock-solid performance on Google TV cable boxes.

## Features (v3.2.0)

- **Zero-Typing Plex Login, Multi-Server / Multi-Library & Home Switching:** Sign in via `plex.tv/link` 4-character PIN, switch across Plex servers and multiple audio libraries right from Home or Settings, and switch Plex Home profiles (including PIN-protected accounts).
- **Persistent Session, Instant Resume & Long-Track Bookmarks:** Restores active queue and playback cursor across force-stops and reboots, plus auto-saves resume bookmarks for long tracks (≥15 min) and manual timestamps.
- **Gapless Lossless Audio + Zero-Allocation Living-Room DSP:**
  - Media3 `ExoPlayer` with Jellyfin's FFmpeg decoder (`FLAC`, `ALAC`, `PCM`, etc.)
  - **10-Band Parametric EQ** (`31Hz`–`16kHz`) with presets (**Reference Flat**, **Late Night DRC**, **Warm Vinyl**, **Acoustic / Vocal**, **Living Room Bass**, **Custom**)
  - **ReplayGain Preamp** (`-6..+6 dB`), **Stereo L/R Balance**, **Mono Downmix**, configurable **Crossfade / Smart Ramps** (`Off`, `Auto Ramp`, `2s–12s`), **Playback Speed** (`0.5×–2.0×`), and **A–B Loop**
  - **Pure Direct** bit-exact bypass (locks `1.0×` speed and bypasses EQ, ReplayGain, Preamp, Balance, Mono, and Sweet Fades)
- **Connected Living Room (Opt-In LAN Server):**
  - **Phone Web Remote & Party Jukebox (QR Code):** Control playback, queue/upvote songs, and paste ListenBrainz/Last.fm tokens straight from your phone browser
  - **Plex Companion Receiver:** GDM discovery (`239.0.0.250:32412`) + `/player/*` remote control from official Plex apps
  - **Multi-Box Handoff & Whole-Home Sync:** Hand off playback across TV boxes or sync rooms with NTP clock calibration + gentle drift correction
- **Deep Discovery, Videos & Listening Stats:**
  - **Sonic Adventure** (2–5 seed acoustic path builder with `/computePath` + `/nearest` bridge fallbacks) & **Custom Artist Mix Builder**
  - **Genres**, **Record Labels**, **Collections**, **Audiophile Smart Shelves**, **Voice Search** (`"play …"` + global remote mic support), and **Replay Listening Stats** (`7d / 30d / All Time`)
  - **Artist Music Videos & Concerts:** Isolated playback of Plex Video Extras with Direct Play → HLS fallback
  - **Full-Screen Synced Lyrics** (with D-pad Jump-to-Lyric), **Queue Reordering**, **Playlist Editing** (rename, delete, remove, reorder), **Gatefold Liner Notes**, **Google TV Listen Next** Home Channel, and **`PleksAmpDreamService`** OLED screensaver
- **External Scrobbling & In-App Updates:**
  - **ListenBrainz** & **Last.fm** scrobbling with offline Room retry queue
  - **In-App GitHub Auto-Updater** pulling APKs straight from GitHub Releases (`gregdeichler/PleksAmp`) without needing ADB

## Building via GitHub Actions

1. Push to GitHub (`main` branch).
2. Open **Actions** → **Build AmpTV Android TV APK** ([`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml)) to download the `PleksAmp-apk` artifact.
3. Push a version tag (`git tag v3.2.0 && git push --tags`) to automatically publish a GitHub Release with `app-debug.apk` attached.
