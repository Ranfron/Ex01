# ExplorerPro 3.36.0: archive ke andar random access aur likhna

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain. Pehle `build-apk` aur `test` job dekhein.
Khaaskar: `ArchiveFileSourceTest`.

## Kya hai
- `ArchiveFileSource` ab ZIP, TAR, 7z aur RAR sab ko folder ki tarah dikhata hai (list, stat, read, add, mkdir, delete, rename).
  Index `Archives.items` se banta hai (wahi jo browse ke liye pehle se tha).
- **Random access (seek):**
  - Stored (uncompressed) ZIP entry: central directory parse karke data offset nikalta hai (`ArchiveOffsets.zipSlots`).
    `openRead(path, offset)` `RandomAccessFile` par seek karta hai. Shuru se padhna nahi padta.
  - Uncompressed TAR entry: 512-byte headers (ustar, PAX `path`/`size`, GNU long name) parse karke same tarah.
  - Compressed ZIP entry, 7z, RAR, tar.gz etc: pehli baar extract karke cache mein rakhte hain, phir seek usi copy par.
    Cache `close()` par delete hota hai.
- **Likhna (job ke saath):** add, mkdir, delete, rename `ArchiveEdit` se hote hain. Ticker job ka ticker hai, isliye progress
  job screen mein dikhta hai. RAR read-only hai, aur error message ye batata hai.

## Limits (imandari se)
- Java ZIP API offset nahi deta, isliye ZIP offsets hamne khud parse kiye. ZIP64 (4 GB se bade) aur encrypted entries ke
  liye offset nahi milta; wo cache se padhe jaate hain.
- Compressed entry mein seek ka matlab: cache se seek (pehli baar poori entry extract hoti hai).
- Rename: pehle naya naam add hota hai, phir purana hata hai. Beech mein interruption ho to dono naam dikh sakte hain,
  error message ye batata hai.
- Abhi koi menu entry archive ko folder ki tarah nahi kholti; ye engine hai. Browse ke liye `Location.Arc` pehle jaisa hai.
  Archive ke andar paste/move ko job runner se jodna next step hai.

## Test checklist
1. Stored ZIP ke bade file ka beech se read (seek) sahi hona chahiye.
2. Tar mein file add, rename, delete: list har baar sahi dikhni chahiye.
3. 7z file kholne par entry padhne mein koi error nahi.
4. RAR mein likhne ki koshish: "read-only" message aana chahiye.
