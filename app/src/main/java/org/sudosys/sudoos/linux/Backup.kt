package org.sudosys.sudoos.linux

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import android.system.Os
import kotlinx.coroutines.ensureActive
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.Deflater
import kotlin.coroutines.coroutineContext

/**
 * Backs Ubuntu up to a .tar.gz file the user picks (Downloads, a USB drive, Google Drive…) and
 * restores it, on this phone or a new one.
 *
 * Archive layout: `sudoos-backup.json` (what the backup holds) first, then the files under
 * `rootfs/`. Linux must be stopped while this runs so the files don't change underneath.
 */
class Backup(private val context: Context, private val env: LinuxEnv) {

    enum class Kind(val id: String) {
        /** All of Ubuntu: programs, settings, users and their files. */
        Everything("full"),
        /** Only /home and /root: the users' own files and settings. */
        HomeOnly("home"),
    }

    data class Info(val kind: Kind, val arch: String, val user: String?, val bytes: Long, val created: Long, val appVersion: String)

    /** [fraction] is null while the size is still unknown. */
    data class Progress(val label: String, val fraction: Float?)

    class Result(val files: Int, val bytes: Long, val skipped: List<String>)

    // ------------------------------------------------------------------------------- backup

    suspend fun backup(kind: Kind, target: Uri, onProgress: (Progress) -> Unit): Result {
        val root = env.rootfs
        if (!env.isInstalled) throw IOException("Ubuntu is not installed.")
        onProgress(Progress("Counting files…", null))
        val paths = collect(root, kind)
        val total = paths.sumOf { if (it.isFile) it.size else 0L }.coerceAtLeast(1)

        val info = JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("kind", kind.id)
            .put("arch", Ubuntu.deviceAbi)
            .put("ubuntu", Ubuntu.VERSION)
            .put("user", env.userName ?: JSONObject.NULL)
            .put("bytes", total)
            .put("created", System.currentTimeMillis())
            .put("appVersion", org.sudosys.sudoos.BuildConfig.VERSION_NAME)
            .toString(2).toByteArray()

        val skipped = mutableListOf<String>()
        var done = 0L
        var files = 0
        val out = context.contentResolver.openOutputStream(target, "wt")
            ?: throw IOException("Could not open the backup file.")
        // Fastest gzip level: backups are mostly already-compressed programs, and phones are slow.
        val gzipParams = GzipParameters().apply { compressionLevel = Deflater.BEST_SPEED }
        TarArchiveOutputStream(GzipCompressorOutputStream(BufferedOutputStream(out, 256 * 1024), gzipParams)).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            tar.putArchiveEntry(TarArchiveEntry(INFO_NAME).apply { size = info.size.toLong(); mode = 0x1A4 })
            tar.write(info)
            tar.closeArchiveEntry()

            var lastReport = 0L
            for (p in paths) {
                coroutineContext.ensureActive()
                val name = "$PREFIX/${p.rel}"
                try {
                    when {
                        p.isLink -> {
                            val e = TarArchiveEntry(name, TarConstants.LF_SYMLINK)
                            e.linkName = portableLink(Files.readSymbolicLink(p.file.toPath()).toString())
                            e.mode = 0x1FF
                            tar.putArchiveEntry(e)
                            tar.closeArchiveEntry()
                        }
                        p.isDir -> {
                            tar.putArchiveEntry(TarArchiveEntry("$name/").apply { mode = p.mode })
                            tar.closeArchiveEntry()
                        }
                        else -> {
                            val e = TarArchiveEntry(name).apply { size = p.size; mode = p.mode }
                            p.file.inputStream().use { input ->
                                tar.putArchiveEntry(e)
                                copyExactly(input, tar, p.size)
                                tar.closeArchiveEntry()
                            }
                            files++
                            done += p.size
                        }
                    }
                } catch (e: IOException) {
                    // An unreadable file can't stop the whole backup, but the user is told about it.
                    if (e.message?.contains("ENOSPC") == true || e.message?.contains("No space") == true) throw e
                    skipped += "/${p.rel}"
                }
                if (done - lastReport > 1_048_576) {
                    lastReport = done
                    onProgress(Progress("Backing up ${mb(done)} of ${mb(total)}…", done.toFloat() / total))
                }
            }
            onProgress(Progress("Finishing…", 1f))
            tar.finish()
        }
        return Result(files, done, skipped)
    }

    private class Entry(val file: File, val rel: String, val isDir: Boolean, val isLink: Boolean, val size: Long, val mode: Int) {
        val isFile get() = !isDir && !isLink
    }

    /** Everything to back up, parents before children, never following symlinks. */
    private fun collect(root: File, kind: Kind): List<Entry> {
        val list = mutableListOf<Entry>()
        val starts = when (kind) {
            Kind.Everything -> listOf(root)
            Kind.HomeOnly -> listOf(File(root, "home"), File(root, "root")).filter { it.exists() }
        }
        val rootPath = root.toPath()
        for (start in starts) {
            Files.walkFileTree(start.toPath(), object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    val rel = rootPath.relativize(dir).toString()
                    if (rel.isEmpty()) return FileVisitResult.CONTINUE
                    if (kind == Kind.Everything && isExcluded(rel, true)) return FileVisitResult.SKIP_SUBTREE
                    list += Entry(dir.toFile(), rel, isDir = true, isLink = false, size = 0, mode = mode(dir))
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    val rel = rootPath.relativize(file).toString()
                    if (kind == Kind.Everything && isExcluded(rel, false)) return FileVisitResult.CONTINUE
                    when {
                        attrs.isSymbolicLink -> list += Entry(file.toFile(), rel, isDir = false, isLink = true, size = 0, mode = 0x1FF)
                        attrs.isRegularFile -> list += Entry(file.toFile(), rel, isDir = false, isLink = false, size = attrs.size(), mode = mode(file))
                        else -> Unit // sockets and pipes are recreated by the programs that use them
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException) = FileVisitResult.CONTINUE
            })
        }
        return list
    }

    /** Things that are rebuilt on every start, or are only caches. */
    private fun isExcluded(rel: String, isDir: Boolean): Boolean {
        val parent = rel.substringBeforeLast('/', "")
        if (parent in SKIP_CONTENT_DIRS) return true // the folder itself is kept, empty
        if (isDir) return rel in SKIP_DIRS
        return (parent == "var/cache/apt" && rel.endsWith(".bin")) ||
            (parent == "var/cache/apt/archives" && rel.endsWith(".deb"))
    }

    private fun mode(p: Path): Int = runCatching { Os.lstat(p.toString()).st_mode and 0xFFF }.getOrDefault(0x1ED)

    // ------------------------------------------------------------------------------ restore

    /** Reads only the description at the start of a backup file. */
    fun readInfo(source: Uri): Info {
        val input = context.contentResolver.openInputStream(source) ?: throw IOException("Could not open the file.")
        TarArchiveInputStream(GzipCompressorInputStream(BufferedInputStream(input))).use { tar ->
            val first = runCatching { tar.nextEntry }.getOrNull()
            if (first == null || first.name != INFO_NAME || first.size > 64 * 1024) throw IOException(NOT_A_BACKUP)
            val json = runCatching { JSONObject(tar.readBytes().decodeToString()) }.getOrNull()
            if (json == null || json.optString("format") != FORMAT) throw IOException(NOT_A_BACKUP)
            if (json.optInt("version") > 1) throw IOException("This backup was made by a newer SudoOS. Update the app first.")
            return Info(
                kind = Kind.entries.firstOrNull { it.id == json.optString("kind") } ?: throw IOException(NOT_A_BACKUP),
                arch = json.optString("arch"),
                user = if (json.isNull("user")) null else json.optString("user"),
                bytes = json.optLong("bytes"),
                created = json.optLong("created"),
                appVersion = json.optString("appVersion"),
            )
        }
    }

    /** Problem that stops [info] from being restored on this phone, or null. */
    fun restoreProblem(info: Info): String? {
        if (info.arch != Ubuntu.deviceAbi) {
            return "This backup is for a different kind of processor (${info.arch}); this phone needs ${Ubuntu.deviceAbi}."
        }
        if (info.kind == Kind.HomeOnly && !env.isInstalled) {
            return "This backup has only the home folders. Install Ubuntu first, then restore it from Settings."
        }
        // Room for the unpacked files, plus the old Ubuntu while it's being swapped out
        val need = info.bytes + info.bytes / 10 + 300L * 1024 * 1024
        val free = StatFs(context.filesDir.path).availableBytes
        if (free < need) return "Not enough free storage: needs about ${gb(need)}, ${gb(free)} free."
        return null
    }

    suspend fun restore(source: Uri, info: Info, onProgress: (Progress) -> Unit) {
        val total = fileSize(source)
        val root = env.rootfs
        val staging = File(root.parentFile, "ubuntu-restore")
        val dest = when (info.kind) {
            Kind.Everything -> staging.also { RootfsInstaller.deleteTree(it); it.mkdirs() }
            Kind.HomeOnly -> root
        }
        val input = context.contentResolver.openInputStream(source) ?: throw IOException("Could not open the file.")
        val counting = CountingInputStream(BufferedInputStream(input, 256 * 1024))
        val dirModes = mutableListOf<Pair<File, Int>>()
        try {
            TarArchiveInputStream(GzipCompressorInputStream(counting)).use { tar ->
                var lastReport = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val entry = tar.nextEntry ?: break
                    val name = entry.name.trimEnd('/')
                    if (!name.startsWith("$PREFIX/")) continue
                    val rel = name.removePrefix("$PREFIX/")
                    // Refuse anything that would land outside Ubuntu, or outside the home folders
                    if (rel.isEmpty() || rel.startsWith("/") || rel.split('/').any { it == ".." || it == "." }) continue
                    if (info.kind == Kind.HomeOnly && !(rel == "home" || rel == "root" || rel.startsWith("home/") || rel.startsWith("root/"))) continue
                    val out = File(dest, rel)
                    val mode = entry.mode and 0x1FF
                    when {
                        entry.isDirectory -> {
                            if (RootfsInstaller.isSymlink(out)) out.delete()
                            out.mkdirs()
                            dirModes += out to mode
                        }
                        entry.isSymbolicLink -> {
                            out.parentFile?.mkdirs()
                            if (out.exists() || RootfsInstaller.isSymlink(out)) {
                                if (out.isDirectory && !RootfsInstaller.isSymlink(out)) RootfsInstaller.deleteTree(out) else out.delete()
                            }
                            Os.symlink(hostLink(entry.linkName, root), out.path)
                        }
                        entry.isFile -> {
                            out.parentFile?.mkdirs()
                            if (RootfsInstaller.isSymlink(out)) out.delete()
                            out.outputStream().use { tar.copyTo(it, 128 * 1024) }
                            Os.chmod(out.path, mode or 0x180)
                        }
                        else -> Unit
                    }
                    if (counting.count - lastReport > 1_048_576) {
                        lastReport = counting.count
                        onProgress(
                            Progress(
                                "Restoring ${mb(counting.count)}${if (total > 0) " of ${mb(total)}" else ""}…",
                                if (total > 0) counting.count.toFloat() / total else null,
                            ),
                        )
                    }
                }
            }
            for ((dir, mode) in dirModes.asReversed()) runCatching { Os.chmod(dir.path, mode or 0x1C0) }
        } catch (e: Exception) {
            if (info.kind == Kind.Everything) RootfsInstaller.deleteTree(staging)
            throw e
        }

        if (info.kind == Kind.Everything) {
            onProgress(Progress("Switching to the restored Ubuntu…", null))
            if (!File(staging, "bin").let { it.exists() || RootfsInstaller.isSymlink(it) }) {
                RootfsInstaller.deleteTree(staging)
                throw IOException("The backup file is incomplete.")
            }
            val old = File(root.parentFile, "ubuntu-old")
            RootfsInstaller.deleteTree(old)
            if (root.exists() && !root.renameTo(old)) throw IOException("Could not replace the current Ubuntu.")
            if (!staging.renameTo(root)) {
                old.renameTo(root) // put the previous one back
                throw IOException("Could not move the restored Ubuntu into place.")
            }
            env.markInstalled()
            onProgress(Progress("Removing the previous Ubuntu…", null))
            RootfsInstaller.deleteTree(old)
        }
        onProgress(Progress("Configuring…", null))
        // Also re-run on every app start, so a failure here doesn't undo a finished restore
        runCatching { RootfsInstaller.configure(context, env) }
    }

    // ------------------------------------------------------------------------------ helpers

    /**
     * proot's hard-link emulation makes symlinks with this phone's full path to Ubuntu. Store them
     * relative to Ubuntu so they still work after a restore elsewhere.
     */
    private fun portableLink(target: String): String {
        for (prefix in hostPrefixes()) {
            if (target == prefix || target.startsWith("$prefix/")) return ROOTFS_MARK + target.removePrefix(prefix)
        }
        return target
    }

    /**
     * proot resolves its rootfs to the real path (/data/data/…, not the /data/user/0/… alias that
     * filesDir returns) and only recognises links that use exactly that path.
     */
    private fun hostLink(stored: String, root: File): String =
        if (stored.startsWith(ROOTFS_MARK)) {
            runCatching { root.canonicalPath }.getOrDefault(root.path) + stored.removePrefix(ROOTFS_MARK)
        } else stored

    private fun hostPrefixes(): List<String> = listOfNotNull(
        env.rootfs.path,
        runCatching { env.rootfs.canonicalPath }.getOrNull(),
        "/data/data/${context.packageName}/files/ubuntu",
    ).distinct()

    private fun fileSize(uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L
    }.getOrDefault(-1L)

    /** Copies exactly [size] bytes (pads with zeros if the file shrank) so the archive stays valid. */
    private fun copyExactly(input: InputStream, out: TarArchiveOutputStream, size: Long) {
        val buf = ByteArray(128 * 1024)
        var left = size
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            out.write(buf, 0, n)
            left -= n
        }
        if (left > 0) {
            buf.fill(0)
            while (left > 0) {
                val n = minOf(buf.size.toLong(), left).toInt()
                out.write(buf, 0, n)
                left -= n
            }
        }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) count += it }
        override fun skip(n: Long): Long = super.skip(n).also { count += it }
    }

    companion object {
        private const val FORMAT = "sudoos-backup"
        private const val INFO_NAME = "sudoos-backup.json"
        private const val PREFIX = "rootfs"
        private const val ROOTFS_MARK = "@SUDOOS_ROOTFS@"
        private const val NOT_A_BACKUP = "This file is not a SudoOS backup."

        /** Not backed up at all: virtual or rebuilt by the app. */
        private val SKIP_DIRS = setOf("proc", "sys", "dev")
        /** Kept as empty folders: their contents are temporary. */
        private val SKIP_CONTENT_DIRS = setOf("tmp", "run", "var/tmp")

        /**
         * Finishes or undoes a full restore that was interrupted (app killed, phone off). Call before
         * looking at whether Ubuntu is installed.
         */
        fun recover(env: LinuxEnv) {
            val root = env.rootfs
            val old = File(root.parentFile, "ubuntu-old")
            val staging = File(root.parentFile, "ubuntu-restore")
            if (!root.exists() && File(old, ".sudoos-installed").exists()) old.renameTo(root) // put it back
            if (old.exists()) RootfsInstaller.deleteTree(old)
            if (staging.exists()) RootfsInstaller.deleteTree(staging)
        }

        fun suggestedName(kind: Kind): String {
            val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            return if (kind == Kind.Everything) "sudoos-backup-$date.tar.gz" else "sudoos-home-$date.tar.gz"
        }

        /** "78 MB" or "2.4 GB". */
        fun sizeText(bytes: Long) = if (bytes >= 1L shl 30) gb(bytes) else "%.0f MB".format(bytes / 1_048_576.0)
        private fun mb(bytes: Long) = sizeText(bytes)
        private fun gb(bytes: Long) = "%.1f GB".format(bytes / 1_073_741_824.0)
    }
}
