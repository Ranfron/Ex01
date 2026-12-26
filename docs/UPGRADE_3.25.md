# ExplorerPro 3.25.0: baaki features

**Build status:** yeh code compile ya run nahi hua hai (yahan Android SDK / Kotlin compiler nahi tha). Sirf syntax balance,
XML, resource references aur binding IDs check hue hain. GitHub Actions ke `build-apk` aur `test` job pass hone tak ise
tested mat maaniye.

## Kya add hua

| Feature | Kahan milega | Source / library | Seema |
|---|---|---|---|
| 7z, tar.* edit | Dual pane: add / delete | commons-compress (pehle se) | Poora archive dobara likhta hai; encrypted 7z nahi |
| Google Drive | Network menu | Naya code (Drive API v3) | Apni client ID chahiye; Google Docs/Sheets list nahi hote |
| Chromecast | Photo viewer, media player: "Cast to TV" | Ordo (GPL-3.0+) se port | Screen khuli rakhni hogi |
| Full terminal (PTY) | Terminal screen: "Full terminal" | Termux libraries (Apache 2.0) | Root nahi |
| SFTP server | Wi-Fi server screen | Apache MINA SSHD | Sirf jab uploads allowed hon |
| Lua scripts | Terminal screen: "Scripts" | LuaJ | Sirf shared storage; delete trash mein |
| Custom colour | Settings: accent ke end mein | Material | Android 12+ |

Bug fix: archive ko (ya uske folder ko) usi archive mein **Move** karne par archive delete ho sakta tha.

## Jo nahi kiya, aur kyun

- **SMB server:** Windows port 445 par hi connect karta hai, aur bina root Android app 1024 se neeche ka port nahi le sakta.
- **AI commands:** on-device model aur real phone par testing chahiye.
- **R8 default:** pehle minified build phone par chalakar dekhna zaroori hai.
- **MainViewModel / MainActivity split:** bina compiler itna bada refactor app tod sakta hai.
- **Android TV D-pad:** device ke bina verify nahi ho sakta.

## Google Drive setup

1. console.cloud.google.com mein project banayein aur **Google Drive API** enable karein.
2. OAuth consent screen mein apna email **test user** banayein.
3. Credentials > OAuth client ID > **Android**: package `com.example.explorerpro`, SHA-1 `keytool -list -v -keystore key.jks` se.
4. Client ke Advanced settings mein **Custom URI scheme** on karein.
5. Client ID `fs/remote/GoogleDriveApi.kt` ke `CLIENT_ID` mein daalein.

"Testing" status mein Google ka sign-in lagbhag 7 din mein expire ho jaata hai. Sabke liye release karne se pehle poore Drive
access wale app ko Google verification karani padti hai.

## Agar build fail ho

Nayi libraries teen hain, aur har feature alag hataya ja sakta hai:

- `terminal-*` (JitPack): `PtyActivity`
- `sshd-*`: `SftpHostServer`
- `luaj-jse`: `LuaRunner`, `ScriptActivity`

Error log bhej dein, to hatane ke bajay fix karna behtar hoga.

**Play Store se pehle:** Termux v0.118.0 ki native library purani hai; 16 KB page size wale Android 15+ phones ke liye uski
alignment check karein.

## Test checklist

1. Dual pane: tar.gz aur 7z mein file add karein, delete karein, phir extract karke dekhein.
2. Google Drive: sign in, list, upload (badi file bhi), download, rename, delete.
3. Cast: ek MP4, ek MP3, ek JPG; pause, seek, stop.
4. Full terminal: `ls`, `vi`, Ctrl+C, rotate, keyboard.
5. SFTP: computer se `sftp -P 2222 user@PHONE_IP` (password = screen wala PIN); galat PIN 5 baar.
6. Scripts: teeno examples ek test folder mein; endless loop par Stop.
7. 3.24 wali checklist bhi (share, open with, file picker, paste conflict).
8. Minified build (`minified` job) alag se chalayein.
