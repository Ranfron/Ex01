# ExplorerPro 3.39.1: build fix (strings)

Build error (`mergeReleaseResources`): `values/strings.xml`, `apk_notice`: "Invalid unicode escape sequence". Cause: an
apostrophe in a new string ("app's", "ExplorerPro's") was not escaped; Android string resources need `\'`.

Fix: every string resource in `res/values*/` now has its apostrophes and double quotes escaped and no lone backslashes.
No text or behaviour changed. Checked: all resource files parse, no unescaped apostrophe is left.

Note: the `stripReleaseDebugSymbols` line ("Unable to strip libtermux.so, libzstd-jni") is a warning, not an error.
The libraries are packaged as they are, which only makes the APK a little bigger.
