![Build & Test](https://github.com/kimptoc/MyMediaPlayer/actions/workflows/build.yml/badge.svg)

Basic media player for use with android auto

## Screenshots

The phone app, shown with made-up demo songs.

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
  <img src="docs/screenshots/android-auto-genres.png" width="360" alt="Android Auto list of genres">
</p>

DEV NOTES

Test by connecting real phone to PC using USB and run the desktop head unit to mimic in car UI.


cd $HOME/Library/Android/sdk/extras/google/auto
./desktop-head-unit --usb     # Scans USB; add --usb=DEVICE_ID if multiple



