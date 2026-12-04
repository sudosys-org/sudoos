package com.sudosys.sudoos.desktop

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

/**
 * Minimal RFB (VNC) 3.3/3.7/3.8 client for the local Xvnc server.
 *
 * Supports security "None" and "VNC Authentication" (used when Wi-Fi display is on),
 * 32bpp true colour, Raw + CopyRect encodings, and the DesktopSize / ExtendedDesktopSize
 * pseudo-encodings so the desktop resolution can follow the screen ([setDesktopSize]).
 * The framebuffer is kept as ARGB ints in [pixels]; listener calls come from the network thread.
 */
class RfbClient(private val listener: Listener, private val password: String? = null) {

    interface Listener {
        fun onConnected(width: Int, height: Int, name: String)
        fun onResize(width: Int, height: Int)
        fun onFramebufferUpdated(x: Int, y: Int, w: Int, h: Int)
        fun onServerCutText(text: String)
        fun onDisconnected(error: Throwable?)
    }

    @Volatile var width = 0; private set
    @Volatile var height = 0; private set
    @Volatile var pixels = IntArray(0); private set
    val lock = Any()

    private var socket: Socket? = null
    private lateinit var input: DataInputStream
    private lateinit var output: DataOutputStream
    @Volatile private var running = false

    /** True once the server has confirmed it can resize on request (ExtendedDesktopSize). */
    @Volatile var canResize = false; private set
    private var screenId = 0
    private var screenFlags = 0

    /** Connects and runs the receive loop on a new thread. */
    fun start(host: String, port: Int) {
        running = true
        Thread({
            var error: Throwable? = null
            try {
                connect(host, port)
                receiveLoop()
            } catch (t: Throwable) {
                if (running) error = t
            } finally {
                running = false
                runCatching { socket?.close() }
                listener.onDisconnected(error)
            }
        }, "rfb-client").start()
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        sender.shutdown()
    }

    // ------------------------------------------------------------------ handshake

    private fun connect(host: String, port: Int) {
        val s = Socket()
        s.tcpNoDelay = true
        s.connect(InetSocketAddress(host, port), 3000)
        socket = s
        input = DataInputStream(BufferedInputStream(s.getInputStream(), 1 shl 16))
        output = DataOutputStream(BufferedOutputStream(s.getOutputStream()))

        val versionBytes = ByteArray(12).also { input.readFully(it) }
        val version = String(versionBytes, Charsets.US_ASCII)
        if (!version.startsWith("RFB ")) throw IOException("Not a VNC server: $version")
        val minor = version.substring(8, 11).toIntOrNull() ?: 3
        val useMinor = when {
            minor >= 8 -> 8
            minor == 7 -> 7
            else -> 3
        }
        output.write("RFB 003.00$useMinor\n".toByteArray(Charsets.US_ASCII))
        output.flush()

        if (useMinor == 3) {
            when (val type = input.readInt()) {
                0 -> throw IOException("Server refused connection: ${readString()}")
                1 -> Unit
                2 -> {
                    if (password == null) throw IOException("VNC server requires a password")
                    vncAuth()
                    if (input.readInt() != 0) throw IOException("Authentication failed")
                }
                else -> throw IOException("Unsupported security type $type")
            }
        } else {
            val n = input.readUnsignedByte()
            if (n == 0) throw IOException("Server refused connection: ${readString()}")
            val types = ByteArray(n).also { input.readFully(it) }.map { it.toInt() }
            val chosen = when {
                1 in types -> 1
                2 in types && password != null -> 2
                else -> throw IOException("Unsupported VNC security (types=$types)")
            }
            output.writeByte(chosen)
            output.flush()
            if (chosen == 2) vncAuth()
            if (useMinor == 8 || chosen == 2) {
                if (input.readInt() != 0) {
                    throw IOException("Authentication failed" + if (useMinor == 8) ": ${readString()}" else "")
                }
            }
        }

        // ClientInit: shared
        output.writeByte(1)
        output.flush()

        // ServerInit
        val w = input.readUnsignedShort()
        val h = input.readUnsignedShort()
        input.skipBytes(16) // server pixel format; we set our own
        val name = readString()
        resize(w, h)
        listener.onConnected(w, h, name)

        // SetPixelFormat: 32bpp, depth 24, little endian, true colour, RGB888 at shifts 16/8/0
        synchronized(output) {
            output.writeByte(0); output.write(ByteArray(3))
            output.writeByte(32); output.writeByte(24); output.writeByte(0); output.writeByte(1)
            output.writeShort(255); output.writeShort(255); output.writeShort(255)
            output.writeByte(16); output.writeByte(8); output.writeByte(0)
            output.write(ByteArray(3))
            // SetEncodings: CopyRect, Raw, ExtendedDesktopSize, DesktopSize
            val encodings = intArrayOf(1, 0, -308, -223)
            output.writeByte(2); output.writeByte(0); output.writeShort(encodings.size)
            encodings.forEach { output.writeInt(it) }
            output.flush()
        }
        requestUpdate(incremental = false)
    }

    /** VNC Authentication: DES-encrypt the server's 16-byte challenge with the password. */
    private fun vncAuth() {
        val challenge = ByteArray(16).also { input.readFully(it) }
        output.write(VncDes.encrypt(VncDes.passwordKey(password!!), challenge))
        output.flush()
    }

    private fun readString(): String {
        val len = input.readInt()
        if (len < 0 || len > 1 shl 20) throw IOException("Bad string length $len")
        val b = ByteArray(len).also { input.readFully(it) }
        return String(b, Charsets.ISO_8859_1)
    }

    private fun resize(w: Int, h: Int) {
        synchronized(lock) {
            width = w
            height = h
            pixels = IntArray(w * h)
        }
    }

    // ------------------------------------------------------------------ receive

    private var rowBytes = ByteArray(0)
    private var rowInts = IntArray(0)

    private fun receiveLoop() {
        while (running) {
            when (val type = input.readUnsignedByte()) {
                0 -> readFramebufferUpdate()
                1 -> { // SetColourMapEntries (unused with true colour)
                    input.skipBytes(3)
                    val n = input.readUnsignedShort()
                    input.skipBytes(n * 6)
                }
                2 -> Unit // Bell
                3 -> {
                    input.skipBytes(3)
                    listener.onServerCutText(readString())
                }
                else -> throw IOException("Unknown server message $type")
            }
        }
    }

    private fun readFramebufferUpdate() {
        input.skipBytes(1)
        val rects = input.readUnsignedShort()
        repeat(rects) {
            val x = input.readUnsignedShort()
            val y = input.readUnsignedShort()
            val w = input.readUnsignedShort()
            val h = input.readUnsignedShort()
            when (val enc = input.readInt()) {
                0 -> readRaw(x, y, w, h)
                1 -> {
                    val sx = input.readUnsignedShort()
                    val sy = input.readUnsignedShort()
                    copyRect(sx, sy, x, y, w, h)
                    listener.onFramebufferUpdated(x, y, w, h)
                }
                -223 -> {
                    resize(w, h)
                    listener.onResize(w, h)
                }
                -308 -> { // ExtendedDesktopSize: x = reason, y = status
                    val n = input.readUnsignedByte()
                    input.skipBytes(3)
                    repeat(n) { i ->
                        val id = input.readInt()
                        input.skipBytes(8) // x, y, w, h of this screen
                        val flags = input.readInt()
                        if (i == 0) { screenId = id; screenFlags = flags }
                    }
                    canResize = true
                    if (y == 0 && (w != width || h != height) && w > 0 && h > 0) {
                        resize(w, h)
                        listener.onResize(w, h)
                    }
                }
                else -> throw IOException("Unsupported encoding $enc")
            }
        }
        requestUpdate(incremental = true)
    }

    private fun readRaw(x: Int, y: Int, w: Int, h: Int) {
        val rowLen = w * 4
        if (rowBytes.size < rowLen) {
            rowBytes = ByteArray(rowLen)
            rowInts = IntArray(w)
        }
        val bb = ByteBuffer.wrap(rowBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (row in 0 until h) {
            input.readFully(rowBytes, 0, rowLen)
            bb.clear()
            bb.asIntBuffer().get(rowInts, 0, w)
            synchronized(lock) {
                val fb = pixels
                val off = (y + row) * width + x
                if (y + row < height && x + w <= width) {
                    for (i in 0 until w) fb[off + i] = rowInts[i] or -0x1000000
                }
            }
        }
        listener.onFramebufferUpdated(x, y, w, h)
    }

    private fun copyRect(sx: Int, sy: Int, dx: Int, dy: Int, w: Int, h: Int) {
        synchronized(lock) {
            val fb = pixels
            val tmp = IntArray(w * h)
            for (r in 0 until h) System.arraycopy(fb, (sy + r) * width + sx, tmp, r * w, w)
            for (r in 0 until h) System.arraycopy(tmp, r * w, fb, (dy + r) * width + dx, w)
        }
    }

    // ------------------------------------------------------------------ send

    fun requestUpdate(incremental: Boolean) = send {
        writeByte(3); writeByte(if (incremental) 1 else 0)
        writeShort(0); writeShort(0); writeShort(width); writeShort(height)
    }

    fun pointer(buttonMask: Int, x: Int, y: Int) = send {
        writeByte(5); writeByte(buttonMask)
        writeShort(x.coerceIn(0, (width - 1).coerceAtLeast(0)))
        writeShort(y.coerceIn(0, (height - 1).coerceAtLeast(0)))
    }

    fun key(keysym: Int, down: Boolean) = send {
        writeByte(4); writeByte(if (down) 1 else 0); writeShort(0); writeInt(keysym)
    }

    /** Asks the server to change the desktop resolution (needs [canResize]). */
    fun setDesktopSize(w: Int, h: Int) {
        if (!canResize || w <= 0 || h <= 0 || (w == width && h == height)) return
        send {
            writeByte(251); writeByte(0)
            writeShort(w); writeShort(h)
            writeByte(1); writeByte(0) // one screen
            writeInt(screenId); writeShort(0); writeShort(0); writeShort(w); writeShort(h); writeInt(screenFlags)
        }
    }

    fun clientCutText(text: String) = send {
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        writeByte(6); write(ByteArray(3)); writeInt(bytes.size); write(bytes)
    }

    /** Writes happen on a dedicated thread: Android forbids network I/O on the UI thread. */
    private val sender = Executors.newSingleThreadExecutor { r -> Thread(r, "rfb-send") }

    private fun send(block: DataOutputStream.() -> Unit) {
        if (!running) return
        sender.execute {
            if (!running || !::output.isInitialized) return@execute
            try {
                synchronized(output) {
                    output.block()
                    output.flush()
                }
            } catch (_: IOException) {
                // receive loop will notice the broken connection
            }
        }
    }
}
