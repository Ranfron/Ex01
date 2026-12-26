# ExplorerPro 3.24.0: analysis aur upgrade report

**Build status:** yeh code compile ya run nahi hua hai (yahan Android SDK / Kotlin compiler nahi tha).
Sirf bracket balance, XML parsing, resource names aur function signatures check hue hain.
GitHub Actions ke `build-apk` aur `test` job pass hone tak ise tested mat maaniye.

## 1. Jo features ExplorerPro mein missing the (ab add hue)

"Best implementation" source dekhkar chuna gaya hai, apps chalakar nahi.

| Feature | Kin repos mein | Best implementation | Ab |
|---|---|---|---|
| Share to app (files save karna) | 8 of 9 (Root Files chhodkar) | Material Files `SaveAsActivity`, Voyager `IncomingShare` | Added |
| "Open with" (zip, PDF, text, folder) | Amaze, Material Files, Fossify, Ordo, Ghost, FreeFile, Wize, Root Files | Material Files | Added |
| Dusre apps ke liye file picker | Amaze, Material Files, Fossify, Ordo, Root Files | Material Files | Added |
| Paste par conflict poochna | Material Files, Wize, Voyager, FreeFile, Amaze | Material Files `FileJobConflictDialogFragment`, Wize | Added (sabke liye ek choice) |

Range selection (long press) aur search ke results saath-saath dikhna bhi add hua hai.
Code naya likha gaya hai; kisi repo se copy nahi kiya.

## 2. ExplorerPro ke weak / buggy hisse (fix hue)

| Problem | Asar | Fix |
|---|---|---|
| Replace pehle purani file delete karta tha | Disk full ya Cancel par file hamesha ke liye gayab | Pehle nayi copy, phir swap |
| Replace us folder ko delete kar sakta tha jiske andar source hai | Data loss | Ab refuse hota hai |
| Ek hi naam ke nested folders merge karna | Data loss | Sirf khali folder hatta hai |
| WebDAV server MOVE / COPY mein wahi galti | Data loss | Ab refuse hota hai |
| Jo folder read nahi hota woh khali copy hota tha | "Done" dikhta, data adhoora | Ab naam ke saath error |
| Busy hote waqt Cut-Paste | Clipboard gayab | Clipboard rehta hai |
| Trash record na likh paane par | Item list se gayab | Wapas asli jagah |
| Ek naam ki do files compress karna | Zip fail | Dusri file ka naam badalta hai |
| Search ke dauran error (jaise kharab archive) | App band | Message dikhta hai |
| Wi-Fi server par dusri website se upload (CSRF) | Security | Origin check |
| Parallel PIN guesses (HTTP, FTP) | Security | Check aur count ek step mein |

## 3. Features ki sthiti (ExplorerPro ki apni `COMPARISON.md` se)

Yeh rows maine dobara ek-ek karke verify nahi ki hain.

| Area | ExplorerPro | Jahan behtar hai |
|---|---|---|
| Tabs, dual pane, drag and drop | Hai | - |
| SMB, SFTP, FTP, WebDAV, S3, Dropbox, OneDrive | Hai (OneDrive ko apna client ID chahiye) | - |
| Search: regex, filters, file ke andar | Hai | - |
| ZIP, 7z, tar, RAR (read), passwords | Hai (RAR5 encryption nahi) | - |
| Root, Shizuku, vault, trash, app manager | Hai | - |
| 7z / tar ko in-place edit | Nahi | Wize, FreeFile |
| Google Drive | Nahi | Wize, Amaze (plug-in) |
| Chromecast | Nahi | Ordo `VideoCastSession` |
| Real terminal (PTY), scripting | Nahi | FreeFile |
| SFTP / SMB server | Nahi | Ghost `SftpHostedServer` |
| Custom theme editor | Nahi | Root Files `ThemeEditorActivity`, Voyager |
| On-device AI commands | Nahi | Ordo |

## 4. Jo nahi hua

- `MainViewModel` aur `MainActivity` ko todna: bina compiler ke itna bada refactor app tod sakta hai.
- R8 / minify default karna: pehle real phone par test chahiye.
- Section 3 ke "Nahi" wale features.
- Memory / performance ka koi measurement nahi hua. Sirf search results jaldi dikhte hain aur
  bade folder ki listing cancel ho sakti hai.

## 5. Behaviour changes

- Same naam hone par Paste ab poochta hai; Settings wali choice pehle se selected rehti hai.
- Replace ke liye thodi der purani aur nayi dono files ki jagah chahiye.
- Package name, SDK levels, signing same hain. Version 3.24.0 (71).

## 6. Phone par test karein

1. Kisi app se photo Share karke "Save to Explorer Pro".
2. File manager ya WhatsApp se zip aur PDF "Open with".
3. Browser ya mail mein attach karte waqt Explorer Pro se file chunein.
4. Same naam par Paste: Keep both, Replace, Skip.
5. App lock on karke 1-3 dobara.

## 7. Dhyan dein

- `key.jks` aur uska password project ke andar hi hain (sample key). Public release se pehle
  private key use karein. Dhyan rahe: key badalne par purane install ke upar update nahi hoga.
- Licence: ExplorerPro GPL-3.0-or-later hai. WizeFiles GPL-3.0-**only** hai; uska code copy karne
  se pehle yeh dekhein.
