# ExplorerPro 3.29.0: app data backup aur restore

Build status: compile nahi hua hai (yahan SDK nahi hai). Structural checks pass hain (brackets, XML, resource names,
binding IDs, class duplicates). Pehle `build-apk` aur `test` job dekhein.

## Kya hai

- **Backup**: app ki list mein app par tap karke "App data backup". File: `ExplorerPro/AppData/<package>-data-<time>.tar.gz`.
- **Restore**: "App data restore" par pehle us app ke backups dikhte hain (naye pehle). Chunne par confirmation aata hai.
- **Safety copy**: restore se pehle current data ek "-before-restore" archive ban kar usi folder mein save hota hai.
  Wo copy na ban paye to restore shuru nahi hota.
- **Rights**: Shizuku ready ho to Shizuku, warna root. Dono na hon to "Needs root access or Shizuku" dikhta hai.
- **Ported from Ghost Files**: tar of `<package>/...`, restore ke baad owner uid, cache group aur SELinux labels fix hote hain.
  Archive ko phone par gzip/gunzip kiya jata hai, aur restore ka data stdin se jaata hai (tmp file nahi).

## Test checklist

1. Root ya Shizuku ke bina: "Needs root access or Shizuku" message aana chahiye.
2. Kisi test app (jaise ek notes app) ka data banayein, backup lein. File ExplorerPro/AppData mein honi chahiye.
3. Us app mein data badal dein, phir restore karein. Purana data wapas aana chahiye, aur "before-restore" file bani honi chahiye.
4. Restore ke baad app khol kar login/data sahi hona chahiye (permissions aur owner sahi hone chahiye).
5. Jis app ka data nahi hai, uska backup "This app has no data yet" dikhana chahiye.

## Jo nahi hua

- SMS, contacts, call log backup (sensitive permissions, Play policy).
- On-device AI aur ISO (native NDK build chahiye; aapne ise chhodne ko kaha).
- Cloud providers (Amaze ka CloudRail commercial SDK hai).
