# ExplorerPro 3.32.0: APK signature check aur sign

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain (`DUP` ek jaisa key `apk_signer` pehle se
ExplorerPro mein tha, use hata kar naya `apk_signed_by` diya gaya hai). Pehle `build-apk` aur `test` job dekhein.

Nayi dependency: `com.github.MuntashirAkon:apksig-android:4.4.0` (JitPack; settings.gradle.kts mein is group ki repository
include ki gayi hai). Ye wahi version hai jo Wize use karta hai.

## Kya hai
- Selection menu "Check or sign APK" sirf ek .apk file par dikhta hai.
- **Check signatures**: verified hai ya nahi, v1/v2/v3 schemes, signer ka SHA-256, errors aur warnings.
- **Sign a copy**: ExplorerPro ki apni key se naya file "<naam>-signed.apk" banta hai (same folder mein, naam free hona chahiye).
  Sign hone ke baad wo wapas verify hota hai; fail ho to file hata di jati hai.
- Key pehli baar banti hai (RSA 2048, 10 saal). Password `apk-sign/pass.bin` mein Android Keystore se encrypted hai.

## Ported from Wize
Signing aur verify ka approach (`ApksigApkSigningBackend`): sign, verify, phir signer certificate check. Wize ka
key storage, XAPK/APKS/APKM signing aur split APK install isme NAHI hai (neeche dekhein).

## Zaroori jaankari
- Dobara sign ki gayi app ka signature badal jata hai. Android update tabhi lagata hai jab wo same key se sign ho jo
  installed app ki hai. Original app ka update ExplorerPro-signed copy se nahi hoga.

## Test checklist
1. Ek normal APK par "Check signatures": "Signatures are valid", v2 ya v3 yes dikhna chahiye.
2. "Sign a copy": naya file "<naam>-signed.apk" bane, Check signatures usme ExplorerPro ka fingerprint dikhaye.
3. Doosri baar sign karne par "<naam>-signed (1).apk" banna chahiye.
4. .apk na ho to menu mein option nahi dikhna chahiye.
5. Install test: signed copy install ho to ho, lekin original app ko update nahi karti (ye expected hai).

## Jo nahi hua
- XAPK, APKS aur APKM ka sign (Wize ka XapkArchiveSigningBackend, ApksArchiveSigningBackend).
- Split APK install aur OBB install (Wize ka PackageInstallPreparer, ObbInstallCoordinator).
- Key import (sirf ExplorerPro ki apni key).
