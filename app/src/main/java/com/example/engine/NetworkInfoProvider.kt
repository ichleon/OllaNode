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
    val isVpnActive: Boolean = false,
    val debugSummary: String = ""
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

    // Avoid NetworkInterface enumeration on main thread during Application.onCreate()
    private val _snapshot = MutableStateFlow(NetworkSnapshot())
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
        val debugNotes = mutableListOf<String>()

        if (cm == null) {
            debugNotes.add("ConnectivityManager=null")
        } else {
            try {
                val active = cm.activeNetwork
                val activeCaps = active?.let { cm.getNetworkCapabilities(it) }
                debugNotes.add("Aktiv: ${describeTransports(activeCaps)}")

                val networks = buildList {
                    active?.let { add(it) }
                    @Suppress("DEPRECATION")
                    cm.allNetworks.forEach { if (!contains(it)) add(it) }
                }
                for (net in networks) {
                    val caps = cm.getNetworkCapabilities(net) ?: continue
                    val linkProps = cm.getLinkProperties(net)
                    val ifaceName = linkProps?.interfaceName ?: "net"
                    val allV4 = linkProps?.linkAddresses
                        ?.mapNotNull { it.address as? Inet4Address }
                        ?.filter { isUsableIpv4(it) }
                        .orEmpty()
                    val preferredV4 = allV4.firstOrNull { isPrivateOrCgnatIpv4(it) } ?: allV4.firstOrNull()
                    val ipv4 = preferredV4?.hostAddress

                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        isVpn = true
                        if (!ipv4.isNullOrBlank()) {
                            foundInterfaces.putIfAbsent("$ifaceName (vpn)", ipv4)
                            if (vpnIp == null) vpnIp = ipv4
                        }
                        continue
                    }

                    val isWifiOrEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    val isBt = caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)
                    if (isWifiOrEth || isBt) {
                        if (isWifiOrEth) isWifi = true
                        if (!ipv4.isNullOrBlank()) {
                            foundInterfaces.putIfAbsent(ifaceName, ipv4)
                            if (primaryLanIp == null && isWifiOrEth) {
                                primaryLanIp = ipv4
                            }
                        } else if (isWifiOrEth) {
                            val rawAddrs = linkProps?.linkAddresses
                                ?.joinToString(",") { it.address.hostAddress.orEmpty() }
                                .orEmpty()
                            debugNotes.add("$ifaceName ohne IPv4 (addrs=[$rawAddrs])")
                        }
                    }
                }
            } catch (e: Exception) {
                debugNotes.add("CM-Fehler: ${e.javaClass.simpleName}: ${e.message}")
            }
        }

        // NetworkInterface scan (covers Hotspot/SoftAP, USB tether, Wi-Fi Direct, emulator eth0, etc.)
        val ifaceResult = enumerateInterfaceIpv4s()
        if (ifaceResult.error != null) {
            debugNotes.add("IF-Fehler: ${ifaceResult.error}")
        }
        for ((_, name, ip) in ifaceResult.items) {
            val label = if (isVpnInterfaceName(name)) "$name (vpn)" else name
            if (foundInterfaces.values.none { it == ip }) {
                foundInterfaces.putIfAbsent(label, ip)
            }
        }
        if (ifaceResult.items.isEmpty() && ifaceResult.seenNames.isNotEmpty()) {
            debugNotes.add("IFs ohne IPv4: ${ifaceResult.seenNames.take(6).joinToString(",")}")
        }

        val bestFallbackIp = ifaceResult.items
            .sortedBy { it.first }
            .firstOrNull()?.third

        // Last-resort Wi-Fi IPv4 via WifiManager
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
        val summary = buildString {
            append(debugNotes.joinToString(" | "))
            if (resolvedIp == null) {
                if (isNotEmpty()) append(" | ")
                append("Keine IPv4 gefunden")
            }
        }

        return NetworkSnapshot(
            localIp = resolvedIp ?: "127.0.0.1",
            allLocalIpv4s = formattedList,
            isWifiConnected = isWifi || (resolvedIp != null && resolvedIp != "127.0.0.1"),
            isVpnActive = isVpn,
            debugSummary = summary
        )
    }

    private data class InterfaceScanResult(
        val items: List<Triple<Int, String, String>>,
        val seenNames: List<String>,
        val error: String?
    )

    private fun enumerateInterfaceIpv4s(): InterfaceScanResult {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
                ?: return InterfaceScanResult(emptyList(), emptyList(), "getNetworkInterfaces=null")
            val preferredCandidates = mutableListOf<Triple<Int, String, String>>()
            val secondaryCandidates = mutableListOf<Triple<Int, String, String>>()
            val seen = mutableListOf<String>()
            val blockedPrefixes = listOf("lo", "rmnet", "ccmni", "dummy", "sit", "ip6tnl")
            for (nif in interfaces) {
                val name = nif.name.lowercase(Locale.ROOT)
                if (nif.isLoopback || blockedPrefixes.any { name.startsWith(it) }) continue
                seen.add(name)
                val addrs = nif.inetAddresses
                for (addr in addrs) {
                    if (addr is Inet4Address && isUsableIpv4(addr)) {
                        val host = addr.hostAddress ?: continue
                        val priority = classifyInterfacePriority(name)
                        val tuple = Triple(priority, name, host)
                        if (nif.isUp && isPrivateOrCgnatIpv4(addr)) {
                            preferredCandidates.add(tuple)
                        } else {
                            secondaryCandidates.add(Triple(priority + 10, name, host))
                        }
                    }
                }
            }
            val merged = (preferredCandidates + secondaryCandidates).sortedBy { it.first }
            InterfaceScanResult(merged, seen, null)
        } catch (e: Exception) {
            InterfaceScanResult(emptyList(), emptyList(), "${e.javaClass.simpleName}: ${e.message}")
        }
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

    private fun describeTransports(caps: NetworkCapabilities?): String {
        if (caps == null) return "keines"
        val tags = mutableListOf<String>()
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) tags.add("WIFI")
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) tags.add("ETH")
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) tags.add("MOBIL")
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) tags.add("VPN")
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) tags.add("BT")
        return if (tags.isEmpty()) "sonstige" else tags.joinToString("+")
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

        fun isUsableIpv4(address: Inet4Address): Boolean {
            if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isAnyLocalAddress) {
                return false
            }
            val host = address.hostAddress ?: return false
            return isValidIpv4Format(host) && !host.startsWith("127.") && !host.startsWith("0.") && !host.startsWith("169.254.")
        }

        fun isPrivateOrCgnatIpv4(address: Inet4Address): Boolean {
            if (!isUsableIpv4(address)) return false
            val host = address.hostAddress ?: return false
            return isPrivateOrCgnatIpv4String(host)
        }

        fun isValidIpv4Format(ipv4: String): Boolean {
            val parts = ipv4.trim().split(".")
            if (parts.size != 4) return false
            return parts.all { part ->
                val num = part.toIntOrNull()
                num != null && num in 0..255 && part == num.toString()
            }
        }

        fun isPrivateOrCgnatIpv4String(ipv4: String): Boolean {
            if (!isValidIpv4Format(ipv4)) return false
            val parts = ipv4.trim().split(".")
            val b0 = parts[0].toInt()
            val b1 = parts[1].toInt()
            if (b0 == 0 || b0 == 127) return false
            if (b0 == 169 && b1 == 254) return false
            return when {
                b0 == 10 -> true
                b0 == 172 && b1 in 16..31 -> true
                b0 == 192 && b1 == 168 -> true
                b0 == 100 && b1 in 64..127 -> true
                else -> false
            }
        }
    }
}
