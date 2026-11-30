package com.terminal.plugin.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.terminal.plugin.TerminalController
import com.terminal.plugin.engine.AdbConnector
import com.terminal.plugin.engine.AdbDeploy
import com.terminal.plugin.engine.LineKind
import com.terminal.plugin.engine.ShellRuntime
import java.io.File
import kotlin.concurrent.thread

/** "Install, run, follow the log" for the project's newest APK. Main thread only. */
internal object ApkRunner {
    var busy by mutableStateOf(false)
        private set

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** The tab the last log was shown in, reused while it is still open. */
    private var logTab: TerminalController? = null

    fun run(context: Context, controller: TerminalController) {
        if (busy) return
        val say: (String, Boolean) -> Unit = { message, failed ->
            controller.buffer.appendMessage(message, if (failed) LineKind.ERROR else LineKind.INFO)
        }
        val runtime = ShellRuntime.bootstrap(System.getenv("PATH").orEmpty())
        val problem = AdbConnector.problem(runtime)
        val project = controller.projectPath
        if (problem != null || runtime == null || project == null) {
            say(problem ?: "Open a project first.", true)
            return
        }
        val app = context.applicationContext
        busy = true
        controller.follow = true
        thread(name = "cat-apk", isDaemon = true) {
            val apk = try {
                AdbDeploy.newestApk(File(project))
            } catch (e: Exception) {
                null
            }
            @Suppress("DEPRECATION")
            val name = apk?.let { app.packageManager.getPackageArchiveInfo(it.path, 0)?.packageName }
            main.post {
                when {
                    apk == null -> finish(say, "No built APK found in this project. Build it first.")
                    name == null -> finish(say, "Could not read ${apk.name}.")
                    // Installing over the IDE would end it, and this terminal with it.
                    name == app.packageName -> finish(say, "That APK is this IDE itself, so it isn't installed.")
                    else -> {
                        val age = (System.currentTimeMillis() - apk.lastModified()) / 60_000
                        say("APK: ${apk.path.removePrefix("$project/")} (built $age min ago)", false)
                        AdbDeploy.run(runtime, apk, name, say) { started ->
                            main.post {
                                busy = false
                                if (started != null) follow(controller, started.logCommand, say)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun finish(say: (String, Boolean) -> Unit, message: String) {
        busy = false
        say(message, true)
    }

    private fun follow(from: TerminalController, command: String, say: (String, Boolean) -> Unit) {
        val tabs = from.tabs
        if (tabs == null) {
            say("Run: $command", false)
            return
        }
        // An old log is replaced. Closing its tab ends the command in it; the tab being used is left alone.
        logTab?.let { old -> if (old !== from && old in tabs.all) tabs.close(old) }
        val target = if (tabs.canAdd) {
            tabs.add()
            tabs.active
        } else {
            from.takeIf { !it.running }
        }
        if (target == null) {
            say("No free tab. Close one, then run: $command", true)
            return
        }
        if (target !== from) logTab = target
        target.open(from.projectPath, null)
        target.remember(command)
        target.run(command)
    }
}

/** Shown while ADB is connected. */
@Composable
internal fun ApkButton(controller: TerminalController, colors: TerminalColors) {
    val context = LocalContext.current
    PillButton(
        if (ApkRunner.busy) "APK…" else "APK",
        "Install and run the newest APK",
        TerminalIcons.play,
        if (ApkRunner.busy) colors.warning else colors.accent,
        enabled = !ApkRunner.busy,
    ) { ApkRunner.run(context, controller) }
}
