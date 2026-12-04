# Explorer Pro

An advanced file manager for Android (Kotlin, Views + ViewBinding, Material 3) with tabs, categories,
bookmarks, thumbnails, ZIP support, search and a built-in text editor.
The project is set up like the WifiP2P sample: **push it to GitHub and Actions builds the APK for you.**

## Get the APK from GitHub (no Android Studio needed)

1. Create a new, empty repository on GitHub.
2. Upload **everything** from this folder, including the hidden `.github` folder and `key.jks`
   (use `git`, GitHub Desktop, or drag the files into the web uploader).
3. Open the **Actions** tab. The workflow **Build APK** starts by itself on every push to `main` or `master`
   (or press **Run workflow**).
4. When the run is green, open it, scroll to **Artifacts**, download **ExplorerPro-release-apk**,
   unzip it and install `app-release.apk`.

*Hinglish:* repo banao -> saari files (`.github` folder aur `key.jks` ke saath) upload karo -> Actions -> Build APK ->
Artifacts se `ExplorerPro-release-apk` download karo -> unzip -> APK install karo.

First start: tap **Allow** on the banner and switch on **All files access** for the app.

## Features

**Browsing**
- Tabs, breadcrumb path bar, bookmarks, storage volumes with free-space bars (internal, SD card, USB)
- Categories from MediaStore: Recent, Images, Videos, Audio, Documents, Archives, APKs, Large files
- List and grid view, natural sorting (name, size, date, type), hidden files, thumbnails for pictures, videos and APK icons
- Search in the current folder and everything below it; long-press the app icon for Downloads / Recent / Images
- **Advanced search** (v1.4): the filter button in the search bar limits results by type (images, videos, audio,
  documents, archives, APKs, folders), minimum size (1 MB ... 1 GB) and modified date (today ... last year).
  The name box understands wildcards (`*.jpg`, `IMG_20??*`) and regular expressions (`re:^report_\d{4}`).
  With a filter on, an empty name box lists everything that passes it, e.g. *all videos over 100 MB from the last 7 days*

**Archives and viewers**
- Open ZIP, JAR (and, via "Browse as archive", APK / DOCX / XLSX / EPUB...) like a folder: browse, preview a file, extract selected files or everything
- Built-in image viewer (pinch and double-tap zoom, swipe to the next picture), video / audio player (a finished song starts the next one), PDF reader, text editor (UTF-8, up to 5 MB, find and replace with "replace all")
- Properties with MD5, SHA-1, SHA-256 and extra details: picture size and camera, song title / artist / duration, APK package and version, ZIP entries

**File operations** (all run in the background with progress and a Cancel button)
- Multi-select copy, cut, paste, delete, rename, share, open with, compress to ZIP, extract, copy path, open in new tab
- Trash (recycle bin): deleted files go to a hidden folder on their own storage and can be restored; items older than 30 days are removed
- Rename in bulk with a pattern ({name}, {n}, {n:3}, {date}) and find / replace, with a live preview
- If a file already exists: keep both, replace (folders are merged) or skip, chosen in Settings

**Wi-Fi file server** (Drawer -> Wi-Fi server, or the folder menu -> "Share this folder over Wi-Fi")
- Open the shown address in a browser on any phone or computer on the same Wi-Fi (or hotspot): browse, download files,
  download a whole folder as ZIP (packed while it is sent), upload files from the browser
- Protected by a random PIN (password; the user name can be anything), 5 wrong tries block an address for a minute,
  nothing outside the shared folder is reachable, uploads can be switched off
- Runs as a foreground service with a notification and a Stop button, so it keeps working with the screen off;
  QR code of the address on the screen
- Optional FTP server (switch on the server screen) for FileZilla, Windows Explorer or any FTP program:
  `ftp://<phone-ip>:2121`, user name anything, password the PIN. Passive mode. It is read-only when uploads are off.
  FTP sends the password without encryption: use it only on a Wi-Fi you trust.

**Apps**
- App manager (Drawer -> Apps and backup): all installed apps with icon, size and dates; search; sort by name, size,
  install or update date; show system apps; open, app info, share the APK, uninstall
- Back up an APK (for split apps: all parts) to `ExplorerPro/Backups` on the internal storage

**Tools**
- Duplicate finder (same size, then MD5) with "select duplicates, keep the oldest" and folder size calculation
- **Junk cleaner** (v1.4, Drawer -> Junk cleaner, or the folder menu): finds empty folders (a whole empty tree is one row),
  empty files, temporary / half-downloaded files (`.tmp`, `.part`, `.crdownload`, `~`...), thumbnail caches and old APK
  installers, biggest first. Nothing is removed until you select it and delete (to the trash, when it is on)
- **Storage analyzer** (v1.4, Drawer -> Storage analyzer): scans a storage volume once and shows a bar split by kind of file
  (images, videos, audio, documents, archives, APKs, other), the grey "system and app data" part no file manager can read,
  the biggest folders and the biggest files; a tap opens that folder in the file manager
- **tar / tar.gz / tgz / gz** (v1.5): browse them like folders, extract (whole archive or chosen files) and create them:
  type a name ending in `.tar.gz`, `.tgz` or `.tar` in the Compress dialog. Reads ustar, GNU and PAX archives (long and
  non-English names included), never writes outside the target folder, and writes standard archives that any tar program opens
- **Encryption** (v1.5, selection menu -> Encrypt... / Decrypt...): password-protects files and folders as `name.epro`.
  AES-256-GCM in 64 KB authenticated pieces (a big file needs little memory, a changed byte or a cut-off file is detected),
  key from the password with PBKDF2-HMAC-SHA256 (150,000 rounds), fresh random salt every time. A folder is packed into a
  .tar first. Optionally deletes the originals for good. Tap an `.epro` file to decrypt it. There is no way to recover
  a forgotten password
- **Better text editor** (v1.5): undo / redo (typing and backspace runs count as one step), go to line, a "Ln / Col / lines /
  characters" bar, optional line numbers, and colours for Kotlin, Java, JavaScript, C / C++, Python, shell, JSON, CSS, SQL,
  YAML / TOML / ini and HTML / XML (files up to 300,000 characters; switch them off in the menu)
- **App lock** (v1.4, Settings): asks for the phone's own PIN / pattern / password / fingerprint when the app comes back after
  30 seconds in the background. No password of its own is stored. While it is on, screenshots and the recent-apps preview
  are blocked on every screen of the app
- English, Hindi and Hinglish (Settings -> Language), light / dark / system theme

## Requirements and toolchain

Android 8.0+ (API 26), compile / target SDK 36. Same toolchain as the WifiP2P sample:
AGP 9.0.0, Kotlin 2.3.10, Gradle 9.3.1, JDK 21. To build on your own computer:

```
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
```

## Project layout

```
app/src/main/java/com/example/explorerpro/
  App.kt                 language + theme at start-up
  fs/                    file work without any UI: FileOps (copy, move, delete, zip), Sorting,
                         Volumes, MediaQuery (categories), FileKinds, Formatters, Model
  ui/MainViewModel.kt    one immutable State: tabs, list, selection, clipboard, search, running operation
  ui/MainActivity.kt     draws that State (toolbar, tabs, path bar, list / grid, drawer)
  ui/FileAdapter.kt      list + grid rows, selection check marks, thumbnails (Thumbs.kt)
  ui/StorageActivity.kt  storage analyzer (fs/StorageScan.kt does the walk, ui/UsageBarView.kt draws the bar)
  ui/SearchFilterDialog.kt  type / size / date filter (fs/SearchFilter.kt: filter + NameMatch for wildcards and regex)
  fs/JunkFinder.kt       junk cleaner scan
  fs/Tar.kt              tar / tar.gz / gz reader and writer (no library)
  fs/Vault.kt            password encryption (.epro files)
  text/                  EditHistory (undo / redo), Highlighter (source colours), TextLines (line / column)
  ui/PasswordDialog.kt   password prompt for Vault; ui/EditorEditText.kt the editor field with the line-number gutter
  ui/EditorActivity.kt   text editor            ui/SettingsActivity.kt   language, theme, switches
  util/                  Prefs (settings), AllFiles (storage access), AppLock (screen-lock check)
```

## Signing

`key.jks` (alias `explorerpro`, password `explorerpro`) is a **sample key** that makes the GitHub-built APK installable
and keeps updates compatible. For a real release create your own key with `keytool`, replace `key.jks` and update
`signingConfigs` in `app/build.gradle.kts`. Do not publish a private key in a public repository.

## Good to know

- All files access is allowed for sideloaded apps. Google Play only allows it for file-manager apps after a review.
- Android 11+ still blocks other apps' `Android/data` and `Android/obb` folders for every app without special tools.
- Not included yet: root access, SFTP / SMB / cloud storage, browsing inside RAR / 7z archives, background music playback.
The app manager uses QUERY_ALL_PACKAGES, which Google Play only allows for certain app types (sideloaded APKs are fine).

## Credits

Fonts: Poppins (SIL Open Font License, see `FONT-LICENSE-Poppins-OFL.txt`).
Icons: Material Symbols (Apache License 2.0).
