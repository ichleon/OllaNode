package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

data class NetworkSnapshot(
    val localIp: String = "127.0.0.1",
    val isWifiConnected: Boolean = false,
    val isVpnActive: Boolean = false
)

class NetworkInfoProvider(context: Context) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val powerManager =
        appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val activityManager =
        appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    private val _snapshot = MutableStateFlow(readSnapshot())
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    private var callbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refresh()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) = refresh()
    }

    fun startObserving() {
        if (callbackRegistered) return
        val cm = connectivityManager ?: return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                .build()
            cm.registerNetworkCallback(request, networkCallback)
            callbackRegistered = true
        }
        refresh()
    }

    fun stopObserving() {
        if (!callbackRegistered) return
        runCatching {
            connectivityManager?.unregisterNetworkCallback(networkCallback)
        }
        callbackRegistered = false
    }

    fun refresh() {
        _snapshot.value = readSnapshot()
    }

    fun isBatteryOptimizationIgnored(): Boolean {
        return powerManager?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false
    }

    fun readMemoryMb(): Pair<Long, Long> {
        val info = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(info)
        val totalMb = info.totalMem / (1024L * 1024L)
        val availMb = info.availMem / (1024L * 1024L)
        val usedMb = (totalMb - availMb).coerceAtLeast(0L)
        return usedMb to totalMb
    }

    private fun readSnapshot(): NetworkSnapshot {
        val cm = connectivityManager
        var isWifi = false
        var isVpn = false
        var lanIp: String? = null

        if (cm != null) {
            runCatching {
                @Suppress("DEPRECATION")
                val networks = cm.allNetworks
                for (net in networks) {
                    val caps = cm.getNetworkCapabilities(net) ?: continue
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        isVpn = true
                        continue
                    }
                    val isLanTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    if (isLanTransport) {
                        isWifi = true
                        val linkProps = cm.getLinkProperties(net)
                        val ipv4 = linkProps?.linkAddresses
                            ?.mapNotNull { it.address as? Inet4Address }
                            ?.firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                            ?.hostAddress
                        if (!ipv4.isNullOrBlank() && lanIp == null) {
                            lanIp = ipv4
                        }
                    }
                }
            }
        }

        val resolvedIp = lanIp ?: findLocalIpv4Fallback()
        return NetworkSnapshot(
            localIp = resolvedIp ?: "127.0.0.1",
            isWifiConnected = isWifi || (resolvedIp != null && resolvedIp != "127.0.0.1"),
            isVpnActive = isVpn
        )
    }

    private fun findLocalIpv4Fallback(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            val candidates = mutableListOf<Pair<String, String>>()
            val blockedPrefixes = listOf("tun", "tap", "ppp", "rmnet", "ccmni", "p2p", "dummy", "v4-", "lo")
            for (nif in interfaces) {
                val name = nif.name.lowercase()
                if (!nif.isUp || nif.isLoopback || blockedPrefixes.any { name.startsWith(it) }) continue
                val addrs = nif.inetAddresses
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val host = addr.hostAddress ?: continue
                        if (addr.isSiteLocalAddress) {
                            candidates.add(name to host)
                        }
                    }
                }
            }
            candidates.firstOrNull { it.first.startsWith("wlan") || it.first.startsWith("eth") }?.second
                ?: candidates.firstOrNull { it.first.startsWith("ap") || it.first.startsWith("swlan") }?.second
                ?: candidates.firstOrNull()?.second
        }.getOrNull()
    }
}
