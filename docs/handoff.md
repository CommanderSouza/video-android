# Handoff

Written by a Duet session on 2026-12-28, for Claude Code on Ricardo's machine. The app is new and has **never run on a
phone**: everything below was built, tested on the JVM and looked at as pictures, and a first test build played a video on an emulator.
It follows Escale's `docs/handoff.md`, `docs/look.md` and `docs/integrations.md`. Escale's side is on its own branch
`duet/video`, with `docs/handoff-video.md`.

## Before the first release

1. Make a release key: `~/.secrets/video-android.jks` (alias `video`) and `~/.secrets/video-android.pass`. Build and
   check that `assembleRelease` is signed.
2. Put the SHA-256 of its certificate into Escale's `CompanionApp.Video`, where it is empty now. Until then a release
   Escale does not see Video; a debug Escale and a debug Video, signed with the same key, already see each other.
3. `tools/release.fish` was adapted from Echoppe's and never run. It expects the repository on Disroot, Codeberg and
   GitHub.

## How it is built

- `core/` is plain Kotlin without Android: names, the library, what was watched, the queue, tracks, WebDAV and M3U.
  Nearly all rules are there, with tests.
- `android/Player.kt` is the only one that talks to mpv: one object for the whole app, so that sound goes on without a
  screen. It keeps its own queue and opens one file at a time with `loadfile` and options for that file. `keep-open` makes
  mpv stop at the end, and `eof-reached` says so.
- `PlayerActivity.kt` holds the surface, small window, brightness, volume and keys; `PlayerScreen.kt` and `Panels.kt` draw over it;
  `Gestures.kt` reads fingers; `Session.kt` is the media session, the notification and the foreground service.
- `Store.kt` keeps settings, history, playlists and places as JSON in `files/data/`, and reads the media store.
- mpv comes ready-built from Maven Central (`io.github.marlboro-advance:mpv-android`, arm64 in the release, about 38 MB).
  Its native code finds Java classes by name: `app/proguard-rules.pro` keeps them, and has to when the library is updated.
- mpv reads `files/mpv.conf`, `input.conf`, `scripts/` and `fonts/`; the settings page "mpv" edits them.

## Choices

- Own screens and code. From mpvEx come the ideas and many of the options given to mpv, not its code.
- No client for SMB or FTP. Escale's shares are in Android's folder picker, and a picked folder is a place here.
- "All files" is optional. Without it, Android asks before each delete or rename, and subtitles beside a video are not
  found by themselves.
- The next part of a series is offered only for names that look like one, never for the camera's clips.
- A video counts as watched at 95 %, or in the last minute of anything over 20 minutes.
- A password for WebDAV goes only to the very server of the place, redirects are not followed with it, and it is
  encrypted with a key of the phone.
- Escale can see what is unfinished and search the library while "Share with Escale" is on. Hidden folders stay out.

Left out: copying and moving files, an editor for the player's buttons, certificates of one's own, SMB and FTP.

## What was checked, and how

- Unit tests, and pictures of every screen in light and dark, with roundness 0 and 24 (`app/src/test/screenshots`). The
  player is always dark. Dialogs, menus, the small window and the notification were not drawn.
- The release build with R8 goes through, and the classes mpv looks for are still in it. It was not started.
- What `Player.kt` sends to mpv was sent to a desktop mpv 0.37: options, `loadfile` with its options, tracks, chapters,
  seeking, adding subtitles, screenshots, the end of a file and a missing file. The one refused, `audio-set-media-role`,
  is newer than 0.37. The app has mpv 0.41, so the options of Android and those renamed since are only looked up in its library.
- WebDAV against a small server in the tests, without a login. Nextcloud itself was never asked.

## Test build 1, 2026-12-31

He asked for APKs to try: `video-test-1.apk`, the debug build `local.video.android.debug` with Android's debug mode off, as that makes an app slow, signed with a key made for the test (`adb run-as` needs a normal debug build,
and one signed with another key goes on only after this one is removed). It follows **the Escale he has
at home**, 0.27.0: `EscaleTheme.kt` is the copy of Camera and Files, in which a debug app asks the Escale that is the home screen. A release asks as before; take it into Escale's reference copy, or drop it here.
That Escale knows nothing of this app yet, so its widgets and search wait for `duet/companions`. Besides, a row without an action no longer swallows taps (`Line` in `Look.kt`), which Files had on a phone. All tests of the app passed again.

Started for the first time, on an emulator (Android 16, x86-64, very slow). It plays an mp4 with mpv: picture, sound, turning to the side, leaving, and then *Continue watching* with its picture and the time left. The debug build on x86-64; real files, the video chip and the
release build are still to try.

## Test on the phone, in this order

1. **Playback.** An mp4 from the camera, an mkv with several tracks, a 4K HEVC file. Picture, sound, colours, "By the video
   chip" under Details. Turn the phone, lock it and unlock it, leave and come back: the picture has to return each time.
2. **The release build**, the same: R8 may break what a debug build does well.
3. Leaving: small window (its buttons, its cross, back to full), sound alone, the notification's buttons, a headset
   button, pulling out the headphones, a call, another app that starts to play. Swipe the app away while sound runs.
4. Watch some of a video, close it, open it again: same place, same tracks. End an episode: the next one starts, in the same
   languages. "Continue watching" and its pictures.
5. Gestures: each of them, also near the screen's edges where Android's own back gesture is; locking; the picture
   while searching, in a long file.
6. Subtitles: inside the file, beside it (with and without "All files"), added by hand, two at once, own font, look, timing.
7. Delete and rename, with and without "All files", on a file that may go. Without it, Android's question has to come, and "no" has
   to change nothing.
8. Places: a USB stick, a share from Escale, Nextcloud with an app password, a wrong password, a server that is off.
   Seek in a film there.
9. Links: an https video, a live stream (m3u8), an M3U list; "Open with" and "Share" from Files and a browser.
10. Settings: Anime4K, new renderer, Vulkan, smoother motion, level sound, louder than the phone. A Lua script. A font.
11. A big library (thousands of files): scrolling, and how fast pictures come.
12. With Escale: the widget, the search, a tap on each, "Share with Escale" off, colours and corners.

## Look at first in a review

1. `android/Player.kt`: opening and closing, `attach`/`detach` of the surface, and events that come late for an earlier file.
2. `android/Session.kt`: Android 14 to 16 are strict about foreground services that start from the background.
3. `android/PlayerActivity.kt`: the ways out of the small window, and what other apps may send in an intent.
4. `android/Store.kt`: `delete` and `rename`.
5. `android/Places.kt` and `Secrets.kt`: who gets a password.
6. `android/ShareWithEscale.kt` and the manifest: what is open to other apps.
