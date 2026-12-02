<div align="center">

# CAT — CodeAssist Terminal

[![Download the APK](https://img.shields.io/badge/%E2%AC%87%20Download%20the%20APK-Releases-2ea44f?style=for-the-badge&labelColor=555555)](https://github.com/thureinminnoo123/codeassist-terminal-plugin/releases)

[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-0277bd)](LICENSE)
![Platform: Android](https://img.shields.io/badge/platform-Android-3ddc84?logo=android&logoColor=white)
![CodeAssist plugin API 4](https://img.shields.io/badge/CodeAssist-plugin%20API%204-d9534f)
[![Release](https://img.shields.io/github/v/release/thureinminnoo123/codeassist-terminal-plugin?include_prereleases&color=e07b39)](https://github.com/thureinminnoo123/codeassist-terminal-plugin/releases)
[![GitHub stars](https://img.shields.io/github/stars/thureinminnoo123/codeassist-terminal-plugin?style=social)](https://github.com/thureinminnoo123/codeassist-terminal-plugin/stargazers)

</div>

A terminal for [CodeAssist](https://github.com/tyron12233/CodeAssist)'s bottom panel, packaged as a plugin app.
Build, run and script on the phone without leaving the IDE.

## Why this plugin

### မြန်မာ

CodeAssist ဟာ သူကိုယ်တိုင် Powerful ဖြစ်ပြီးသား IDE တစ်ခုဖြစ်တဲ့အတွက်ကြောင့် Terminal ကို မဖြစ်မနေ သုံးဖို့
မလိုပါဘူး။ ဒီ project ရဲ့ ရည်ရွယ်ချက်က command line နဲ့ အသုံးပြုရတာ အသားကျနေသူတွေအတွက်နဲ့ တချို့အရာတွေမှာ
CodeAssist ပြင်ပက အခြား Terminal တွေကို တွဲသုံးရတဲ့ အခြေအနေတွေကို ကျော်လွှားဖို့ Built-in Terminal plugin
တစ်ခု ဖန်တီးပေးတာ ဖြစ်ပါတယ်။

ဒါ့အပြင် အောက်ပါ အခြေအနေတွေအတွက်လည်း ရည်ရွယ်ပါတယ်။

- CodeAssist ရဲ့ Native builder နဲ့ build ပြီးတဲ့ app ကို ADB ကနေ (developer တွေ သုံးတဲ့ install လမ်းကြောင်းနဲ့)
  auto install လုပ်ချင်တဲ့အခါ။
- App ဖွင့်ဖွင့်ချင်း error ဖြစ်ပြီး လုံးဝ မပွင့်ဘဲ crash တဲ့အခါ CodeAssist ရဲ့ Native Logcat မှာ
  `No app running.` ပဲ ပြနေပြီး crash ရတဲ့ အကြောင်းရင်း မပေါ်ခဲ့ရင် Android runtime log ကို ကြည့်နိုင်ဖို့။

> CAT က Play Protect ကို မပိတ်ပါဘူး။ ADB နဲ့ install လုပ်တဲ့အခါ scan လုပ်/မလုပ်က ဖုန်းနဲ့ Android setting
> ပေါ် မူတည်ပါတယ်။

### English

CodeAssist is already a capable IDE, so a terminal is not required to use it. This plugin is for people who are
used to working on the command line, and for the cases where you would otherwise switch to a separate terminal app
next to CodeAssist. It is also meant to help when you want to:

- install an app built by CodeAssist's native builder over ADB (the developer install path), and
- read the Android runtime log when an app crashes on launch and CodeAssist's Logcat only shows `No app running.`,
  without the reason for the crash.

> CAT does not turn Play Protect off. Whether an ADB install is scanned depends on the phone and its Android
> settings.

## Features

**Terminal**
- Line terminal with up to 6 tabs, history, Tab completion, a mobile key row and a stop button.
- Full (PTY) terminal tab for `nano`, `vim`, `htop` and other full-screen programs, with find and pinch zoom.
- Search, select and copy, paste, hidden input for passwords.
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

1. Download the CAT APK from [Releases](https://github.com/thureinminnoo123/codeassist-terminal-plugin/releases) and install it.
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

- The full terminal shows Chinese, Japanese and Korean text, but not right-to-left or joined scripts such as
  Arabic and Burmese correctly. The line terminal may do better.
- History and scrollback last until CodeAssist is closed.
- Android may stop background processes, so don't rely on a long-running server while CodeAssist is in the
  background.

## Build from source

Open this folder in CodeAssist and run **Install plugin Debug · plugin**, then restart CodeAssist. The
`terminal-view` dependency comes from the JitPack repository (`https://jitpack.io`).

`plugin/module.toml` names a signing config, `cat-release`, whose keystore is not part of this repository. To
build your own copy, select your own signing config in CodeAssist or remove the `signingConfig` entries.

- The plugin SPI and Compose are `compileOnly`; they come from the IDE at load time.
- Do not minify. The IDE loads the entry point by the name in the plugin manifest.
- The entry point is declared in `plugin/src/main/res/raw/codeassist_plugin.toml` (`id = com.thurein.cat`).

| Path under `plugin/src/main/kotlin/com/thurein/cat` | Role |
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
