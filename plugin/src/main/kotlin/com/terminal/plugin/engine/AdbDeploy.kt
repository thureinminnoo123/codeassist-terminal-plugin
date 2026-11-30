package com.terminal.plugin.engine

import java.io.File

/**
 * Installs an APK on the connected device and starts it. It never uninstalls anything, passes no flags that
 * relax Android's checks, and installs only for the user now in front, not into dual-app or work profiles.
 */
object AdbDeploy {
    /** [logCommand] is the command a terminal should run to follow the started app. */
    class Started(val logCommand: String)

    private val SERIAL = Regex("[A-Za-z0-9._:\\-]+")
    private val PACKAGE = Regex("[A-Za-z0-9_.]+")
    private val SKIPPED_FOLDERS = setOf(".git", ".gradle", "node_modules")

    /** The most recently built installable APK under [project], or null. */
    fun newestApk(project: File): File? = project.walkTopDown()
        .maxDepth(9)
        .onEnter { it.name !in SKIPPED_FOLDERS }
        .filter { it.isFile && it.name.endsWith(".apk") }
        .filter { !it.name.contains("unsigned") && !it.name.contains("androidTest") }
        .maxByOrNull { it.lastModified() }

    /** [done] gets what to run next, or null when there is nothing to follow. Both come off the main thread. */
    fun run(
        runtime: ShellRuntime,
        apk: File,
        packageName: String,
        report: AdbConnector.Report,
        done: (Started?) -> Unit,
    ) = AdbConnector.job(report, { done(null) }) {
        done(deploy(runtime, apk, packageName, report))
    }

    private fun deploy(
        runtime: ShellRuntime,
        apk: File,
        packageName: String,
        report: AdbConnector.Report,
    ): Started? {
        require(PACKAGE.matches(packageName)) { "Unexpected package name" }
        val serial = serial(AdbConnector.adb(runtime, "devices"))
        if (serial == null) {
            report.send("No device is connected. Tap the ADB button first.", true)
            return null
        }
        fun adb(arguments: String, seconds: Long = 20) = AdbConnector.adb(runtime, "-s $serial $arguments", seconds)

        val user = adb("shell am get-current-user").toIntOrNull()
        if (user == null) {
            report.send("Could not tell which Android user is active, so nothing was installed.", true)
            return null
        }
        report.send("Installing… If Android asks something on screen, answer it there.", false)
        val answer = adb("install -r --user $user ${shellQuote(apk.path)}", 180)
        if (!answer.lines().any { it.trim() == "Success" }) {
            report.send("Install failed.\n$answer", true)
            report.send(InstallErrors.explain(answer, packageName), false)
            return null
        }
        report.send("Installed $packageName for user $user.", false)

        val component = adb(
            "shell cmd package resolve-activity --brief --user $user " +
                "-a android.intent.action.MAIN -c android.intent.category.LAUNCHER $packageName",
        ).lines().last().trim()
        if (!component.startsWith("$packageName/")) {
            report.send("It has no screen to open (no launcher activity), so it wasn't started.", false)
            return null
        }
        adb("shell am force-stop --user $user $packageName")
        // Quoted twice: once for the shell here and once for the one on the device, as names may contain $.
        val started = adb("shell am start --user $user -n ${shellQuote(shellQuote(component))}")
        if (started.contains("Error")) {
            report.send("Could not start it.\n$started", true)
            return null
        }

        var pid: Int? = null
        for (attempt in 1..20) {
            pid = adb("shell pidof $packageName").split(' ').firstOrNull()?.trim()?.toIntOrNull()
            if (pid != null) break
            Thread.sleep(300)
        }
        return if (pid != null) {
            report.send("Started (process $pid). Its log opens in a log tab; Stop ends the log, not the app.", false)
            Started("adb -s $serial logcat --pid=$pid -v brief '*:V'")
        } else {
            report.send("It is not running; it may have crashed. Showing the crash log.", true)
            Started("adb -s $serial logcat -b crash -d -t 100")
        }
    }

    /** A usable device from `adb devices`, preferring this phone's own wireless connection. */
    fun serial(devices: String): String? {
        val ready = devices.lines()
            .map { it.trim().split('\t') }
            .filter { it.size == 2 && it[1] == "device" && SERIAL.matches(it[0]) }
            .map { it[0] }
        return ready.firstOrNull { it.startsWith("127.0.0.1:") } ?: ready.singleOrNull()
    }
}
