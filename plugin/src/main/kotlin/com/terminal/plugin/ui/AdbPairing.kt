package com.terminal.plugin.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.terminal.plugin.engine.AdbConnector
import com.terminal.plugin.engine.AdbDiscovery
import com.terminal.plugin.engine.ShellRuntime
import java.util.UUID

/**
 * Pairs through a notification: the user opens "Pair device with pairing code" in Settings and types the six
 * digits into the notification's reply box, so Settings never has to be left. Main thread only.
 *
 * A plugin can't add components to the app's manifest, so the reply comes to a receiver registered here.
 */
internal class AdbPairing private constructor(
    private val app: Context,
    private val notifications: NotificationManager,
    private val runtime: ShellRuntime,
    private val say: (String, Boolean) -> Unit,
    private val onPaired: () -> Unit,
) : AdbDiscovery.PairingSearch {
    private val main = Handler(Looper.getMainLooper())
    private val action = "com.terminal.plugin.ADB_PAIRING.${UUID.randomUUID()}"
    private var port = 0
    private var pairingNow = false
    private var searchEnded = false
    private var closed = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)
                ?.filter { !it.isWhitespace() }?.toString().orEmpty()
            submit(intent.getIntExtra(KEY_PORT, 0), code)
        }
    }

    private fun begin() {
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            // The action is random, so other apps can't address it.
            app.registerReceiver(receiver, filter)
        }
        notifications.createNotificationChannel(
            // High importance, so it appears on top of Settings.
            NotificationChannel(CHANNEL, "CAT ADB pairing", NotificationManager.IMPORTANCE_HIGH),
        )
        post("Open Wireless debugging, then \"Pair device with pairing code\".", ask = false)
        say(
            "Pairing: in Settings open Wireless debugging, then \"Pair device with pairing code\". " +
                "Keep that box open and type its code into the CAT notification.",
            false,
        )
        AdbDiscovery.watchForPairing(app, say, this)
        if (!closed) openSettings(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    }

    private fun openSettings(intent: Intent) {
        try {
            app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            say("Open Settings > Developer options yourself.", false)
        }
    }

    override fun onPort(port: Int) {
        if (closed) return
        this.port = port
        if (!pairingNow) post("Pairing box found. Tap \"Enter code\" and type the 6 digits.", ask = true)
    }

    override fun onEnd() {
        searchEnded = true
        if (!closed && !pairingNow) {
            say("Pairing stopped. Tap ADB to try again.", true)
            close()
        }
    }

    private fun submit(forPort: Int, code: String) {
        if (closed || pairingNow) return
        // Posting again also clears the reply box's progress spinner.
        if (forPort != port || code.length != 6 || !code.all { it in '0'..'9' }) {
            post("Enter the 6 digits shown in the pairing box now.", ask = true)
            return
        }
        pairingNow = true
        post("Pairing…", ask = false)
        AdbConnector.pair(runtime, forPort, code, say) { paired ->
            main.post {
                pairingNow = false
                when {
                    closed -> Unit
                    paired -> {
                        close()
                        AdbDiscovery.cancelPairingSearch()
                        showResult("Paired. Connecting… You can return to CodeAssist.")
                        onPaired()
                    }
                    searchEnded -> {
                        say("Pairing stopped. Tap ADB to try again.", true)
                        close()
                    }
                    else -> post("Pairing failed. Check the code and try again.", ask = true)
                }
            }
        }
    }

    private fun builder(text: String) = Notification.Builder(app, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_notify_sync)
        .setContentTitle("CAT: ADB pairing")
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))

    private fun post(text: String, ask: Boolean) {
        val notification = builder(text).setOngoing(true)
        if (ask) {
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            // The system has to add the typed text to the intent.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags = flags or PendingIntent.FLAG_MUTABLE
            val reply = PendingIntent.getBroadcast(
                app, ID, Intent(action).setPackage(app.packageName).putExtra(KEY_PORT, port), flags,
            )
            val input = RemoteInput.Builder(KEY_CODE).setLabel("6-digit pairing code").build()
            notification.addAction(Notification.Action.Builder(null, "Enter code", reply).addRemoteInput(input).build())
        }
        notifications.notify(ID, notification.build())
    }

    private fun showResult(text: String) {
        notifications.notify(ID, builder(text).setTimeoutAfter(8_000).build())
    }

    private fun close() {
        if (closed) return
        closed = true
        if (current === this) current = null
        notifications.cancel(ID)
        app.unregisterReceiver(receiver)
    }

    companion object {
        private const val CHANNEL = "cat_adb_pairing"
        private const val ID = 0x0CA7
        private const val KEY_CODE = "code"
        private const val KEY_PORT = "port"

        private var current: AdbPairing? = null

        /** Drops an unfinished attempt and its notification. */
        fun cancel() {
            val running = current ?: return
            AdbDiscovery.cancelPairingSearch()
            running.close()
        }

        /** Starts pairing, replacing an unfinished attempt. [onPaired] runs on the main thread. */
        fun start(context: Context, runtime: ShellRuntime, say: (String, Boolean) -> Unit, onPaired: () -> Unit) {
            val app = context.applicationContext
            val notifications = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            cancel()
            val pairing = AdbPairing(app, notifications, runtime, say, onPaired)
            if (!notifications.areNotificationsEnabled()) {
                say("Allow CodeAssist's notifications to enter the pairing code, then tap ADB again.", true)
                pairing.openSettings(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName),
                )
                return
            }
            current = pairing
            pairing.begin()
        }
    }
}
