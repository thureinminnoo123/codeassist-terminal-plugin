# Third-party notices

CAT Terminal's licence covers its own source code only. The components below keep their own licences.

## Included in the APK

| Component | Licence | Credit |
| --- | --- | --- |
| [Termux terminal-view and terminal-emulator](https://github.com/termux/termux-app) 0.118.0 | Apache-2.0 (the termux-app repository's exception to its GPLv3) | Based on [Terminal Emulator for Android](https://github.com/jackpal/Android-Terminal-Emulator) by Jack Palevich and contributors; Termux developers and contributors |
| [Kotlin standard library](https://github.com/JetBrains/kotlin) | Apache-2.0 | JetBrains s.r.o. and contributors |
| [AndroidX Annotation](https://developer.android.com/jetpack/androidx/releases/annotation) | Apache-2.0 | The Android Open Source Project |

A copy of the Apache License 2.0 is in
[`plugin/src/main/res/raw/apache_license.txt`](plugin/src/main/res/raw/apache_license.txt) and inside the app.

## Provided by CodeAssist at run time (not included)

| Component | Licence |
| --- | --- |
| [CodeAssist](https://github.com/tyron12233/CodeAssist) plugin API (`plugin-api`, `plugin-ui-api`, `platform-core`) | GPL-3.0-or-later WITH Classpath-exception-2.0, which lets a plugin built against these modules use any licence. The rest of CodeAssist is GPL-3.0-or-later. |
| Jetpack Compose | Apache-2.0 |

## Downloaded separately (not part of this source tree or the APK)

The Linux tools (bash, Python, Git, OpenSSH, adb and others) are built from
[termux-packages](https://github.com/termux/termux-packages) recipes for CodeAssist's data folder. Each package
keeps its own licence. Licence files are normally under `$PREFIX/share/doc` and `$PREFIX/share/LICENSES`.

Binaries, build workflows and source releases are in
[cat-terminal-packages](https://github.com/thureinminnoo123/cat-terminal-packages/releases).

## Trademarks

GitHub and the GitHub logo are trademarks of GitHub, Inc. They are used only to mark links to GitHub and are not
covered by this project's licence. Other names belong to their owners.
