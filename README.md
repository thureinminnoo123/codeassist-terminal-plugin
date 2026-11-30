# CAT — CodeAssist Terminal

A terminal for [CodeAssist](https://github.com/tyron12233/CodeAssist)'s bottom panel, packaged as a plugin app.
Build, run and script on the phone without leaving the IDE.

## Features

**Terminal**
- Line terminal with up to 6 tabs, history, Tab completion, a mobile key row and a stop button.
- Full (PTY) terminal tab for `nano`, `vim`, `htop` and other full-screen programs.
- Search (line terminal), select and copy, paste, hidden input for passwords.
- Tap `File.kt:42` in the output to open that line in the editor (files in the open project).
- `$PROJECT` holds the open project's path.

**Linux tools** (optional, installed from inside the terminal)
- bash, Python, git, OpenSSH and `pkg` / `apt` with the
  [CAT package repository](https://github.com/thureinminnoo123/cat-terminal-packages).
- Install more as needed, for example `pkg install vim htop`.

**ADB over wireless debugging**
- One button to pair (code typed into a notification) and connect.
- Install your APK, run it and follow its log. Common install errors are explained.

## Requirements

| | |
| --- | --- |
| CodeAssist | package `com.tyron.code`, plugin API version 4 |
| App | Android 8.0 or newer |
| Linux tools | arm64 phone; about 62 MB download, about 160 MB installed |
| Wireless debugging | Android 11 or newer and Wi-Fi |

Tested so far on one phone (Samsung, Android 13, arm64). Reports from other devices are welcome.

## Install

1. Install the CAT APK.
2. Restart CodeAssist.
3. Check that **CAT** is enabled in **Settings > Plugins > Installed**. If the tab is missing, that row says why.
4. Open a project, open the bottom panel and choose **Terminal**.
5. For the Linux tools, tap **Install** in the terminal.

Open the CAT app from the phone's launcher for the setup guide, links and licences.

## Connect ADB

Menu names differ a little between phones.

1. **Turn on Developer options:** Settings > About phone > Software information, tap *Build number* 7 times.

   <img src="plugin/src/main/res/drawable-nodpi/adb_step_1.webp" width="270" alt="Build number">

2. **Turn on Wireless debugging** in Developer options.

   <img src="plugin/src/main/res/drawable-nodpi/adb_step_2.webp" width="270" alt="Wireless debugging">

3. **Tap the green ADB button** in CAT Terminal. Allow notifications if asked, then tap ADB again.

   <img src="plugin/src/main/res/drawable-nodpi/adb_step_3.webp" width="270" alt="ADB button">

4. In Wireless debugging, tap **Pair device with pairing code** and keep the box open.

   <img src="plugin/src/main/res/drawable-nodpi/adb_step_4.webp" width="270" alt="Pairing code box">

5. Tap **Enter code** on the CAT notification and send the 6 digits. CAT connects by itself.

   <img src="plugin/src/main/res/drawable-nodpi/adb_step_5.webp" width="270" alt="Code in the notification">

6. The ADB button turns red. Build your app, then tap the **APK** button to install, run and read its log.

   <img src="plugin/src/main/res/drawable-nodpi/adb_step_6.webp" width="270" alt="Connected">

When you finish, tap the red ADB button and turn Wireless debugging off.

## Security and privacy

- The plugin runs inside CodeAssist's process, with CodeAssist's permissions. Commands you run, and packages you
  install, have the same access, including your projects.
- Wireless debugging gives powerful access to the phone. Turn it off when you are done. CAT runs its ADB server
  on a private Unix socket in CodeAssist's data folder.
- App logs can contain personal data. Check them before sharing.
- The Linux base download is checked against a pinned SHA-256. `apt` checks the package repository's signature.

## Known limits

- Search is not available in the full terminal tab yet.
- History and scrollback last until CodeAssist is closed.
- Android may stop background processes, so don't rely on a long-running server while CodeAssist is in the
  background.

## Build from source

Open this folder in CodeAssist and run **Install plugin Debug · plugin**, then restart CodeAssist. The
`terminal-view` dependency comes from the JitPack repository (`https://jitpack.io`).

- The plugin SPI and Compose are `compileOnly`; they come from the IDE at load time.
- Do not minify. The IDE loads the entry point by the name in the plugin manifest.
- The entry point is declared in `plugin/src/main/res/raw/codeassist_plugin.toml` (`id = com.terminal.plugin`).

| Path under `plugin/src/main/kotlin/com/terminal/plugin` | Role |
| --- | --- |
| `CATUiPlugin.kt` | Plugin entry point |
| `TerminalController.kt`, `TerminalTabs.kt` | State and tabs |
| `engine/` | Shell, PTY, installer, ADB, output parsing, file links |
| `ui/` | Compose panel shown in CodeAssist |
| `PluginInfoActivity.kt`, `app/` | The app's own screen: guide, links, licences |

## Source code of the Linux packages

The Linux packages are separate programs under their own licences, many of them GPL or LGPL. Their binaries,
build workflows and source releases are in
[cat-terminal-packages](https://github.com/thureinminnoo123/cat-terminal-packages/releases).

## Licence

CAT Terminal's own source code is licensed under the [Apache License 2.0](LICENSE).
Copyright 2026 Thurein Minn Oo.

Third-party components keep their own licences. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

CAT Terminal is an independent project. It is not an official product of, or endorsed by, CodeAssist, Termux or
GitHub. Their names and logos belong to their owners.
