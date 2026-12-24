package com.lotfi.mrdzvnc.net

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Small loopback-only RFB 3.8 server used by the in-app demo and protocol smoke tests.
 * It deliberately binds to 127.0.0.1 and offers only None security; it is not a LAN server.
 */
class EmbeddedSandboxServer(
    initialWidth: Int = 800,
    initialHeight: Int = 600
) : AutoCloseable {
    private val running = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var clientSocket: Socket? = null
    @Volatile private var framebufferWidth = initialWidth.coerceIn(320, 2400) and -2
    @Volatile private var framebufferHeight = initialHeight.coerceIn(240, 2400) and -2
    @Volatile private var serverThread: Thread? = null

    fun start(): Int {
        if (!running.compareAndSet(false, true)) return serverSocket?.localPort ?: error("Sandbox is not ready")
        val listener = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        listener.soTimeout = 0
        serverSocket = listener
        serverThread = Thread({
            try {
                val socket = listener.accept()
                clientSocket = socket
                socket.tcpNoDelay = true
                socket.soTimeout = 0
                serve(socket)
            } catch (_: Exception) {
                // Closing the sandbox intentionally interrupts accept/read/sleep.
            } finally {
                try { clientSocket?.close() } catch (_: Exception) {}
                clientSocket = null
                running.set(false)
            }
        }, "MrDz-VNC-Sandbox").apply { isDaemon = true; start() }
        return listener.localPort
    }

    private fun serve(socket: Socket) {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
        output.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII)); output.flush()
        val clientVersion = ByteArray(12); input.readFully(clientVersion)
        if (!String(clientVersion, Charsets.US_ASCII).startsWith("RFB ")) throw IOException("Invalid client RFB banner")
        output.writeByte(1); output.writeByte(1); output.flush() // one offered security type: None
        if (input.readUnsignedByte() != 1) throw IOException("Sandbox demo accepts only None security")
        output.writeInt(0); output.flush() // SecurityResult OK
        input.readUnsignedByte() // ClientInit shared flag
        sendServerInit(output)

        while (running.get() && !socket.isClosed) {
            when (input.readUnsignedByte()) {
                0 -> { // SetPixelFormat
                    skipFully(input, 19)
                }
                2 -> { // SetEncodings
                    input.readUnsignedByte()
                    val count = input.readUnsignedShort()
                    repeat(count) { input.readInt() }
                }
                3 -> { // FramebufferUpdateRequest
                    val incremental = input.readUnsignedByte()
                    input.readUnsignedShort(); input.readUnsignedShort()
                    input.readUnsignedShort(); input.readUnsignedShort()
                    if (incremental != 0) {
                        Thread.sleep(150)
                        sendKeepaliveUpdate(output)
                    } else {
                        sendFramebufferUpdate(output, includeExtendedSize = true, reason = 0)
                    }
                }
                4 -> { // KeyEvent
                    input.readUnsignedByte(); input.readUnsignedShort(); input.readInt()
                }
                5 -> { // PointerEvent
                    input.readUnsignedByte(); input.readUnsignedShort(); input.readUnsignedShort()
                }
                6 -> { // ClientCutText
                    skipFully(input, 3)
                    val length = input.readInt()
                    if (length !in 0..1_000_000) throw IOException("Invalid clipboard length")
                    skipFully(input, length)
                }
                251 -> { // SetDesktopSize
                    input.readUnsignedByte()
                    val requestedWidth = input.readUnsignedShort()
                    val requestedHeight = input.readUnsignedShort()
                    val screenCount = input.readUnsignedByte()
                    input.readUnsignedByte()
                    repeat(screenCount) {
                        input.readInt(); input.readUnsignedShort(); input.readUnsignedShort()
                        input.readUnsignedShort(); input.readUnsignedShort(); input.readInt()
                    }
                    framebufferWidth = requestedWidth.coerceIn(320, 2400) and -2
                    framebufferHeight = requestedHeight.coerceIn(240, 2400) and -2
                    sendFramebufferUpdate(output, includeExtendedSize = true, reason = 1)
                }
                else -> throw IOException("Unsupported client message in sandbox")
            }
        }
    }

    private fun sendServerInit(output: DataOutputStream) {
        output.writeShort(framebufferWidth); output.writeShort(framebufferHeight)
        output.writeByte(32); output.writeByte(24); output.writeByte(0); output.writeByte(1)
        output.writeShort(255); output.writeShort(255); output.writeShort(255)
        output.writeByte(16); output.writeByte(8); output.writeByte(0)
        output.write(byteArrayOf(0, 0, 0))
        val name = "Mr. Dz VNC Offline Sandbox".toByteArray(Charsets.UTF_8)
        output.writeInt(name.size); output.write(name); output.flush()
    }

    private fun sendKeepaliveUpdate(output: DataOutputStream) {
        output.writeByte(0); output.writeByte(0)
        output.writeShort(1)
        output.writeShort(0); output.writeShort(0); output.writeShort(1); output.writeShort(1)
        output.writeInt(0) // Raw 1x1 matching top-bar colour (0xff242a36)
        output.write(byteArrayOf(0x36, 0x2a, 0x24, 0x00))
        output.flush()
    }

    private fun sendFramebufferUpdate(output: DataOutputStream, includeExtendedSize: Boolean, reason: Int) {
        val width = framebufferWidth
        val height = framebufferHeight
        val pixels = createDemoFramebuffer(width, height)
        output.writeByte(0); output.writeByte(0)
        output.writeShort(if (includeExtendedSize) 2 else 1)
        if (includeExtendedSize) {
            // x = reason (0=server, 1=client request), y = status (0=no error)
            output.writeShort(reason); output.writeShort(0); output.writeShort(width); output.writeShort(height)
            output.writeInt(-308) // ExtendedDesktopSize pseudo-encoding
            // RFB spec: U8 screen count + 3 padding bytes + 16-byte screen records.
            output.writeByte(1); output.write(byteArrayOf(0, 0, 0))
            output.writeInt(0); output.writeShort(0); output.writeShort(0)
            output.writeShort(width); output.writeShort(height); output.writeInt(0)
        }
        output.writeShort(0); output.writeShort(0); output.writeShort(width); output.writeShort(height)
        output.writeInt(0) // Raw encoding
        val row = ByteArray(width * 4)
        for (y in 0 until height) {
            var offset = 0
            for (x in 0 until width) {
                val color = pixels[y * width + x]
                row[offset++] = (color and 0xff).toByte()
                row[offset++] = ((color ushr 8) and 0xff).toByte()
                row[offset++] = ((color ushr 16) and 0xff).toByte()
                row[offset++] = 0
            }
            output.write(row)
        }
        output.flush()
    }

    private fun createDemoFramebuffer(width: Int, height: Int): IntArray {
        val pixels = IntArray(width * height) { 0xff151923.toInt() }
        fun rect(x: Int, y: Int, w: Int, h: Int, color: Int) {
            val left = x.coerceIn(0, width); val top = y.coerceIn(0, height)
            val right = (x + w).coerceIn(left, width); val bottom = (y + h).coerceIn(top, height)
            for (py in top until bottom) for (px in left until right) pixels[py * width + px] = color
        }
        rect(0, 0, width, 34, 0xff242a36.toInt())
        rect(18, 52, width - 36, 42, 0xff263244.toInt())
        rect(18, 110, width - 36, height - 130, 0xff1c2330.toInt())
        rect(32, 124, width - 64, 3, 0xffb6e36b.toInt())
        rect(32, 148, width / 2, 10, 0xffe6edf7.toInt())
        rect(32, 170, width - 100, 5, 0xff65738a.toInt())
        rect(32, 186, width - 140, 5, 0xff65738a.toInt())
        rect(32, 220, width / 3, 112, 0xff29364a.toInt())
        rect(width / 3 + 48, 220, width / 3, 112, 0xff29364a.toInt())
        rect(width - 90, 9, 58, 16, 0xffb6e36b.toInt())
        rect(32, height - 48, width - 64, 1, 0xff3b4658.toInt())
        rect(32, height - 34, 110, 8, 0xff8db7ff.toInt())
        rect(154, height - 34, 78, 8, 0xff65738a.toInt())
        return pixels
    }

    private fun skipFully(input: DataInputStream, count: Int) {
        var remaining = count
        while (remaining > 0) {
            val skipped = input.skipBytes(remaining)
            if (skipped <= 0) {
                if (input.read() < 0) throw EOFException("Unexpected end of RFB stream")
                remaining--
            } else remaining -= skipped
        }
    }

    override fun close() {
        running.set(false)
        serverThread?.interrupt()
        try { clientSocket?.close() } catch (_: Exception) {}
        try { serverSocket?.close() } catch (_: Exception) {}
        clientSocket = null
        serverSocket = null
        serverThread = null
    }
}