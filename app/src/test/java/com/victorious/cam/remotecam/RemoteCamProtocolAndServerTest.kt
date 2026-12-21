package com.victorious.cam.remotecam

import com.victorious.cam.camera.CameraLens
import com.victorious.cam.camera.CameraResolution
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class RemoteCamProtocolAndServerTest {

    @Test
    fun commandAndStatusRoundTrip() {
        val cmds = listOf(
            RemoteCamCommand.SwitchLens(CameraLens.FRONT),
            RemoteCamCommand.SwitchLens(null),
            RemoteCamCommand.ToggleTorch(true),
            RemoteCamCommand.ToggleTorch(null),
            RemoteCamCommand.SetProfile(CameraResolution.FHD_1080, 60),
            RemoteCamCommand.Status
        )
        for (cmd in cmds) {
            val encoded = RemoteCamProtocol.encodeCommand(cmd)
            assertEquals(cmd, RemoteCamProtocol.parseCommand(encoded))
        }
        assertNull(RemoteCamProtocol.parseCommand("{\"action\":\"unknown\"}"))
        assertNull(RemoteCamProtocol.parseCommand("{\"action\":\"set_profile\"}"))
        assertNull(RemoteCamProtocol.parseCommand("not-json"))

        val st = RemoteCamHostStatus(
            ok = true,
            lens = CameraLens.FRONT,
            torch = true,
            resolution = CameraResolution.HD_720,
            fps = 30,
            batteryPct = 88,
            clients = 1,
            hasFlash = true
        )
        assertEquals(st, RemoteCamProtocol.parseStatus(RemoteCamProtocol.encodeStatus(st)))
    }

    @Test
    fun hostServerAndClientEndToEndAuthControlAndStream() {
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
        val currentStatus = AtomicReference(
            RemoteCamHostStatus(
                ok = true,
                lens = CameraLens.BACK,
                torch = false,
                resolution = CameraResolution.HD_720,
                fps = 30,
                batteryPct = 77,
                hasFlash = true
            )
        )
        val token = RemoteCamPairing.generateSessionToken()
        val server = RemoteCamHostServer(
            jpegFrame = { fakeJpeg },
            statusProvider = { currentStatus.get() },
            commandHandler = { cmd ->
                val cur = currentStatus.get()
                val next = when (cmd) {
                    is RemoteCamCommand.SwitchLens -> cur.copy(
                        lens = cmd.lens ?: if (cur.lens == CameraLens.BACK) CameraLens.FRONT else CameraLens.BACK
                    )
                    is RemoteCamCommand.ToggleTorch -> cur.copy(torch = cmd.enabled ?: !cur.torch)
                    is RemoteCamCommand.SetProfile -> cur.copy(
                        resolution = cmd.resolution ?: cur.resolution,
                        fps = cmd.fps ?: cur.fps
                    )
                    RemoteCamCommand.Status -> cur
                }
                currentStatus.set(next)
                next
            },
            token = token,
            maxFps = 25,
            bindAddress = InetAddress.getByName("127.0.0.1")
        )
        val port = server.start(0)
        try {
            val goodPayload = RemoteCamPairingPayload(
                mode = RemoteCamMode.DIRECT,
                host = "127.0.0.1",
                port = port,
                token = token,
                expiresAtEpochMs = System.currentTimeMillis() + 60_000L
            )
            val badPayload = goodPayload.copy(token = "WrongToken0000000000000000000000")

            // Bad token is rejected (403)
            val badClient = RemoteCamClient(badPayload)
            assertTrue(badClient.fetchStatus().isFailure)
            assertTrue(badClient.sendCommand(RemoteCamCommand.ToggleTorch(true)).isFailure)

            // Valid token succeeds on status & control commands
            val client = RemoteCamClient(goodPayload)
            val initial = client.fetchStatus().getOrThrow()
            assertEquals(CameraLens.BACK, initial.lens)
            assertEquals(77, initial.batteryPct)

            val flipped = client.sendCommand(RemoteCamCommand.SwitchLens()).getOrThrow()
            assertEquals(CameraLens.FRONT, flipped.lens)

            val torched = client.sendCommand(RemoteCamCommand.ToggleTorch(true)).getOrThrow()
            assertTrue(torched.torch)

            val profiled = client.sendCommand(
                RemoteCamCommand.SetProfile(CameraResolution.FHD_1080, 60)
            ).getOrThrow()
            assertEquals(CameraResolution.FHD_1080, profiled.resolution)
            assertEquals(60, profiled.fps)

            // Stream MJPEG frame end-to-end
            val gotFrame = CountDownLatch(1)
            val receivedBytes = AtomicReference<ByteArray?>(null)
            val states = mutableListOf<RemoteCamConnectionState>()
            val t = Thread {
                client.streamLoop(
                    onState = { s, _ -> synchronized(states) { states += s } },
                    onFrame = { bytes ->
                        receivedBytes.compareAndSet(null, bytes)
                        gotFrame.countDown()
                        client.cancel()
                    }
                )
            }
            t.start()
            assertTrue("Expected MJPEG frame within 3s", gotFrame.await(3, TimeUnit.SECONDS))
            t.join(2_000)
            assertArrayEquals(fakeJpeg, receivedBytes.get())
            assertTrue(states.contains(RemoteCamConnectionState.CONNECTED))
        } finally {
            server.stop()
        }
    }

    @Test
    fun reconnectPolicyExponentialBackoffCapsAndStops() {
        val policy = RemoteCamReconnectPolicy(initialDelayMs = 1_000L, maxDelayMs = 8_000L, maxAttempts = 5)
        assertNull(policy.delayForAttempt(0))
        assertEquals(1_000L, policy.delayForAttempt(1))
        assertEquals(2_000L, policy.delayForAttempt(2))
        assertEquals(4_000L, policy.delayForAttempt(3))
        assertEquals(8_000L, policy.delayForAttempt(4))
        assertEquals(8_000L, policy.delayForAttempt(5))
        assertNull(policy.delayForAttempt(6))
    }

    @Test
    fun remoteCameraFeedSourceLifecycleAndRelayControlGuard() = runTest {
        val now = 1_766_000_000_000L
        val source = RemoteCameraFeedSource(context = null, nowMs = { now })
        source.bindPipeline(FramePipeline(16, 16))

        // Fails without pairing code
        assertTrue(source.start().isFailure)

        // Fails when expired
        source.setPayload(
            RemoteCamPairingPayload(
                mode = RemoteCamMode.DIRECT,
                host = "192.168.1.9",
                port = 8094,
                token = RemoteCamPairing.generateSessionToken(),
                expiresAtEpochMs = now - 1_000L
            )
        )
        assertTrue(source.start().isFailure)

        // Succeeds with valid relay payload, but remote control is blocked with clear message
        source.setPayload(
            RemoteCamPairingPayload(
                mode = RemoteCamMode.RELAY,
                host = "",
                port = 0,
                token = RemoteCamPairing.generateSessionToken(),
                relayPullUrl = "rtsp://100.64.1.10:8554/live/cam",
                expiresAtEpochMs = now + 60_000L
            )
        )
        assertFalse(source.supportsRemoteControl())
        assertTrue(source.start().isSuccess)
        assertTrue(source.isActive())
        assertNotNull(source.sendRemoteCommand(RemoteCamCommand.ToggleTorch()).exceptionOrNull())
        source.stop()
        assertFalse(source.isActive())
    }
}
