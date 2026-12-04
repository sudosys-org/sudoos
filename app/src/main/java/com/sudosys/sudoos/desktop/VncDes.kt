package com.sudosys.sudoos.desktop

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * The DES variant VNC uses for passwords. VNC reverses the bit order of each key byte.
 * Single DES is done as Triple-DES with three identical keys, which every Android
 * version provides.
 */
object VncDes {
    /** Fixed key that obfuscates VNC password files (vncpasswd), already bit-reversed. */
    private val PASSWD_FILE_KEY = byteArrayOf(
        0xE8.toByte(), 0x4A, 0xD6.toByte(), 0x60, 0xC4.toByte(), 0x72, 0x1A, 0xE0.toByte(),
    )

    /** Key for VNC Authentication: first 8 password bytes, zero padded, bits reversed. */
    fun passwordKey(password: String): ByteArray {
        val raw = password.toByteArray(Charsets.ISO_8859_1).copyOf(8)
        return ByteArray(8) { reverseBits(raw[it]) }
    }

    fun encrypt(key: ByteArray, data: ByteArray): ByteArray {
        val triple = key + key + key
        val cipher = Cipher.getInstance("DESede/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(triple, "DESede"))
        return cipher.doFinal(data)
    }

    /** Contents of a TigerVNC password file (as written by `vncpasswd -f`). */
    fun passwordFile(password: String): ByteArray =
        encrypt(PASSWD_FILE_KEY, password.toByteArray(Charsets.ISO_8859_1).copyOf(8))

    private fun reverseBits(b: Byte): Byte {
        var v = b.toInt() and 0xFF
        var r = 0
        repeat(8) { r = (r shl 1) or (v and 1); v = v shr 1 }
        return r.toByte()
    }
}
