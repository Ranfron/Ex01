# ExplorerPro 3.34.0: bundle signing, OBB install, cover art, file assistant

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain. Pehle `build-apk` aur `test` job dekhein.
Khaaskar: `ArchiveSigningTest`, `ObbInstallerTest`, `TagRulesTest` (CoverChangeTest), `AgentToolsTest`.

## Kya hai
1. **XAPK / APKS / APKM signing** (ApkSign screen, selection menu "Check or sign APK"): har andar ka APK ExplorerPro ki key se sign,
   manifest aur OBB/baaki payload byte-for-byte same, phir wapas verify. Wize ke XapkArchiveSigningBackend se.
2. **OBB install** (same screen, bundle ke liye "Copy OBB data" button): `main.<ver>.<pkg>.obb` aur `patch.*` ko
   `Android/obb/<pkg>/` mein copy, size aur CRC check ke saath. Purani file backup mein, fail hone par wapas.
3. **Cover art** (tag editor): picture chunein ya hataayein; save ke baad read-back verify. Ordo ke jaudiotagger code se.
4. **File assistant** (menu "AI file assistant"): OpenAI-compatible tool-calling loop. Tools: list_folder, read_text,
   find_by_name (read), create_folder, move_item, rename_item (write, har baar confirm). Undo: last move/rename.
   Path guard: shared storage ke bahar nahi, Android/data aur Android/obb read-only.

## Ported from
Wize: XAPK signing aur OBB install ka transaction logic. FreeFile: tool-calling agent ka loop (AgentOrchestrator, tools).
Ordo: cover art (SongTagIo). Sab GPL-3.0-or-later ke saath compatible.

## Test checklist
1. Ek .xapk par Check: har APK "valid: yes" dikhna chahiye. Sign a copy: "<naam>-signed.xapk" bane.
2. Bundle ke OBB files Android/obb/<pkg>/ mein aayen. (Android 11+ par ye folder aksar block hota hai: message aana sahi hai.)
3. Tag editor: cover choose karein, save, dobara kholein: cover dikhna chahiye. "Remove" par cover hatna chahiye.
4. File assistant: "Download mein kya hai?" poochhein (AI key Settings mein honi chahiye). Move ya rename par confirm aana chahiye.
   "Undo" se last move wapas aana chahiye.

## Jo abhi nahi hua
- Vault biometric unlock (Wize ka BiometricPrompt): androidx.biometric aur keystore-bound key chahiye.
- Material Files ka archive file-system provider (bada refactor).
- Amaze ka non-CloudRail media streaming.
- Assistant ke liye agent ki baaki tools (FreeFile ki 3000 lines: crypto, web, text edit, archive): sirf core port hua.
