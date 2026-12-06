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
