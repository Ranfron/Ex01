# ExplorerPro against nine open-source file managers

This page lists what the other file managers in the comparison set can do, which of those features ExplorerPro
already has, and what comes next. Competitor features come from their own README files, not from running their apps.

Versions compared: ExplorerPro 3.1.0. Others: Amaze, Material Files, Fossify, Voyager, Root Files, Ghost Files
(TwinPane), FreeFile, WizeFiles, Ordo.

## Feature matrix

| Feature | ExplorerPro 3.1 | Seen in |
|---|---|---|
| Dual-pane browsing | **Yes (3.5, 3.6)**: a separate screen; each pane shows a folder, an archive or a network connection | Ghost, FreeFile, WizeFiles, Solid, X-plore |
| Tabs | Yes | most |
| Keyboard shortcuts | **Yes (3.1)** | WizeFiles, Ghost |
| Disk map (treemap) in storage analysis | **Yes (3.1)** | Ghost, WizeFiles, X-plore |
| SQLite database viewer | **Yes (3.1)** | Root Files, Amaze |
| Font viewer | **Yes (3.1)**, with the font names since 3.4 | WizeFiles, MiXplorer |
| EPUB reader | **Yes (3.4)**; MOBI is not supported | WizeFiles, MiXplorer |
| Cloud accounts (Google Drive, Dropbox, OneDrive) | **Dropbox (3.7)**; Google Drive and OneDrive not yet | WizeFiles, Ordo, Amaze (plug-in), X-plore |
| S3 storage | No | WizeFiles, FreeFile |
| FTP | Yes | Ghost, WizeFiles, FreeFile, Voyager, Material Files |
| FTPS (FTP over TLS) | **Yes (3.2)** | Ghost, WizeFiles, FreeFile |
| SFTP, SMB, WebDAV | Yes | most |
| Phone as a server (FTP, WebDAV, SFTP) | FTP and WebDAV | Ghost (also SFTP and SMB) |
| RAR archives (read) | **Yes (3.2)** | Amaze, Root Files, FreeFile, WizeFiles |
| 7z, tar.bz2, tar.xz | Yes | Root Files, FreeFile |
| Editing archive contents | No | WizeFiles, MiXplorer |
| Root access | Yes (read-only by default) | many |
| Permissions and owner | **Yes (3.3, 3.6)**: the mode and owner are shown, the permissions can be edited (as the app, else root), and with root the owner (`chown`) and the SELinux context are read and the owner changed | Material Files, Root Files |
| Shizuku access | **Yes (3.6)** | Ghost, Root Files, WizeFiles |
| Protected vault with screen-lock unlock | **Yes (3.6)** | Ordo, WizeFiles, Solid |
| Encrypted files (AES-256-GCM, PBKDF2) | Yes (`.epro`) | Amaze, WizeFiles |
| Scheduled backup and two-way sync | Yes | WizeFiles |
| Secure delete | Yes | WizeFiles |
| Trash with restore | Yes | most |
| APK installer, XAPK / APKS | **Yes (3.3)** | WizeFiles, Ghost |
| Unused-app cleanup | No | WizeFiles |
| AMOLED (true black) theme | **Yes (3.1)** | Ghost, WizeFiles, Material Files |
| On-device AI commands | No | Ordo, FreeFile |
| Music and video players | Yes (with equalizer, sleep timer) | Ordo, WizeFiles, FreeFile |
| Scripting | No (terminal only) | FreeFile (Lua), Ghost (terminal) |
| QR-authenticated nearby transfer | No (4 and 6 digit PIN) | WizeFiles |
| Android TV | No | WizeFiles |
| Interface languages | English, Hindi, Hinglish | several |

## What 3.1 added

- SQLite database viewer, read-only, with a one-statement query box.
- Font viewer with a Devanagari (Hindi) letter check.
- Keyboard shortcuts for the main screen, running the same code as the menu.
- Disk map in the storage analyzer, using a squarified treemap.

## Next steps, in order

1. **Google Drive and OneDrive** through their own sign-in, like Dropbox. Each needs an app registered with the company, and its own
   addressing (Drive uses file IDs, OneDrive a path API). Until they are added, Dropbox, S3-compatible storage (Amazon, Cloudflare R2, Wasabi,
   Backblaze, MinIO) and WebDAV (Nextcloud, ownCloud, Box, pCloud, Koofr) cover cloud access.
2. **Dropbox uploads over 150 MB** through upload sessions.
3. **Two panes as the main layout** on tablets, as a switch in Settings.
4. **Folders in the protected vault**, and a count of what the vault holds in the menu.

## Scale

ExplorerPro is about 23,500 lines of Kotlin and Java. The largest competitor in this set (WizeFiles) is about 161,000 lines.
Closing the whole gap is a multi-release job. Each release should close a few items and keep the build green.
