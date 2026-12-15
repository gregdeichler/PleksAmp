# PleksAmp — TV-First Plexamp Client for Google TV (v3.1.0)

A native Android TV (**Kotlin + Jetpack Compose + Media3 ExoPlayer + Jellyfin FFmpeg decoder**) Plex music client built from the ground up for crisp 10-foot living-room presentation and smooth playback on Google TV devices.

## Features (v3.1.0)

- **Zero-Typing Plex Login & Plex Home Switching:** Sign in via `plex.tv/link` 4-character PIN, automatically probe for the fastest direct LAN Plex connection, and switch between Plex Home profiles (including PIN-protected accounts) with a TV D-pad PIN pad.
- **Persistent Session & Instant Resume:** Saves your active queue and playback cursor across force-stops and reboots, surfacing a **Resume Listening** banner right on Home.
- **Gapless Lossless Audio & FFmpeg Software Decoding:** Media3 `ExoPlayer` paired with Jellyfin's FFmpeg extension (`FLAC`, `ALAC`, `PCM`, etc.), live `/:/timeline` scrobbling, ReplayGain loudness leveling, and ramp-aware Sweet Fades.
- **10-Band Parametric EQ & Pure Direct:**
  - Zero-allocation 10-band ISO peaking EQ (`31Hz`–`16kHz`) with presets (**Flat**, **Late Night** DRC, **Warm Vinyl**, **Acoustic**, **Bass Lift**, and **Custom** D-pad-tunable curve).
  - **Pure Direct** DSP bypass for bit-identical audio output (with API 33+ direct playback detection).
- **Living-Room Now Playing:**
  - Full-bleed dynamic palette extracted from album artwork
  - Real-time PCM audio visualizer and live Signal Path / mastering badge
  - Interactive **5-Star Rating** synced to Plex
  - **Gatefold Liner Notes & Mastering Inspector** (studio/release info, codec/ReplayGain telemetry, album & artist bios, plus quick links by year/label)
  - Auto-scrolling **Synced & Plain Lyrics**, **Up Next** queue drawer with **Save Queue as Plex Playlist**, **Add to Playlist** quick actions, and Track Radio
  - OLED-safe **Screensaver & Ambient Mode** (`PleksAmpDreamService`)
- **Audiophile Discovery & Google TV Integration:** Home Hubs, **Smart Shelves** (*5-Star Vault*, *Unplayed Gems*, *Heavy Rotation*), Albums, Artists, Playlists, Stations, Search, plus a **Google TV Listen Next** Home Channel with `amptv://play/...` deep links.

## Building via GitHub Actions (No Local Android Studio Needed)

1. Push this repository to GitHub (`main` branch).
2. Open the **Actions** tab on GitHub — the **Build AmpTV Android TV APK** workflow ([`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml)) compiles the debug APK with JDK 17 + Gradle 8.10.2 and uploads the `PleksAmp-apk` artifact.
3. Tag a version (for example `git tag v3.1.0 && git push --tags`) to automatically publish a GitHub Release with `app-debug.apk` attached.

## Sideloading onto Google TV

1. On your Google TV box, open **Settings > System > About** and select **Android TV OS build** 7 times to enable **Developer options**.
2. Enable **USB debugging** / **Wireless debugging** under **Settings > System > Developer options**.
3. Connect with `adb` and install the APK:
   ```bash
   adb connect <tv-ip>:<port>
   adb -s <tv-ip>:<port> install -r app-debug.apk
   adb -s <tv-ip>:<port> shell monkey -p com.amptv.plex -c android.intent.category.LEANBACK_LAUNCHER 1
   ```
   *(When building locally, `./scripts/sideload.sh <tv-ip>` is also included.)*
