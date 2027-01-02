# Changelog

Versions 1.7.0 to 1.16.0 were written and checked in this project's working files. Since 1.20.1 the code compiles
on GitHub Actions (the `build-apk` job); 2.0.0 is the first version in which the release build goes all the way through.

## 4.0.0

- New start page with category icons, storage cards and recent files, and a Clean page.
- Mi-style storage screen with a coloured ring.
- Everyday and advanced modes, so expert tools stay out of the way.
- Selection on the Home page: share, copy, move and delete.
- Photos and videos: a short swipe or flick changes to the next one, and the picture follows the finger.
- Menus have icons and are ordered by how often they are used; new-item sheet; softer dialog motion.
- Every other screen: sliding transitions, lists that rise in and bounce, and larger pictures on empty screens.
- Glass look: floating navigation pill that hides while scrolling, colour-changing glow, glass cards, shimmer loading.
- New rounded icons, labelled navigation, roomier rows and wider grids on large screens.
- One rounded icon family on every screen, and 48dp touch targets.
- Video player: double tap to skip, hold for 2x, swipe for brightness and volume, ambient glow, new seek bar.
- Floating glass mini player with a turning cover and swipe; page glow on other screens; ambient glow behind photos.
- Video player on ExoPlayer: EAC3/AC3/DTS sound, audio track and subtitle choice, 0.5x to 4x speed.
- Compact lists and grid; player screenshot, A-B repeat, night mode, mirror/flip, queue; video lengths.
- The phone's own font everywhere, like the built-in apps.
- One compact text-size scale on every screen.
- Long file names wrap onto two lines.
- Storage analyzer: a colourful disk map with readable names, and category cards with share bars.
- Skipping works again in the player; back returns to the Videos or Images screen; video information box; player icons and seek bar.
- MKV files without an index can be skipped; every video on storage is listed; the decoder button shows the choice.
- Videos and photos open at once; the whole-storage check runs behind and is reused for a minute.
- Motion: press springs, page and folder transitions, list bounce, search glow, player ambient glow.

## 3.39.2
- Unit-test fixes (no app behaviour change): a path like "/etc/passwd" is relative to the shared storage (so it stays
  inside it); the vault round-count tests ask for the PBKDF2 format explicitly, since new files use Argon2id; a
  nullable-receiver warning in a test.

## 3.39.1
- Build fix: an unescaped apostrophe in a new string ("app's") broke the resource step (`apk_notice`). All string
  resources are now escaped (apostrophes, double quotes, backslashes). No behaviour change.

## 3.39.0
- **Remote audio and video play as a stream** from the remote folder (SFTP, SMB, WebDAV, Google Drive, ...): seekable,
  no full download first. Other files still download as before.
- **Tags of several songs at once**: a field that differs shows empty with "Different in the selected songs"; a value typed
  there goes to every song. Saving is all-or-nothing: if one song fails, the ones already written are put back.
- **File assistant, more tools**: search text inside files, file info, copy, delete (for good, with a question first),
  write a text file (asks before replacing), list an archive, extract an archive. Every change asks first.
- **Bundle install copies the OBB files with checks**: the checked copy (size and CRC, rollback on failure) is used first;
  unusual names fall back to the manifest's targets as before.

## 3.38.0
- **Audio and video inside an archive play from the archive, and can be sought.** They are served by a small HTTP server on
  127.0.0.1 (one random token per stream; Range requests answered, so the player can jump). Nothing is extracted in full any
  more for media in an archive. Other entries still open from a cache copy. Info and Cast say that the item must be on the phone.
- The same server can serve any file source (remote or archive) to the player; remote profiles are not wired to it yet.

## 3.37.0
- **Archives as a working folder**: inside an archive (ZIP, TAR, 7z) you can now paste (copy or move) files in, delete,
  rename and create files and folders. Copy and move run on the job screen with progress and can be cancelled. The
  archive is rewritten once for a whole paste. RAR stays read-only, and the app says so.
- A clash in an archive replaces the old entry (an archive cannot hold two names); Skip leaves the clashing items out.

## 3.36.0
- **Archives as folders, for ZIP, TAR, 7z and RAR**: browse, read, add, make folders, delete and rename inside an archive
  through the same file interface as the remote sources. Stored ZIP and uncompressed TAR entries are read with a real seek;
  other entries are extracted once to a cache and removed when the source is closed. Writes go through the archive editor
  and report progress to the job's ticker. RAR is read-only.

## 3.35.0
- **Vault: fingerprint or face unlock** (Wize's vault unlock, with androidx.biometric). Turn it on in the vault menu after one
  check; the vault then asks for a strong biometric each time, and the PIN, pattern or password stays as the fallback. The
  biometric key is lost when the enrolled fingerprints or face change, and the unlock then has to be turned on again.
- **Archive as a folder (read-only)**: a ZIP file can be browsed as a folder tree through the same file interface as the
  remote sources (folders, sizes, dates, reading, cached index). Changing an archive still goes through Archive edit.

## 3.34.0
- **XAPK, APKS and APKM signing** (Wize's bundle signing): every APK inside is re-signed with ExplorerPro's key; the manifest,
  OBB files and other payload are copied byte for byte; the result is checked again before it is kept.
- **OBB (data) install**: copies the expansion files of a bundle into Android/obb/<package> with size and CRC checks, and a
  rollback if anything fails. Android may refuse that folder on newer versions; then nothing is changed.
- **Music tags: cover art** can be chosen (up to 4 MB) and removed, and is verified after writing. Ordo Music's approach.
- **File assistant** (menu "AI file assistant"): an AI service (the one set in Settings) can look at folders, read small text
  files, find names, and create folders, move and rename items. Every change asks first; the last move or rename can be undone.
  The assistant cannot leave the shared storage, and cannot change other apps' folders (Android/data, Android/obb).
- Fixed: the music tag import path for jaudiotagger's ID3 version (tag.reference), taken from Ordo's code.

## 3.33.0
- **Vault keys with Argon2id**: new encrypted files (EPR2) use Argon2id (32 MB, 3 passes), a memory-hard key
  derivation as Wize's vault uses. Files encrypted before (EPR1, PBKDF2) still open and are never changed.
  Each file is still encrypted in 64 KB pieces with AES-256-GCM.

## 3.32.0
- **APK signing and checking** (selection menu "Check or sign APK", single .apk files). "Check signatures" shows the
  schemes (v1, v2, v3), the signer fingerprint and any errors. "Sign a copy" signs with ExplorerPro's own key and checks
  the result before keeping it as "<name>-signed.apk". The key is made on first use; its password is stored encrypted with
  the Android Keystore. Uses apksig-android 4.4.0 (AOSP apksig port), the version Wize uses.

## 3.31.0
- **Music tag editor** (selection menu "Edit tags", for mp3, flac, ogg, m4a, m4b, mp4 files): title, artist, album, album
  artist, track, track total, disc, year, genre and lyrics. Only changed fields are written, numbers and years are checked
  before saving, the new tags are read back and verified, and Undo is offered after a save. Ported from Ordo Music
  (jaudiotagger, LGPL-2.1+). Cover art is not edited yet.

## 3.30.0
- **Contacts, call log and text messages backup and restore** (menu: "Contacts, calls and messages"). Contacts as vCard,
  call log and text messages as CSV, in "ExplorerPro/PersonalBackup". Restore adds only what is not on the phone yet.
  Messages can be restored only while ExplorerPro is the default SMS app (Android's rule); the previous app is offered
  back afterwards. MMS pictures are not included. Nothing is encrypted and nothing is sent anywhere.
- Needs sensitive permissions: on Android 13 and newer allow "restricted settings" first (App info, then the three dots).

## 3.29.0
- **App data backup and restore** (App list, the app's menu): saves an app's private data (`/data/data/<app>`) as a
  gzipped tar into "ExplorerPro/AppData", through Shizuku or root. Restore lists that app's backups, then asks before
  replacing the data. The current data is saved first as a "before-restore" copy; if that copy cannot be made, nothing
  is changed. Ported from Ghost Files (ownership, cache groups and SELinux labels are fixed after the restore).

## 3.28.0
- **Shizuku file service**: the Shizuku profile now lists, reads, writes and makes folders through a service that Shizuku
  runs as the shell user (ported from Voyager: `shizuku/`). No shell command has to be quoted for these. Delete and rename,
  and any case where Shizuku cannot be reached, still use the shell launcher as before.

## 3.27.0
- **Encrypted FTP (FTPS, AUTH TLS)** on the Wi-Fi server: in FileZilla choose "Explicit FTP over TLS". A self-signed
  certificate is made once on the phone; the client asks to accept it the first time. Plain FTP keeps working.
- **Bulk rename** is backed by a stricter engine (ported from Wize): `#` counters, `%n %N %E %D %B %T %S` tokens,
  duplicate and already-taken names are reported and left unchanged. Old patterns ({name}, {date}, {n:3}) still work.
- **Ask AI about a file** (selection menu, text files up to 2 MB): uses a chat service the person sets (OpenAI-compatible
  address and key). The key is encrypted with the Android Keystore. Nothing is sent before Ask.

## 3.26.0
- **Wi-Fi server search** (Network dialog) is better: it now also names the computers (NetBIOS and mDNS), finds FTP
  servers (ports 21 and 2121) and SFTP servers (22 and 2222, checked by their banner), and offers WebDAV only where the
  server really answers as WebDAV. HTTPS WebDAV (443, 5001) is now filled in with https://. Ideas from Ghost Files.

## 3.25.0
**Written without a compiler** (no Kotlin or Android SDK was available): check the `build-apk` and `test` jobs, then try on a
phone. Package name, SDK levels and signing key are unchanged.
- **7z and tar** (gz, bz2, xz, lz4, zst) can be changed: add and remove entries in the dual pane. Fixed: moving an archive,
  or the folder holding it, into itself could delete it.
- **Google Drive** (sign in with your own OAuth client; see `GoogleDriveApi.kt`). Google's own documents are not listed;
  delete goes to the Drive trash.
- **Chromecast**: "Cast to TV" in the picture viewer and the media player. Protocol code ported from Ordo (GPL-3.0-or-later);
  the screen must stay open while playing.
- **Full terminal** on a real pseudo terminal (Termux libraries, Apache 2.0, from JitPack).
- **SFTP server** next to HTTP and FTP (Apache MINA SSHD), only when uploads are allowed.
- **Lua scripts** with a sandboxed `fs` table (LuaJ).
- **Custom accent colour** (Android 12 and newer).
- New dependencies: termux terminal-emulator/view, sshd-core, sshd-sftp, luaj-jse.

## 3.24.0
**Written without a compiler** (no Kotlin or Android SDK was available): check the `build-apk` and `test` jobs, then try on a
phone. Package name, API levels and signing key are unchanged. No code was copied from the nine reference projects.
- Fixed (data loss): **Replace deleted the old item before the new one was written**; a full disk or Cancel lost it. The new
  copy is now written beside it and swapped in (this needs room for both for a moment).
- Fixed (data loss): Replace could delete the folder that held the item being moved (`x/x` into its grandparent), and merging
  three nested folders of one name could destroy their content. Also in the WebDAV server's MOVE / COPY.
- Fixed: a folder that cannot be listed was copied as empty and reported as done; the copy now names it and fails.
- Fixed: a cut was forgotten when pasting while another operation ran; an item whose trash record could not be written
  vanished from sight; compressing two files of one name (category lists) failed; an error during search closed the app.
- Security: the Wi-Fi server refuses uploads sent by another web site's page; wrong-PIN counting is atomic (HTTP and FTP).
- New: **Share to Explorer Pro**, **Open with Explorer Pro** (archives, PDF, EPUB, text, folders) and **choose a file** for other
  apps (`ui/ExternalActivity`, app lock respected).
- New: pasting onto existing names **asks** Keep both / Replace / Skip (the setting is pre-selected). Long press selects a range.
  Search results appear while the folders are still being searched.

## 3.23.0
The long lists and full-screen viewers, each in the style that suits it (Material list metrics; Android's immersive-content
guidance: controls on tap, a scrim behind them). Written without a compiler; push and check the three jobs.
- Network, nearby and app lists: clean 72dp two-line rows with a rounded touch ripple (no cards); long file names keep their end.
- Dual pane: compact rows, so more fits in each narrow pane.
- Hex viewer: banded rows and a coloured offset column.
- Image viewer and player: the picture or video uses the whole screen; a tap hides the status and navigation bars with the
  controls, and only the controls keep clear of them, so nothing jumps. The image toolbar is a soft gradient.
- Player: a large filled play button, tinted previous / next, rounded cover art. The toolbar now stays below the status bar.

## 3.22.0
The screens the 3.21 design pass had not reached. Layouts, drawables and styles only: no Kotlin changed.
- Transfers and vault entries are rounded cards. Every bottom button bar (network, transfers, panes, EPUB, terminal, PDF
  selection) has the same rounded surface.
- Search and command fields, drop-downs (search filters, image tools, connection kind, SQLite table, storage volume) and all
  text fields in dialogs share one rounded look.
- Terminal and diff output, font samples, the vault note and the network path sit on their own panels; the cloud sign-in
  screen has a picture and centred text.

## 3.21.0
Design pass over every screen, after current Material 3 guidance (shape and spacing scale, calm motion for a tool, grouped
containers for short settings groups). Written without a compiler; push and check the three jobs.
- Every screen: rounded menus, rounded thicker progress bars, switches with a check mark (set in the theme).
- Settings: language, theme and "file exists" are rows of segments; the 15 colours are round swatches in one scrolling row with
  the chosen name under them (they were a list of 15 radio buttons).
- Empty lists (network, transfers, vault, nearby, folder access, hex, panes) show an icon above their message.

## 3.20.0
Look and speed. Written without a compiler; push and check the three jobs.
- **Grid tiles fill their column**: previews and folder icons are much larger, there is less empty space, and pinching now
  really changes their size (the tile stayed 72dp before, only the gaps changed). Previews are decoded at the tile's size.
- A folder's content fades in; rows no longer flash when they are selected or re-labelled.
- Long names scroll three times and then rest (they scrolled for ever, which kept the screen redrawing).
- Faster: a progress tick of a copy or scan redraws only its card, not the toolbar and list; colour labels are read from storage
  only when the rows change; more rows are kept ready while scrolling; thumbnail threads follow the phone's cores.

## 3.18.0 (and 3.19.0: the live similar-photo and storage screens below)
Screen changes asked for after using 3.17 on a phone. Written without a compiler; push and check the three jobs.
- Rows: the word "Folder" is gone from the second line (the icon says it; a screen reader still hears it from the icon). A name
  or line too long for its row now **scrolls** (marquee) instead of being cut; in the grid the name is one scrolling line.
- Fixed: **after changing the sort order the list starts at the top.** It used to follow the row that was on screen to its new
  place. A list that is at the top also stays there while folder sizes arrive and re-order it.
- New: **a scroll line on the right** of lists longer than 30 rows. Drag its handle to jump; a bubble shows the letter, date,
  size or type the list is sorted by. The editor's and PDF viewer's handle behaves as before.
- New: **duplicate and junk searches show results while they run.** The sizes that can free the most space are compared first.
  Cancelling keeps what was found so far.
- Fixed with it: deleting during a search does not bring the deleted rows back, and a duplicate group with one file left is
  removed (also after a finished search), so the last copy is not offered for deletion.
- **Similar photos, live**: groups appear while the pictures are looked at, with a progress bar; four pictures are read at a
  time and the newest are taken first. Each group shows its pictures; hold one (or tick it) to select, "Keep biggest" selects
  the rest, and "Move to trash" removes the selection after a question. At least one picture of every group always stays.
- Fixed in it: hidden folders such as `DCIM/.thumbnails` were searched too, so a photo and its own thumbnail came up as
  "similar" (and the original could be the one deleted). They are skipped now.
- Fixed in it: the EXIF turn was ignored, so a camera photo did not match its copy sent through a chat app (turned pixels).
- **Storage analyzer, live**: the chart, map and lists fill in about once a second while the storage is walked.
- Fixed: **stopping the Wi-Fi server (HTTP / WebDAV or FTP) could crash** with `NoSuchElementException` when a connection
  was just closing. It showed up in CI as a `WebDavServerTest` that sometimes failed in its clean-up.
- Tests: `LiveScanTest`, `SimilarGrouperTest`.

## 3.17.0
**Written without a compiler** (no Kotlin or Android SDK was available): push it and look at the `build-apk` and `test` jobs
first. Nothing here changes the package name, the API level or the signing key. No code was copied from the nine reference projects.
- New: **sort and view for one folder only** (sort menu -> "This folder only"). With the box ticked, the sort order, the
  descending switch and the list / grid choice of the open folder are kept for that folder alone; a folder without its own choice
  uses the app-wide one exactly as before, and un-ticking forgets it. The last 300 folders are remembered (`FolderViews`, pure
  Kotlin, tested in `FolderViewsTest`; `Prefs.folderView`; `MainViewModel.syncFolderView` runs before every load, so opening,
  going up, a tab switch and a refresh all show the folder the way it was left). Seen in Amaze, Ordo, WizeFiles, Material Files.
- Fixed: **the name order could contradict itself** when Latin and Hindi / Arabic digits met (`"1" == "१"` as numbers, but they
  sorted differently against `"z"`). A comparator that contradicts itself can make the JVM sort throw "Comparison method violates
  its general contract", and the folder then fails to load. Digits now count by value in every script and sort among the digits.
  **Behaviour change:** a name that starts with a Devanagari or Arabic-Indic digit now sorts with the other digits (before letters);
  before it sorted after every Latin letter.
- Faster: `naturalCompare` no longer allocates (no substrings per comparison), and `sortEntries` reads each name once instead of on
  every comparison (`File.getName()` makes a new string each time). The order is the same for every name made of one script.
- Tests: the list order had no tests at all; `SortingTest` covers natural numbers, leading zeros, case, folders first, size /
  date / type, stable ties, and a mixed-script consistency check.
- Fixed: **thumbnails ignored the EXIF turn** of a photo, so a portrait picture lay on its side in the list and the grid (the
  viewer was right). `ImageTools.orientationOf` / `orientationMatrix` are now shared with `Thumbs`.
- Fixed: a transparent PNG, WebP or GIF got a black background in its thumbnail (RGB_565 has no alpha); those formats are decoded
  as ARGB_8888 now, everything else stays 565.
- Security: **password-protected `.epro` files use 600,000 PBKDF2 rounds** (was 150,000; current OWASP advice for
  PBKDF2-HMAC-SHA256). The count is in the file header, so every file made before still opens (`VaultTest` makes and opens files
  with 1,000 and 150,000 rounds). The **protected vault** keeps 150,000 (`Vault.KEY_ROUNDS`): its password is 256 random bits kept
  in the Keystore, so more rounds would only make every vault file open four times slower. A round count outside 1..5,000,000 is
  refused before anything is written.
- New: **Settings -> "Show folders first"** (on by default, so nothing changes until it is switched off). `sortEntries` takes
  `foldersFirst`; the main list, search results, archives and both panes of the dual-pane screen follow it. Seen in Material Files,
  Amaze, Fossify.
- Fixed: **equal sizes and dates now go by name** (ascending, in both directions). A folder has no size until it is measured, so
  "sort by size" used to list all folders in the order the disk gave them, which can change between two refreshes.
- Fixed: **a folder on an SD card or other SAF place can be left while it is still loading.** The listing used `runBlocking`, which
  nothing could cancel; `loadEntries` is a suspend function now.
- Faster: **video thumbnails** ask the decoder for the small frame (`getScaledFrameAtTime`, Android 8.1+) instead of decoding a full
  frame and shrinking it. Only for videos stored upright (turn 0 or 180); every other video takes the old path. The picture size is
  the same as before.
- New: **Add to home screen** for a folder (select one folder -> menu). Pins a launcher shortcut that opens the folder here
  (`ShortcutManagerCompat.requestPinShortcut`; the "openPath" extra that `handleIntent` already understood, so no new way into the
  app). A launcher that cannot pin shortcuts gets a message. Seen in Amaze, Fossify, Material Files, Ordo, Voyager, Root Files, Wize.
- Left out on purpose: **symbolic links**. Material Files can make them, but on a phone that is not rooted the shared storage
  refuses them, so the button would fail for almost everybody.
- Checked, nothing to do: Android TV / keyboard focus is already drawn (`bg_item` has a focus outline) and `FLAG_SECURE` is already
  set for the vault and the app lock. An earlier note called the D-pad "open"; that was wrong.
- New: **OneDrive** as a connection (Network -> menu -> "OneDrive account"). Sign-in in the browser with PKCE, no secret in the
  app; the refresh token is stored encrypted and the new one Microsoft sends with each refresh is saved
  (`ProfileStore.updateSecret`). List, download with resume (HTTP Range), upload (one request up to 4 MiB, else an upload session
  in 10 MiB pieces with retries), new folder, delete (to the OneDrive recycle bin), rename and move. Code: `OneDriveApi` (pure,
  `OneDriveApiTest`), `OneDriveFileSource`, `OneDriveSignInActivity`; no new library. **It is off until you register an app with
  Microsoft and put its client ID in `OneDriveApi.CLIENT_ID`**, and it has never talked to the real service. The manifest gains
  one activity (the `explorerpro-onedrive://auth` redirect). Seen in WizeFiles, Amaze.
- Fixed: **"Edit" on a Dropbox connection was broken.** The form does not list Dropbox as a kind, so it selected position -1.
  Signed-in cloud accounts (Dropbox, OneDrive) now offer only "Delete"; sign in again to change them.
- Fixed: **the release APK did not build** ("Duplicate class org.bouncycastle..."). PDFBox (added in 3.16.0) brings BouncyCastle's
  `jdk15to18` jars next to the `jdk18on` jars the app already had. PDFBox's copies are excluded and `bcpkix-jdk18on:1.78.1` is
  named directly. The unit tests passed all along: they do not check for duplicate classes, so only the APK jobs failed.
- Not done, still open: R8 as the default (needs a run on a phone), splitting `MainViewModel` / `MainActivity`, Google Drive
  (Google turns custom-scheme sign-in off by default for new Android apps and recommends its own SDK), Chromecast (needs Google
  Play services), SFTP / SMB servers, a real PTY terminal and scripting (each needs a library or native code that cannot be
  checked without a build). See `docs/COMPARISON.md`.

## 3.16.0
**Not run on a phone yet.** PDFBox is a new dependency (`com.tom-roush:pdfbox-android:2.0.27.0`): if the build cannot find it, say so.
- New: **select, copy and share text in a PDF** (`PdfPageView` long press and drag, `PdfViewerActivity.beginSelection`, selection bar).
  The text and the place of every letter come from PDFBox (`PdfBoxText`), kept as `PageText` (`PdfTextModel.kt`, pure Kotlin:
  `indexAt`, `wordRange`, `textOf`, `boxesFor`, `find`; tested in `PdfTextModelTest`).
- Changed: **search in a PDF** uses the same text, so it works on every Android version (the Android 15 call by name is gone).
- Fixed (tests): `FileKinds.mime` caught only a missing table, not the "not mocked" error of the unit-test stubs, which closed the
  WebDAV test server's connection without an answer (the two `WebDavServerTest` failures). `StorageScan` gave a different list when
  two files had the same size, depending on the order the system listed them (`StorageScanTest` failed once in a while); ties are
  now broken by path.
- APK size: about 6 MB more (PDFBox and its font data).

## 3.15.1
- Fixed the release build: `onFling` in `EditorEditText` and `ZoomImageView` declared both motion events as nullable; the Android
  SDK has the first nullable and the second not, so it did not override anything. (The debug build had not been run for 3.13 to 3.15;
  the compiler found this first.)

## 3.15.0
**Not run on a phone yet.** Search needs Android 15; the sharp tiles and the pinches need a device test.
- New: **sharp tiles for zoomed PDF pages** (`PdfPageView.setTile`, `PdfViewerActivity.updateTiles / renderRegion`): after a pause the
  visible part of each page (plus 10%) is drawn with `PdfRenderer.Page.render(bitmap, null, matrix, ...)` at one pixel per screen
  pixel and laid over the page; the page picture itself is now at most twice the screen width. Pure parts in `ZoomMath`
  (`visiblePart`, `withMargin`, `covers`, `tileSize`).
- New: **PDF text search** with highlight and next / previous. The platform's `PdfRenderer.Page.searchText` (Android 15, API 35) is called
  by name (reflection), so the build does not depend on that SDK and older phones get a message.
- New: pinch zoom in the **SQLite viewer** (cells restyled, size saved) and the **font viewer** (the size slider follows).
- Fixed: a pinch dropped the selected text (`PinchLayout.selectionTarget`, `EditorEditText`): the selection is put back.
- Tests added: more cases in `ZoomMathTest`.
- Still open: copying text out of a PDF, links inside a PDF, search on Android 14 and older (that needs a PDF text library).

## 3.14.0
**Touch behaviour not yet tried on a phone** (unit tests cover the arithmetic: `ZoomMathTest`, `ReadingMemoryTest`).
- New: **scroll handle** (`FastScroller`): fades in while scrolling, drag to jump, label while dragging. PDF: the length is
  worked out from the page shapes (`ZoomMath.totalHeight / scrollOffset / locate`), so a jump over thousands of pages does not
  bind every page in between. Editor: `EditorEditText.fastScrollSource` names the line (`lineAt`).
- New: **reading places** (`ReadingMemory`, `Prefs.readingPlace`): PDF (page, zoom, how far into the page), editor (cursor and
  scroll), Markdown (scroll); the newest 200 files.
- New: PDF **night mode** (colour matrix), **keep screen on**, and **keyboard / remote keys**.
- New: **sharp zoom for pictures** (`ZoomImageView.SharpSource`, `BitmapRegionDecoder`): after a pause the part on screen is read
  at full detail and drawn over the picture; EXIF turns are handled (`ZoomMath.unturnedRect`). Fixed a shared field in the image
  viewer that could give a picture another picture's source when swiping fast.
- New: **pinch in the file grid** changes the columns (`ZoomMath.nextSpan`, `Prefs.gridSpan`).
- Tests added: `ReadingMemoryTest`; more cases in `ZoomMathTest`.

## 3.13.0
**Not run on a phone yet** (the build and the 500 unit tests ran on GitHub Actions for 3.12.0; the touch handling cannot be
tested there, so try it on a device).
- New: **PDF zoom** (`PdfZoomLayout`): pinch / double-tap / menu, 1x to 5x. The list is made wider than the screen and moved
  sideways with one finger; during the pinch it is only stretched on screen, when the fingers lift the pages are drawn again at
  the new width and the page under the fingers stays there. Pages are never drawn above 12 million pixels or 4096 wide.
- Fixed: PDF pages had a guessed height until drawn, so the list jumped while scrolling. The true shape of every page is read
  in the background and each page has its height from the start (`ZoomMath.pageHeight`).
- New: PDF menu: Go to page, Zoom in / out / Fit to width; the toolbar shows page and zoom; the screen no longer restarts when
  the phone is turned.
- New: **editor** keeps scrolling after a flick (`EditorEditText`: OverScroller) and scrolls sideways for unwrapped text, with a
  horizontal scroll bar; pinch zoom of the text size (`PinchTextZoom`) and the size is saved (`Prefs.textSize`).
- New: pinch zoom of text in the **Markdown** and **Hex** viewers (`PinchLayout` wraps the scrolling view), size saved.
- New: **EPUB** page pinch zoom (WebView built-in zoom, on-screen buttons hidden).
- New: **ZoomImageView** fling and animated double-tap.
- Tests added: `ZoomMathTest`.

## 3.12.1
Found by the first real test run on GitHub Actions (APK and R8 builds were green; 497 of 500 tests passed).
- Fixed: a **password-protected ZIP could not even be listed**. `java.util.zip.ZipFile` refuses a ZIP with encrypted entries
  (the JDK and Android both throw), so `Archives.items` now falls back to zip4j for it. Before this fix, 3.9 to 3.12 could
  extract an encrypted ZIP only if it was not browsed first.
- Fixed: `FileKinds.mime` crashed when the system's type table was not available (`MimeTypeMap.getSingleton()` can be null);
  in the WebDAV server that closed the connection without an answer. It now falls back to the built-in text types.

## 3.12.0
**Still written without an Android toolchain: not compiled or run.** This version also had a line-by-line review of the code
of 3.9 to 3.11 against the APIs it calls (zip4j, junrar, Commons Compress, the Android PiP and drag APIs), which found no
further errors; a compiler is still the real test.
- New: **split ZIP** (`EncryptedZip.createSplit`, zip4j): one folder, or only files, in pieces of a chosen size; read through
  zip4j (`isSplit` reads only the end-of-central-directory record, so ordinary ZIPs are not parsed twice). Selection menu entry
  "Compress to split ZIP". `needsZip4j` now means "encrypted or in pieces".
- Tests added: `SplitZipTest`.

## 3.11.0
**Still written without an Android toolchain: not compiled or run.** The WebDAV server is the exception in one respect: it
has end-to-end tests (`WebDavServerTest`, real sockets, JVM), which only run once the project is built.
- New: **WebDAV** on the Wi-Fi server (`WebDav`, `HttpFileServer.handleDav`): OPTIONS, PROPFIND (depth 0 / 1), PUT (written to a
  scratch file and renamed, so a dropped connection leaves nothing half-written), MKCOL, DELETE, MOVE, COPY (Destination and
  Overwrite headers), PROPPATCH and LOCK / UNLOCK (accepted, not enforced). Changes need "Allow uploads"; everything stays
  inside the shared folder (`resolve`), the PIN and the wrong-password block apply as before.
- Fixed: the server closed the connection abruptly after an answer that was sent without reading the request body; unread
  data made the system reset the connection and the client could lose the answer. It now ends cleanly (`drain`).
- New: **Zstandard** (`.tar.zst`, `.tzst`, `.zst`) read and create, `zstd-jni` 1.5.6-4 (AAR). New keep rule for R8.
- New: keyboard / TV-remote focus outline on file rows (`bg_item`).
- Tests added: `WebDavTest`, `WebDavServerTest`; Zstandard name rules in `CreateFormatsTest` / `Lz4ArchiveTest` (the stream
  itself needs the native library and cannot be tested on the JVM).
- Not done: split ZIP (needs the choice of piece size and a reader that joins the pieces).

## 3.10.0
More features from the comparison (`docs/COMPARISON.md`). **Still written without an Android toolchain: not compiled or
run.** Run `build-apk` and `test` in GitHub Actions and try the new gestures on a phone before releasing.
- New: **drag and drop between the two panes**. Long-press an already selected row to pick up the whole selection; the other
  pane is the drop target; a dialog asks Copy or Move. `transfer()` now takes the source and target pane.
- New: **change a ZIP in place** with zip4j (`ZipEdit`): add files / folders (two panes), remove entries (two panes). Plain
  ZIP only; a password-protected ZIP can only lose entries.
- New: create **.7z** (Commons Compress, LZMA2), **.tar.xz**, **.tar.bz2**, **.tar.lz4** (`Tar.Packing`, `SevenZip.create`).
- New: **free-space check before extracting** a ZIP / 7z / RAR (`SpaceCheck`; a 32 MiB margin; tar is not measured).
- New: **SRT subtitles** drawn by the player itself (`SrtParser`; VideoView's own subtitle API is not public).
- New: play / pause button in the picture-in-picture window.
- New: the two-panes screen asks for archive passwords (browse, open, extract) and repeats the action.
- Tests added: `CreateFormatsTest`, `ZipEditTest`, `SpaceCheckTest`, `SrtParserTest`.

## 3.9.0
Features from the comparison with nine other open-source file managers (`docs/COMPARISON.md`). Package name, API level and
signing are unchanged. **Written without an Android toolchain: not compiled or run.** Let the GitHub Actions `build-apk`
and `test` jobs pass, and try the new screens on a phone, before releasing.
- New: **password-protected archives**. ZIP (zip4j 2.11.5: ZipCrypto and AES), 7z (Commons Compress) and RAR 4 (junrar).
  `ArchivePasswordRequired` makes the screen ask for the password and repeat what it was doing; the password is kept in
  memory only (`ArchivePasswords`). A wrong password is detected (zip4j error, 7z decoder errors, the CRC stored in a RAR).
- New: **Compress to ZIP with password** (selection menu): AES-256, folders kept, links skipped, can be cancelled.
- Fixed: Extract on a local `.7z` / `.rar` ran the ZIP reader and unpacked nothing. It now goes through `Archives`.
- Fixed: `.tbz2`, `.tbz`, `.txz` were not counted as archives, so they had no Extract button.
- New: **LZ4** (`.tar.lz4`, `.tlz4`, `.lz4`), read with Commons Compress.
- New: **Dropbox upload sessions** for files over 150 MB (8 MiB pieces, three tries each).
- New: **picture-in-picture** video; `onPause` no longer stops a video that is in the small window.
- New: **Android TV** launcher entry and banner (basic; D-pad navigation of every screen has not been checked).
- New: eight accent colours; `docs/tools/contrast_check.py` passes for all of them.
- Security: FileProvider paths narrowed from the whole filesystem root to `/storage`, `/mnt` and the app's own folders; a
  file outside them is shared as a copy in the cache.
- CI: a non-blocking `minified` job builds the release APK with R8 on (`-Pminify=true`).
- Tests added: `EncryptedZipTest`, `ArchivePasswordsTest`, `Lz4ArchiveTest`, `PipParamsTest`, more cases in `DropboxApiTest`.

## 3.8.1
Fixes found while comparing ExplorerPro with nine other open-source file managers (`docs/COMPARISON.md`). No existing
behaviour was removed; package name and signing are unchanged.
- Fixed: **`http://` WebDAV connections never opened** on Android 9 and newer. The app saved them (with a warning, and
  "Find on Wi-Fi" fills in `http://<ip>:<port>/`) but the system refused every cleartext request. A network security
  config now allows it. Only the system certificate authorities are trusted, so `https://` is checked exactly as before.
- Faster: **folder listing**. `Entry.of` reads size, type and date with one attribute call instead of three `File` calls;
  symbolic links are followed as before and unreadable files fall back to the old calls. New test class `EntryOfTest`.
- Docs: `COMPARISON.md` rewritten for 3.8 (the old one was written for 3.1 and still said S3 was missing).
- Not compiled or run when this change was made (no Android toolchain was available): let the GitHub Actions
  `build-apk` and `test` jobs run before releasing.

## 3.8.0
Enhancements, each with unit tests. Nothing was removed, and no existing behaviour changed except where it is listed here.
- New: **search inside documents**. "Search inside files" now also reads Word, Excel, PowerPoint, OpenDocument and EPUB files
  (docx, docm, xlsx, xlsm, pptx, pptm, odt, ods, odp, epub). The text is taken out of the zipped XML with plain string handling that
  behaves the same on a phone and on a computer (paragraphs, table rows, shared strings, slide order, entities such as `&amp;`
  and `&#233;`). Tracked-change deletions and the `<script>` / `<style>` of an EPUB are left out. A part larger than 24 MB, or a file
  that is not really a zip, is skipped without an error. The tests use real files made by python-docx, openpyxl, python-pptx and odfpy.
- New: **detected type** (`ContentSniff`). The first bytes of a file say what it is. The Properties dialog shows "Detected type"
  when the name disagrees; `FileOpener` uses it for a file whose extension is unknown, so a picture without an extension opens in the
  viewer and the system gets the right MIME type; a file with no extension that is plain text opens in the editor.
  Tested against real files (JPEG, PNG, GIF, WebP, BMP, TIFF, ICO, PDF, GZIP, BZip2, XZ, TAR, SQLite) and every Office format.
- New: **network errors in plain words** (`NetErrors`, `NetErrorText`): unknown host, timeout, refused, unreachable, certificate,
  login and cut connection, found by looking through the whole chain of causes (SMB, SSH and OkHttp wrap each other's exceptions).
  A cut connection that Android reports as an `SSLException` is not mistaken for a certificate problem.
- Tests: **121 new unit tests** (15 new test classes) covering code that had none: tar and tar.gz (including a path-escape attempt),
  encryption (every size around a piece boundary, a wrong password, a changed byte, a cut-off file, cancelling), the text diff (checked
  against a slow textbook method for the fewest changes), undo / redo, the colour highlighter (including random junk), the hex view,
  line and column arithmetic, organize, secure delete, junk finder, storage scan and the picture-size arithmetic. In a local run of the merged tree, 375 tests pass (the 70 test classes that build in that check); the 9 test files that do not build there need libraries or classes that check does not have, so they were not run.
- Compatibility: nothing new needs more than Android 8 (`readNBytes`, which only exists from Android 13, was avoided on purpose).

## 3.6.0
- New: **S3 cloud storage** (Network -> new connection -> S3). Amazon S3, Cloudflare R2, MinIO, Wasabi, Backblaze B2 and DigitalOcean Spaces
  open like any other connection: browse, open, copy, move, rename, delete and make folders, with download resume. The user is the
  access key, the password is the secret key (stored encrypted, like every password), the bucket goes in the Bucket field
  (`bucket` or `bucket@region`), and a folder inside the bucket can be the starting folder. The region is read from the address
  when it is there (`s3.eu-west-1.amazonaws.com`). Leave the keys empty to read a public bucket. Requests are signed with AWS
  Signature 4, written for this app and checked against the examples AWS publishes. A file goes up in one request (up to 5 GB).
- New: **Owner and SELinux context** in the permissions editor. With root, a button reads the owner (`user:group`) and the SELinux context of the
  item, shows the context, and lets you change the owner (`chown`, with `-R` for the contents of a folder). The owner is checked
  (letters, digits, _ . - and one colon) before it goes into a command, and the path is always quoted. Root is asked for only when
  that button is pressed, so changing plain permissions raises no superuser prompt.
- New: **Protected vault** (menu -> Protected vault). Select files in the file list, choose Protected vault, and they are encrypted into the
  vault and removed from where they were. The vault opens only after the phone's screen lock (PIN, pattern, password or fingerprint) is entered,
  and stays open for five minutes. Each file is encrypted with AES-256-GCM in pieces (the same code as the `.epro` files), under a random
  password that is kept sealed by an Android Keystore key, so the files are useless when copied off the phone. Even names, sizes and dates
  are sealed. From the vault a file can be opened (a plain copy lives in the app cache until you leave the screen), copied out, taken out
  (back to its folder), or deleted. The screen cannot be screenshotted and is hidden in the recent-apps list. The key itself does not
  ask for the screen lock, so changing the lock never destroys the vault. Uninstalling the app or clearing its data does.
  A folder cannot be added yet.
- New: **Shizuku access** (Network -> menu -> This phone with Shizuku). Shizuku lends the app the rights of the Android shell, with no root.
  That is enough to browse, copy and change the folders of other apps in **Android/data** and **Android/obb**, which Android 11 and
  later hide from normal apps. It opens as a connection like the root one (read-only or with writing) and uses the same code
  to list, read and write files, started through Shizuku instead of `su`. The root code itself is unchanged: the way a shell is started
  is now a small interface with two implementations. Shizuku has to be installed and running; the app tells you which of those is missing.
- Changed: **Two panes** can now show more than a folder of the phone. Each pane can open **the inside of an archive** (tap a zip, 7z, tar or RAR;
  read-only, files are taken out of it into a new folder named after the archive) and **a saved network connection** (menu -> Connect to a saved
  connection; SMB, SFTP, WebDAV, FTP, FTPS, S3). Copy and Move work between a folder and a connection in both directions, and between two
  connections, with cancel. A name that already exists on the other side stops the copy before anything is written, and a local file is never
  overwritten. Delete on a connection asks first and removes for good. A pane returns to the phone with Up at the top of the connection or with
  "Back to this phone".
- New: **Dropbox** (Network -> Dropbox account (sign in)). Sign in with your Dropbox account in the browser. The sign-in uses OAuth with PKCE,
  so the app keeps no secret; only a refresh token is stored, encrypted like every password. A Dropbox account then opens like any connection:
  browse, open, copy, move, rename, delete and make folders, with download resume. Dropbox files are addressed by path, so a folder is a path.
  Files over 150 MB cannot be sent yet (Dropbox needs upload sessions for them). Setting it up needs a Dropbox app whose key goes in
  `DropboxApi.kt`, with the redirect `explorerpro-dropbox://auth` registered in it. Until the key is there, the sign-in screen says so.
  Google Drive and OneDrive are not in this version: each needs its own app registration.

## 3.5.0
- New: **Two panes** (menu -> Two panes). Two folders side by side (one above the other on a portrait phone). Tap a folder to open
  it, long-press to select. **Copy** and **Move** send the selection of the pane you touched last to the folder in the other pane,
  **Delete** follows the trash setting (with a question first), and **New folder** makes a folder in that pane. The menu has Select
  all, Swap panes and Refresh. It is a screen of its own and uses the same file operations as the main screen, with progress and
  cancel (leave the screen). A folder cannot be copied or moved into itself. The second pane opens where it was left last time.
- Tests for the two rules of the screen (a folder inside itself, and valid folder names).
- Not compiled here, as before. Two panes work on local folders; network and archive locations are not offered in it yet.

## 3.4.2
- Fix: the build stopped at resource linking, on the pure-black overlay style. A style whose name has dots takes the part before the
  last dot as its parent, and `ThemeOverlay.ExplorerPro` does not exist. The overlay now says it has no parent (`parent=""`).

## 3.4.1
- Fix: the build stopped on the FTPS hint string (`net_ftps_note`), which had an apostrophe that Android resources do not accept
  unescaped. The text now avoids apostrophes, as the rest of the app's strings do.

## 3.4.0
- New: **EPUB reader**. A tap on an `.epub` opens the book. The chapters are shown in a WebView that gets every page and picture
  straight from the zip, so nothing is unpacked to disk. JavaScript is off and every address outside the book is refused, so a book
  cannot run code or call out. The page colours follow the light or dark theme, the text size can be changed (Menu), a Contents
  list (EPUB 3 navigation or EPUB 2 NCX; the chapter list when the book has none) jumps to a chapter, and the chapter you were
  on is remembered. The file is checked first for a zip bomb, too many entries and paths that leave the archive.
- New: the **font viewer shows the names inside the font file**: full name, family, style, PostScript name, and whether it is a
  TTF, OTF or TTC (and how many fonts a collection holds). The reader checks every offset against the file size.
- Tests for the EPUB reading (EPUB 3 and EPUB 2), the path folding, the style injection, the safety checks and the font names.
- Not compiled here, as before. MOBI books are not supported.

## 3.3.0
- New: **App bundle installer** for `.apks`, `.xapk` and `.apkm` files (split APKs). A tap opens an install screen that ticks the
  parts this phone needs: the CPU type, the nearest screen density and the languages set on the phone. It warns when a needed
  part is missing (for example a bundle with only an x86 part on an ARM phone, which would crash). The parts go to one
  PackageInstaller session and the phone shows its own confirmation. The expansion (OBB) files of an XAPK are copied to
  `Android/obb` after the install, and a failure there is reported in words.
- Bundles count as APKs in the storage analysis and get the APK icon.
- New: **Permissions** in Properties. The dialog now shows the real Unix mode and owner (for example `-rw-r--r-- (0644) 10123:10123`),
  and a **Permissions** button opens an editor with owner, group and others, each with read, write and execute. The change is tried
  as the app first and, if the system refuses, run as root with `chmod` (folders can take it for everything inside, `chmod -R`).
  The setuid, setgid and sticky bits are kept as they are. Without root, only the app's own files can be changed.
- Tests for the part sorting (installed, bundletool and XAPK names), the part selection, the missing-part warnings and the JSON reader.
- Not compiled here, as before. The install itself (the phone's confirmation screen, Play Protect) can only be tried on a phone.

## 3.2.0
- New: **RAR archives** (`.rar`). They are listed, browsed, opened and extracted like ZIP and 7z, read with junrar. RAR 4
  and most RAR 5 archives work. A password-protected or damaged RAR is reported with a clear message instead of a crash.
  Reading one file inside a RAR walks the archive up to that file, so it is slower than ZIP.
- New: **FTPS** connection type (FTP with TLS, explicit `AUTH TLS`). The control and the data connections are encrypted
  (`PROT P`). The server certificate is remembered on the first connection, like an SFTP host key: a different certificate
  later is refused. No certificate authority is needed, which suits NAS boxes with their own certificate.
- Protocol colours and hints in the Network screen cover the new type.
- Tests for the RAR name and archive rules.
- Checked outside the build: every `when` over the connection types handles FTPS; every resource id and string used by the
  changed screens exists. Not compiled here, as with 3.1.0: the first Build APK run is the first real compile.
- Note on FTPS: the test of a real FTPS server has not been done yet. It is the first thing to try after the build.

## 3.1.0
- New: **SQLite database viewer**. `.db`, `.sqlite`, `.sqlite3` and `.db3` files open in a viewer with the tables and views,
  100 rows a page, and a query box for one statement (SELECT, WITH, PRAGMA or EXPLAIN). The file is opened read-only, so
  nothing in the database can be changed from there. Binary (BLOB) cells show their size.
- New: **Font viewer**. `.ttf`, `.otf` and `.ttc` files show sample text, a size slider (12 to 72 sp), and a check of
  whether the font has the English letters and the Hindi (Devanagari) letters.
- New: **Keyboard shortcuts** on the main screen, for a hardware keyboard: Ctrl+A select all, Ctrl+C / Ctrl+X / Ctrl+V copy,
  cut, paste; Ctrl+Z undo; Ctrl+F search; Ctrl+H hidden files; Ctrl+G list / grid; Ctrl+T new tab; Ctrl+W close tab;
  Ctrl+N new file; Ctrl+Shift+N new folder; F2 rename; Forward Delete (Fn+Backspace) deletes the selection, with the usual
  confirmation; F5 or Ctrl+R refresh; Backspace goes up one folder; Escape clears the selection. Each one runs the same code as
  its menu item, and none of them runs while a text field has the focus.
- New: **Disk map** in the storage analyzer: a treemap of the biggest folders and files of the volume. A tap opens that item.
- New: **Pure black in dark mode** (Settings). Dark screens use a true black background, which saves power on OLED and AMOLED phones. Off by default; light mode is unchanged.
- Tests for the treemap layout (boxes add up to the whole, stay inside, do not overlap), the read-only query check and
  quoting of table names, and the keyboard shortcut mapping.
- Checked outside the build: the treemap was checked with 3,000 random layouts plus fixed cases; every resource id and
  string used by the new screens exists; the new screens' strings are in English, Hindi and Hinglish; the font sample
  lines that have no translation show the English text.
- Not yet compiled here: the build environment that made this version has no Kotlin compiler or Android SDK, so the first
  run of the **Build APK** workflow is the first real compile. If it fails, the log names the file and line.

## 3.0.0
Version 3 is the 2.x line, kept whole, with the build fixed. No feature was added or removed.
- Fix: **the release build did not compile**. `SafCopyDialog.kt` used `CoroutineScope.isActive` (the check inside "Copy out" that stops
  the copy when the dialog is cancelled) without `import kotlinx.coroutines.isActive`, so the Kotlin compiler stopped with
  "Unresolved reference 'isActive'" on two lines. The import is added.
- Fix: the **Quick Settings tile icon** was a drawable that takes its colour from a theme attribute (`?attr/colorControlNormal`).
  The system draws tile icons without this app's theme, so the icon could come out blank. The tile now has its own plain white icon
  (`ic_tile_files`); the other icons that the system draws (notifications) were already plain.
- Checked before this release, outside the build: all 47 test classes (210 tests) run and pass; every resource, layout id,
  manifest class and string (690, in all three languages) resolves; no other name in the project is used without its import.

## 2.17.0
- Archives: .bz2 and .xz files (single files) and .tar.bz2, .tbz2, .tar.xz and .txz archives are listed, browsed and extracted. The format is recognised by its first bytes.
- Colour labels follow their files: a rename, a bulk rename, a move to trash and a restore carry the label along, and labels of files that no longer exist are dropped at start.
- Undo: after a rename or a move to trash, a snackbar offers Undo (a rename is renamed back; a trashed item is restored).
- Tests for the new archive formats, the label rules and the lifecycle.

## 2.16.0
- Duplicates are found in three steps: size, then a quick sample (the first and last 64 KB), then a full SHA-256. Big files that only differ in the middle are read only as far as needed.
- Filter: "Older than a month" and "Older than a year" (for old files).
- Saved searches: save the typed words with the filter, and run them again from the toolbar.
- Tests for the duplicate steps, the older-than filter and the saved-search format.

## 2.15.0
- Copy out: selected items of a granted folder (files or whole folders) are copied to the phone's Downloads or storage root. Each item is atomic; a failed or cancelled item leaves nothing behind.
- Delete and rename work inside granted folders through SafVfs. Delete does not use the trash, and the confirmation no longer says so.
- Tests for copy out: a file, a folder tree, a clashing name, an unknown size, a failed read, and cancellation.

## 2.14.0
- Granted folders can be browsed in the main list: open one from Folder access, go into subfolders, go up, and open a file (it is copied to the app's cache first). Thumbnails are not shown for them yet.
- Changes are refused with a message for granted items and inside a granted folder: copy, cut, delete, rename, paste, compress, sharing, properties and the rest. Searching inside a granted folder comes later.
- A granted-folder tab is not saved between launches; it comes back as the home folder.
- Tests for moving up and down a granted folder's trail.

## 2.13.0
- Search index (new drawer item): file names are indexed in the app's own FTS4 table (Android's built-in SQLite, no new library). Words match as prefixes, every word must match, and a result opens its folder.
- SAF browser core: SafVfs lists, reads, overwrites, renames and deletes items in granted folders through the DocStore. The screens do not use it yet.
- Partial files left by a killed copy are removed once they are old (over an hour); the copy session does this before it starts.
- Test for an empty folder copy.

## 2.12.0
- Tier 0.7: each item is copied atomically. A file is written under a '.partial-' name and renamed only after its size is checked. A failed or cancelled item leaves nothing behind, and a failed cleanup is reported with the number of items left.
- The copy logic talks to a DocStore interface. The app uses DocumentsStore on the system's ContentResolver; the tests use an in-memory store, so the copy rules are tested on the JVM.
- Tests for the atomic copy rules (8 tests).

## 2.11.0
- Tier 0.5: a copy or move no longer stops at the first failed item. The result says how many were copied, how many failed (with the reason for each), and offers to try the failed ones again.
- Tier 0.6: when the provider does not report a size, the copy is kept and counted as unverified instead of being deleted. In a move, an unverified item keeps its original.
- A move removes an original only when its copy is complete and checked.
- Tests for the batch rules and the size check.

## 2.10.0
- Tier 0.2 complete for the entry sites: every action that used an entry's file now uses localFileOrNull. A granted-folder item in an action that cannot handle it shows a message instead of failing.
- Plain File uses (organizer, junk cleaner, transfers) are unchanged; they never hold entries.

## 2.9.0
- Tier 0.2 (part 2): selection actions take the local files through one helper (selectedFiles); an entry exposes localFileOrNull. Same behaviour for every current item.
- Tier 0.3: a Vfs interface (list, stat, read, write, delete, rename) and FileVfs for the phone's own storage. Granted-folder sources are refused by name until Tier 0.4.
- Tests for FileVfs (on real temporary folders) and for localFileOrNull.

## 2.8.0
- Tier 0.2 (part 1): an entry now records where it lives (Source.Local or Source.Saf). The Entry(file, ...) constructor and entry.file still work for local files; a granted-folder entry gives an error if asked for a file. No behaviour change for the user.
- Tests for the Source rules and the Entry constructors.

## 2.7.0
- Licence: GPL-3.0-or-later. LICENSE (the full GPL-3.0 text), NOTICE (copyright and third-party libraries) and a License section in the README were added.
- Every Kotlin source file now starts with an SPDX licence header. No feature changes.

## 2.6.0
- Compare two folders: lists what is only in one of them, what changed, and how many files are the same. Small date differences are ignored.
- Clean file names: a preview shows the new names; renaming happens only after confirming. Spaces become "_", unsafe characters become "-", the extension is lowercase, and clashing names get a number.
- Tests for the folder comparison (on real temporary folders) and for the name rules.

## 2.5.0
- Read the QR code in a picture (from the selection menu, one picture at a time). The text can be copied; web links can be opened.
- Verify checksums: the selected files are checked against a checksum file next to them (name.sha256, name.md5, SHA256SUMS and similar).
- Make checksum files: one file gives name.sha256, several files from one folder give SHA256SUMS.
- Tests for the checksum format and for the QR round trip.

## 2.4.0
- Move selected files or folders into a folder chosen in "Folder access". The originals are removed only after every copy is written and checked; they go to the Trash when the Trash is on.
- Colour labels for files (6 colours), shown as a tint on the file icon. Saved in the app, not in the files.
- Signing stays as before: the key file is in the repository for now.
- Tests for the label rules.

## 2.3.0
- Copy selected files or folders into a folder chosen in "Folder access" (for example on an SD card). Use "Send to folder access" in the selection menu.
- Copies never overwrite: a clashing name gets a number. A copy whose size does not match is removed again. Progress and cancel are shown.
- Pure percent logic with tests.

## 2.2.0
- Files and other apps can browse ExplorerPro's storage through the system picker. Read-only, primary storage only, and closed while the app lock is on.
- Folder access screen (drawer): choose folders with the system picker, for example on an SD card. The access is kept after a restart, and the folder contents can be looked at.
- Tests for the path guard that keeps the provider inside the shared storage.

## 2.1.0
- Quick Settings tile "Files" opens the storage screen (app lock is asked first when on).
- Long-press shortcut "Storage" added.
- Markdown preview: a .md file opened in the editor can be shown formatted (headings, lists, quotes, code, links).
- Tests for the Markdown parser and the inline formatter.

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
