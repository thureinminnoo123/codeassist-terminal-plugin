package com.terminal.plugin.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terminal.plugin.TerminalController
import com.terminal.plugin.engine.AdbConnector
import com.terminal.plugin.engine.AdbDiscovery
import com.terminal.plugin.engine.LineKind
import com.terminal.plugin.engine.ShellRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The one ADB switch shared by every tab: there is only one adb server. Main thread only. */
internal object AdbSwitch {
    enum class Phase { IDLE, BUSY, CONNECTED }

    var phase by mutableStateOf(Phase.IDLE)
        private set

    private val main by lazy { Handler(Looper.getMainLooper()) }

    val actionLabel: String
        get() = when (phase) {
            Phase.IDLE -> "ADB: connect"
            Phase.BUSY -> "ADB: working…"
            Phase.CONNECTED -> "ADB: disconnect and stop"
        }

    /** Follows devices that appear or disappear without the button, such as a typed `adb connect`. */
    fun refresh(connected: Boolean) {
        if (phase != Phase.BUSY) phase = if (connected) Phase.CONNECTED else Phase.IDLE
    }

    /** Connects, or disconnects and stops the server. Progress is written to [controller]'s output. */
    fun toggle(context: Context, controller: TerminalController) {
        if (phase == Phase.BUSY) return
        val say: (String, Boolean) -> Unit = { message, failed ->
            controller.buffer.appendMessage(message, if (failed) LineKind.ERROR else LineKind.INFO)
        }
        val runtime = ShellRuntime.bootstrap(System.getenv("PATH").orEmpty())
        val problem = AdbConnector.problem(runtime)
        if (problem != null || runtime == null) {
            say(problem ?: "Install the Linux tools first.", true)
            return
        }
        val disconnect = phase == Phase.CONNECTED
        phase = Phase.BUSY
        if (disconnect) {
            AdbConnector.stop(runtime, say) { stopped ->
                main.post { phase = if (stopped) Phase.IDLE else Phase.CONNECTED }
            }
            return
        }
        // A pairing attempt left open is no longer wanted.
        AdbDiscovery.cancelPairingSearch()
        AdbPairing.cancel()
        connect(context.applicationContext, runtime, say, pairIfRefused = true)
    }

    private fun connect(app: Context, runtime: ShellRuntime, say: (String, Boolean) -> Unit, pairIfRefused: Boolean) {
        phase = Phase.BUSY
        AdbDiscovery.findConnectPorts(app, say) { ports ->
            if (ports.size == 0) {
                phase = Phase.IDLE
            } else {
                AdbConnector.connect(runtime, ports, say) { result ->
                    main.post {
                        phase = if (result == AdbConnector.Result.CONNECTED) Phase.CONNECTED else Phase.IDLE
                        // Most likely not paired yet. Pair once, then connect again without looping.
                        if (result == AdbConnector.Result.REFUSED && pairIfRefused) {
                            AdbPairing.start(app, runtime, say) {
                                if (phase == Phase.IDLE) connect(app, runtime, say, pairIfRefused = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Green "▶ ADB" connects; red "■ ADB" disconnects. */
@Composable
internal fun AdbButton(controller: TerminalController, colors: TerminalColors) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            val connected = withContext(Dispatchers.IO) { AdbConnector.hasDevice() }
            AdbSwitch.refresh(connected)
            delay(3_000)
        }
    }
    val phase = AdbSwitch.phase
    val tint = when (phase) {
        AdbSwitch.Phase.IDLE -> colors.success
        AdbSwitch.Phase.BUSY -> colors.warning
        AdbSwitch.Phase.CONNECTED -> colors.error
    }
    PillButton(
        if (phase == AdbSwitch.Phase.BUSY) "ADB…" else "ADB",
        AdbSwitch.actionLabel,
        if (phase == AdbSwitch.Phase.CONNECTED) TerminalIcons.stopFilled else TerminalIcons.play,
        tint,
        enabled = phase != AdbSwitch.Phase.BUSY,
    ) { AdbSwitch.toggle(context, controller) }
}

/** A small icon-and-word button for the header. */
@Composable
internal fun PillButton(
    text: String,
    label: String,
    icon: ImageVector,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .padding(horizontal = 2.dp)
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.16f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 4.dp, end = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, label, Modifier.size(15.dp), tint = tint)
        Text(
            text,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(start = 2.dp),
        )
    }
}
