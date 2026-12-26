# Explorer Pro

An advanced file manager for Android (Kotlin, Views + ViewBinding, Material 3) with tabs, categories,
bookmarks, thumbnails, ZIP support, search and a built-in text editor.
The project is set up like the WifiP2P sample: **push it to GitHub and Actions builds the APK for you.**

## If the app stops
A screen **"Explorer Pro stopped"** opens with the reason as text. Tap **Copy** or **Share** (or take a screenshot) and send it to
whoever maintains the app: that text is what is needed to fix the problem. Nothing is sent anywhere by the app on its own.
(A crash that was caught and survived is kept and offered the next time the app starts.)

The release build has R8 (code shrinking) **off** by default; `./gradlew assembleRelease -Pminify=true` turns it on. See `docs/CHANGELOG.md`, 2.0.1.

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

## New in 3.25

- Change 7z and tar archives (dual pane), Google Drive, Cast to TV, a full terminal, an SFTP server, Lua scripts and a
  custom accent colour. Google Drive needs your own OAuth client ID (`fs/remote/GoogleDriveApi.kt`).

## New in 3.24

- **Other apps:** Share to Explorer Pro (save into any folder), "Open with" for archives, PDF, EPUB, text and folders,
  and "Choose a file" for uploads. The app lock applies.
- **Safer paste:** asks Keep both / Replace / Skip when names exist; Replace keeps the old item until the new copy is complete.
- Long press selects a range; search results appear while searching.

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
- **Search inside files** (v2.0, extended in 3.8; search filters -> "Search inside files (text and documents)"): looks for the typed words (or a `re:`
  regular expression) inside text files up to 5 MB **and inside Word (.docx), Excel (.xlsx), PowerPoint (.pptx), OpenDocument
  (.odt / .ods / .odp) and EPUB documents** (their text is taken out of the zipped XML; a spreadsheet row is one line, numbers
  included) and shows the first matching line with its line number. Built against zip bombs: parts over 24 MB are skipped
- **Detected type** (v3.8): a file is also recognised by its first bytes, whatever its name says. Properties shows "Detected type"
  when the name and the content disagree (a PNG called `.jpg`, a ZIP called `.bin`); a picture, video, audio or PDF without a
  usable extension (`IMG_1234`, `download`) opens in the built-in viewer or in a matching app; a text file without an extension
  (`README`, `LICENSE`, `Makefile`) opens in the editor. 47 kinds of file with a clear signature; plain text, XML and HTML are never guessed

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

**Network locations** (v1.7, Drawer -> Network locations)
- Save connections to a **Windows PC or NAS (SMB)**, an **SSH server (SFTP)** or a **WebDAV** server (Nextcloud, ownCloud, Synology, QNAP ...)
- Browse them like folders: open, rename, delete, new folder, download to `Download/ExplorerPro`, upload from any app
- Passwords are encrypted with a key kept in the Android Keystore. An SFTP server is trusted on its first connection: if its key changes later, the connection is refused
- Plain `http://` WebDAV works but shows a warning, because the password is not encrypted on the way
- **FTP** (v2.0): also saves connections to FTP servers (a router with a USB disk, a camera, a web host). Passive mode, exact
  listings with MLSD / MLST (or LIST when the server has no MLSD), interrupted downloads continue from where they stopped (REST).
  Works with everything above: Transfers, backups and two-way sync. FTP is not encrypted, so a warning is shown when you save one
- **Plain-language network errors** (v3.8): "Cannot find the server", "The server did not answer in time", "Login failed. Check the
  user name and the password", and so on, in all three languages, instead of `java.net.UnknownHostException: nas.local`. The
  transfer queue and the backup log use the same sentences in English

**Transfers and backups** (v1.8, Network locations -> Transfers icon)
- A transfer queue runs downloads and uploads in the background: it keeps going when you leave the screen, shows a notification with progress, and lets you pause, resume or cancel every job
- Downloads resume where they stopped after a dropped connection (partial file kept as `name.part`), and retry automatically with a growing pause
- **Scheduled backups**: copy a phone folder (e.g. DCIM) to a saved connection every day or every week. Only new and changed files are copied, unchanged ones are skipped, and nothing is ever deleted on the connection. Optional "Wi-Fi only" uses no mobile data
- Run a backup now from the Backups list, pause its schedule, or delete it

**Look and colours** (v1.9, Settings -> Accent colour)
- Six accent colours: Sapphire (default), Monsoon teal, Saffron, Lotus rose, Peepal green and Graphite. On Android 12 and newer you can also match the wallpaper. Changing the accent restarts the app so every screen gets it
- Each file type has its own colour, shown as a soft tint behind its icon: folders ochre, photos green, videos violet, music magenta, apps teal, PDFs red, documents blue, archives brown. The colours are tuned separately for light and dark mode
- Every colour is checked for contrast with `python3 docs/tools/contrast_check.py`. The check reads the app's real colour files, so it tests what ships
- The design plan, colour tokens and the review of this pass are in `docs/DESIGN.md`

**Storage at a glance** (v1.10, top of the navigation drawer)
- A bar shows how the used space splits by file type, with one tile per type showing its size and file count. Tapping a tile opens that category
- The numbers are saved between launches, so the drawer opens instantly. It counts again in the background when the last count is more than six hours old, or when you tap "Count again"
- Hindi, Hinglish and English for the new screens (network, transfers, backups, accent colours, storage panel)

**Nearby share** (v1.11, drawer -> Nearby share)
- Two phones with ExplorerPro on the same Wi-Fi find each other automatically
- The receiving phone turns on "Receive files" and shows a 4-digit PIN. The sender picks the phone, types the PIN and chooses the files
- Files go into the transfer queue, so they show progress, can be paused, and are retried if the Wi-Fi drops. They land in `Download/ExplorerPro/Received`
- Receiving works only while the Nearby screen is open, and a wrong PIN is refused at once

**Archives and network** (v1.12)
- 7z archives can be browsed, opened and extracted, like ZIP and TAR
- Network locations -> "Find on Wi-Fi" looks for NAS boxes, PCs and servers on the same Wi-Fi and fills in the address for you
- Nearby share uses a six-digit PIN from a secure random source. A phone that enters the wrong PIN five times is blocked for five minutes, and a sender checks the PIN before uploading anything

**Root access** (v1.13, Network locations -> menu -> Root access)
- On a rooted phone, browse the whole device, including folders that normal apps cannot see
- Opens **read only** by default. Changes need the "Allow changes" choice, made each time you open it
- System partitions (`/system`, `/vendor`, `/product`, `/apex`, `/boot`, `/data/adb`) cannot be changed from here
- Each action runs as one command through `su`, so nothing keeps running in the background

**Faster root and checks** (v1.14)
- Root access keeps one `su` shell open for the whole session, instead of starting a new process for every action. If the shell dies, it is opened again by itself
- Every push runs the unit tests and the colour contrast check in a separate `test` job on GitHub Actions

**Two-way sync** (v1.15, Transfers -> Two-way sync)
- Keep a phone folder and a folder on a saved connection matched. A change on either side reaches the other
- Preview first: the plan lists what will be sent, received, kept aside or deleted, before anything moves
- A file changed on both sides keeps the newer copy. The older copy goes to `.sync-conflicts` on the phone, so nothing is lost
- Deletions do not follow by default: a file deleted on one side is copied back. Turn "Deletions follow" on only when you are sure

**Pictures, videos and songs** (v1.17)
- Videos continue from where you left them, even after the app is closed
- Speed (0.5x to 2x) for videos and for songs in the background
- Sleep timer: 15, 30 or 60 minutes, or when the current song ends
- "About this file": camera, date, exposure and the place on a map for pictures; length, picture size and bit rate for videos and songs
- Slideshow in the picture viewer
- Similar photos: finds pictures that look alike in DCIM and Pictures

**Video, pictures and songs, redesigned** (v1.18)
- Video screen with its own controls: a seek bar, the time, play/pause, previous and next, and a speed chip. The controls fade while the video plays
- Mini player at the bottom of the main screen while a song plays in the background, with its cover and a colour taken from it
- Image viewer: name, date and size under the picture, and a filmstrip of small pictures to jump between

**Compare folders and clean names** (v2.6)
- Select two folders, then "Compare folders": what is only on one side, what changed, how many files match
- "Clean file names" shows a preview first, then renames (spaces to "_", unsafe characters to "-")

**QR codes and checksums** (v2.5)
- Read the QR code in a picture from the selection menu; copy the text, or open a web link
- Verify files against a checksum file next to them, or make a checksum file (name.sha256 or SHA256SUMS)

**Colour labels and move to folder access** (v2.4)
- Colour labels for files (select, then "Colour label"), shown as a tint on the icon
- Move selected files into a folder you chose: the originals go to the Trash only after every copy is checked

**Copy into folder access** (v2.3)
- Select files or folders, then "Send to folder access" to copy them into a folder you chose (for example on an SD card)

**Files for other apps, and folder access** (v2.2)
- The system file picker can browse ExplorerPro storage (read-only, locked with the app lock)
- Folder access screen: choose folders, for example on an SD card, with the system picker

**Quick tile and Markdown preview** (v2.1)
- Quick Settings tile "Files", and a "Storage" long-press shortcut
- Markdown (.md) preview from the editor

**APK details** (v1.20)
- Properties of an APK now also show the signing certificate fingerprint (SHA-256), how many permissions it asks for, and which of them are sensitive (camera, SMS, location, storage and similar)

**Equalizer and terminal** (v1.19)
- Equalizer for songs and videos: presets, one slider per band, kept between launches (menu on the video screen)
- Terminal from the drawer: type a command, see its output, "cd" to move, arrows for earlier commands. Runs as ExplorerPro, never as root

**Per-folder view and steadier sorting** (v3.17)
- **Sort menu -> "This folder only"**: keep the sort order, descending and list / grid of the open folder for that folder alone
  (Downloads by date, Pictures as a grid, everything else as before). Un-tick it and the folder uses the app-wide choice again
- **OneDrive** under Network (browser sign-in). Off until you add your own client ID: register an app at
  entra.microsoft.com (personal and work accounts, platform "Mobile and desktop applications", redirect URI
  `explorerpro-onedrive://auth`) and paste its Application ID into `OneDriveApi.CLIENT_ID`
- **Add to home screen**: select a folder, then the menu, and the launcher gets a shortcut that opens it
- **Settings -> "Show folders first"** can be switched off; files and folders with the same size or date are listed by name
- Videos make their thumbnails with much less memory
- Names with numbers sort the same way whatever the script (1, 2, 10 and १, २, १०), and a big folder sorts faster
- Thumbnails of portrait photos are upright, and transparent PNGs no longer get a black background
- Files you protect with a password (`.epro`) now use 600,000 PBKDF2 rounds; older files still open

**Copy text from a PDF** (v3.16)
- **Select and copy PDF text**: long-press a word (it is selected), keep the finger down and drag to make the selection longer
  (within the page); then **Copy**, **Share** or **Select page**. Back, or a tap, ends the selection. A scanned PDF (only pictures)
  has no text to select
- **Search in a PDF now works on every version of Android** (it used to need Android 15). The text of the pages is read with
  PDFBox for Android; this adds about 6 MB to the APK and the first search of a big PDF takes a while (the pages are kept after that)

**Sharp PDF zoom, search, more zoom** (v3.15)
- **PDF zoom stays sharp**: zoomed in, the part of every page that is on screen is drawn again at one pixel per screen pixel and laid
  over the page, so text stays crisp at 5x without needing the memory of a huge picture
- **Search in a PDF**: menu "Search in PDF"; every match is highlighted, "Next match" / "Previous match" walk through them, the
  toolbar shows "Match 3 / 17". (from v3.16 on every version of Android)
- **SQLite viewer** and **font viewer**: pinch to change the text size (the SQLite size is remembered; in the font viewer the
  slider follows your fingers)
- A pinch no longer loses the text you had selected (editor and Markdown viewer)

**Advanced scrolling and zoom** (v3.14)
- **Scroll handle** (PDF and the text editor): scroll a long document and a handle appears on the right edge; grab it and drag to
  jump anywhere, with a label beside it ("Page 12 / 80", "Line 4,210")
- **Continue where you stopped**: a PDF reopens on the same page at the same zoom; the editor and the Markdown viewer return to
  the same place (the last 200 files are remembered)
- **PDF**: night mode (light and dark swapped), keep the screen on while reading, and keys: Page Up / Down, Space (Shift = back),
  arrows, Home / End, + / - to zoom, 0 to fit (keyboard, remote or Bluetooth)
- **Pictures**: zoomed in, the part on screen is read again from the file at full detail, so a big photo stays sharp (also for
  photos that are turned by their EXIF data)
- **File grid**: pinch to change the number of columns (2 to 8); the choice is remembered

**Scrolling and zoom in the viewers** (v3.13)
- **PDF**: pinch or double-tap to zoom (up to 5x), one finger moves the zoomed page sideways, the pages are drawn again sharp at
  the new size. Every page has its true height from the start, so the list no longer jumps while you scroll. Menu: Go to page,
  Zoom in, Zoom out, Fit to width. The toolbar shows the page and the zoom. Turning the phone keeps your place
- **Text editor**: the text keeps gliding after a flick (an EditText stops at once), also sideways when "wrap" is off; a
  horizontal scroll bar; pinch to change the text size, and the size is remembered
- **Markdown** and **Hex viewer**: pinch to change the text size (remembered)
- **EPUB**: pinch zooms the page (the text-size buttons still work)
- **Pictures**: a flick keeps the zoomed picture gliding, and double-tap zooms with a short animation

**Split ZIP** (v3.12)
- **Compress to split ZIP** (selection menu): one folder, or only files, cut into pieces of 25 MB, 100 MB, 650 MB, 1 GB or just
  under 4 GB (`name.z01`, `name.z02` ... and `name.zip` last). Keep all the pieces in one folder
- A split ZIP is opened, browsed and extracted from its last piece (`name.zip`); it cannot be changed in place

**WebDAV drive, Zstandard, keyboard focus** (v3.11)
- **The phone as a WebDAV drive**: the Wi-Fi server's address now also speaks WebDAV, so a PC or Mac can mount it
  (Windows: "Map network drive", Mac: Finder -> Connect to Server, Linux: `davfs2` / file manager). Browse, download, upload,
  make folders, rename / move, copy and delete. Same PIN (any user name) and the same "Allow uploads" switch: with uploads off
  the drive is read-only. Windows needs HTTPS or a registry setting (`BasicAuthLevel = 2`) for a password over plain `http://`;
  Mac, Linux and most Android / iOS WebDAV apps do not
- **Zstandard**: `.tar.zst`, `.tzst` and single `.zst` files are browsed, extracted and created (adds about 1 MB to the APK,
  the native library for each processor type)
- **Keyboard and TV remote**: the row that has the focus now shows an outline, so the file list can be used with the arrow keys
- A server that refuses a request without reading it (wrong password, uploads off) now ends the connection cleanly, so the
  browser always sees the answer

**Drag and drop, more archive formats, subtitles** (v3.10)
- **Two panes: drag and drop.** Select files, then long-press one of the selected rows and drag the selection to the other
  pane; on drop you choose Copy or Move. A long press on a row that is not selected still just selects it
- **Change a ZIP in place** (two panes): copy or move files onto an open ZIP to add them (a file of the same name is
  replaced); select entries inside a ZIP and Delete to take them out. A ZIP with a password can lose entries, not gain them;
  7z, RAR and tar stay read-only
- **New archives in more formats**: `.7z`, `.tar.xz`, `.tar.bz2`, `.tar.lz4` as well as `.zip`, `.tar.gz` and `.tar` (the name
  you type decides)
- **Not enough room is caught first**: before a ZIP, 7z or RAR is unpacked its unpacked size is compared with the free space,
  so a full phone (or an archive that expands to something enormous) no longer ends in a half-unpacked folder
- **Subtitles**: `movie.srt` next to `movie.mp4` is shown while the video plays (menu: Subtitles on / off); UTF-8 and old
  8-bit files both work
- **Picture-in-picture** has a play / pause button in the small window
- The password question also appears in the two-panes screen

**Protected archives, big Dropbox uploads, PiP and more** (v3.9)
- **Password-protected archives**: ZIP (old ZipCrypto and AES), 7z and RAR 4 ask for the password when a file is opened or
  extracted, and again if it was wrong. The password is kept in memory only until the app closes. New selection-menu entry
  **Compress to ZIP with password** makes an AES-256 ZIP. RAR 5 encryption is not supported by the RAR library
- **Extract** on a `.7z` or `.rar` file in a folder now works (it used to unpack nothing); `.tbz2`, `.tbz`, `.txz` are recognised
- **LZ4**: `.tar.lz4`, `.tlz4` and single `.lz4` files are browsed and extracted
- **Dropbox files over 150 MB** are sent in pieces (an upload session), each piece repeated up to three times if the network fails
- **Picture-in-picture** for video: Home or swipe-up keeps the video playing in a small window; also in the player's menu
- **Android TV**: the app shows on the TV home screen (basic: started from the launcher, no touch screen needed)
- **Eight more accent colours** (Ruby, Ember, Gold, Lime, Ocean, Indigo, Orchid, Cocoa), all checked for contrast
- Plain `http://` WebDAV (a NAS on the home Wi-Fi) connects again on Android 9 and newer; folders list faster (one file-attribute
  read per file instead of three); other apps are given links only to storage and the app's own folders, not the whole filesystem

**Cloud, vault and access** (v3.6)
- **S3 cloud storage**: Amazon S3, Cloudflare R2, MinIO, Wasabi, Backblaze B2, DigitalOcean Spaces as a normal connection (Network -> new connection -> S3)
- **Protected vault** (menu -> Protected vault): files encrypted on the phone, opened only with the screen lock
- **Shizuku access** (Network -> menu): Android/data and Android/obb of other apps without root
- **Owner and SELinux context** in the permissions editor, with root

**Two panes** (v3.5)
- **Two panes** (menu -> Two panes): two places at once, each a folder of the phone, the inside of an archive, or a saved network connection. Copy or move between them, delete, new folder. Side by side in landscape, one above the other in portrait

**Books and fonts** (v3.4)
- **EPUB reader**: chapters, contents list, text size, light or dark page colours, remembers your chapter. JavaScript is off and nothing outside the book is loaded
- **Font viewer** now also shows the full name, family, style and PostScript name stored in the font file

**App bundles and permissions** (v3.3)
- **Permissions** (Properties -> Permissions): shows the real Unix mode and owner, and edits owner, group and others (read, write, run). Tried as the app first, then as root; folders can apply it to everything inside
- **Install `.apks`, `.xapk`, `.apkm`** (split APKs): the parts for this phone's CPU, screen and languages are ticked for you, with a warning when a needed part is missing. XAPK expansion files are copied to Android/obb

**Archives and FTPS** (v3.2)
- **RAR** (`.rar`): listed, browsed, opened and extracted like ZIP and 7z. RAR 4 and most RAR 5 work; password-protected RAR 4 since v3.9
- **FTPS** (FTP with TLS, `AUTH TLS`): the control and data connections are encrypted. The server certificate is remembered on the first connection, like an SFTP host key

**Viewers, keyboard and disk map** (v3.1)
- **SQLite database viewer** (`.db`, `.sqlite`, `.sqlite3`): tables and views 100 rows a page, and a query box for one read-only
  SELECT. The file is opened read-only, so it cannot be changed from here
- **Font viewer** (`.ttf`, `.otf`, `.ttc`): sample text in a size you choose, and a check of English and Hindi (Devanagari) letters
- **Keyboard shortcuts** on a hardware keyboard: Ctrl+A / C / X / V / Z / F / H / G / T / W / N, Ctrl+Shift+N, F2 rename,
  Forward Delete, F5 or Ctrl+R refresh, Backspace up, Escape clears. They run the same code as the menu
- **Disk map** in the storage analyzer: a treemap of the biggest folders and files; a tap opens that item
- **Pure black in dark mode** (Settings): true black background on OLED / AMOLED screens. Off by default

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
- **Organize files** (v1.6, folder menu): sorts the loose files of the open folder into sub-folders by type, by month of
  the last change, or by extension. It shows what will move first; folders and hidden files stay; a name that is taken
  gets "(1)" instead of being overwritten
- **Secure delete / Shred** (v1.6, selection menu): overwrites the contents with random data, then deletes; folders too,
  links are never followed. (Flash memory can keep old copies out of reach of any app: encrypt first for real secrecy)
- **Compare files** (v1.6): select two text files (up to 2 MB each) to see removed / added lines side by side in colour, with
  line numbers and unchanged parts folded away. Fewest-changes (Myers) algorithm
- **Hex viewer** (v1.6, selection menu -> Open as hex): any file, only the visible rows are read, so gigabyte files open at
  once; "Go to offset" in the menu
- **Resize / convert pictures** (v1.6): copies with a chosen longest side, format (JPEG, WebP, PNG) and quality; turned the right
  way up, with no camera or location data. The originals stay
- **Background music** (v1.6, "Play in background" in the selection menu or the player): a foreground service with a
  notification (previous, play / pause, next, stop), headset and Bluetooth buttons, pauses for calls, stops when the
  headphones come out
- **Auto refresh** (v1.6): the open folder updates by itself when a file appears, changes or disappears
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
  fs/ContentSearch.kt    search inside text files and documents (docx, xlsx, pptx, odt/ods/odp, epub)
  fs/ContentSniff.kt     what a file is, by its first bytes
  fs/remote/NetErrors.kt what went wrong with a network location, in plain words (ui/NetErrorText.kt translates it)
  fs/remote/             FileSource: Local, SMB, SFTP, WebDAV, FTP (FtpFileSource + FtpListing), Root; Transfer, ProfileStore
  fs/Tar.kt              tar / tar.gz / gz reader and writer (no library)
  fs/Vault.kt            password encryption (.epro files)
  media/MusicService.kt  background music (service, notification, media session)
  fs/Organizer.kt, fs/Shred.kt, fs/ImageTools.kt   organize, secure delete, picture copies
  ui/DiffActivity.kt, ui/HexActivity.kt   file comparison and hex viewer (text/TextDiff.kt, text/HexDump.kt)
  text/                  EditHistory (undo / redo), Highlighter (source colours), TextLines (line / column)
  ui/PasswordDialog.kt   password prompt for Vault; ui/EditorEditText.kt the editor field with the line-number gutter
  ui/EditorActivity.kt   text editor            ui/SettingsActivity.kt   language, theme, switches
  util/                  Prefs (settings), AllFiles (storage access), AppLock (screen-lock check)
  fs/Treemap.kt          squarified treemap layout (disk map); fs/SqliteQuery.kt read-only query check
  fs/Rar.kt              RAR archives (junrar); fs/remote/CertificatePin.kt FTPS certificate memory
  fs/ApkBundle.kt        split-APK bundles (parts, selection, warnings); ui/BundleInstaller.kt installs them
  fs/UnixMode.kt         Unix modes (octal, rwx, checks); ui/PermissionsDialog.kt edits them
  ui/DualPaneActivity.kt two folders at once; fs/PaneRules.kt its two rules
  fs/remote/S3*.kt S3 storage; fs/VaultBox.kt + ui/VaultActivity.kt the vault; fs/root/ShellLauncher.kt su or Shizuku
  fs/Epub.kt             EPUB reading and safety checks; ui/EpubReaderActivity.kt shows the book; fs/FontMetadata.kt font names
  ui/SqliteViewerActivity.kt, ui/FontViewerActivity.kt, ui/TreemapView.kt, ui/KeyShortcuts.kt
```

## Signing

`key.jks` (alias `explorerpro`, password `explorerpro`) is a **sample key** that makes the GitHub-built APK installable
and keeps updates compatible. For a real release create your own key with `keytool`, replace `key.jks` and update
`signingConfigs` in `app/build.gradle.kts`. Do not publish a private key in a public repository.

## Good to know

- All files access is allowed for sideloaded apps. Google Play only allows it for file-manager apps after a review.
- Android 11+ still blocks other apps' `Android/data` and `Android/obb` folders for every app without special tools.
- Not included yet: Google Drive, RAR 5 encryption, scripting, a full terminal. S3-compatible storage is included; Dropbox and OneDrive are too, each with an app ID of your own.
The app manager uses QUERY_ALL_PACKAGES, which Google Play only allows for certain app types (sideloaded APKs are fine).

## Credits

Fonts: Poppins (SIL Open Font License, see `FONT-LICENSE-Poppins-OFL.txt`).
Icons: Material Symbols (Apache License 2.0).

**Releasing:** see `docs/RELEASE_CHECKLIST.md` and `docs/CHANGELOG.md`.

## License

ExplorerPro is free software, released under the GNU General Public License, version 3 or (at your option) any later version (GPL-3.0-or-later). The full licence text is in [LICENSE](LICENSE). Notices for the libraries and fonts it uses are in [NOTICE](NOTICE).
