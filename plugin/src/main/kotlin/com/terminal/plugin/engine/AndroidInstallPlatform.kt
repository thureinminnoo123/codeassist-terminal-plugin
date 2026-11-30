package com.terminal.plugin.engine

import android.system.Os
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** [InstallPlatform] on the device. [variables] are the terminal's own, which the setup scripts also get. */
class AndroidInstallPlatform(private val variables: () -> Map<String, String>) : InstallPlatform {
    override fun symlink(target: String, link: File) {
        Os.symlink(target, link.path)
    }

    override fun makeExecutable(file: File) {
        Os.chmod(file.path, OWNER_ALL)
    }

    override fun runSecondStage(prefix: File, script: File) {
        val runtime = ShellRuntime.bootstrap(
            System.getenv("PATH").orEmpty(),
            prefix = prefix.path,
            includeUnfinished = true,
        ) ?: throw IOException("The new bash is incomplete")
        val builder = ProcessBuilder(runtime.command + script.path)
            .directory(prefix)
            .redirectErrorStream(true)
        builder.environment().putAll(variables())
        builder.environment().putAll(runtime.environment)
        val process = builder.start()
        process.outputStream.close() // a script that asks a question gets end-of-input
        val output = ArrayDeque<String>()
        val reader = thread(name = "cat-setup-output", isDaemon = true) {
            try {
                process.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(output) {
                        output.addLast(line)
                        if (output.size > KEPT_LINES) output.removeFirst()
                    }
                }
            } catch (_: IOException) {
                // The stream closes when the process is destroyed.
            }
        }
        if (!process.waitFor(LIMIT_MINUTES, TimeUnit.MINUTES)) {
            process.destroy()
            throw IOException("Setting up the packages took too long")
        }
        reader.join(1_000)
        val code = process.exitValue()
        if (code != 0) {
            val tail = synchronized(output) { output.joinToString("\n") }
            throw IOException("Setting up the packages failed (exit $code)\n$tail")
        }
    }

    private companion object {
        const val OWNER_ALL = 448 // 0700
        const val KEPT_LINES = 12
        const val LIMIT_MINUTES = 5L
    }
}
