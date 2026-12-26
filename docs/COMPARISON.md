# ExplorerPro against nine open-source file managers

Updated for **3.17.0** (the matrix below was last re-read against the sources in 3.17; rows marked 3.17 are new). Competitor features come from their README files, manifests, build files and folder layout, **not**
from running their apps; "best implementation" below means "the most complete or best-structured one we could see in the
source", not a benchmark. Compared: Amaze, Material Files, Fossify, Voyager, Root Files, Ghost Files (TwinPane), FreeFile,
WizeFiles, Ordo.

## The nine at a glance

| Project | Licence | UI | Kotlin lines (non-test) | Test files | Strongest at |
|---|---|---|---|---|---|
| WizeFiles | GPL-3.0-**only** | Views | ~126,500 | 453 | Everything: cloud, Transfer Center, sync, archive editing, cleanup, TV |
| Ordo | GPL-3.0+ | Views | ~127,000 | 199 | Music / video players, storage analysis, vault + backup, on-device AI commands |
| Material Files | GPL-3.0+ | Views | ~61,000 | 0 | Filesystem layer (NIO2 + Linux syscalls), symlinks, permissions, SELinux |
| Ghost Files | MIT | Compose | ~38,600 | 82 | Dual-pane, Root / Shizuku / own privilege path, ADB, hosting FTP / WebDAV / SFTP / SMB |
| FreeFile | MIT | Compose | ~38,800 | 6 | VFS design, PTY terminal, Lua scripting, encrypted ZIP, search index |
| Amaze | GPL-3.0 | Views | ~34,200 | 212 | App manager, DB reader, mature tabs |
| Voyager | GPL-3.0 | Compose | ~33,400 | 178 | Remote clients, 20 themes, zstd / lz4 archives, Android TV, tests |
| Root Files | GPL-3.0 | Views | ~7,300 | 1 | Root + Shizuku, 26 themes, password ZIP / 7z |
| Fossify | GPL-3.0 | Views | ~7,100 | 0 | Small and lean, lock for hidden items |
| **ExplorerPro 3.12.0** | GPL-3.0+ | Views | ~26,500 | 80 | See "Where ExplorerPro already leads" |

## Feature matrix

| Feature | ExplorerPro | Seen in |
|---|---|---|
| Tabs, breadcrumbs, bookmarks, list / grid | Yes | most |
| Folder shortcut on the home screen | **Yes (3.17)**, selection menu | Amaze, Fossify, Material Files, Ordo, Voyager, Root Files, Wize |
| Folders-first switch | **Yes (3.17)**, Settings | Material Files, Amaze, Fossify |
| Sort / list-grid remembered per folder | **Yes (3.17)**, "This folder only" in the sort menu | Amaze, Ordo, Wize, Material Files, Fossify, Root Files, Ghost |
| Dual pane (folders, archives, network) | Yes | Ghost, FreeFile, Wize |
| Drag and drop between panes | **Yes (3.10)** | Wize |
| SMB, SFTP, WebDAV, FTP, FTPS | Yes | most |
| S3-compatible storage | Yes (3.6) | Wize, FreeFile |
| Dropbox | Yes, files over 150 MB in pieces (3.9) | Wize, Amaze (paid plug-in) |
| OneDrive | **Yes (3.17)**, needs your own client ID; not yet run against the service | Wize, Amaze (paid plug-in) |
| Google Drive, OneDrive, Box | **No** | Wize, Amaze (plug-in), Ordo (backup to Drive) |
| Plain `http://` WebDAV | Fixed in 3.8.1 (was refused by Android 9+) | Voyager, Material Files |
| Phone as server | FTP, HTTP, **WebDAV (3.11)** | Ghost (also SFTP, SMB) |
| Nearby phone-to-phone transfer | Yes (PIN) | Wize (QR pairing), FreeFile |
| Transfer queue, resume, scheduled backup, two-way sync | Yes | Wize, Ghost |
| Search: wildcard, regex, filters, inside text and Office files | Yes | FreeFile, Wize |
| Search index | Yes (`index/`) | FreeFile, Wize, Voyager |
| ZIP, 7z, tar family, RAR (read) | Yes | Root Files, FreeFile, Wize |
| Password-protected ZIP / 7z / RAR 4 | **Yes (3.9)**; RAR 5 encryption not supported | Root Files, FreeFile (zip4j) |
| Zstandard archives | **Yes (3.11)**; LZ4 since 3.9 | Voyager |
| Archive editing in place | **ZIP only (3.10)**: add and remove in the two panes | FreeFile, Wize |
| Split ZIP | **Yes (3.12)** | FreeFile |
| Create 7z, tar.xz, tar.bz2, tar.lz4 | **Yes (3.10)** | Root Files, Wize |
| Root, Shizuku | Yes | Ghost, Root Files, FreeFile, Wize |
| Permissions, owner, SELinux context | Yes (3.3, 3.6) | Material Files, Root Files |
| Vault, AES-256-GCM encryption | Yes | Ordo, Wize, FreeFile |
| Trash, secure delete | Yes | most |
| APK / XAPK / APKS install, app manager | Yes | Wize, Ghost, Amaze |
| Image, video, audio, PDF, EPUB, font, SQLite, hex, text viewers | Yes | Wize, FreeFile |
| Picture-in-picture video | **Yes (3.9)** |
| Subtitles (.srt next to the video) | **Yes (3.10)** | FreeFile, Ordo |
| Chromecast | **No** | FreeFile, Ordo |
| Terminal | Command runner | FreeFile (real PTY), Ghost |
| Scripting | **No** | FreeFile (Lua) |
| Themes | 14 accents (8 added in 3.9) + wallpaper colours + true black | Root Files (26 + custom), Voyager (20 + custom) |
| Folder colours | Colour labels on files only | Ordo |
| Android TV | Launcher entry and banner (3.9); the file list draws a focus outline (`bg_item`); the other screens' D-pad use is not checked | Voyager, Wize |
| On-device AI commands | **No** | Ordo |
| ADB, scrcpy, flashing, SMS / contacts backup | **No** (out of scope) | Ghost |
| Languages | English, Hindi, Hinglish | several |

## Where ExplorerPro already leads (not in the other READMEs)

Search inside Word / Excel / PowerPoint / OpenDocument / EPUB files; file type detected from the first bytes;
plain-language network errors; two-way sync with a preview and a conflict folder; compare two folders; similar-photo finder;
checksum-file verify; QR-code reading from pictures; crash screen with a copyable report; Hindi and Hinglish interface.

## Missed earlier, added in 3.24.0 (from the manifests of the nine)

| Feature | Seen in (manifest) | Where |
|---|---|---|
| Receive shared files | Voyager, Ordo, Fossify, Ghost, FreeFile, Amaze, Wize, Material Files | `ui/ExternalActivity` |
| "Open with" for files / folders | Amaze, Material Files, Fossify, Ordo, Ghost, FreeFile, Wize, Root Files | `ui/ExternalActivity` |
| File picker for other apps (`GET_CONTENT`) | Amaze, Material Files, Fossify, Ordo, Root Files | `ui/ExternalActivity` |

## ExplorerPro weak spots found in this review

| # | Finding | Evidence | Status |
|---|---|---|---|
| 1 | `http://` WebDAV could be saved but never connected | No `networkSecurityConfig` / `usesCleartextTraffic`; Android 9+ refuses cleartext by default; "Find on Wi-Fi" itself fills `http://ip:port/`. Voyager and Material Files both allow it | **Fixed 3.8.1** |
| 2 | Three `stat` calls per file when listing a folder | `Entry.of` called `isDirectory`, `length`, `lastModified`. Material Files uses NIO2 attributes | **Fixed** (`Entry.of` 3.8.1, `LocalFileSource` 3.9) |
| 3 | FileProvider exposes the whole filesystem root | `file_paths.xml`: `<root-path path=".">`. The provider is not exported and grants are per-intent, so the risk is limited, but it is wider than needed | **Fixed 3.9**: paths narrowed to `/storage`, `/mnt`, app folders; anything else is shared as a cache copy |
| 4 | Release build is not shrunk | R8 off unless `-Pminify=true`; the README says a minified build "had never been run" | Partly: CI job `minified` added in 3.9; still to run on a device before it becomes the default |
| 5 | Two very large classes | `MainViewModel.kt` 1,226 lines, `MainActivity.kt` 1,034 lines | Open: split by feature (selection, search, clipboard, tabs) |
| 6 | Little UI test coverage | 80 test files, all logic; none for screens. Wize has 453, Amaze 212, Voyager 178 | Open |
| 8 | Name order could contradict itself (Latin digit vs Hindi digit), which can make the JVM sort throw | `naturalCompare` stripped only ASCII `0` but treated every Unicode digit as a digit; found by a differential test | **Fixed 3.17** |
| 9 | Thumbnails ignored the EXIF turn; transparent PNGs went black | `Thumbs.decodeImage` read no orientation and used RGB_565 for everything | **Fixed 3.17** |
| 10 | Sorting allocated on every comparison | `naturalCompare` made substrings; `Entry.name` rebuilt the name each call | **Fixed 3.17** |
| 11 | Password files used 150,000 PBKDF2 rounds | `Vault.ROUNDS`; OWASP now says 600,000 | **Fixed 3.17** for typed passwords (old files still open); the vault key stays at 150,000 by design |
| 12 | Cleartext HTTP allowed for every host | `network_security_config.xml` base-config; needed for `http://` NAS / WebDAV on any LAN address, which a domain list cannot express | Open: kept on purpose; Dropbox and S3 use `https://` in code |
| 13 | Video thumbnails decode a full-size frame, then shrink it | `Thumbs.decodeVideo` uses `getFrameAtTime(0)`; a 4K video is about 33 MB per thread | **Fixed 3.17** for upright videos (turn 0 / 180); rotated videos still take the old path until it is checked on a phone |
| 14 | `Location.Saf` listing blocks a thread and cannot be cancelled | `runBlocking` inside `loadEntries` | **Fixed 3.17** (`suspend`) |
| 15 | "Edit" on a Dropbox connection selected position -1 in the kind list | `NetworkProfileDialog` leaves Dropbox out of the list | **Fixed 3.17**: signed-in accounts offer only Delete |
| 7 | Password-protected archives cannot be opened | `SevenZip.kt`, `Rar.kt` only report it | **Fixed 3.9** (ZIP, 7z, RAR 4) |

## Roadmap

Everything below 3.8.1 was **written without a compiler**; nothing could be built or run. First make `build-apk` and
`test` pass in GitHub Actions and try the new screens on a phone.

Done in 3.17: per-folder sort and view, consistent name order, upright thumbnails, 600,000 PBKDF2 rounds for typed passwords.

Done in 3.9: password-protected archives, LZ4, Dropbox upload sessions, picture-in-picture, Android TV launcher entry,
eight accents, narrower FileProvider, one-read directory listing, CI job for the minified build.

Done in 3.12: split ZIP (create and read).

Done in 3.11: WebDAV server, Zstandard, focus outline for keyboard and remote.

Done in 3.10: drag and drop between panes, ZIP editing, 7z / tar.xz / tar.bz2 / tar.lz4 creation, free-space check before
unpacking, SRT subtitles, play / pause in the picture-in-picture window.

Still open, in order of value for risk:
1. Run the `minified` APK on a device, then make R8 the default (finding 4).
2. Split `MainViewModel` / `MainActivity` (finding 5).
3. Editing of 7z / tar; an SFTP or SMB server (Ghost has them).
4. Google Drive and OneDrive sign-in (each needs an app registered with the company, so it cannot be done from code alone).
5. Chromecast; D-pad navigation checked screen by screen for Android TV.
6. Large and separate projects: real PTY terminal, scripting, AI commands. Each is a release of its own.

## Licences

ExplorerPro is GPL-3.0-or-later, so code from the GPL-3.0 and MIT projects can be reused with its notice kept. Two cautions:
WizeFiles is **GPL-3.0-only**; a file copied from it makes that file GPL-3.0-only. Ordo and Material Files are GPL-3.0+.
So far no code has been copied from any of the nine (see `REFERENCES.md`).
