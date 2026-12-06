# Release checklist

Work through this in order. Each step has a clear done condition.

1. **Build passes.** The `build-apk` and `test` jobs on GitHub Actions are green. If not, send the failing log.
2. **Tests pass.** `./gradlew testDebugUnitTest` runs every file under `app/src/test`. The colour check
   (`python3 docs/tools/contrast_check.py`) exits with code 0.
3. **Licence decided.** Choose GPL-3.0 or MIT-only for the app. Add a `LICENSE` file and say so in the README.
   If any GPL-3.0 code is in the app, the app must be GPL-3.0 with its source published.
4. **Signing key is not in git.** Remove `key.jks` from the repository (`git rm --cached key.jks`), store the
   keystore and its passwords as CI secrets, and rotate the key if the repository has ever been public.
5. **Device check.** Test on at least Android 8 (API 26), Android 12 (API 31, wallpaper colours), Android 14,
   and Android 15, on a phone and, if possible, a tablet.
6. **Feature check by hand:**
   - Network locations: SMB, SFTP, WebDAV, and "Find on Wi-Fi".
   - Nearby share between two phones: a wrong PIN is refused, and five wrong PINs block the sender for five minutes.
   - Root access (rooted phone only): opens read-only, refuses to change `/system`.
   - Two-way sync: the preview is correct, a conflict keeps the newer copy and the older one lands in `.sync-conflicts`.
   - Backup: "Run now" copies new files, and "Wi-Fi only" is honoured.
   - 7z: open a file inside an archive and extract one.
   - Crash report: force a crash in a debug build, restart, and check that the report is offered.
7. **Accessibility.** Run a TalkBack pass on the file list, the drawer tiles and the dialogs. Check the layout at
   200% font size.
8. **Languages.** Read the English, Hinglish and Hindi screens for missing or cut-off text.
9. **Privacy.** Everything is stored on the phone. There are no analytics. A crash report is sent only when the
   person chooses to share it. List every permission the app asks for, and why, in the store listing.
10. **Store listing.** Screenshots, description, privacy policy link.
11. **Version.** Bump `versionCode` and `versionName`, add the release to `docs/CHANGELOG.md`, and tag the commit.
