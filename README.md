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

**Archives and viewers**
- Open ZIP, JAR (and, via "Browse as archive", APK / DOCX / XLSX / EPUB...) like a folder: browse, preview a file, extract selected files or everything
- Built-in image viewer (pinch and double-tap zoom, swipe to the next picture), video / audio player (a finished song starts the next one), PDF reader, text editor (UTF-8, up to 5 MB)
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

**Tools**
- Duplicate finder (same size, then MD5) with "select duplicates, keep the oldest" and folder size calculation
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
  ui/EditorActivity.kt   text editor            ui/SettingsActivity.kt   language, theme, switches
  util/                  Prefs (settings), AllFiles (storage access)
```

## Signing

`key.jks` (alias `explorerpro`, password `explorerpro`) is a **sample key** that makes the GitHub-built APK installable
and keeps updates compatible. For a real release create your own key with `keytool`, replace `key.jks` and update
`signingConfigs` in `app/build.gradle.kts`. Do not publish a private key in a public repository.

## Good to know

- All files access is allowed for sideloaded apps. Google Play only allows it for file-manager apps after a review.
- Android 11+ still blocks other apps' `Android/data` and `Android/obb` folders for every app without special tools.
- Not included yet: root access, an FTP server, SFTP / SMB / cloud storage, browsing inside RAR / 7z archives, background music playback.

## Credits

Fonts: Poppins (SIL Open Font License, see `FONT-LICENSE-Poppins-OFL.txt`).
Icons: Material Symbols (Apache License 2.0).
