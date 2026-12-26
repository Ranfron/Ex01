# ExplorerPro 3.27.0

Build status: is version ka code compile nahi hua hai (yahan SDK nahi hai). Structural checks pass hain: bracket balance,
XML, resource names, binding IDs, aur class names ke duplicates. GitHub Actions ke `build-apk` aur `test` job par pehle
dekhein. Error aaye to log bhejein.

## Feature check: donor ka best, ExplorerPro mein kya hai, kya kiya

| Feature | Best donor | ExplorerPro mein pehle se | Is version mein |
|---|---|---|---|
| Bulk rename | Wize (`BatchRenamePatternEngine`) | Haan, basic (`{name}`, `{n}`, `{date}`) | Upgrade: naya engine, duplicate/collision check, purane pattern chalte hain |
| Encrypted FTP (FTPS) | Material Files, Ordo, Amaze, Wize | Nahi, sirf plain FTP | Add: AUTH TLS, PBSZ, PROT P/C; control aur data dono encrypted |
| Ask AI about a file | FreeFile (`OpenAiCompatibleClient`) | Nahi | Add: OpenAI-compatible service, key Keystore se encrypted |
| Duplicate finder | Ghost, Wize | Haan (size, sample, SHA-256) | Koi badlaav nahi, ExplorerPro ka approach pehle se yahi hai |
| Treemap, hex, diff, content search, backup, vault, SQLite, EPUB, Markdown | Various | Haan | Koi badlaav nahi |

## Galtiyan jo pakdi gayi

- LAN scanner: naya scanner bana diya tha, jabki ExplorerPro mein pehle se ek hai. Duplicate string names build todte.
  Naya code hata diya; existing scanner 3.26 mein upgrade hua (naam, FTP/SFTP banner check, HTTPS WebDAV bug fix).
- Bulk rename inventory mein galat search (`BatchRename`) se pehle chhoot gaya tha. Ab `Bulk` naam se bhi dekha gaya.

## Theme editor par web search ka result

Root Files ka theme editor Material ke internal `ResourcesLoaderUtils` par reflection se chalta hai. Web search mein
Material ke public docs (1.14.0 ke `DynamicColorsOptions`) mein arbitrary colour palette set karne ka koi public API nahi
mila; sirf content-based source (ek seed colour), precondition aur callback hain. Isliye Root Files ka trick ExplorerPro
mein nahi laya gaya. Agla kadam: preset overlays (XML mein fixed palettes) plus custom seed colour, jo public API par chalte hain.

## Abhi baaki (agle round mein)

1. Shizuku file service (Voyager): ExplorerPro ka Shizuku sirf shell launcher aur remote source tak hai.
2. Theme editor: preset overlays plus custom seed colour (upar wali wajah se).
3. Amaze ke cloud providers (Box etc.): har provider ka SDK aur OAuth alag.
4. Material Files ka archive provider (archive ko file system ki tarah padhna): bada refactor.
5. On-device AI (Ordo, llama.cpp): model file aur NDK build chahiye. Abhi sirf remote AI hai.
6. Ghost ka backup (SMS/contacts) aur Ghost ka hosted-server abstraction: privacy aur permissions ka faisla chahiye.

## Test checklist

1. Selection > Bulk rename: `{name}-{n:3}` aur `%n (##)%E` dono try karein. Duplicate naam par error na aaye to ye ok.
2. Wi-Fi server: plain FTP ab bhi chale. FileZilla mein "Explicit FTP over TLS" chunein, pehli baar certificate accept karein.
3. PROT P ke baad file upload/download encrypted chalna chahiye.
4. Selection (ek text file) > Ask AI about this file: Settings mein https address, model aur key dalein. Key save hone ke baad dobara poochhne par key maangna nahi chahiye.
5. Bina Ask dabaye koi data bahar nahi jaana chahiye.
