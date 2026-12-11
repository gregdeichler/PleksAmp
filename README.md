# AmpTV — TV-First Plexamp for Google TV

A native Android TV (**Kotlin + Jetpack Compose + Media3 ExoPlayer**) Plex music client built from the ground up for speed on modest Google TV cable boxes (like the **Verizon Fios TV+ / Google TV box**) and a living-room celebration of music.

## Features

- **Zero-Typing Plex Login & Plex Home Switching:** Sign in via `plex.tv/link` 4-character PIN, auto-probe for the fastest direct LAN Plex connection, and switch between Plex Home profiles (including PIN-protected accounts) with a TV D-pad PIN pad.
- **Tuned for Fios Cable-Box Hardware:** Pure native Compose UI (zero JS bridge), Room SQLite cache-first Home & Library loading, and a 2GB-RAM-friendly Coil 3 artwork cache.
- **Gapless Lossless Audio + ReplayGain:** Media3 `ExoPlayer` with a custom `ReplayGainAudioProcessor` applying Plex's per-track `gain`/`peak` loudness leveling plus live `/:/timeline` scrobbling.
- **Living-Room Now Playing:**
  - Full-bleed dynamic color palette extracted from album artwork
  - Real-time **Audio Visualizer** (24-band **Spectrum Bars** or **Ambient Pulse**, computed directly from Media3 PCM without mic permission)
  - High-res audio chain badge (`FLAC • 24-bit / 96kHz`)
  - Interactive **5-Star Rating** synced to Plex
  - **Track Radio** (Sonic Analysis `/nearest`), **Up Next** queue drawer, and auto-scrolling **Synced Lyrics** (`LRC`)
  - **OLED-Safe Auto-Ambient Mode** (triggers after 60s of idle playback with gentle anti-burn-in drift)
- **Full Plexamp Discovery:** Home Hubs, Albums, Artists (with Top Tracks & Artist Radio), **Playlists**, **Plex Stations**, **Mood / Style / Decade Radio**, **Sonically Similar Albums**, and instant TV search.
- **Mini Player & Remote Keys:** Persistent bottom mini-player across browse screens plus full hardware Play/Pause, Next, Previous, Fast-Forward, and Rewind remote key support.

## Building via GitHub Actions (No Local Android Studio Needed)

1. Push this folder to a new GitHub repository (`main` branch):
   ```bash
   git init
   git branch -M main
   git add .
   git commit -m "Initial AmpTV release"
   git remote add origin git@github.com:<your-username>/amptv.git
   git push -u origin main
   ```
2. Open the **Actions** tab on GitHub — the **Build AmpTV Android TV APK** workflow automatically compiles the APK with JDK 17 + Gradle 8.10.2 and uploads `AmpTV-google-tv-apk`.
3. Tag a version (`git tag v1.0.0 && git push --tags`) to automatically publish a GitHub Release with the APK attached.

## Sideloading onto Your Verizon Fios Google TV Box

1. On the Verizon Fios Google TV box, go to **Settings > System > About** and click **Android TV OS build** 7 times to enable **Developer options**.
2. Go to **Settings > System > Developer options** and enable **USB debugging** (and **Wireless debugging** if present).
3. Find the box's IP address under **Settings > Network & Internet** (e.g. `192.168.1.42`).
4. Install `adb` on your Mac (`brew install android-platform-tools`), then sideload the downloaded APK:
   ```bash
   adb connect 192.168.1.42:5555
   adb -s 192.168.1.42:5555 install -r app-debug.apk
   adb -s 192.168.1.42:5555 shell monkey -p com.amptv.plex -c android.intent.category.LEANBACK_LAUNCHER 1
   ```
   *(If building locally with Android Studio/Gradle, you can also run `./scripts/sideload.sh 192.168.1.42`.)*
