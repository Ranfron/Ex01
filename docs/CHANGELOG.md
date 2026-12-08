# Changelog

Versions 1.7.0 to 1.16.0 were written and checked in this project's working files. Since 1.20.1 the code compiles
on GitHub Actions (the `build-apk` job); 2.0.0 is the first version in which the release build goes all the way through.

## 2.0.1
The 2.0.0 release build went through, but the app closed itself right after it was opened. No crash log was available, so this
version does two things: it makes sure the reason is shown next time, and it removes the most likely causes.
- New: **crash screen**. When the app stops, a screen "Explorer Pro stopped" opens (in its own process, so it still works when the
  main process is dead) with the full error text, and Copy / Share / Close buttons. The crash handler is now installed in
  `Application.attachBaseContext`, before the system's own start-up helpers (WorkManager and others), so a failure while the app
  starts up is caught as well. The crash screen uses only plain Android views and does not start the app's normal start-up.
- Hardening: the start-up steps that are not essential (app lock hook, theme, language, backup schedule) are each wrapped, so a
  failure in one of them no longer ends the whole app. The problem is kept as a report and offered at the next start.
- Build: **R8 is now off by default for the release build** (`isMinifyEnabled` / `isShrinkResources` follow `-Pminify`). 2.0.0 was
  the first time an R8-minified build of this app was ever made, and an immediate close after install is the typical sign of
  something R8 renamed or removed. The APK is larger without it. Once a minified build is shown to open and work (the crash
  screen will tell if not), switch it on with `./gradlew assembleRelease -Pminify=true`; the keep rules from 2.0.0 are ready.

## 2.0.0
This version joins the two lines of work: the file-manager features of 1.4 to 1.6 (junk cleaner, storage analyzer, app lock,
tar / tar.gz, encryption, better editor, organize, shred, compare, hex viewer, picture tools, background music, auto refresh)
and the network, transfer, backup, sync, nearby, root, terminal and design work of 1.7 to 1.20. Nothing was removed.
- Fix: **the release build stopped in R8** (`minifyReleaseWithR8`: "Missing classes detected"). The SMB library's event bus mentions
  `javax.el.*` and the SSH library's ed25519 helper mentions `sun.security.x509.X509Key`; neither exists on Android and neither
  is ever reached. `proguard-rules.pro` now says so with `-dontwarn` (plus the usual optional extras of these libraries), and keeps
  `net.engio.mbassy.**` and `net.i2p.crypto.eddsa.**` whole, because both find their own classes by name at run time.
- New: **FTP network locations**. `Protocol.FTP` next to SMB, SFTP and WebDAV, with its own `FtpFileSource`: browse, open, rename,
  delete, new folder, upload and download, resume of interrupted downloads, and it works with Transfers, backups and two-way sync.
  Tested against a real FTP server (listings by MLSD and by LIST, resume, a download stopped early, folder trees both ways).
- New: **search inside files**. A checkbox in the search filters looks for the typed words (or `re:` expression) in text files up
  to 5 MB and shows the first matching line.
- Fix: the unit test `SimilarImagesTest.onlyClosePicturesAreGrouped` was wrong, not the code: its third picture differed from
  the first in a single bit, so it was (correctly) put in the same group. It now differs in all bits. All 65 unit tests pass.
- Cleanup of compiler warnings: `StorageScan` no longer assumes the smallest-file queue is non-empty; two needless `?.` removed in
  `SyncPlanner` (the compiler had already proved `before` is not null there); the one deprecated lock-screen call in `AppLock`
  is marked, with the reason.

## 1.20.1
- Fix: the release build failed to compile. Changes: 7z extraction now reads each entry's own stream; the SFTP host-key checker implements the method the newer sshj library requires; the process redirects use /dev/null instead of a Java 9 constant; EXIF GPS and ISO are read by their standard tag names.

## 1.20.0
- APK details in the properties dialog: signing certificate fingerprint (SHA-256), number of permissions requested, and the sensitive ones listed by name.
- Tests for the fingerprint (checked against the known SHA-256 of "abc") and the sensitive-permission list.

## 1.19.0
- Equalizer for songs in the background and for videos: on/off, presets, and one slider per band. Settings are kept between launches. Uses Android's own equalizer effect; phones without one are told so.
- Terminal: a simple command line inside the app. Commands run as ExplorerPro (never as root), "cd" changes the folder, the arrows bring back earlier commands, and a long command can be stopped or times out after 60 seconds. It is line-based: no colours, no cursor keys, no full-screen programs.
- Tests for the equalizer math and the terminal logic (folder changes, command history).
- Fix: the terminal runner used an annotation that Kotlin does not allow on a local variable. Replaced with an atomic flag.

## 1.18.0
- Video screen with its own controls: play/pause, previous and next, a seek bar with the time, and a speed chip. The controls fade while the video plays and come back on a tap.
- "Continue from ..." chip when a video resumes from its saved place.
- Songs show their album cover on the video screen.
- Image viewer: a panel under the picture with its name, date and size, and a filmstrip of small pictures to jump between.
- Pictures fade in when the next one is shown (turned off when the system has animations disabled).
- Mini player at the bottom of the main screen while a song plays in the background: cover, title, artist, play/pause and next. Its colour comes from the cover.
- The music state now carries the artist and the cover.
- Colour helper for cover-based tints, with tests.

## 1.17.0
- Videos carry on from where they were left, even after the app has been closed.
- Speed for videos and songs (0.5x to 2x), kept between launches.
- Sleep timer for videos and songs: 15, 30 or 60 minutes, or when the current song ends.
- "About this file" for pictures (date, camera, exposure, aperture, ISO, focal length, size and the place on a map) and for videos and songs (length, picture size, bit rate, type).
- Slideshow in the picture viewer: the next picture every 4 seconds.
- Songs in the background show their album cover in the notification.
- Similar photos: pictures in DCIM and Pictures that look alike are grouped (average hash, tested).
- Hinglish and Hindi strings for all of this.

## 1.16.0
- Crash reports are saved on the phone and offered once, on the next start. Nothing is sent without a choice.
- Every copy (upload, backup, sync) is checked by its size after it is written. A copy that cannot be confirmed is retried.
- One tested retry rule for the transfer queue (`RetryPolicy`), instead of rules spread through the code.
- One naming rule for copies that clash ("photo (2).jpg"), with tests.
- Names with slashes, "..", or control characters are refused when a network folder is created or renamed.
- Old sync conflict copies (older than 30 days) are removed at the end of a sync run.
- Home storage tiles say what they open, for screen readers.
- Hinglish and Hindi strings for the crash report and the tiles.
- Ignore rules for build output and local settings. Signing keys are kept out of git.

## 1.15.0
- Two-way sync with a preview, a saved state per pair, conflict copies in `.sync-conflicts`, and deletions off by default.

## 1.14.0
- Root access keeps one `su` shell open for the session. It is reopened by itself if it dies.
- A `test` job in the GitHub Actions workflow runs the unit tests and the colour contrast check.

## 1.13.0
- Root access to the whole phone: read-only by default, system partitions protected, every path quoted for the shell.

## 1.12.0
- 7z archives can be browsed, opened and extracted.
- "Find on Wi-Fi" in Network locations looks for NAS boxes, PCs and servers on the same network.
- Nearby share: six-digit PIN from a secure random source, lock after five wrong PINs, sender checks the PIN first.
- Unit tests for the pure logic (subnet maths, PIN lock, path rules).

## 1.11.0
- Nearby share: phones on the same Wi-Fi find each other and send files, with a PIN.

## 1.10.0
- Storage at a glance in the drawer: a bar by file type and a tile per type. Counts are saved between launches.
- Hinglish and Hindi strings for the screens added since 1.7.

## 1.9.0
- Six accent colours and "match my wallpaper" on Android 12 and newer.
- File types have their own colours, tuned for light and dark mode, and checked for contrast.

## 1.8.0
- Transfer queue: pause, resume, cancel, retry, and resume of partial downloads. Runs as a foreground service.
- Scheduled backups of a phone folder to a saved connection. Only new and changed files are copied; nothing is deleted.

## 1.7.0
- Network locations: SMB, SFTP and WebDAV, with a common file interface for the phone and the network.
