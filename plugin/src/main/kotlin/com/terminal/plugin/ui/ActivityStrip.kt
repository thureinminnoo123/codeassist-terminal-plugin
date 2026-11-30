package com.terminal.plugin.ui

import android.net.TrafficStats
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terminal.plugin.TerminalController
import com.terminal.plugin.engine.ProcessTree
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Shown while a command runs, so that a quiet one can be told from a stuck one: processor use of the command's
 * processes, the app's download speed, and how long ago it last printed. Without a PTY, programs such as apt
 * don't draw their own progress bars.
 */
@Composable
internal fun ActivityStrip(controller: TerminalController, colors: TerminalColors) {
    var status by remember(controller) { mutableStateOf("Running…") }
    LaunchedEffect(controller, controller.startedAt) {
        val uid = android.os.Process.myUid()
        var bytes = TrafficStats.getUidRxBytes(uid)
        var cpu = emptyMap<Int, Long>()
        var time = System.nanoTime()
        while (true) {
            delay(2_000)
            val nowCpu = withContext(Dispatchers.IO) {
                ProcessTree.descendants(controller.shellPid).associateWith { ProcessTree.cpuTicks(it) }
            }
            val nowBytes = TrafficStats.getUidRxBytes(uid)
            val now = System.nanoTime()
            val seconds = (now - time) / 1e9
            val busy = nowCpu.any { (pid, ticks) -> ticks > (cpu[pid] ?: ticks) }
            val speed = if (bytes < 0 || nowBytes < bytes) 0.0 else (nowBytes - bytes) / seconds
            val quiet = (System.currentTimeMillis() - controller.lastOutputAt) / 1_000
            status = listOfNotNull(
                if (busy) "CPU working" else "CPU idle",
                if (speed >= 2_048) "↓ ${rate(speed)}" else null,
                if (quiet >= 3) "no output for ${quiet}s" else "printing",
            ).joinToString(" · ")
            cpu = nowCpu
            bytes = nowBytes
            time = now
        }
    }
    Column(Modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = colors.warning,
            trackColor = colors.border,
        )
        Text(
            status,
            color = colors.muted,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

private fun rate(bytesPerSecond: Double): String =
    if (bytesPerSecond >= 1024 * 1024) {
        String.format(Locale.US, "%.1f MB/s", bytesPerSecond / (1024 * 1024))
    } else {
        String.format(Locale.US, "%.0f KB/s", bytesPerSecond / 1024)
    }
