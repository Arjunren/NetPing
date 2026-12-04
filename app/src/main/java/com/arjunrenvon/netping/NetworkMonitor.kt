package com.arjunrenvon.netping

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.*
import androidx.core.content.ContextCompat
import java.net.Inet4Address

internal fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

internal enum class Transport(val label: String) {
    Wifi("Wi-Fi"), Cellular("Mobile data"), Other("Other network"), Offline("Offline")
}

internal data class NetworkReading(
    val route: Network? = null,
    val transport: Transport = Transport.Offline,
    val validated: Boolean = false,
    val name: String? = null,
    val dbm: Int? = null,
    val radio: String? = null,
    val fields: List<Pair<String, String?>> = emptyList()
) {
    val connected get() = route != null
    val type get() = if (transport == Transport.Cellular) radio ?: transport.label else transport.label
}

@Suppress("DEPRECATION")
internal class NetworkMonitor(private val context: Context, private val onChange: () -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val location = context.getSystemService(LocationManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var lostRoute: Network? = null
    private var wifiRoute: Network? = null
    private var wifiInfo: WifiInfo? = null

    fun start() {
        if (callback != null) return
        val listener = if (Build.VERSION.SDK_INT >= 31) {
            val flags = if (context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
                ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO
            } else 0
            object : ConnectivityManager.NetworkCallback(flags) {
                override fun onAvailable(network: Network) = available(network)

                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    wifiRoute = network
                    wifiInfo = capabilities.transportInfo as? WifiInfo
                    onChange()
                }

                override fun onLost(network: Network) {
                    if (wifiRoute == network) {
                        wifiRoute = null
                        wifiInfo = null
                    }
                    lost(network)
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                    onChange()
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = available(network)

                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                    onChange()

                override fun onLost(network: Network) = lost(network)

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                    onChange()
            }
        }
        connectivity.registerDefaultNetworkCallback(listener, handler)
        callback = listener
    }

    fun stop() {
        callback?.let(connectivity::unregisterNetworkCallback)
        callback = null
        lostRoute = null
        wifiRoute = null
        wifiInfo = null
    }

    @SuppressLint("MissingPermission")
    fun read(): NetworkReading {
        val route = connectivity.activeNetwork?.takeUnless { it == lostRoute } ?: return NetworkReading()
        val caps = connectivity.getNetworkCapabilities(route) ?: return NetworkReading()
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val status = if (validated) "Connected · internet available" else "Connected · internet unverified"
        val links = connectivity.getLinkProperties(route)
        val addresses = links?.linkAddresses.orEmpty()
        val ip = (addresses.firstOrNull { it.address is Inet4Address } ?: addresses.firstOrNull())
            ?.address?.hostAddress
        val gateways = links?.routes.orEmpty().filter { it.isDefaultRoute }
            .mapNotNull { it.gateway }.filterNot { it.isAnyLocalAddress }
        val gateway = (gateways.firstOrNull { it is Inet4Address } ?: gateways.firstOrNull())?.hostAddress
        val ipFields = listOf("IP address" to ip, "Gateway" to gateway)
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            return NetworkReading(route, Transport.Other, validated, "VPN",
                fields = listOf("Connection" to status) + ipFields)
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            val info = if (Build.VERSION.SDK_INT >= 31) {
                wifiInfo.takeIf { wifiRoute == route } ?: caps.transportInfo as? WifiInfo
            } else wifi?.connectionInfo
            val canReadIdentifiers = Build.VERSION.SDK_INT < 29 ||
                context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) && location.isLocationEnabled
            val ssid = info?.ssid?.takeIf { canReadIdentifiers }?.removeSurrounding("\"")
                ?.takeUnless { it.isBlank() || it.equals("<unknown ssid>", ignoreCase = true) }
            val bssid = info?.bssid?.takeIf { canReadIdentifiers }
                ?.takeUnless { it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00" }
            val dbm = info?.rssi?.takeIf { it in -126..-1 }
                ?: if (Build.VERSION.SDK_INT >= 29) caps.signalStrength.takeIf { it in -126..-1 } else null
            val frequency = info?.frequency?.takeIf { it > 0 }
            val standard = if (Build.VERSION.SDK_INT >= 30 && info != null) {
                when (info.wifiStandard) {
                    ScanResult.WIFI_STANDARD_LEGACY -> "Legacy 802.11"
                    ScanResult.WIFI_STANDARD_11N -> "Wi-Fi 4 (802.11n)"
                    ScanResult.WIFI_STANDARD_11AC -> "Wi-Fi 5 (802.11ac)"
                    ScanResult.WIFI_STANDARD_11AX -> "Wi-Fi 6 (802.11ax)"
                    ScanResult.WIFI_STANDARD_11AD -> "WiGig (802.11ad)"
                    ScanResult.WIFI_STANDARD_11BE -> "Wi-Fi 7 (802.11be)"
                    ScanResult.WIFI_STANDARD_UNKNOWN -> null
                    else -> null
                }
            } else null
            return NetworkReading(route, Transport.Wifi, validated, ssid, dbm, "Wi-Fi", listOf(
                "Connection" to status,
                "SSID" to ssid,
                "BSSID" to bssid,
                "Signal" to dbm?.let { "$it dBm" },
                "Frequency" to frequency?.let { "${wifiBand(it)?.let { band -> "$band · " }.orEmpty()}$it MHz" },
                "Channel" to frequency?.let(::wifiChannel)?.toString(),
                "Link speed" to info?.linkSpeed?.takeIf { it >= 0 }?.let { "$it Mbps" },
                "Standard" to standard
            ) + ipFields)
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            val manager = if (Build.VERSION.SDK_INT >= 30) {
                val subscription = SubscriptionManager.getActiveDataSubscriptionId()
                if (SubscriptionManager.isValidSubscriptionId(subscription)) {
                    telephony?.createForSubscriptionId(subscription)
                } else telephony
            } else telephony
            val phoneAccess = context.hasPermission(Manifest.permission.READ_PHONE_STATE)
            val preciseLocation = context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            val networkType = if (phoneAccess) androidValue { manager?.dataNetworkType } else null
            val strengths = if (Build.VERSION.SDK_INT >= 29 && phoneAccess) {
                androidValue { manager?.signalStrength?.cellSignalStrengths }.orEmpty()
            } else emptyList()
            val cells = if (preciseLocation && strengths.isEmpty()) {
                val now = SystemClock.elapsedRealtimeNanos()
                androidValue { manager?.allCellInfo }.orEmpty().filter {
                    it.isRegistered && now - it.timeStamp in 0..30_000_000_000L
                }
            } else emptyList()
            val fallback = cells.firstOrNull { cell ->
                Build.VERSION.SDK_INT >= 28 && cell.cellConnectionStatus == CellInfo.CONNECTION_PRIMARY_SERVING
            } ?: cells.singleOrNull()
            val technology = networkType?.let(::radioTechnology) ?: fallback?.let(::cellTechnology)
                ?: strengths.singleOrNull()?.let(::strengthTechnology)
            // An LTE anchor can carry a secondary NR radio on 5G NSA.
            val nr = if (Build.VERSION.SDK_INT >= 29 && technology == "LTE") {
                strengths.filterIsInstance<CellSignalStrengthNr>().firstNotNullOfOrNull { strength ->
                    strength.dbm.takeIf { it in -160..-1 }
                }
            } else null
            val level = nr ?: strengths.firstNotNullOfOrNull { strength ->
                strength.dbm.takeIf { strengthMatches(strength, technology) && it in -160..-1 }
            } ?: cells.firstNotNullOfOrNull { cell ->
                val strength = cellStrength(cell)
                strength?.dbm?.takeIf {
                    (strengthMatches(strength, technology) || cell == fallback && networkType == null) &&
                        it in -160..-1
                }
            }
            val operator = androidValue { manager?.networkOperatorName }?.takeIf(String::isNotBlank)
            val generation = if (nr != null) "5G" else technology?.let(::generation)
            return NetworkReading(route, Transport.Cellular, validated, operator, level, generation, listOf(
                "Connection" to status,
                "Operator" to operator,
                "Network type" to generation,
                "Technology" to if (nr != null) "NR (LTE anchor)" else technology,
                "Signal" to level?.let { "$it dBm" }
            ) + ipFields)
        }
        val name = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) "Ethernet" else null
        return NetworkReading(route, Transport.Other, validated, name,
            fields = listOf("Connection" to status) + ipFields)
    }

    private fun available(network: Network) {
        if (lostRoute == network) lostRoute = null
        onChange()
    }

    private fun lost(network: Network) {
        // The synchronous active-network query can briefly return the route that just disappeared.
        lostRoute = network
        onChange()
    }
}

private inline fun <T> androidValue(block: () -> T): T? = try {
    block()
} catch (_: SecurityException) {
    null
} catch (_: UnsupportedOperationException) {
    null
} catch (_: IllegalStateException) {
    null
}

private fun wifiBand(frequency: Int): String? = when (frequency) {
    in 2400..2500 -> "2.4 GHz"
    in 4910..5895 -> "5 GHz"
    in 5925..7125 -> "6 GHz"
    else -> null
}

private fun wifiChannel(frequency: Int): Int? = when {
    frequency == 2484 -> 14
    frequency in 2412..2472 && (frequency - 2407) % 5 == 0 -> (frequency - 2407) / 5
    frequency in 4910..4980 && frequency % 5 == 0 -> (frequency - 4000) / 5
    frequency in 5005..5895 && frequency % 5 == 0 -> (frequency - 5000) / 5
    frequency == 5935 -> 2
    frequency in 5955..7115 && frequency % 5 == 0 -> (frequency - 5950) / 5
    else -> null
}

@Suppress("DEPRECATION")
private fun radioTechnology(type: Int): String? = when (type) {
    TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
    TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
    TelephonyManager.NETWORK_TYPE_GSM -> "GSM"
    TelephonyManager.NETWORK_TYPE_CDMA -> "CDMA"
    TelephonyManager.NETWORK_TYPE_1xRTT -> "1xRTT"
    TelephonyManager.NETWORK_TYPE_IDEN -> "iDEN"
    TelephonyManager.NETWORK_TYPE_UMTS -> "UMTS"
    TelephonyManager.NETWORK_TYPE_HSDPA -> "HSDPA"
    TelephonyManager.NETWORK_TYPE_HSUPA -> "HSUPA"
    TelephonyManager.NETWORK_TYPE_HSPA -> "HSPA"
    TelephonyManager.NETWORK_TYPE_HSPAP -> "HSPA+"
    TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "TD-SCDMA"
    TelephonyManager.NETWORK_TYPE_EVDO_0 -> "EV-DO Rev. 0"
    TelephonyManager.NETWORK_TYPE_EVDO_A -> "EV-DO Rev. A"
    TelephonyManager.NETWORK_TYPE_EVDO_B -> "EV-DO Rev. B"
    TelephonyManager.NETWORK_TYPE_EHRPD -> "eHRPD"
    TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
    TelephonyManager.NETWORK_TYPE_NR -> "NR"
    TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN"
    else -> null
}

private fun generation(technology: String): String? = when (technology) {
    "GPRS", "EDGE", "GSM", "CDMA", "1xRTT", "iDEN" -> "2G"
    "UMTS", "HSDPA", "HSUPA", "HSPA", "HSPA+", "TD-SCDMA",
    "EV-DO Rev. 0", "EV-DO Rev. A", "EV-DO Rev. B", "eHRPD" -> "3G"
    "LTE" -> "4G LTE"
    "NR" -> "5G"
    else -> null
}

private fun cellTechnology(cell: CellInfo): String? = when {
    Build.VERSION.SDK_INT >= 29 && cell is CellInfoNr -> "NR"
    Build.VERSION.SDK_INT >= 29 && cell is CellInfoTdscdma -> "TD-SCDMA"
    cell is CellInfoLte -> "LTE"
    cell is CellInfoWcdma -> "UMTS"
    cell is CellInfoGsm -> "GSM"
    cell is CellInfoCdma -> "CDMA"
    else -> null
}

private fun cellStrength(cell: CellInfo): CellSignalStrength? = when {
    Build.VERSION.SDK_INT >= 30 -> cell.cellSignalStrength
    Build.VERSION.SDK_INT >= 29 && cell is CellInfoNr -> cell.cellSignalStrength
    Build.VERSION.SDK_INT >= 29 && cell is CellInfoTdscdma -> cell.cellSignalStrength
    cell is CellInfoLte -> cell.cellSignalStrength
    cell is CellInfoWcdma -> cell.cellSignalStrength
    cell is CellInfoGsm -> cell.cellSignalStrength
    cell is CellInfoCdma -> cell.cellSignalStrength
    else -> null
}

private fun strengthTechnology(strength: CellSignalStrength): String? = when {
    Build.VERSION.SDK_INT >= 29 && strength is CellSignalStrengthNr -> "NR"
    Build.VERSION.SDK_INT >= 29 && strength is CellSignalStrengthTdscdma -> "TD-SCDMA"
    strength is CellSignalStrengthLte -> "LTE"
    strength is CellSignalStrengthWcdma -> "UMTS"
    strength is CellSignalStrengthGsm -> "GSM"
    strength is CellSignalStrengthCdma -> "CDMA"
    else -> null
}

private fun strengthMatches(strength: CellSignalStrength, technology: String?): Boolean =
    when (val family = strengthTechnology(strength)) {
        "UMTS" -> technology in listOf("UMTS", "HSDPA", "HSUPA", "HSPA", "HSPA+")
        "GSM" -> technology in listOf("GSM", "GPRS", "EDGE")
        "CDMA" -> technology in listOf("CDMA", "1xRTT", "EV-DO Rev. 0", "EV-DO Rev. A", "EV-DO Rev. B", "eHRPD")
        else -> family != null && family == technology
    }
