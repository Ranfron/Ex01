# ExplorerPro 3.39.0: remote media stream, multi-song tags, assistant tools, OBB check

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain. Pehle `build-apk` aur `test` job dekhein.
Khaaskar: `TagRulesTest` (MergeTagsTest), `AgentToolsTest` (ToolRegistryTest), `ByteRangesTest`.

## 1. Remote media stream (SFTP, SMB, WebDAV, Google Drive, ...)
- Network screen mein audio/video tap karne par `playRemote`: alag connection (`RemoteSources.open`) se
  `MediaStreams.register` hota hai, phir player khulta hai. Stream ka connection player band hone par band hota hai.
- Baaki files pe download wahi hai.
- Ek hi folder ke baaki media ka playlist abhi nahi bana (screen ki row list ka structure alag hai); ek file chalti hai.

## 2. Ek se zyada songs ke tags
- `SongTagIo.merge`: common value rakhta hai, alag ho to khaali. `differs` se hint dikhta hai.
- Save sab files par, lekin pehle sab backup. Koi file fail ho to jo likhi ja chuki thi wo wapas hoti hai.
- Undo sab files ko restore karta hai.
- Cover: sab songs ka same cover ho to dikhta hai; badalne par sab par lagta hai.

## 3. File assistant ke naye tools
- `search_text`, `file_info`, `copy_item`, `delete_item`, `write_text`, `archive_list`, `archive_extract`.
- Writes (copy, delete, write, extract, create, move, rename): har baar confirm.
- `delete_item` pakka delete hai (trash nahi). Ye confirm message mein likha hai.
- `write_text` existing file replace karta hai (confirm ke baad), undo nahi hota.

## 4. Bundle install mein OBB
- `copyObbs` pehle `ObbInstaller` (size, CRC, rollback) se copy karta hai. Naam standard na ho to purana manifest-target
  wala rasta chalta hai.

## Jo abhi nahi hua (decision chahiye)
- **Vault biometric key-level binding**: abhi biometric ek gate hai, jaise credential screen. Asli key-level binding ke
  liye ek design decision chahiye: (a) password sirf biometric se khulne wali key se seal ho, to background operations
  (VaultBox ka encrypt/decrypt) ke liye har baar biometric chahiye; ya (b) session mein password memory mein, 5 minute tak.
  Dono ke tradeoff hain, isliye ye aapke faisle ke bina nahi karna chahiye.
- Ordo ka on-device AI aur ISO (aapne chhodne ko kaha tha).
- FreeFile ke crypto aur web tools: ye user data aur network se judte hain, inhe alag security review chahiye.
