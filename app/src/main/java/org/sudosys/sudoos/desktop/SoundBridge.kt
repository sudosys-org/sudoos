package org.sudosys.sudoos.desktop

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Plays Linux sound on the phone. Inside Ubuntu, PulseAudio mixes all apps into a virtual
 * output and serves it as raw PCM (s16le, 48 kHz, stereo) on localhost:[port]
 * (see sudoos-desktop). This reads that stream and plays it with [AudioTrack].
 */
class SoundBridge(private val port: Int) {
    @Volatile private var running = false
    @Volatile private var socket: Socket? = null
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread(::loop, "sudoos-sound").apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        while (running) {
            try {
                Socket().use { s ->
                    socket = s
                    s.connect(InetSocketAddress("127.0.0.1", port), 2000)
                    s.tcpNoDelay = true
                    play(s.getInputStream())
                }
            } catch (_: IOException) {
                // PulseAudio not up yet (desktop starting) or it stopped: try again shortly
            } catch (e: Exception) {
                Log.w(TAG, "sound stream failed", e)
            }
            socket = null
            if (running) try { Thread.sleep(1500) } catch (_: InterruptedException) { }
        }
    }

    private fun play(input: InputStream) {
        val minBuffer = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuffer * 2, BYTES_PER_SECOND / 10))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        val buf = ByteArray(4096)
        var fill = 0
        var silentBytes = 0L
        var paused = true
        try {
            while (running) {
                val n = input.read(buf, fill, buf.size - fill)
                if (n < 0) break
                fill += n
                val whole = fill - fill % FRAME_BYTES
                if (whole == 0) continue

                // Pause the speaker after a moment of silence (saves battery), resume on sound
                if (isSilent(buf, whole)) silentBytes += whole else silentBytes = 0
                val wantPaused = silentBytes > BYTES_PER_SECOND * 2
                if (wantPaused != paused) {
                    if (wantPaused) { track.pause(); track.flush() } else track.play()
                    paused = wantPaused
                }
                if (!paused) track.write(buf, 0, whole)

                // Keep it near real time: if we fell behind, drop what piled up (keeps video in sync)
                val backlog = input.available()
                if (backlog > MAX_LAG_BYTES) input.skip((backlog - backlog % FRAME_BYTES).toLong())

                System.arraycopy(buf, whole, buf, 0, fill - whole)
                fill -= whole
            }
        } finally {
            runCatching { track.pause(); track.flush(); track.release() }
        }
    }

    private fun isSilent(b: ByteArray, len: Int): Boolean {
        for (i in 0 until len) if (b[i].toInt() != 0) return false
        return true
    }

    companion object {
        private const val TAG = "SoundBridge"
        private const val RATE = 48_000
        private const val FRAME_BYTES = 4 // 16-bit stereo
        private const val BYTES_PER_SECOND = RATE * FRAME_BYTES
        private const val MAX_LAG_BYTES = BYTES_PER_SECOND / 4 // 250 ms
    }
}
