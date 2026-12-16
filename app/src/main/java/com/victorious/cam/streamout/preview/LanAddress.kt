package com.victorious.cam.streamout.preview

import java.net.Inet4Address
import java.net.NetworkInterface

/** Picks the address to show for the local preview. Pure selection, so JVM-testable. */
object LanAddress {
    data class Candidate(val interfaceName: String, val address: String, val isLoopback: Boolean, val isUp: Boolean)

    /** Prefers Wi-Fi/Ethernet private IPv4 (wlan, eth, ap, rndis for USB tethering); never loopback. */
    fun pick(candidates: List<Candidate>): String? {
        fun rank(c: Candidate): Int? = when {
            c.interfaceName.startsWith("wlan") -> 0
            c.interfaceName.startsWith("eth") -> 1
            c.interfaceName.startsWith("ap") || c.interfaceName.startsWith("swlan") -> 2
            c.interfaceName.startsWith("rndis") || c.interfaceName.startsWith("usb") -> 3
            else -> null
        }
        return candidates.mapNotNull { c ->
            val preference = rank(c)
            if (preference != null && c.isUp && !c.isLoopback && isPrivateIpv4(c.address)) {
                preference to c.address
            } else null
        }.minByOrNull { it.first }?.second
    }

    fun isPrivateIpv4(address: String): Boolean {
        val parts = address.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        return parts[0] == 10 ||
            (parts[0] == 172 && parts[1] in 16..31) ||
            (parts[0] == 192 && parts[1] == 168) ||
            (parts[0] == 100 && parts[1] in 64..127) // CGNAT / some hotspots
    }

    /** Reads the device's interfaces. Not unit-tested (depends on the host network). */
    fun current(): String? = try {
        val list = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().flatMap { ni ->
            ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map {
                Candidate(ni.name, it.hostAddress ?: "", ni.isLoopback, ni.isUp)
            }
        }
        pick(list)
    } catch (_: Exception) {
        null
    }
}
