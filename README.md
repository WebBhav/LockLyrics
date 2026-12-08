<p align="center">
  <img src="app/src/main/res/drawable/img_album_placeholder_1796494502061.jpg" width="120" height="120" />
</p>

<h1 align="center">LockLyrics</h1>

<p align="center">
  Word-by-word, synced lyrics for <strong>any music app on Android</strong>, shown over your lock screen in 3D.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-1DB954?style=flat&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-1DB954?style=flat&logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose" />
  <img src="https://img.shields.io/badge/Use-Personal-535353?style=flat" alt="Personal use" />
</p>

---

LockLyrics doesn't play music itself. It reads the now-playing information your music app already shares with Android, fetches time-synced lyrics, and shows them full-screen, even when the phone is locked. It works with free, ad-free, local and streaming players alike, as long as the app publishes standard media controls.

> Personal project, inspired by the Needle lyrics app on desktop. Not affiliated with Needle, Spotify or any music service.

## ✨ Features

- **Works with any player.** Reads the Android media session, so no special integration is needed. Choose which apps LockLyrics follows with a per-app allowlist.
- **Word flow in 3D.** Several words are on screen at once, flying in from a vanishing point toward you, with depth of field, a soft glow, optional tilt parallax and a light burst of depth dust.
- **Lock-screen view.** A full-screen view over the lock screen that keeps the screen awake while music plays, plus a lyric notification.
- **Moving edge glow.** A travelling arc of light follows the screen border and always covers at least two sides.
- **Landscape layout.** Clock on the left, lyrics on the right.
- **Tap for controls.** Tap the lock-screen view to reveal play/pause, previous/next track, a seek slider, plus and minus 10 seconds, previous/next lyric line, lyric timing and a retry button. The panel hides itself after a few seconds.
- **Timing per song.** Nudge lyrics earlier or later for one song without affecting the others.
- **Lyrics with a fallback.** Tries [LRCLIB](https://lrclib.net) first, then a second source if nothing is found. Results are cached on your phone.
- **Clean text.** Brackets, section tags like `[Chorus]`, stray symbols and emoji are removed before display.
- **Spotify-inspired theme.** Dark and light palettes with green accents, and a short animated start-up.
- **Crash report card.** If the app ever crashes, the next launch shows the error text so you can copy it.

## 📱 Requirements

- Android 8.0 (API 26) or newer. Built and tested on Android 13.
- A music app that publishes a media session (almost all do).
- Internet access to fetch lyrics. Cached lyrics work offline.

## 📥 Install

1. Open the [Releases page](../../releases) on your phone and download **`LockLyrics-Stable.apk`** from the latest release.
2. Tap the file to install. Allow "Install unknown apps" for your browser if Android asks.
3. If Android says "App not installed" when updating, uninstall the old version first.

## ⚙️ First-time setup

1. **Allow restricted settings** (Android 13 and newer, sideloaded apps): Settings, Apps, LockLyrics, the three-dot menu, then *Allow restricted settings*.
2. Open LockLyrics and grant **Notification Access**. This is how Android lets an app read what other apps are playing.
3. Allow **notifications** when asked.
4. Optional, for reliability: exempt the app from battery optimisation, and enable autostart on phones that need it (Xiaomi, Oppo, Realme, Vivo, Samsung and others). The Setup card in the app links to the right screens.
5. Play a song and lock the phone. If the full-screen view doesn't open by itself, tap the lyric notification.

## 🧠 How it works

```
Any music app --(MediaSession)--> NotificationListenerService
                                      |  title, artist, album, duration, position
                                      v
                              Lyrics repository --> LRCLIB, then fallback source (+ Room cache)
                                      |  synced LRC lines
                                      v
                    Sync engine (position -> current line and word)
                                      v
              Lock-screen activity and notification (Jetpack Compose)
```

- **Detection:** a `NotificationListenerService` reads active media sessions and listens for metadata and playback changes.
- **Lyrics:** LRC text is parsed into timed lines, then split into words with timing proportional to word length. Results are cached in Room.
- **Sync:** the live position is estimated from the last reported position, elapsed time and playback speed, and a per-song offset is applied.
- **Display:** a show-when-locked activity draws the lyrics and effects in Compose.

## 🛠️ Build from source

Built with Kotlin, Jetpack Compose, Coroutines, Room and DataStore.

```bash
./gradlew testDebugUnitTest assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Cloud builds

`.github/workflows/build.yml` builds the app on GitHub Actions on every push to `main`. To publish a release, push a tag that starts with `v`:

```bash
git tag v1.0
git push origin v1.0
```

The build is then attached to that tag's release as `LockLyrics-Stable.apk`.

## ⚠️ Known limitations

- Lyrics can be wrong for remixes, live versions and songs with unusual titles.
- Seeking and the seek slider only work if the music app allows it through its media session.
- Android restricts apps from starting activities in the background. The lock-screen view is launched through a full-screen notification, so on some phones you may need to allow full-screen notifications or tap the notification.
- Some phone makers aggressively stop background apps, which can interrupt lyrics.
- Word timing is estimated from line timing, so it is approximate.
- Unit tests run on a desktop JVM and cannot catch every Android-only runtime error.

## ⚖️ Lyrics and copyright

Lyrics come from third-party services and are copyrighted by their owners. This project is for personal use. If you redistribute it, check the terms of the lyric services you use.

## 🧰 Troubleshooting

| Problem | What to try |
| --- | --- |
| Notification Access toggle is greyed out | Allow restricted settings (see First-time setup) |
| Nothing shows when music plays | Check Notification Access, and that your music app is allowed in the app list |
| Lyrics are early or late | Tap the lock-screen view and adjust lyric timing for that song |
| No lyrics found | Use Retry in the controls, or try another version of the song |
| Lock-screen view doesn't open | Allow full-screen notifications, turn off battery optimisation, or tap the lyric notification |
| App crashes | Reopen it, copy the text from the crash card, and open an issue |

## 👤 Author

**[Vaibhav Singhal](https://vaibhav-singhal.netlify.app/)**

Built to make listening more immersive: every word of the song, right on time, on your lock screen.

<p align="center"> <img src="https://komarev.com/ghpvc?username=WebBhav&label=Profile%20views&color=1DB954&style=flat" alt="Profile Views" /> </p>

---

<p align="center">
  <strong>LockLyrics</strong><br/>
  Every word, right on time.
</p>
