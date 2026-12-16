package com.victorious.cam.streamout.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanAddressTest {
    private fun c(name: String, addr: String, loop: Boolean = false, up: Boolean = true) = LanAddress.Candidate(name, addr, loop, up)

    @Test fun prefersWifi() {
        val pick = LanAddress.pick(listOf(c("rmnet0", "10.20.30.40"), c("lo", "127.0.0.1", loop = true), c("wlan0", "192.168.1.9")))
        assertEquals("192.168.1.9", pick)
    }

    @Test fun fallsBackToTethering() {
        assertEquals("192.168.42.129", LanAddress.pick(listOf(c("rndis0", "192.168.42.129"), c("wlan0", "192.168.1.9", up = false))))
    }

    @Test fun ignoresPublicAndLoopback() {
        assertNull(LanAddress.pick(listOf(c("lo", "127.0.0.1", loop = true), c("wlan0", "8.8.8.8"))))
    }

    @Test fun refusesCellularAndTunnelOnly() {
        assertNull(LanAddress.pick(listOf(c("rmnet0", "100.64.1.2"), c("tun0", "10.0.0.4"))))
        assertFalse(LanAddress.isPrivateIpv4("x.192.168.1.1"))
    }

    @Test fun privateRanges() {
        assertTrue(LanAddress.isPrivateIpv4("10.0.0.1"))
        assertTrue(LanAddress.isPrivateIpv4("172.16.0.1"))
        assertTrue(LanAddress.isPrivateIpv4("172.31.255.1"))
        assertFalse(LanAddress.isPrivateIpv4("172.32.0.1"))
        assertTrue(LanAddress.isPrivateIpv4("192.168.0.1"))
        assertTrue(LanAddress.isPrivateIpv4("100.64.0.1"))
        assertFalse(LanAddress.isPrivateIpv4("8.8.8.8"))
        assertFalse(LanAddress.isPrivateIpv4("999.1.1.1"))
        assertFalse(LanAddress.isPrivateIpv4("fe80::1"))
    }
}
