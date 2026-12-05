package com.sudosys.sudoos.linux

import android.content.Context
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Downloads, verifies, extracts and configures the Ubuntu rootfs. */
class RootfsInstaller(private val context: Context) {
    private val env = LinuxEnv(context)

    sealed interface Progress {
        data class Downloading(val fraction: Float, val bytes: Long, val total: Long) : Progress
        data object Verifying : Progress
        data class Extracting(val fraction: Float) : Progress
        data object Configuring : Progress
    }

    suspend fun install(onProgress: (Progress) -> Unit) = withContext(Dispatchers.IO) {
        val tarball = Ubuntu.tarballFor(Ubuntu.deviceAbi)
        val archive = File(context.cacheDir, "ubuntu-base-${Ubuntu.VERSION}-${Ubuntu.deviceAbi}.tar.gz")

        if (!archive.exists() || sha256(archive) != tarball.sha256) {
            download(tarball.url, archive, onProgress)
            onProgress(Progress.Verifying)
            val actual = sha256(archive)
            if (actual != tarball.sha256) {
                archive.delete()
                throw IOException("Checksum mismatch for Ubuntu image (got $actual). Please retry.")
            }
        }

        val staging = File(context.filesDir, "ubuntu.partial")
        deleteTree(staging)
        deleteTree(env.rootfs)
        staging.mkdirs()
        extract(archive, staging, onProgress)

        onProgress(Progress.Configuring)
        if (!staging.renameTo(env.rootfs)) throw IOException("Could not move rootfs into place")
        configure(context, env)
        env.markInstalled()
        archive.delete()
    }

    private suspend fun download(url: String, dest: File, onProgress: (Progress) -> Unit) {
        val part = File(dest.path + ".part")
        var existing = if (part.exists()) part.length() else 0L
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK) existing = 0L // server ignored Range
            else if (code != HttpURLConnection.HTTP_PARTIAL) throw IOException("Download failed: HTTP $code")
            val total = existing + conn.contentLengthLong.coerceAtLeast(0)
            var done = existing
            conn.inputStream.use { input ->
                java.io.FileOutputStream(part, existing > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var lastReport = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - lastReport > 256 * 1024) {
                            lastReport = done
                            onProgress(Progress.Downloading(if (total > 0) done.toFloat() / total else 0f, done, total))
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (!part.renameTo(dest)) throw IOException("Could not save download")
    }

    private suspend fun extract(archive: File, dest: File, onProgress: (Progress) -> Unit) {
        val total = archive.length().toFloat()
        val counting = CountingInputStream(BufferedInputStream(archive.inputStream(), 128 * 1024))
        val hardLinks = mutableListOf<Pair<File, File>>() // link -> target
        val dirModes = mutableListOf<Pair<File, Int>>()

        TarArchiveInputStream(GzipCompressorInputStream(counting)).use { tar ->
            var lastReport = 0L
            while (true) {
                coroutineContext.ensureActive()
                val entry: TarArchiveEntry = tar.nextEntry ?: break
                val name = entry.name.removePrefix("./").trimEnd('/')
                if (name.isEmpty()) continue
                // Refuse entries that would escape the rootfs
                if (name.startsWith("/") || name.split('/').any { it == ".." }) continue
                val out = File(dest, name)
                val mode = entry.mode and 0x1FF // rwxrwxrwx, no setuid/sticky on Android storage

                when {
                    entry.isDirectory -> {
                        out.mkdirs()
                        dirModes += out to mode
                    }
                    entry.isSymbolicLink -> {
                        out.parentFile?.mkdirs()
                        if (out.exists() || isSymlink(out)) out.delete()
                        Os.symlink(entry.linkName, out.path)
                    }
                    entry.isLink -> {
                        hardLinks += out to File(dest, entry.linkName.removePrefix("./"))
                    }
                    entry.isFile -> {
                        out.parentFile?.mkdirs()
                        if (isSymlink(out)) out.delete()
                        out.outputStream().use { tar.copyTo(it, 64 * 1024) }
                        Os.chmod(out.path, mode or 0x180) // keep owner rw
                    }
                    else -> Unit // device nodes / fifos: provided by proot binds
                }

                if (counting.count - lastReport > 512 * 1024) {
                    lastReport = counting.count
                    onProgress(Progress.Extracting(counting.count / total))
                }
            }
        }
        // Apps can't create hard links on Android storage; copy instead.
        for ((link, target) in hardLinks) {
            link.parentFile?.mkdirs()
            if (target.exists()) {
                target.copyTo(link, overwrite = true)
                Os.chmod(link.path, Os.stat(target.path).st_mode and 0x1FF)
            }
        }
        for ((dir, mode) in dirModes.asReversed()) {
            runCatching { Os.chmod(dir.path, mode or 0x1C0) } // keep owner rwx
        }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) count += it }
    }

    companion object {
        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun isSymlink(f: File): Boolean = Files.isSymbolicLink(f.toPath())

        /** Recursive delete that never follows symlinks and fixes read-only dirs first. */
        fun deleteTree(root: File) {
            if (!root.exists() && !isSymlink(root)) return
            Files.walkFileTree(root.toPath(), object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    runCatching { Os.chmod(dir.toString(), 0x1C0) }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.deleteIfExists(file)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    runCatching { Files.deleteIfExists(file) }
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    Files.deleteIfExists(dir)
                    return FileVisitResult.CONTINUE
                }
            })
        }

        /**
         * Adapts a fresh Ubuntu Base to life under proot on Android. Safe to re-run
         * (also called on every app start so updated helper scripts reach the guest).
         */
        fun configure(context: Context, env: LinuxEnv) {
            val root = env.rootfs
            fun write(path: String, text: String, mode: Int = 0x1A4 /* 644 */) {
                val f = File(root, path)
                f.parentFile?.mkdirs()
                if (isSymlink(f)) f.delete()
                f.writeText(text)
                Os.chmod(f.path, mode)
            }

            write("etc/resolv.conf", "nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
            write("etc/hostname", "sudoos\n")
            write(
                "etc/hosts",
                "127.0.0.1 localhost sudoos\n::1 localhost ip6-localhost ip6-loopback\n",
            )
            // apt drops privileges to _apt, which proot's fake root cannot do.
            write(
                "etc/apt/apt.conf.d/99sudoos",
                "APT::Sandbox::User \"root\";\nAcquire::Retries \"3\";\n" +
                    "Dpkg::Options { \"--force-confdef\"; \"--force-confold\"; };\n",
            )
            // No init system: never try to start services during package installs.
            write("usr/sbin/policy-rc.d", "#!/bin/sh\nexit 101\n", 0x1ED)

            // Name the Android supplementary groups so tools don't complain about unknown gids.
            val group = File(root, "etc/group")
            if (group.exists()) {
                val existing = group.readLines().mapNotNull { it.split(":").getOrNull(2) }.toSet()
                val gids = File("/proc/self/status").readLines()
                    .firstOrNull { it.startsWith("Groups:") }
                    ?.removePrefix("Groups:")?.trim()?.split(Regex("\\s+"))
                    ?.filter { it.isNotEmpty() && it !in existing }
                    .orEmpty()
                if (gids.isNotEmpty()) {
                    group.appendText(gids.joinToString("") { "aid_$it:x:$it:root\n" })
                }
            }

            // Helper scripts from assets/guest
            val assets = context.assets
            fun asset(name: String) = assets.open("guest/$name").bufferedReader().use { it.readText() }
            write("usr/local/bin/sudoos-install-desktop", asset("sudoos-install-desktop"), 0x1ED)
            write("usr/local/bin/sudoos-desktop", asset("sudoos-desktop"), 0x1ED)
            write("usr/local/bin/sudoos-sound", asset("sudoos-sound"), 0x1ED)
            write("usr/local/bin/sudoos-install-webaccess", asset("sudoos-install-webaccess"), 0x1ED)
            write("usr/local/bin/sudoos-install-browser", asset("sudoos-install-browser"), 0x1ED)
            write("usr/local/bin/sudoos-browser", asset("sudoos-browser"), 0x1ED)
            // `firefox` from a shell or menu goes through the wrapper too (sandbox settings, first-run install)
            write("usr/local/bin/firefox", asset("sudoos-browser"), 0x1ED)
            write("usr/local/bin/sudo", asset("sudo"), 0x1ED)
            // Firefox defaults (fewer processes); read from here by Mozilla's Firefox package
            write("usr/lib/firefox/defaults/pref/sudoos.js", asset("firefox-prefs.js"))

            write("usr/local/bin/sudoos-create-user", asset("sudoos-create-user"), 0x1C0 /* 700 */)

            // XFCE's "Web Browser" (dock globe, links in apps) opens Firefox via sudoos-browser,
            // for every user: a system-wide helper plus the system default in /etc/xdg.
            write(
                "usr/share/xfce4/helpers/sudoos-browser.desktop",
                "[Desktop Entry]\nNoDisplay=true\nVersion=1.0\nEncoding=UTF-8\nType=X-XFCE-Helper\n" +
                    "X-XFCE-Category=WebBrowser\nName=Firefox\nIcon=firefox\n" +
                    "X-XFCE-Commands=/usr/local/bin/sudoos-browser\n" +
                    "X-XFCE-CommandsWithParameter=/usr/local/bin/sudoos-browser \"%s\"\n",
            )
            val sysHelpers = File(root, "etc/xdg/xfce4/helpers.rc")
            val sysLines = if (sysHelpers.exists()) sysHelpers.readLines().filterNot { it.startsWith("WebBrowser=") }
            else emptyList()
            write("etc/xdg/xfce4/helpers.rc", (sysLines + "WebBrowser=sudoos-browser").joinToString("\n", postfix = "\n"))
            write("etc/profile.d/sudoos.sh", asset("profile.sh"))

            File(root, "tmp").apply { mkdirs(); runCatching { Os.chmod(path, 0x3FF) } }
            env.writeFakeProc()
        }
    }
}
