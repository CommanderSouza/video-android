# Video

Video plays the films, series and clips on the phone, on a server and on the web. It uses [mpv](https://mpv.io), so it
plays about everything, and was made after [mpvEx](https://github.com/marlboro-advance/mpvEx). It takes its colours,
corners and look from [Escale](https://github.com/CommanderSouza/escale) when that is the launcher, else from the phone.

<img src="docs/screenshot.png" alt="Video: the start page, all videos, the player and its subtitles" width="900">

## Features

- **Continue watching**: each video goes on where it was left, with its languages and timing, and after an episode comes
  the next one. Escale shows the same list in a widget, and finds videos in its search.
- **The library**: folders, all videos as rows or pictures, search, playlists, what is new and what was watched. File
  names of releases become titles. Files can be shared, renamed and deleted.
- **Places**: folders from Android's picker (a memory card, a USB stick, the network shares of Escale), WebDAV servers
  such as Nextcloud, links, live streams and M3U lists.
- **Gestures**: double tap to jump, hold to go faster, swipe through the video and for brightness and volume, pinch to
  zoom. A picture shows the frame under the finger. The screen can be locked.
- **Subtitles**: two at once, own files, timing, languages by order, fonts, colours, size and height.
- **Sound**: tracks, own files, timing, louder than the phone, even loudness; it goes on in the background with a
  notification, or in a small window.
- **Picture**: size and shape, brightness and colours, debanding, smoother motion, Anime4K, mpv's new renderer, Vulkan.
- **Also**: chapters, own marks, repeating a part, single frames, screenshots, a sleep timer, a button that skips
  openings and credits, keyboards and remote controls, and mpv's own settings, keys, Lua scripts and statistics.
- Other apps can hand over a video the way they do for mpv and MX Player.

Left out: a client for SMB and FTP (Escale's shares are in Android's folder picker), servers with certificates of their
own, copying and moving files, and an editor for the player's buttons.

## What it may do

- **Videos**: to find them. Picking a few is enough.
- **All files**, only if you allow it: to find subtitles beside the videos, and to rename and delete without a question
  from Android each time.
- **Network**: only for the servers and links that you open. There are no trackers and no accounts.

Passwords of servers are encrypted with a key of the phone's hardware, and go to nobody but the server they are for.

## Build

```sh
mise exec -- gradle testDebugUnitTest assembleDebug
```

`gradle :app:recordRoborazziDebug` draws the screens into `app/src/test/screenshots`. `fish tools/release.fish` publishes the
version in `app/build.gradle.kts`, signed with the key in `~/.secrets/`. The release is for arm64 phones; the debug build
also runs on an x86-64 emulator.

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).

## Credits

Thanks to these open source projects:

- [mpv](https://github.com/mpv-player/mpv) (GPL-2.0-or-later) and [FFmpeg](https://ffmpeg.org) (GPL-3.0-or-later, as built here):
  they do the playing.
- [mpv-android](https://github.com/mpv-android/mpv-android) (MIT): how mpv runs on Android. Its library comes from
  [the build](https://central.sonatype.com/artifact/io.github.marlboro-advance/mpv-android) by the author of mpvEx.
- [mpvEx](https://github.com/marlboro-advance/mpvEx) (Apache-2.0): the model for what this app can do, and many of the
  options it gives to mpv.
- [Anime4K](https://github.com/bloc97/Anime4K) by bloc97 (MIT): the shaders in `app/src/main/assets/shaders`, unchanged.
- [OkHttp](https://github.com/square/okhttp) (Apache-2.0): the network of the library.
- [Jetpack Compose and Material 3](https://developer.android.com/jetpack/androidx) (Apache-2.0): the interface.
- [Material Symbols](https://github.com/google/material-design-icons) (Apache-2.0): the icons.
- [Kotlin coroutines and serialization](https://github.com/Kotlin) (Apache-2.0): background work and JSON.
