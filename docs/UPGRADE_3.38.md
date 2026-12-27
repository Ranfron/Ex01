# ExplorerPro 3.38.0: archive ka audio/video seek ke saath

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain. Pehle `build-apk` aur `test` job dekhein.
Khaaskar: `ByteRangesTest`.

## Kya hai
- `net/MediaStreams`: 127.0.0.1 par ek chhota HTTP server. Har stream ka random token URL mein hota hai, to dusri app
  stream ka andaza nahi laga sakti. HTTP Range (206, suffix range, HEAD, 416) poora support hai, taaki player seek kar sake.
- Archive mein audio/video tap karne par ab poori entry extract nahi hoti. `ArchiveFileSource` se seedhe stream hoti hai.
  Stored ZIP/TAR entries par seek sach mein file ke offset se hota hai.
- Player: `setVideoPath` stream URL leta hai. Info aur Cast virtual archive item par saaf message dikhate hain.
- Player band hone par stream band hota hai, aur source tab band hota hai jab uska koi stream na bache.

## Abhi nahi hua
- Remote profiles (SFTP, SMB, WebDAV, Google Drive) ko player se jodna. Server ye bhi serve kar sakta hai (ye ek
  `FileSource` se chalta hai), lekin remote profile kholne ka rasta abhi player tak nahi pahunchta. Ye agla kaam hai.
- Audio/video ke alawa dusre files (PDF, text) ka seek. Ye viewer ka kaam hai.

## Test checklist
1. Zip ke andar ek mp4 ya mp3 tap karein: player seedha chalna chahiye, poori extract hone ka wait nahi.
2. Player mein seek bar se aage-peeche jaayein: sahi jagah se chalna chahiye.
3. Info ya Cast dabayein: "This item plays from inside an archive" message aana chahiye.
4. Player band karke wapas kholein: sab wapas chalna chahiye.
