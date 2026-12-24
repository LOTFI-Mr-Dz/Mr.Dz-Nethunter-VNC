package com.lotfi.mrdzvnc.net

import android.graphics.Bitmap
import android.graphics.Canvas
import kotlinx.coroutines.*
import java.io.*
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max

/**
 * Small RFB 3.3/3.7/3.8 client. Implements None and classic VNC password authentication,
 * 32-bit true-colour pixels, Raw, CopyRect, DesktopSize and ExtendedDesktopSize.
 */
class RfbClient {
    @Volatile private var socket: Socket? = null
    @Volatile private var input: DataInputStream? = null
    @Volatile private var output: DataOutputStream? = null
    @Volatile private var running = false
    @Volatile private var framebuffer: Bitmap? = null
    @Volatile private var width = 0
    @Volatile private var height = 0
    @Volatile private var desktopResizeSupported = false
    @Volatile private var pendingDesktopSize: Pair<Int, Int>? = null
    @Volatile private var needsFullUpdate = false
    @Volatile private var primaryScreenId = 0
    @Volatile private var primaryScreenFlags = 0
    @Volatile var onClipboardText: ((String) -> Unit)? = null
    @Volatile var desktopName: String = ""

    private val writeLock = Any()
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MrDz-VNC-Writer").apply { isDaemon = true }
    }
    private var updateJob: Job? = null
    private var rawBytes = ByteArray(0)
    private var rawPixels = IntArray(0)

    fun isConnected(): Boolean = running && socket?.isClosed == false
    fun currentWidth(): Int = width
    fun currentHeight(): Int = height

    private fun openSocket(host: String, port: Int): Socket {
        require(port in 1..65535) { "Port must be between 1 and 65535" }
        val addresses = InetAddress.getAllByName(host)
            .sortedBy { if (host.equals("localhost", ignoreCase = true) && it is Inet4Address) 0 else 1 }
        var lastError: IOException? = null
        for (address in addresses) {
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.keepAlive = true
                s.connect(InetSocketAddress(address, port), 10_000)
                s.soTimeout = 20_000
                return s
            } catch (e: IOException) {
                try { s.close() } catch (_: Exception) {}
                lastError = e
            }
        }
        throw lastError ?: IOException("Unable to connect to $host:$port")
    }

    fun connect(host: String, port: Int, password: String) {
        val cleanHost = host.trim()
        require(cleanHost.isNotBlank()) { "Enter a host name or IP address" }
        val s = openSocket(cleanHost, port)
        socket = s
        val inStream = DataInputStream(BufferedInputStream(s.getInputStream()))
        val outStream = DataOutputStream(BufferedOutputStream(s.getOutputStream()))
        input = inStream
        output = outStream

        val banner = ByteArray(12)
        inStream.readFully(banner)
        val version = String(banner, Charsets.US_ASCII)
        if (!version.startsWith("RFB ") || banner[7] != '.'.code.toByte() || banner[11] != '\n'.code.toByte()) {
            throw IOException("Invalid RFB server banner")
        }
        val serverMajor = version.substring(4, 7).toIntOrNull()
            ?: throw IOException("Unsupported RFB version: ${version.trim()}")
        val serverMinor = version.substring(8, 11).toIntOrNull()
            ?: throw IOException("Unsupported RFB version: ${version.trim()}")
        val protocolMinor = when {
            serverMajor > 3 || serverMinor >= 8 -> 8
            serverMinor == 7 -> 7
            else -> 3
        }
        outStream.write(String.format(Locale.US, "RFB 003.%03d\n", protocolMinor).toByteArray(Charsets.US_ASCII))
        outStream.flush()

        val security = if (protocolMinor == 3) {
            val type = inStream.readInt()
            if (type == 0) throw IOException(readReason())
            if (type != 1 && type != 2) {
                throw IOException("Server requires unsupported RFB 3.3 security type: $type")
            }
            type
        } else {
            val count = inStream.readUnsignedByte()
            if (count == 0) throw IOException(readReason())
            val types = ByteArray(count)
            inStream.readFully(types)
            val chosen = when {
                types.any { (it.toInt() and 0xff) == 1 } -> 1
                types.any { (it.toInt() and 0xff) == 2 } -> 2
                else -> {
                    val offered = types.joinToString { (it.toInt() and 0xff).toString() }
                    throw IOException("Server offers no supported security type (offered: $offered)")
                }
            }
            outStream.writeByte(chosen)
            outStream.flush()
            chosen
        }

        if (security == 2) {
            val challenge = ByteArray(16)
            inStream.readFully(challenge)
            val key = ByteArray(8)
            val raw = password.toByteArray(Charsets.ISO_8859_1)
            for (i in 0 until minOf(8, raw.size)) key[i] = reverseBits(raw[i])
            val cipher = Cipher.getInstance("DES/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "DES"))
            outStream.write(cipher.doFinal(challenge))
            outStream.flush()
        }

        if (protocolMinor >= 8 || security == 2) {
            val result = inStream.readInt()
            if (result != 0) {
                val message = if (protocolMinor >= 8 && (result == 1 || result == 2)) {
                    try { readReason() } catch (_: Exception) { "VNC authentication failed" }
                } else {
                    "VNC authentication failed"
                }
                throw IOException(message)
            }
        }

        outStream.writeByte(1) // shared session
        outStream.flush()

        width = inStream.readUnsignedShort()
        height = inStream.readUnsignedShort()
        if (width <= 0 || height <= 0 || width > 8192 || height > 8192 || width.toLong() * height > 16_000_000L) {
            throw IOException("Framebuffer dimensions exceed the safe 16-megapixel limit")
        }
        val serverPixelFormat = ByteArray(16)
        inStream.readFully(serverPixelFormat)
        val nameLen = inStream.readInt()
        if (nameLen !in 0..1_000_000) throw IOException("Invalid desktop-name length")
        val name = ByteArray(nameLen)
        inStream.readFully(name)
        desktopName = String(name, Charsets.UTF_8)

        primaryScreenId = 0
        primaryScreenFlags = 0
        needsFullUpdate = true
        framebuffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        synchronized(writeLock) {
            sendPixelFormatLocked()
            sendEncodingsLocked()
            requestUpdateLocked(false)
        }
        running = true
        s.soTimeout = 0
    }

    private fun readReason(): String {
        val n = input!!.readInt()
        if (n !in 0..4096) throw IOException("Invalid server error-message length")
        val b = ByteArray(n)
        input!!.readFully(b)
        return String(b, Charsets.UTF_8).ifBlank { "Server rejected connection" }
    }

    private fun reverseBits(value: Byte): Byte {
        var x = value.toInt() and 255
        var y = 0
        repeat(8) {
            y = (y shl 1) or (x and 1)
            x = x shr 1
        }
        return y.toByte()
    }

    private fun skipFully(stream: DataInputStream, count: Int) {
        var remaining = count
        while (remaining > 0) {
            val skipped = stream.skipBytes(remaining)
            if (skipped <= 0) {
                if (stream.read() < 0) throw EOFException("Unexpected end of RFB stream")
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }

    private fun enqueueWrite(action: () -> Unit) {
        if (!running || writer.isShutdown) return
        try {
            writer.execute {
                if (!running) return@execute
                try {
                    synchronized(writeLock) {
                        if (running && output != null) action()
                    }
                } catch (_: Throwable) {
                    running = false
                    try { socket?.close() } catch (_: Exception) {}
                }
            }
        } catch (_: RejectedExecutionException) {
            // Closing.
        }
    }

    private fun sendPixelFormatLocked() {
        val o = output ?: return
        o.writeByte(0)
        o.write(byteArrayOf(0, 0, 0))
        o.writeByte(32); o.writeByte(24); o.writeByte(0); o.writeByte(1)
        o.writeShort(255); o.writeShort(255); o.writeShort(255)
        o.writeByte(16); o.writeByte(8); o.writeByte(0)
        o.write(byteArrayOf(0, 0, 0))
        o.flush()
    }

    private fun sendEncodingsLocked() {
        val o = output ?: return
        o.writeByte(2); o.writeByte(0); o.writeShort(4)
        o.writeInt(1)       // CopyRect
        o.writeInt(0)       // Raw
        o.writeInt(-223)    // DesktopSize pseudo-encoding
        o.writeInt(-308)    // ExtendedDesktopSize pseudo-encoding
        o.flush()
    }

    fun startUpdates(onFrame: () -> Unit, onDisconnected: (String) -> Unit = {}) {
        if (updateJob != null) return
        updateJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                while (isActive && running) {
                    when (readServerMessage()) {
                        2 -> {
                            withContext(Dispatchers.Main) { onFrame() }
                            if (running) {
                                synchronized(writeLock) {
                                    if (running) requestUpdateLocked(!needsFullUpdate)
                                }
                            }
                        }
                        1 -> {
                            delay(16)
                            if (running) {
                                synchronized(writeLock) {
                                    if (running) requestUpdateLocked(!needsFullUpdate)
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                val wasRunning = running
                running = false
                if (wasRunning && isActive) {
                    withContext(Dispatchers.Main) {
                        onDisconnected(failure.message ?: "VNC connection closed")
                    }
                }
            }
        }
    }

    /** Returns 0 for non-update messages, 1 for empty update, 2 for update with content/resize. */
    private fun readServerMessage(): Int {
        val i = input ?: throw IOException("Not connected")
        return when (i.readUnsignedByte()) {
            0 -> readFramebufferUpdate(i)
            1 -> {
                i.readUnsignedByte()
                i.readUnsignedShort()
                val count = i.readUnsignedShort()
                skipFully(i, count * 6)
                0
            }
            2 -> 0
            3 -> {
                skipFully(i, 3)
                val n = i.readInt()
                if (n !in 0..1_000_000) throw IOException("Invalid clipboard payload length")
                val b = ByteArray(n)
                i.readFully(b)
                onClipboardText?.invoke(String(b, Charsets.UTF_8))
                0
            }
            else -> throw IOException("Unknown server message")
        }
    }

    private fun readFramebufferUpdate(i: DataInputStream): Int {
        i.readUnsignedByte()
        val rectangles = i.readUnsignedShort()
        var hadContent = false
        repeat(rectangles) {
            val x = i.readUnsignedShort()
            val y = i.readUnsignedShort()
            val w = i.readUnsignedShort()
            val h = i.readUnsignedShort()
            val encoding = i.readInt()
            when (encoding) {
                0 -> {
                    readRaw(i, x, y, w, h)
                    hadContent = true
                }
                1 -> {
                    val sx = i.readUnsignedShort()
                    val sy = i.readUnsignedShort()
                    val bmp = framebuffer ?: return@repeat
                    if (w == 0 || h == 0 || w.toLong() * h > 16_000_000L) {
                        throw IOException("Invalid CopyRect bounds")
                    }
                    synchronized(bmp) {
                        if (!bmp.isRecycled &&
                            sx + w <= bmp.width && sy + h <= bmp.height &&
                            x + w <= bmp.width && y + h <= bmp.height
                        ) {
                            val count = w * h
                            if (rawPixels.size < count) rawPixels = IntArray(count)
                            bmp.getPixels(rawPixels, 0, w, sx, sy, w, h)
                            bmp.setPixels(rawPixels, 0, w, x, y, w, h)
                        }
                    }
                    hadContent = true
                }
                -223 -> {
                    desktopResizeSupported = true
                    resizeFramebuffer(w, h)
                    flushPendingDesktopSize()
                    hadContent = true
                }
                -308 -> {
                    val screens = i.readUnsignedByte()
                    skipFully(i, 3)
                    repeat(screens) { index ->
                        val id = i.readInt()
                        i.readUnsignedShort(); i.readUnsignedShort()
                        i.readUnsignedShort(); i.readUnsignedShort()
                        val flags = i.readInt()
                        if (index == 0) {
                            primaryScreenId = id
                            primaryScreenFlags = flags
                        }
                    }
                    desktopResizeSupported = true
                    if (y == 0 && w > 0 && h > 0) {
                        resizeFramebuffer(w, h)
                    }
                    flushPendingDesktopSize()
                    hadContent = true
                }
                else -> throw IOException("Unsupported server encoding: $encoding. Configure the server for Raw/CopyRect.")
            }
        }
        return if (hadContent) 2 else 1
    }

    private fun readRaw(i: DataInputStream, x: Int, y: Int, w: Int, h: Int) {
        if (w == 0 || h == 0) return
        val countLong = w.toLong() * h
        if (countLong > 16_000_000L) throw IOException("Invalid rectangle")
        val count = countLong.toInt()
        val byteCount = count * 4
        if (rawBytes.size < byteCount) rawBytes = ByteArray(byteCount)
        if (rawPixels.size < count) rawPixels = IntArray(count)
        i.readFully(rawBytes, 0, byteCount)
        var p = 0
        for (n in 0 until count) {
            val b = rawBytes[p++].toInt() and 255
            val g = rawBytes[p++].toInt() and 255
            val r = rawBytes[p++].toInt() and 255
            p++
            rawPixels[n] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        val bmp = framebuffer ?: return
        synchronized(bmp) {
            if (!bmp.isRecycled && x + w <= bmp.width && y + h <= bmp.height) {
                bmp.setPixels(rawPixels, 0, w, x, y, w, h)
            }
        }
        if (x == 0 && y == 0 && w == width && h == height) {
            needsFullUpdate = false
        }
    }

    private fun resizeFramebuffer(w: Int, h: Int) {
        if (w <= 0 || h <= 0 || w > 8192 || h > 8192 || w.toLong() * h > 16_000_000L) {
            throw IOException("Server requested an unsafe framebuffer size")
        }
        if (w == width && h == height && framebuffer != null) return
        val old = framebuffer
        val next = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (old != null) synchronized(old) {
            if (!old.isRecycled) {
                Canvas(next).drawBitmap(old, 0f, 0f, null)
                old.recycle()
            }
        }
        framebuffer = next
        width = w
        height = h
        needsFullUpdate = true
    }

    private fun flushPendingDesktopSize() {
        val pending = pendingDesktopSize ?: return
        pendingDesktopSize = null
        if (pending.first != width || pending.second != height) {
            enqueueSetDesktopSize(pending.first, pending.second)
        }
    }

    private fun enqueueSetDesktopSize(w: Int, h: Int) {
        enqueueWrite {
            val o = output ?: return@enqueueWrite
            o.writeByte(251); o.writeByte(0)
            o.writeShort(w); o.writeShort(h)
            o.writeByte(1); o.writeByte(0)
            o.writeInt(primaryScreenId)
            o.writeShort(0); o.writeShort(0)
            o.writeShort(w); o.writeShort(h)
            o.writeInt(primaryScreenFlags)
            o.flush()
        }
    }

    fun bitmap(): Bitmap? = framebuffer

    fun setDesktopSize(targetWidth: Int, targetHeight: Int) {
        val w = targetWidth.coerceIn(320, 8192) and -2
        val h = targetHeight.coerceIn(240, 8192) and -2
        if (!desktopResizeSupported) {
            pendingDesktopSize = w to h
            return
        }
        pendingDesktopSize = null
        if (w == width && h == height) return
        enqueueSetDesktopSize(w, h)
    }

    private fun requestUpdateLocked(incremental: Boolean) {
        val o = output ?: return
        if (width <= 0 || height <= 0) return
        if (!incremental) needsFullUpdate = false
        o.writeByte(3); o.writeByte(if (incremental) 1 else 0)
        o.writeShort(0); o.writeShort(0)
        o.writeShort(width); o.writeShort(height)
        o.flush()
    }

    fun requestUpdate(incremental: Boolean = true) {
        enqueueWrite {
            requestUpdateLocked(incremental)
        }
    }

    fun sendPointer(x: Int, y: Int, buttons: Int) {
        enqueueWrite {
            val o = output ?: return@enqueueWrite
            o.writeByte(5); o.writeByte(buttons)
            o.writeShort(x.coerceIn(0, max(0, width - 1)))
            o.writeShort(y.coerceIn(0, max(0, height - 1)))
            o.flush()
        }
    }

    private fun writeKeyLocked(keysym: Int, down: Boolean) {
        val o = output ?: return
        o.writeByte(4); o.writeByte(if (down) 1 else 0)
        o.writeShort(0); o.writeInt(keysym)
    }

    fun sendKey(keysym: Int, down: Boolean = true) {
        enqueueWrite {
            writeKeyLocked(keysym, down)
            output?.flush()
        }
    }

    fun sendTap(x: Int, y: Int) {
        enqueueWrite {
            val o = output ?: return@enqueueWrite
            val cx = x.coerceIn(0, max(0, width - 1))
            val cy = y.coerceIn(0, max(0, height - 1))
            o.writeByte(5); o.writeByte(1); o.writeShort(cx); o.writeShort(cy)
            o.writeByte(5); o.writeByte(0); o.writeShort(cx); o.writeShort(cy)
            o.flush()
        }
    }

    fun sendDoubleClick(x: Int, y: Int) {
        enqueueWrite {
            val o = output ?: return@enqueueWrite
            val cx = x.coerceIn(0, max(0, width - 1))
            val cy = y.coerceIn(0, max(0, height - 1))
            o.writeByte(5); o.writeByte(1); o.writeShort(cx); o.writeShort(cy)
            o.writeByte(5); o.writeByte(0); o.writeShort(cx); o.writeShort(cy)
            o.flush()
            try { Thread.sleep(45) } catch (_: InterruptedException) {}
            if (!running) return@enqueueWrite
            o.writeByte(5); o.writeByte(1); o.writeShort(cx); o.writeShort(cy)
            o.writeByte(5); o.writeByte(0); o.writeShort(cx); o.writeShort(cy)
            o.flush()
        }
    }

    fun sendRightClick(x: Int, y: Int) {
        enqueueWrite {
            val o = output ?: return@enqueueWrite
            val cx = x.coerceIn(0, max(0, width - 1))
            val cy = y.coerceIn(0, max(0, height - 1))
            o.writeByte(5); o.writeByte(4); o.writeShort(cx); o.writeShort(cy)
            o.writeByte(5); o.writeByte(0); o.writeShort(cx); o.writeShort(cy)
            o.flush()
        }
    }

    fun sendScroll(x: Int, y: Int, up: Boolean, steps: Int = 3) {
        val mask = if (up) 8 else 16
        enqueueWrite {
            val o = output ?: return@enqueueWrite
            val cx = x.coerceIn(0, max(0, width - 1))
            val cy = y.coerceIn(0, max(0, height - 1))
            repeat(steps.coerceIn(1, 12)) {
                o.writeByte(5); o.writeByte(mask); o.writeShort(cx); o.writeShort(cy)
                o.writeByte(5); o.writeByte(0); o.writeShort(cx); o.writeShort(cy)
            }
            o.flush()
        }
    }

    fun sendText(text: String) {
        val codePoints = mutableListOf<Int>()
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            codePoints.add(cp)
            index += Character.charCount(cp)
        }
        enqueueWrite {
            codePoints.forEach { codePoint ->
                val keySym = when (codePoint) {
                    10, 13 -> 0xff0d
                    9 -> 0xff09
                    8 -> 0xff08
                    in 0x20..0xff -> codePoint
                    else -> 0x01000000 or codePoint
                }
                writeKeyLocked(keySym, true)
                writeKeyLocked(keySym, false)
            }
            output?.flush()
        }
    }

    fun sendCtrlAltDel() {
        enqueueWrite {
            writeKeyLocked(0xffe3, true)
            writeKeyLocked(0xffe9, true)
            writeKeyLocked(0xffff, true)
            writeKeyLocked(0xffff, false)
            writeKeyLocked(0xffe9, false)
            writeKeyLocked(0xffe3, false)
            output?.flush()
        }
    }

    fun sendClipboard(text: String) {
        val data = text.toByteArray(Charsets.UTF_8)
        enqueueWrite {
            val o = output ?: return@enqueueWrite
            o.writeByte(6); o.writeByte(0); o.writeByte(0); o.writeByte(0)
            o.writeInt(data.size); o.write(data); o.flush()
        }
    }

    fun close() {
        running = false
        updateJob?.cancel()
        updateJob = null
        writer.shutdownNow()
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        input = null
        output = null
        try {
            framebuffer?.let { bmp ->
                synchronized(bmp) {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
        } catch (_: Exception) {}
        framebuffer = null
        desktopResizeSupported = false
        pendingDesktopSize = null
        needsFullUpdate = false
        primaryScreenId = 0
        primaryScreenFlags = 0
    }
}