# Reference projects: what we took, and what we did not

ExplorerPro was checked against these open-source file managers. Licences decide what may be copied.

| Project | Licence | What we used | What we did not do |
|---|---|---|---|
| FreeFile (MetxStudio) | MIT | Design of the transfer manager: one shared job list, cancel per job (TransferQueue) | No code copied. MIT allows copying with the notice kept, if ever needed |
| Ghost Files (Ghostpanter) | MIT | Idea of resumable transfers and scheduled backups (.part files, backup jobs) | No code copied |
| WizeFiles Pro | GPL-3.0 | Idea of schedule checks and incremental sync | No code copied. Two-way sync is not built |
| Amaze File Manager | GPL-3.0 | Read for reference (tabs, network, archives) | No code copied |
| Material Files | GPL-3.0 | Read for reference (storage, NAS) | No code copied |
| Voyager | GPL-3.0 | Read for reference (SFTP, SMB, WebDAV clients) | No code copied |
| Fossify File Manager | GPL-3.0 | Read for reference (lean, no-ads design) | No code copied |
| Ordo | GPL-3.0 | Read for reference (storage analysis, vault) | No code copied |
| Root Files | GPL-3.0 | Read for reference (7z / RAR, themes) | No code copied |

**Important for publishing:** if any GPL-3.0 code is ever copied into ExplorerPro, the whole app must be released under GPL-3.0 with its source. ExplorerPro has no LICENSE file yet. Choose one before publishing it.

## Added in 3.17

| Project | Licence | Idea | Where it lives |
|---|---|---|---|
| Amaze, Ordo, WizeFiles, Material Files, Fossify | GPL-3.0 | Sort order and view remembered per folder. A common feature, so only the idea; ExplorerPro asks for it explicitly ("This folder only") instead of changing the app-wide choice silently | `fs/FolderViews.kt`, `Prefs.folderView`, `MainViewModel.syncFolderView` |

| Amaze, Fossify, Material Files, Ordo, Voyager, Root Files, Wize | GPL-3.0 | A pinned launcher shortcut for a folder. Idea only; it uses the platform's `ShortcutManagerCompat` and the extra that ExplorerPro already had | `MainActivity.pinToHome` |
| Material Files, Amaze, Fossify | GPL-3.0 | A switch for "folders first" | `Prefs.foldersFirst`, `sortEntries(foldersFirst = ...)` |

| WizeFiles, Amaze | GPL-3.0 | OneDrive as a connection. Written against Microsoft's Graph documentation, in the shape of ExplorerPro's Dropbox client | `fs/remote/OneDriveApi.kt`, `OneDriveFileSource.kt`, `ui/OneDriveSignInActivity.kt` |

No code was copied from any of the nine projects in 3.17.

## Ideas still open (not built yet)

- 7z reading (Apache Commons Compress). RAR needs a licence check first.
- Colour themes (Root Files has many; ours would be our own palettes).
- Terminal and scripting (FreeFile, MIT).
- Device-to-device sharing on the same Wi-Fi (FreeFile, MIT).
- On-device image classification for auto-sorting (Ordo idea, GPL, so only the concept).


## Added in v1.11

| Project | Licence | What we took | Where it lives |
|---|---|---|---|
| FreeFile (MetxStudio) | MIT, Copyright (c) 2026 MetxStudio | The design of nearby share: a phone announces itself on the Wi-Fi, another phone finds it, and files are sent over HTTP to a small receiver on the phone | `app/src/main/java/com/example/explorerpro/share/` |

We did not copy FreeFile's code. The discovery uses the system's own `NsdManager` (FreeFile uses the jmDNS library, which is a different licence), and the receiver is written from scratch for ExplorerPro. If any FreeFile code is ever copied verbatim, its MIT copyright notice must be kept with it.

Ghost Files (Ghostpanter, MIT) has a LAN scanner in `core/lan`. It is the next candidate for "find NAS and PCs on this Wi-Fi" in Network locations. Its `libadb/LICENSES` folder holds GPL and LGPL files, so nothing from there may be copied.


## Added in v1.12

| Library or idea | Licence | Used for |
|---|---|---|
| Apache Commons Compress 1.27.1 | Apache 2.0 | Reading 7z archives (`fs/SevenZip.kt`) |
| XZ for Java 1.10 | Public domain | The LZMA decoder that 7z archives need |
| JUnit 4.13.2 | EPL 1.0 | Unit tests (test scope only, not in the app) |
| Local network scan (idea) | Ghost Files, MIT | Looking for NAS and PCs by probing the usual ports on the local subnet. The code in `fs/remote/LanScanner.kt` is written for ExplorerPro |

Nothing from the GPL projects was copied in this version.


## Added in v1.13

| Source | Licence | What we took |
|---|---|---|
| Ghost Files, `privilege` package | MIT | The idea that privileged access is a separate, opt-in mode. Our version runs each command through `su` instead of a binder service, so there is no background daemon to keep alive |
| Ghost Files, `privilege` package | MIT | Nothing copied. The binder services (AIDL) and the wireless-debugging pairing were studied and not used |

Root access is read-only by default, refuses system partitions, and quotes every path for the shell. Shizuku (a non-root route) is the next step; it needs its library, and the version has to be checked first.


## Added in v1.15

| Source | Licence | What we took |
|---|---|---|
| WizeFiles Pro, sync planner | GPL-3.0 | Read to understand the design only: a saved state for each side, a change on one side is copied across, a change on both sides is a conflict, and deletions do not follow unless allowed. No code was copied |

Our own choices on top of that design: a conflict keeps the older copy in a `.sync-conflicts` folder on the phone instead of keeping both names in place, deletions are OFF by default and a deleted file is copied back, and a folder is never deleted while a change inside it still needs to cross. Because WizeFiles is GPL-3.0, none of its code is in ExplorerPro.


## Added in v1.19

| Source | Licence | What we took |
|---|---|---|
| Ghost Files, `terminal` module | MIT | The idea of a terminal screen inside a file manager. We did not copy its code. Ours is a line-based runner, not a terminal emulator |
| Ordo, audio player | GPL-3.0 | The idea of an equalizer with presets and band sliders. Nothing copied; the equalizer uses Android's own `android.media.audiofx.Equalizer` |

The terminal and equalizer code in this version is ExplorerPro's own.

## Added in v1.20

| Source | Licence | What we took |
|---|---|---|
| WizeFiles, APK signing module | GPL-3.0 | The idea of showing the signing certificate of an APK. Nothing copied; the fingerprint is computed with the standard MessageDigest and the certificate comes from PackageManager |

## Added in v2.1

| Source | Licence | What we took |
|---|---|---|
| Material Files, Ordo, Amaze | GPL-3.0 | The idea of a Quick Settings tile that opens a storage screen. Code is our own, using the platform TileService |
| FreeFile (Markdown) | MIT | The idea of a formatted Markdown view. Our own small parser and renderer, no library |

## Added in v2.2

| Source | Licence | What we took |
|---|---|---|
| Ordo, Wize, Material Files (DocumentsProvider) | GPL-3.0 | The idea of a read-only documents provider behind the system picker, with the MANAGE_DOCUMENTS protection. Our own class and path checks |
| Material Files, Wize (SAF folder grants) | GPL-3.0 | The idea of keeping a persistable folder permission and remembering it. Our own SafGrants object |

## Added in v2.3

| Source | Licence | What we took |
|---|---|---|
| Material Files, Ordo (SAF writes) | GPL-3.0 | The idea of creating documents through the content resolver and checking the result. Our own SafWriter; nothing copied |

## Added in v2.4

| Source | Licence | What we took |
|---|---|---|
| Ordo (tags and labels) | GPL-3.0 | The idea of colour labels on files. Our own rules and storage; nothing copied |
| Material Files, Wize (move between storage) | GPL-3.0 | The idea of removing originals only after the copy is confirmed. Our own code |

## Added in v2.5

| Source | Licence | What we took |
|---|---|---|
| Amaze, Ordo (checksums) | GPL-3.0 | The idea of checking a file against a checksum file next to it. Our own parser and writer, using FileOps.hash |
| ZXing (already in the project) | Apache 2.0 | Reading QR codes from a picture, with the core library's own reader |

## Added in v2.6

| Source | Licence | What we took |
|---|---|---|
| Our own design | MIT (this project) | Folder comparison by path, size and date, with a small time tolerance. No code taken from other projects |
| Our own design, BulkRename of the project | MIT (this project) | Name cleaning rules and the preview before renaming. The rename itself reuses the existing bulk rename step |

## Added in v2.13

| Source | Licence | What we took |
|---|---|---|
| SQLite FTS4 (Android platform) | Public domain | The full-text table used for the name index. Our own schema and queries |
| Our own design | GPL-3.0-or-later (this project) | Prefix matching and the query safety rules; the partial-file cleanup rule |

## Added in v2.14

| Source | Licence | What we took |
|---|---|---|
| Material Files, Ordo (browsing a granted tree) | GPL-3.0 | The idea of a folder list fed by the system picker's tree. Our own SafVfs, SafNav and view model code |

## Added in v2.15

| Source | Licence | What we took |
|---|---|---|
| Our own design | GPL-3.0-or-later (this project) | Copy out through the Vfs interface, with the same atomic rules as the copy to granted folders |

## Added in v2.16

| Source | Licence | What we took |
|---|---|---|
| Our own design | GPL-3.0-or-later (this project) | Progressive duplicate detection (size, sample, full hash); saved searches as one text line each |

## Added in v2.17

| Source | Licence | What we took |
|---|---|---|
| Apache Commons Compress and XZ for Java (already in the project) | Apache 2.0, Public domain | bzip2 and xz decompression for single files and tar archives |
| Our own design | GPL-3.0-or-later (this project) | Undo through the existing rename and trash steps; label migration and purge rules |
