package com.terminal.plugin.app

/** The words and links on the app's own screen. Nothing here is used inside CodeAssist. */
internal object AppContent {
    // Change these two if the repository or the copyright holder is named differently.
    const val SOURCE_URL = "https://github.com/thureinminnoo123/codeassist-terminal-plugin"
    const val COPYRIGHT = "Copyright 2026 Thurein Minn Oo"

    private const val PACKAGES_URL = "https://github.com/thureinminnoo123/cat-terminal-packages"

    class Link(val title: String, val url: String)

    /** [image] is a drawable name; the guide shows a placeholder until a file with that name is added. */
    class Step(val title: String, val text: String, val image: String)

    val startSteps = listOf(
        "Restart CodeAssist after installing or updating this app.",
        "Check that CAT is enabled in Settings > Plugins > Installed.",
        "Open a project, open the bottom panel and choose Terminal.",
        "For bash, Python, git and ssh, tap Install in the terminal (once).",
    )

    const val ADB_INTRO = "Wireless debugging lets CAT install your APK on this phone, run it and show its log. " +
        "You need Android 11 or newer, a Wi-Fi connection and the Linux tools installed in the terminal. " +
        "Menu names differ a little between phones."

    val adbSteps = listOf(
        Step(
            "Turn on Developer options",
            "Settings > About phone > Software information, then tap Build number 7 times. " +
                "Skip this if Developer options is already on.",
            "adb_step_1",
        ),
        Step(
            "Turn on Wireless debugging",
            "Settings > Developer options > Wireless debugging. Switch it on and allow your Wi-Fi network.",
            "adb_step_2",
        ),
        Step(
            "Tap ADB in CAT Terminal",
            "In CodeAssist open the Terminal panel and tap the green ADB button. The first time, CAT starts " +
                "pairing and opens Developer options. If it asks for notification permission, allow it and " +
                "tap ADB again.",
            "adb_step_3",
        ),
        Step(
            "Open the pairing code box",
            "In Wireless debugging, tap \"Pair device with pairing code\". Keep the box open.",
            "adb_step_4",
        ),
        Step(
            "Type the code in the notification",
            "Pull down the notifications, tap \"Enter code\" on the CAT notification and send the 6 digits. " +
                "CAT then connects by itself.",
            "adb_step_5",
        ),
        Step(
            "Install and run",
            "Back in CodeAssist the ADB button is red when connected. Build your app, then tap the APK button " +
                "to install it, run it and follow its log.",
            "adb_step_6",
        ),
    )

    const val ADB_AFTER = "When you finish, tap the red ADB button and turn Wireless debugging off. " +
        "Pairing is normally needed only once. App logs can contain personal data, so check them before sharing."

    val projectLinks = listOf(
        Link("CAT Terminal source code", SOURCE_URL),
        Link("CAT packages and their source releases", "$PACKAGES_URL/releases"),
        Link("CodeAssist", "https://github.com/tyron12233/CodeAssist"),
        Link("Termux app (terminal view and emulator)", "https://github.com/termux/termux-app"),
        Link("Termux packages (package build scripts)", "https://github.com/termux/termux-packages"),
    )

    class Notice(val name: String, val text: String)

    val notices = listOf(
        Notice(
            "CAT Terminal",
            "$COPYRIGHT\nLicensed under the Apache License 2.0.",
        ),
        Notice(
            "Included in this app",
            "Termux terminal-view and terminal-emulator 0.118.0. Apache License 2.0. Based on Terminal " +
                "Emulator for Android by Jack Palevich and contributors; Termux developers and contributors.\n\n" +
                "Kotlin standard library. Apache License 2.0. JetBrains s.r.o. and contributors.\n\n" +
                "AndroidX Annotation. Apache License 2.0. The Android Open Source Project.",
        ),
        Notice(
            "Provided by CodeAssist (not included)",
            "CodeAssist plugin API: GPL-3.0-or-later with the Classpath exception.\n" +
                "Jetpack Compose: Apache License 2.0.",
        ),
        Notice(
            "Linux packages (downloaded separately)",
            "bash, Git, OpenSSH, Python, adb and the other packages the terminal installs are not part of this " +
                "app. They are built from termux-packages recipes, and each keeps its own licence (GPL, LGPL, " +
                "Apache, BSD, MIT and others). Licence files are normally under \$PREFIX/share/doc and " +
                "\$PREFIX/share/LICENSES. Source code is on the CAT packages releases page.",
        ),
        Notice(
            "Names and logos",
            "CAT Terminal is an independent project. It is not an official product of, or endorsed by, " +
                "CodeAssist, Termux or GitHub. Their names and logos belong to their owners.",
        ),
    )
}
