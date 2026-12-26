# ExplorerPro 3.26.0

Build status: is version ka code compile nahi hua hai (yahan SDK nahi hai). Structural checks (bracket balance, XML,
resource names, binding IDs) pass hain. GitHub Actions ke `build-apk` aur `test` job par pehle dekhein.

## Is version mein kya badla

- **Wi-Fi par server dhoondhein** (Network dialog) ab:
  - computers ke naam dikhata hai (NetBIOS aur mDNS),
  - FTP (21, 2121) aur SFTP (22, 2222) ko unke banner se check karta hai, bina banner ke nahi maanta,
  - WebDAV tabhi dikhata hai jab server DAV header ya PROPFIND se jawab de (pehle har khuli web port WebDAV maani jaati thi),
  - HTTPS WebDAV (443, 5001) ko `https://` ke saath bharta hai (pehle `http://` tha, ye bug tha).
- Source: Ghost Files ke LAN code ke ideas, is app ke existing scanner mein jode gaye.

## Ek galti jo pakdi gayi

Is session mein pehle maine ek naya LAN scanner bana diya tha. ExplorerPro mein pehle se scanner tha
(`fs/remote/LanScanner.kt`). Do scanner aur strings ke duplicate naam build tod dete. Naya code hata diya gaya,
aur existing scanner ko upgrade kiya gaya.

## Baaki kaam (abhi nahi hua)

| Kaam | Kyun baaki hai |
|---|---|
| Root Files ka theme editor | Uska colour system Material ke reflection path par chalta hai, aur wo 1.12.0 par pinned hai. ExplorerPro 1.13.0 par hai. Device par test zaroori hai |
| Voyager ka Shizuku file service | Shizuku API dependency aur AIDL chahiye; alag multi-file kaam |
| Amaze ke cloud providers (Box etc.) | Har provider ka SDK/OAuth alag hai |
| Material Files ka archive provider | Archive ko file system ki tarah padhna; bada refactor |
| Ordo / FreeFile ka AI | On-device model runtime aur model file ka faisla chahiye |
| Ghost ka backup aur FTPS server | Shuru nahi hua |

Duplicate detection pe koi kaam nahi: ExplorerPro pehle se wahi size → sample → SHA-256 approach use karta hai jo Ghost aur Wize use karte hain.

## Test checklist

1. Network > Wi-Fi par dhoondhein: NAS ya PC ka naam dikhna chahiye.
2. Ek FTP server (ExplorerPro ka apna FTP server, port 2121) dusre phone par; wo mile aur sahi protocol bhare.
3. HTTPS WebDAV wala NAS: dialog mein `https://` aana chahiye.
4. Koi plain web page wala router: ye list mein nahi aana chahiye.
