![Build & Test](https://github.com/kimptoc/MyMediaPlayer/actions/workflows/build.yml/badge.svg)

Basic media player for use with android auto

## Screenshots

Shown with made-up songs, using the [demo mode](#demo-mode).

<p>
  <img src="docs/screenshots/songs.png" width="240" alt="Songs tab with the current track highlighted">
  <img src="docs/screenshots/now-playing.png" width="240" alt="Now Playing with album art and playback controls">
  <img src="docs/screenshots/playlists.png" width="240" alt="Playlists tab with the user's own and automatic playlists">
</p>
<p>
  <img src="docs/screenshots/songs-landscape.png" width="736" alt="Songs tab in landscape">
</p>

In Android Auto:

<p>
  <img src="docs/screenshots/android-auto-home.png" width="360" alt="Android Auto home screen with Playlists, Genres, Decades, Albums, Artists and Songs">
  <img src="docs/screenshots/android-auto-now-playing.png" width="360" alt="Android Auto Now Playing with album art and playback controls">
</p>
<p>
  <img src="docs/screenshots/android-auto-playlists.png" width="360" alt="Android Auto list of the user's own and automatic playlists">
  <img src="docs/screenshots/android-auto-genres.png" width="360" alt="Android Auto list of genres">
</p>

DEV NOTES

Test by connecting real phone to PC using USB and run the desktop head unit to mimic in car UI.


cd $HOME/Library/Android/sdk/extras/google/auto
./desktop-head-unit --usb     # Scans USB; add --usb=DEVICE_ID if multiple

### Download the app

Each push to `main` that passes its tests makes a phone APK, kept for 3 days. Open the newest run in
[Build & Test](https://github.com/kimptoc/MyMediaPlayer/actions/workflows/build.yml?query=branch%3Amain+event%3Apush)
while signed in to GitHub, and download it from the run's summary.

This is the `phone` build: the debug build's features without unused code, so it's much smaller. You
can't attach a debugger to it. To install the same build from your computer, run
`./gradlew :mobile:installPhone`.

It's signed with the Android debug keystore stored in the `SIGNING_KEYSTORE_BASE64` repository secret.
Android only installs an update signed with the same key as the installed app, so use the keystore from
the computer that installed it. On that computer:

```
base64 < ~/.android/debug.keystore | gh secret set SIGNING_KEYSTORE_BASE64 --repo kimptoc/MyMediaPlayer
```

Never commit the keystore: anyone who has it can sign an update to your app. Without the secret, builds
still run but have no APK to download.

### Demo mode

Debug and `phone` builds can show made-up songs, albums and playlists instead of your own, for taking
screenshots. Pause any music first, then turn it on:

```
adb shell am broadcast --include-stopped-packages -n com.example.mymediaplayer/com.example.mymediaplayer.shared.DemoModeReceiver --ez on true
adb shell am force-stop com.example.mymediaplayer
adb shell am start -n com.example.mymediaplayer/.LauncherActivity
```

The first command should answer `Demo mode is on from the next start`. To go back to your own
library, run the same three commands with `--ez on false`.

- The switch only takes effect when the app next starts, hence the `force-stop`. After that it
  stays on, also when Android Auto starts the app by itself, until you turn it off.
- Your library, playlists, favourites, play counts and settings aren't touched: demo mode keeps
  its own copies of those files, all named `demo...`.
- Turning it on from your own library gives you a fresh demo. If it's already running, the demo is
  kept as it is: turn it off and on again to reset it.
- The songs really play, but are silent. Voice announcements are off, and you can't pick folders
  or create, rename or delete playlists.
- New code that saves something must name its file through `StorageProfile.name(...)`, or demo
  mode would share it with the real app.



