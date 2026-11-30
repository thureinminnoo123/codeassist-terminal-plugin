package com.terminal.plugin.engine

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import java.net.NetworkInterface

/**
 * Finds this device's wireless-debugging ports through Android's own mDNS service (the bundled adb has no
 * mDNS). It only listens: nothing is paired, connected or changed. All state is confined to the main thread.
 */
class AdbDiscovery private constructor(
    private val nsd: NsdManager,
    private val report: (message: String, failed: Boolean) -> Unit,
    /** Set for a connect search; gets the ports (none when the search fails) and ends early. */
    private val onConnectPorts: ((List<Int>) -> Unit)?,
    /** Set for a pairing search. Exactly one of the two is set. */
    private val pairing: PairingSearch?,
) {
    interface PairingSearch {
        /** A "Pair device with pairing code" box is open and listens on [port]. */
        fun onPort(port: Int)

        /** The search timed out or another search replaced it. */
        fun onEnd()
    }

    private enum class Kind(val type: String, val label: String) {
        CONNECT("_adb-tls-connect._tcp", "connect"),
        PAIRING("_adb-tls-pairing._tcp", "pairing"),
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = ArrayList<NsdManager.DiscoveryListener>()
    private val waiting = ArrayDeque<Pair<Kind, NsdServiceInfo>>()
    private val reported = HashSet<String>()
    private var resolving = false
    private var finished = false
    private var own = 0
    private var others = 0

    private val connectPorts = ArrayList<Int>()
    private val timeout = Runnable { finish() }

    private fun begin() {
        if (pairing != null) {
            discover(Kind.PAIRING)
            main.postDelayed(timeout, PAIRING_SECONDS * 1_000L)
        } else {
            report("Looking for the wireless debugging port…", false)
            discover(Kind.CONNECT)
            main.postDelayed(timeout, CONNECT_SECONDS * 1_000L)
        }
    }

    private fun discover(kind: Kind) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onServiceFound(info: NsdServiceInfo) {
                main.post {
                    waiting.addLast(kind to info)
                    resolveNext()
                }
            }

            override fun onServiceLost(info: NsdServiceInfo) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                main.post {
                    listeners.remove(this)
                    report("Could not search for the ${kind.label} port (error $errorCode).", true)
                }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        listeners.add(listener)
        try {
            nsd.discoverServices(kind.type, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: RuntimeException) {
            listeners.remove(listener)
            report("Could not search for the ${kind.label} port: ${e.message}", true)
        }
    }

    // Android allows only one resolve at a time before API 34, so they are queued.
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving || finished) return
        val (kind, found) = waiting.removeFirstOrNull() ?: return
        resolving = true
        val listener = object : NsdManager.ResolveListener {
            override fun onServiceResolved(info: NsdServiceInfo) {
                main.post {
                    if (!finished) show(kind, info)
                    resolved()
                }
            }

            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                main.post {
                    if (!finished) report("Found a ${kind.label} service but could not read it (error $errorCode).", true)
                    resolved()
                }
            }
        }
        try {
            nsd.resolveService(found, listener)
        } catch (e: RuntimeException) {
            report("Could not read a ${kind.label} service: ${e.message}", true)
            resolved()
        }
    }

    private fun resolved() {
        resolving = false
        resolveNext()
    }

    /** Only this device's services are shown; other phones on the same Wi-Fi advertise the same types. */
    @Suppress("DEPRECATION")
    private fun show(kind: Kind, info: NsdServiceInfo) {
        val address = info.host?.hostAddress?.substringBefore('%') ?: return
        val key = "${kind.label}:$address:${info.port}"
        if (!reported.add(key)) return
        if (address in localAddresses()) {
            own++
            report("Found ${kind.label} port: ${info.port}", false)
            pairing?.onPort(info.port)
            if (onConnectPorts != null) {
                connectPorts.add(info.port)
                // A moment more in case an old port is still being advertised next to the current one.
                if (connectPorts.size == 1) {
                    main.removeCallbacks(timeout)
                    main.postDelayed(timeout, SETTLE_MS)
                }
            }
        } else {
            others++
        }
    }

    private fun localAddresses(): Set<String> = try {
        NetworkInterface.getNetworkInterfaces()?.asSequence().orEmpty()
            .flatMap { it.inetAddresses.asSequence() }
            .mapNotNull { it.hostAddress?.substringBefore('%') }
            .toSet()
    } catch (e: Exception) {
        emptySet()
    }

    private fun finish() {
        finished = true
        stopListening()
        if (own == 0 && onConnectPorts != null) {
            val ignored = if (others > 0) " Ignored $others from other devices." else ""
            report("No port found.$ignored Check that Wi-Fi and Wireless debugging are on.", true)
        }
        active = null
        onConnectPorts?.invoke(connectPorts.toList())
        pairing?.onEnd()
    }

    /** Ends the search without saying anything. */
    private fun cancel() {
        finished = true
        main.removeCallbacks(timeout)
        stopListening()
    }

    private fun stopListening() {
        listeners.forEach {
            try {
                nsd.stopServiceDiscovery(it)
            } catch (e: IllegalArgumentException) {
                // It never started.
            }
        }
        listeners.clear()
        waiting.clear()
    }

    companion object {
        private const val PAIRING_SECONDS = 180

        private const val CONNECT_SECONDS = 15
        private const val SETTLE_MS = 1_500L

        private var active: AdbDiscovery? = null

        /** Main thread only, like the two functions below. */
        fun findConnectPorts(
            context: Context,
            report: (message: String, failed: Boolean) -> Unit,
            onPorts: (List<Int>) -> Unit,
        ) {
            if (!launch(context, report, onPorts, null)) onPorts(emptyList())
        }

        fun watchForPairing(
            context: Context,
            report: (message: String, failed: Boolean) -> Unit,
            search: PairingSearch,
        ) {
            if (!launch(context, report, null, search)) search.onEnd()
        }

        /** Ends a pairing search without calling [PairingSearch.onEnd]. */
        fun cancelPairingSearch() {
            val running = active ?: return
            if (running.pairing == null) return
            running.cancel()
            active = null
        }

        /** A new search replaces a pairing search; a connect search is short and is left to finish. */
        private fun launch(
            context: Context,
            report: (message: String, failed: Boolean) -> Unit,
            onConnectPorts: ((List<Int>) -> Unit)?,
            pairing: PairingSearch?,
        ): Boolean {
            active?.let { running ->
                if (running.onConnectPorts != null) {
                    report("A port search is already running.", false)
                    return false
                }
                running.cancel()
                active = null
                running.pairing?.onEnd()
            }
            val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
            if (nsd == null) {
                report("This device has no network service discovery.", true)
                return false
            }
            AdbDiscovery(nsd, report, onConnectPorts, pairing).also { active = it }.begin()
            return true
        }
    }
}
