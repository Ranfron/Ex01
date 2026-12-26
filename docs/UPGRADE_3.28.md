# ExplorerPro 3.28.0: sabhi baaki items ka status

Build status: is version ka code compile nahi hua hai (yahan SDK nahi hai). Structural checks ho chuke hain. Pehle
`build-apk` aur `test` job dekhein; AGP 9 ke liye `buildFeatures.aidl` aur `buildConfig` ab explicit on hain.

## Kya hua

| Item | Donor | Kya mila | Status |
|---|---|---|---|
| Shizuku file service | Voyager | ExplorerPro ke paas sirf shell tha. Ab AIDL service (list, read, write, mkdir) poori tarah port hai, `shizuku/` mein. Shell fallback bhi hai | **Done** (build aur device test baaki) |
| Theme editor | Root Files | 13 named palettes, wallpaper, custom seed aur Pure black pehle se hain. Per-colour editing ke liye Android ka public API nahi (web search se verify) | **Covered**, koi naya code nahi |
| Cloud providers (Box etc.) | Amaze | Amaze cloud CloudRail (commercial SDK, licence key) par chalta hai. Dropbox, OneDrive, Google Drive ExplorerPro mein native hain | **Not ported** (SDK licence) |
| Archive provider | Material Files | Zip, 7z, tar, rar, jar pehle se hain. ISO Material mein native libarchive se padha jata hai | **Not ported** (native code, blind build risky) |
| App data backup | Ghost Files | `tar -C /data/data` root/Shizuku se. Restore mein uid aur SELinux context ka risk hai | **Pending**: wiring agle step mein |
| SMS, contacts, call log backup | Ghost Files | Sensitive permissions, Play policy ka risk | **Not ported** (privacy) |
| On-device AI | Ordo, FreeFile | llama.cpp NDK aur model file chahiye | **Not ported**: remote AI (3.27) hai |

## Shizuku service ka test checklist

1. Shizuku chalu ho, ExplorerPro ko permission di ho, Network mein "This phone, with Shizuku" profile banayein.
2. Android/data aur Android/obb browse karein: folders aur sizes sahi dikhne chahiye.
3. Ek file copy karke wapas paste karein (write service se jayegi). Bina commit kiye file adhoori nahi honi chahiye.
4. Rename aur delete shell se chalenge: wo pehle jaise kaam karne chahiye.
5. Shizuku band karke profile kholen: shell fallback se wahi message aana chahiye jo pehle aata tha.
