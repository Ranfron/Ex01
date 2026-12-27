# ExplorerPro 3.37.0: archive ke andar paste, delete, rename, create

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain. Pehle `build-apk` aur `test` job dekhein.

## Kya hai
Archive tap karke (pehle jaisa, `Location.Arc`) kholne par ab ye kaam hote hain:
- **Paste** (copy ya cut): `ArchiveEdit.add` se, ek hi rewrite mein sab items. Job screen par progress aur cancel.
  Cut ke baad originals `FileOps.delete` se hatate hain. Busy hone par clipboard nahi hatta.
- **Delete**: selected entries `ArchiveEdit.remove` se. Folder ke saath uska sab kuch.
- **Rename**: `ArchiveFileSource.rename`: naya naam add, phir purana remove. Folder bhi chalta hai.
- **Naya file / folder**: `ArchiveFileSource.write` / `mkdir`. Same naam ho to "already exists".
- RAR: sirf read-only. Ye message dikhata hai, koi change nahi hota.

## Conflict (imandari se)
Archive mein ek naam do baar nahi ho sakta. Isliye:
- Skip: clashing items chhod diye jaate hain.
- Baaki policies (Keep both, Replace): purana entry replace hota hai. "Keep both" yahan naya naam nahi banata.

## Pehle se kya tha, aur kya abhi nahi
- Pehle se: archive ko folder ki tarah browse karna, aur `ArchiveEdit` ka dual-pane se paste.
- Abhi nahi: archive se file ko media player mein seek karke chalana (engine random access deta hai, lekin player ko
  ye source abhi nahi diya). Archive file ko viewer mein kholne par ab bhi poora cache mein extract hota hai.
- Abhi nahi: archive ke andar "Open in Archive edit" wali alag screen; ye sab usi folder view se hota hai.

## Test checklist
1. Zip ya tar kholein, andar file paste (copy) karein: progress job screen par dikhna chahiye, list mein naya item aana chahiye.
2. Cut ke baad originals ghar se hat jaane chahiye.
3. Ek item select karke delete: archive se hatna chahiye. Folder delete karne par uska content bhi jaana chahiye.
4. Rename: naya naam list mein aana chahiye. Same naam wale ko "already" message aana chahiye.
5. 7z mein bhi wahi kaam; RAR mein paste/rename/delete par read-only message aana chahiye.
6. Skip ke saath clash: wo item archive mein nahi jaana chahiye, baaki chale jaane chahiye.
