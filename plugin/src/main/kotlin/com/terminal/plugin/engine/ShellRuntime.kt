package com.terminal.plugin.engine

import java.io.File

/** Which shell a session runs, and what that shell needs to work. */
class ShellRuntime(
    /** The program and its fixed arguments; shell options can be appended. */
    val command: List<String>,
    /** Variables the shell needs, on top of the terminal's own. */
    val environment: Map<String, String>,
    /** A line the shell runs once, before the first command. Empty for none. */
    val startup: String,
    val isBootstrap: Boolean,
) {
    companion object {
        /** The bootstrap packages are compiled for this path and work nowhere else. */
        private const val PREFIX = "/data/data/com.tyron.code/files/usr"
        private const val LINKER = "/system/bin/linker64"

        /** Where the adb server listens: a file in the app's private folder, which other apps can't open. */
        val adbSocketPath = adbSocket(PREFIX)

        private fun adbSocket(prefix: String) = "$prefix/tmp/cat-adb.sock"

        val system = ShellRuntime(listOf("/system/bin/sh"), emptyMap(), "", false)

        /**
         * The bootstrap's bash, or null when it isn't fully installed.
         *
         * Android doesn't let an app execute files in its own data directory, so bash is loaded by the system
         * linker. The preloaded termux-exec library does the same for every program started from the shell.
         */
        fun bootstrap(
            systemPath: String,
            prefix: String = PREFIX,
            linker: String = LINKER,
            includeUnfinished: Boolean = false,
        ): ShellRuntime? {
            // Only the installer may use a bootstrap whose setup hasn't finished.
            if (!includeUnfinished && File(prefix, BootstrapInstaller.INCOMPLETE_MARKER).isFile) return null
            val bash = File(prefix, "bin/bash")
            val preload = File(prefix, "lib/libtermux-exec-linker-ld-preload.so")
            if (!File(linker).isFile || !bash.isFile || !preload.isFile) return null
            val temp = File(prefix, "tmp")
            if (!temp.isDirectory && !temp.mkdirs()) return null
            // The bootstrap's ssh ignores $HOME and always uses this folder, so everything else uses it too.
            val home = File(File(prefix).parentFile, "home")
            if (!home.isDirectory && !home.mkdirs()) return null
            val path = if (systemPath.length == 0) "$prefix/bin" else "$prefix/bin:$systemPath"
            return ShellRuntime(
                command = listOf(linker, bash.path),
                environment = mapOf(
                    "HOME" to home.path,
                    "PREFIX" to prefix,
                    "PATH" to path,
                    "TMPDIR" to temp.path,
                    "LD_PRELOAD" to preload.path,
                    "LANG" to "en_US.UTF-8",
                    // Without this the adb server listens on a TCP port that every app on the phone can use.
                    "ADB_SERVER_SOCKET" to "localfilesystem:${adbSocket(prefix)}",
                ),
                // Without a terminal bash ignores aliases unless asked.
                startup = "shopt -s expand_aliases",
                isBootstrap = true,
            )
        }
    }
}
