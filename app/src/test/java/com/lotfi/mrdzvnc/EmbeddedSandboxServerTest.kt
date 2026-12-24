package com.lotfi.mrdzvnc

import com.lotfi.mrdzvnc.net.EmbeddedSandboxServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket

class EmbeddedSandboxServerTest {
    @Test
    fun loopbackServerCompletesRfb38HandshakeAndSendsFramebuffer() {
        EmbeddedSandboxServer(800, 600).use { server ->
            val port = server.start()
            Socket("127.0.0.1", port).use { socket ->
                socket.soTimeout = 5_000
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))

                // 1. RFB 3.8 protocol version handshake
                val banner = ByteArray(12)
                input.readFully(banner)
                assertEquals("RFB 003.008\n", String(banner, Charsets.US_ASCII))
                output.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
                output.flush()

                // 2. Security negotiation (None)
                assertEquals(1, input.readUnsignedByte())
                assertEquals(1, input.readUnsignedByte())
                output.writeByte(1)
                output.flush()
                assertEquals(0, input.readInt())

                // 3. ClientInit / ServerInit
                output.writeByte(1)
                output.flush()
                assertEquals(800, input.readUnsignedShort())
                assertEquals(600, input.readUnsignedShort())
                val pixelFormat = ByteArray(16)
                input.readFully(pixelFormat)
                assertEquals(32, pixelFormat[0].toInt() and 0xff)
                assertEquals(24, pixelFormat[1].toInt() and 0xff)
                assertEquals(0, pixelFormat[2].toInt() and 0xff)
                assertEquals(1, pixelFormat[3].toInt() and 0xff)
                val nameLen = input.readInt()
                assertTrue(nameLen in 1..256)
                val name = ByteArray(nameLen)
                input.readFully(name)
                assertTrue(String(name, Charsets.UTF_8).contains("Sandbox"))

                // 4. SetPixelFormat + SetEncodings
                output.writeByte(0)
                output.write(byteArrayOf(0, 0, 0))
                output.writeByte(32); output.writeByte(24); output.writeByte(0); output.writeByte(1)
                output.writeShort(255); output.writeShort(255); output.writeShort(255)
                output.writeByte(16); output.writeByte(8); output.writeByte(0)
                output.write(byteArrayOf(0, 0, 0))

                output.writeByte(2); output.writeByte(0); output.writeShort(4)
                output.writeInt(1)
                output.writeInt(0)
                output.writeInt(-223)
                output.writeInt(-308)

                // 5. Full FramebufferUpdateRequest (incremental = 0)
                output.writeByte(3); output.writeByte(0)
                output.writeShort(0); output.writeShort(0)
                output.writeShort(800); output.writeShort(600)
                output.flush()

                assertEquals(0, input.readUnsignedByte())
                input.readUnsignedByte()
                assertEquals(2, input.readUnsignedShort())

                // ExtendedDesktopSize pseudo-encoding (-308): U8 count + 3 padding bytes + 16-byte screen record
                assertEquals(0, input.readUnsignedShort()) // reason: server
                assertEquals(0, input.readUnsignedShort()) // status: OK
                assertEquals(800, input.readUnsignedShort())
                assertEquals(600, input.readUnsignedShort())
                assertEquals(-308, input.readInt())
                assertEquals(1, input.readUnsignedByte())
                val extPad = ByteArray(3)
                input.readFully(extPad)
                assertArrayEquals(byteArrayOf(0, 0, 0), extPad)
                assertEquals(0, input.readInt())
                assertEquals(0, input.readUnsignedShort())
                assertEquals(0, input.readUnsignedShort())
                assertEquals(800, input.readUnsignedShort())
                assertEquals(600, input.readUnsignedShort())
                assertEquals(0, input.readInt())

                // Full Raw framebuffer
                assertEquals(0, input.readUnsignedShort())
                assertEquals(0, input.readUnsignedShort())
                assertEquals(800, input.readUnsignedShort())
                assertEquals(600, input.readUnsignedShort())
                assertEquals(0, input.readInt())
                val raw = ByteArray(800 * 600 * 4)
                input.readFully(raw)
                assertArrayEquals(byteArrayOf(0x36, 0x2a, 0x24, 0x00), raw.copyOfRange(0, 4))

                // 6. SetDesktopSize (message 251) to portrait 720x1280
                output.writeByte(251); output.writeByte(0)
                output.writeShort(720); output.writeShort(1280)
                output.writeByte(1); output.writeByte(0)
                output.writeInt(0); output.writeShort(0); output.writeShort(0)
                output.writeShort(720); output.writeShort(1280); output.writeInt(0)
                output.flush()

                assertEquals(0, input.readUnsignedByte())
                input.readUnsignedByte()
                assertEquals(2, input.readUnsignedShort())

                assertEquals(1, input.readUnsignedShort()) // reason: client request
                assertEquals(0, input.readUnsignedShort()) // status: OK
                assertEquals(720, input.readUnsignedShort())
                assertEquals(1280, input.readUnsignedShort())
                assertEquals(-308, input.readInt())
                assertEquals(1, input.readUnsignedByte())
                val resizePad = ByteArray(3)
                input.readFully(resizePad)
                assertArrayEquals(byteArrayOf(0, 0, 0), resizePad)
                input.readInt(); input.readUnsignedShort(); input.readUnsignedShort()
                assertEquals(720, input.readUnsignedShort())
                assertEquals(1280, input.readUnsignedShort())
                input.readInt()

                assertEquals(0, input.readUnsignedShort())
                assertEquals(0, input.readUnsignedShort())
                assertEquals(720, input.readUnsignedShort())
                assertEquals(1280, input.readUnsignedShort())
                assertEquals(0, input.readInt())
                val resizedRaw = ByteArray(720 * 1280 * 4)
                input.readFully(resizedRaw)

                // 7. Incremental update keepalive (1x1 Raw)
                output.writeByte(3); output.writeByte(1)
                output.writeShort(0); output.writeShort(0)
                output.writeShort(720); output.writeShort(1280)
                output.flush()

                assertEquals(0, input.readUnsignedByte())
                input.readUnsignedByte()
                assertEquals(1, input.readUnsignedShort())
                assertEquals(0, input.readUnsignedShort())
                assertEquals(0, input.readUnsignedShort())
                assertEquals(1, input.readUnsignedShort())
                assertEquals(1, input.readUnsignedShort())
                assertEquals(0, input.readInt())
                val keepalive = ByteArray(4)
                input.readFully(keepalive)
                assertArrayEquals(byteArrayOf(0x36, 0x2a, 0x24, 0x00), keepalive)
            }
        }
    }
}