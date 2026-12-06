# ExplorerPro design

## The subject

ExplorerPro is a file manager for phones. People use it to find a photo, move a download, read a PDF, or
reach a NAS at home. They read English, Hindi and Hinglish, and many of them are not technical. The design
should make files easy to recognise at a glance and should never get in the way of the file.

## The point of view

**Every kind of file has its own colour, and the colour tells you what it is.** Photos are green, videos
violet, documents blue, archives brown, apps teal. The colour appears on the icon badge of each row. Controls
use the accent colour that the person chose, and file types never use it. Everything else stays quiet: flat
rows, no shadows, no gradients.

## Tokens

| Token | Light | Dark | Use |
|---|---|---|---|
| Background | #F5F7FB | #0E1218 | Page |
| Card | #FFFFFF | #171C26 | Dialogs, settings cards |
| Accent (6 presets, or the wallpaper colour on Android 12+) | e.g. Sapphire #0B52C9 | #AEC6FF | Buttons, switches, selection |
| Folder | #8A5A00 | #FFC94D | Folder icons |
| Image | #1E7A43 | #6FD694 | Pictures |
| Video | #7E57C2 | #B78AE0 | Videos, also WebDAV connections |
| Audio | #C2185B | #F48FB1 | Music |
| Archive | #7B5E53 | #BCA196 | ZIP, TAR, 7Z |
| App (APK) | #00796B | #4DB6AC | Installers, also SFTP connections |
| PDF | #C62828 | #FF8A80 | PDF |
| Document | #1A6FD1 | #8AB4F8 | Word, text documents, also SMB connections |
| Text | #5F6368 | #B0B5BE | Source and plain text |
| Other | #5E6679 | #A0A7B6 | Everything else |

The checker in `docs/tools/contrast_check.py` reads these values from the app's resources and fails the build
when one falls below 4.5:1 for text or 3:1 for icons. The last run passed every accent and every file-type
colour in both modes (lowest value: 4.62:1, the Document blue on light).

## Type

Poppins, which covers Latin and Devanagari, so English, Hindi and Hinglish share one face. Sizes come from
Material 3 and are not changed. Titles are Semibold, body text Regular, labels Medium. Labels are never set in
capitals, and metadata is not joined with separators such as "A · B · C".

## Layout

Lists are flat: a 48 dp icon badge, a name, and one line of details, with about 8 dp between rows. Grids show
the same badge above the name. Selected rows take the accent container colour. Settings uses cards with a
radio list. The accent picker shows a colour swatch next to each option.

## Principles

1. The file type is the strongest colour on screen. Controls never borrow the file colours.
2. Colour must not be the only way to tell things apart. Every icon also has its own shape.
3. Nothing animates unless a person has just done something (opening, selecting, changing the accent). Motion
   respects the system setting that turns animations off.
4. Emptiness and errors say what happened and what to do next, in plain words.

## Self-review of this pass

- **Folder icons were too pale.** The old amber measured 1.87:1 on the light background, below the 3:1 minimum for
  icons. It is now a deeper ochre (5.53:1).
- **Two types shared a hue family with others.** Audio was orange, close in hue to the folder ochre, and it
  measured only 2.66:1 on the light background. It is now a magenta. APK was green, the same family as Image,
  and is now a teal.
- **Only the badge takes the file colour.** The icon sits on a pale tint of the same colour, not on a solid block,
  so a list of 50 files does not turn into a rainbow.
- **Glass effects were left out on purpose.** The blurred card from the Ordo project looks good in a few
  places, but blur costs battery on low-end phones, and it lowers contrast under text. Flat is clearer here.
- **Gradients and dark-blue hero headers were left out** because they would look like every other app.

## What is ideas-only from the reference projects (no code copied)

| Project | Licence | Idea used |
|---|---|---|
| Ordo | GPL-3.0 | Accent presets, and a contrast test for every accent (we wrote our own checker) |
| FreeFile | MIT | A palette per theme, each with a light and a dark version |
| Root Files | GPL-3.0 | A catalogue of named themes (we kept the idea to a small set) |
| Material Components | Apache 2.0 | Dynamic colour from the wallpaper, on Android 12 and newer |

## Done in v1.10

- The drawer's storage summary: a bar by file type and one tile per type, in the same colours as the file list.
- Hinglish and Hindi strings for every screen added since v1.7.

## Still to do

- Network folders in the main browser tabs (today they open in their own screen).
- Reading 7z archives (Apache Commons Compress). RAR needs a licence check first.
- A home grid for Recent and Large files, next to the type tiles.
- A device-to-device share on the same Wi-Fi (FreeFile's approach, MIT).
