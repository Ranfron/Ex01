# ExplorerPro 3.31.0: music tag editor

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain. Pehle `build-apk` aur `test` job dekhein.
Nayi dependency: `net.jthink:jaudiotagger:3.0.1` (LGPL-2.1+, Ordo Music ke saath same).

## Kya hai
- Selection menu mein "Edit tags" sirf ek editable audio file (mp3, flac, ogg, m4a, m4b, mp4) par dikhta hai.
- Save se pehle numbers aur saal check hote hain. Sirf badle hue fields likhe jaate hain.
- Likhne ke baad tags wapas padh kar check hote hain. Original file backup mein rehti hai, Undo se wapas.
- Undo ka Snackbar band hone par backup delete hota hai.

## Ported from Ordo Music
Temp copy, tag likhna, read-back verify, backup, atomic replace aur fail hone par original wapas: `tags/SongTagIo.kt`.
Editable formats: `tags/TagEditRules.kt`. Ordo ka cover art editing abhi nahi liya.

## Test checklist
1. mp3 file kholein, title badlein, Save: Tags saved dikhna chahiye, media scanner mein naya title dikhna chahiye.
2. Undo dabayein: purane tags wapas aane chahiye.
3. Year mein "20x5" ya track 5 / total 3: Save par error dikhna chahiye, kuch save nahi hona chahiye.
4. wav file par "Edit tags" menu mein nahi aana chahiye.
5. Kuch change na karke Save: "Nothing was changed" aana chahiye.

## Jo nahi hua
- Cover art (picture) edit.
- Ek saath bahut files ka tag edit (sirf ek file).
- Ghost ka ID3v1 writer (ye jaudiotagger se bahut kam hai, isliye nahi liya).
