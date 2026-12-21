package com.victorious.cam.remotecam

import com.victorious.cam.streamout.preview.LanAddress
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Discovers reachable IPv4 addresses for Phone-to-Phone direct pairing, covering both local Wi-Fi
 * LAN and Victorious Mesh / Tailscale / WireGuard VPN interfaces. Pure selection is JVM-testable.
 */
object RemoteCamNetworkAddress {
    enum class InterfaceKind(val label: String, val rank: Int) {
        MESH("Victorious Mesh / VPN", 0),
        WIFI("Wi-Fi", 1),
        ETHERNET("Ethernet", 2),
        HOTSPOT("Hotspot", 3),
        USB_TETHER("USB Tether", 4)
    }

    data class EndpointCandidate(
        val interfaceName: String,
        val address: String,
        val kind: InterfaceKind
    ) {
        val displayLabel: String get() = "${kind.label} ($address)"
    }

    /**
     * Classifies and sorts usable IPv4 endpoints. Accepts private IPv4 (10/8, 172.16/12, 192.168/16,
     * 100.64/10 CGNAT/Tailscale/Mesh) across Wi-Fi, Ethernet, Hotspot, USB tether, and VPN/Mesh tun/wg.
     */
    fun discover(candidates: List<LanAddress.Candidate>): List<EndpointCandidate> {
        return candidates
            .asSequence()
            .filter { it.isUp && !it.isLoopback && LanAddress.isPrivateIpv4(it.address) }
            .mapNotNull { c ->
                val kind = classifyInterface(c.interfaceName, c.address) ?: return@mapNotNull null
                EndpointCandidate(c.interfaceName, c.address, kind)
            }
            .distinctBy { it.address }
            .sortedWith(compareBy<EndpointCandidate> { it.kind.rank }.thenBy { it.interfaceName })
            .toList()
    }

    fun classifyInterface(name: String, address: String): InterfaceKind? {
        val n = name.lowercase()
        return when {
            n.startsWith("tailscale") || n.startsWith("wg") || n.startsWith("tun") ||
                n.startsWith("utun") || n.startsWith("mesh") || isCgnatIpv4(address) -> InterfaceKind.MESH
            n.startsWith("wlan") -> InterfaceKind.WIFI
            n.startsWith("eth") -> InterfaceKind.ETHERNET
            n.startsWith("ap") || n.startsWith("swlan") -> InterfaceKind.HOTSPOT
            n.startsWith("rndis") || n.startsWith("usb") -> InterfaceKind.USB_TETHER
            else -> null
        }
    }

    private fun isCgnatIpv4(address: String): Boolean {
        val parts = address.split('.').map { it.toIntOrNull() ?: return false }
        return parts.size == 4 && parts[0] == 100 && parts[1] in 64..127
    }

    /** Reads the device's live network interfaces. */
    fun currentCandidates(): List<EndpointCandidate> = try {
        val raw = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().flatMap { ni ->
            ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map {
                LanAddress.Candidate(ni.name, it.hostAddress ?: "", ni.isLoopback, ni.isUp)
            }
        }
        discover(raw)
    } catch (_: Exception) {
        emptyList()
    }
}
