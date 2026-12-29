package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

data class NetworkSnapshot(
    val localIp: String = "127.0.0.1",
    val allLocalIpv4s: List<String> = emptyList(),
    val isWifiConnected: Boolean = false,
    val isVpnActive: Boolean = false
)

class NetworkInfoProvider(context: Context) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val wifiManager =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val powerManager =
        appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val activityManager =
        appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    private val _snapshot = MutableStateFlow(readSnapshot())
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    private var lanCallbackRegistered = false
    private var defaultCallbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refresh()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) = refresh()
    }

    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refresh()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) = refresh()
    }

    fun startObserving() {
        val cm = connectivityManager ?: return
        if (!defaultCallbackRegistered && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                cm.registerDefaultNetworkCallback(defaultNetworkCallback)
                defaultCallbackRegistered = true
            }
        }
        if (!lanCallbackRegistered) {
            runCatching {
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                    .build()
                cm.registerNetworkCallback(request, networkCallback)
                lanCallbackRegistered = true
            }.onFailure {
                runCatching {
                    val fallbackRequest = NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                        .build()
                    cm.registerNetworkCallback(fallbackRequest, networkCallback)
                    lanCallbackRegistered = true
                }
            }
        }
        refresh()
    }

    fun stopObserving() {
        if (lanCallbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
            lanCallbackRegistered = false
        }
        if (defaultCallbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(defaultNetworkCallback) }
            defaultCallbackRegistered = false
        }
    }

    fun refresh() {
        _snapshot.value = readSnapshot()
    }

    fun isBatteryOptimizationIgnored(): Boolean {
        return powerManager?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false
    }

    fun isLocalNetworkPermissionGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= ANDROID_17_API_LEVEL) {
            ContextCompat.checkSelfPermission(
                appContext,
                PERMISSION_ACCESS_LOCAL_NETWORK
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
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
        var primaryLanIp: String? = null
        var vpnIp: String? = null
        val foundInterfaces = linkedMapOf<String, String>()

        if (cm != null) {
            runCatching {
                val networks = buildList {
                    cm.activeNetwork?.let { add(it) }
                    @Suppress("DEPRECATION")
                    cm.allNetworks.forEach { if (!contains(it)) add(it) }
                }
                for (net in networks) {
                    val caps = cm.getNetworkCapabilities(net) ?: continue
                    val linkProps = cm.getLinkProperties(net)
                    val ifaceName = linkProps?.interfaceName ?: "net"
                    val ipv4 = linkProps?.linkAddresses
                        ?.mapNotNull { it.address as? Inet4Address }
                        ?.firstOrNull { isPrivateOrCgnatIpv4(it) }
                        ?.hostAddress

                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        isVpn = true
                        if (!ipv4.isNullOrBlank()) {
                            foundInterfaces.putIfAbsent("$ifaceName (vpn)", ipv4)
                            if (vpnIp == null) vpnIp = ipv4
                        }
                        continue
                    }

                    val isLanTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)
                    if (isLanTransport) {
                        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                        ) {
                            isWifi = true
                        }
                        if (!ipv4.isNullOrBlank()) {
                            foundInterfaces.putIfAbsent(ifaceName, ipv4)
                            if (primaryLanIp == null &&
                                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
                            ) {
                                primaryLanIp = ipv4
                            }
                        }
                    }
                }
            }
        }

        val fallbackList = enumerateInterfaceIpv4s()
        for ((_, name, ip) in fallbackList) {
            val label = if (isVpnInterfaceName(name)) "$name (vpn)" else name
            if (foundInterfaces.values.none { it == ip }) {
                foundInterfaces.putIfAbsent(label, ip)
            }
        }

        val bestFallbackIp = fallbackList
            .sortedBy { it.first }
            .firstOrNull()?.third

        // Last-resort Wi-Fi IPv4 via WifiManager (covers cases where LinkProperties/NetworkInterface are delayed)
        val wifiMgrIp = if (primaryLanIp == null && bestFallbackIp == null) {
            readWifiManagerIpv4()
        } else {
            null
        }
        if (!wifiMgrIp.isNullOrBlank() && foundInterfaces.values.none { it == wifiMgrIp }) {
            foundInterfaces.putIfAbsent("wifi", wifiMgrIp)
        }

        val resolvedIp = primaryLanIp
            ?: bestFallbackIp
            ?: wifiMgrIp
            ?: vpnIp

        val formattedList = foundInterfaces.entries.map { "${it.key}: ${it.value}" }

        return NetworkSnapshot(
            localIp = resolvedIp ?: "127.0.0.1",
            allLocalIpv4s = formattedList,
            isWifiConnected = isWifi || (resolvedIp != null && resolvedIp != "127.0.0.1"),
            isVpnActive = isVpn
        )
    }

    /**
     * Returns Triple(priority, interfaceName, ipv4Address) ordered from most-preferred LAN interface
     * (wlan/eth) to hotspot/tethering interfaces to mesh VPNs (Tailscale/WireGuard).
     */
    private fun enumerateInterfaceIpv4s(): List<Triple<Int, String, String>> {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            val candidates = mutableListOf<Triple<Int, String, String>>()
            val blockedPrefixes = listOf("lo", "rmnet", "ccmni", "dummy", "v4-", "sit", "ip6tnl")
            for (nif in interfaces) {
                val name = nif.name.lowercase(Locale.ROOT)
                if (!nif.isUp || nif.isLoopback || blockedPrefixes.any { name.startsWith(it) }) continue
                val addrs = nif.inetAddresses
                for (addr in addrs) {
                    if (addr is Inet4Address && isPrivateOrCgnatIpv4(addr)) {
                        val host = addr.hostAddress ?: continue
                        val priority = classifyInterfacePriority(name)
                        candidates.add(Triple(priority, name, host))
                    }
                }
            }
            candidates.sortedBy { it.first }
        }.getOrDefault(emptyList())
    }

    @Suppress("DEPRECATION")
    private fun readWifiManagerIpv4(): String? {
        return runCatching {
            val ipInt = wifiManager?.connectionInfo?.ipAddress ?: 0
            if (ipInt == 0) return null
            val formatted = "${ipInt and 0xFF}.${(ipInt shr 8) and 0xFF}.${(ipInt shr 16) and 0xFF}.${(ipInt shr 24) and 0xFF}"
            if (formatted == "0.0.0.0" || formatted.startsWith("127.") || formatted.startsWith("169.254.")) {
                null
            } else {
                formatted
            }
        }.getOrNull()
    }

    companion object {
        const val ANDROID_17_API_LEVEL = 37
        const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

        fun isVpnInterfaceName(name: String): Boolean {
            val lower = name.lowercase(Locale.ROOT)
            return lower.startsWith("tun") || lower.startsWith("tap") ||
                lower.startsWith("wg") || lower.startsWith("tailscale") ||
                lower.startsWith("ppp")
        }

        fun classifyInterfacePriority(name: String): Int {
            val lower = name.lowercase(Locale.ROOT)
            return when {
                lower.startsWith("wlan") || lower.startsWith("eth") || lower.startsWith("en") -> 1
                lower.startsWith("ap") || lower.startsWith("swlan") || lower.startsWith("softap") ||
                    lower.startsWith("rndis") || lower.startsWith("usb") ||
                    lower.startsWith("bt-pan") || lower.startsWith("p2p") -> 2
                isVpnInterfaceName(lower) -> 3
                else -> 4
            }
        }

        fun isPrivateOrCgnatIpv4(address: Inet4Address): Boolean {
            if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isAnyLocalAddress) {
                return false
            }
            val host = address.hostAddress ?: return false
            return isPrivateOrCgnatIpv4String(host)
        }

        fun isPrivateOrCgnatIpv4String(ipv4: String): Boolean {
            val parts = ipv4.split(".")
            if (parts.size != 4) return false
            val b0 = parts[0].toIntOrNull() ?: return false
            val b1 = parts[1].toIntOrNull() ?: return false
            val b2 = parts[2].toIntOrNull() ?: return false
            val b3 = parts[3].toIntOrNull() ?: return false
            if (b0 !in 0..255 || b1 !in 0..255 || b2 !in 0..255 || b3 !in 0..255) return false
            if (b0 == 0 || b0 == 127) return false
            if (b0 == 169 && b1 == 254) return false // link-local
            return when {
                b0 == 10 -> true // 10.0.0.0/8
                b0 == 172 && b1 in 16..31 -> true // 172.16.0.0/12
                b0 == 192 && b1 == 168 -> true // 192.168.0.0/16
                b0 == 100 && b1 in 64..127 -> true // 100.64.0.0/10 (Tailscale / CGNAT)
                else -> false
            }
        }
    }
}
