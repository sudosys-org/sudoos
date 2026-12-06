package org.sudosys.sudoos.linux

import android.content.Context
import android.os.Build
import android.os.Environment
import org.sudosys.sudoos.BuildConfig
import java.io.File

/** Ubuntu Base release shipped by SudoOS. Checksums from cdimage.ubuntu.com SHA256SUMS. */
object Ubuntu {
    const val VERSION = "24.04.5"
    const val NAME = "Ubuntu 24.04 LTS"
    private const val BASE = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release"

    data class Tarball(val url: String, val sha256: String)

    fun tarballFor(abi: String): Tarball = when (abi) {
        "arm64-v8a" -> Tarball(
            "$BASE/ubuntu-base-$VERSION-base-arm64.tar.gz",
            "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2",
        )
        "x86_64" -> Tarball(
            "$BASE/ubuntu-base-$VERSION-base-amd64.tar.gz",
            "e77b6f10c2590cef872b33ee9f635a0e3fd1f57fb074c0e52b5c7f56147a0c86",
        )
        else -> throw UnsupportedOperationException("Unsupported CPU architecture: $abi")
    }

    val deviceAbi: String
        get() = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "x86_64" }
            ?: Build.SUPPORTED_ABIS.first()
}

/**
 * Paths and the proot command line used to enter the Ubuntu userland.
 *
 * Everything executable on the host side lives in the APK's native library dir (the only
 * place an app targeting API 29+ may execve() from). Guest binaries are never exec()'d by
 * Android directly: proot's loader mmap()s them, which is permitted.
 */
class LinuxEnv(private val context: Context) {
    val nativeDir = File(context.applicationInfo.nativeLibraryDir)
    val rootfs = File(context.filesDir, "ubuntu")
    val tmpDir = File(context.filesDir, "proot-tmp")
    val fakeProcDir = File(context.filesDir, "fake-proc")
    val desktopLog = File(context.filesDir, "desktop.log")

    private val installedMarker get() = File(rootfs, ".sudoos-installed")
    val isInstalled get() = installedMarker.exists()
    val isDesktopInstalled get() = File(rootfs, "etc/sudoos-desktop-installed").exists()
    val isWebAccessInstalled get() = File(rootfs, "etc/sudoos-web-installed").exists()

    fun markInstalled() = installedMarker.writeText(Ubuntu.VERSION)

    /** The user account made with "Create your account"; null = sessions run as root. */
    val userName: String?
        get() = runCatching { File(rootfs, "etc/sudoos-user").readText().trim() }.getOrNull()
            ?.takeIf { USER_NAME.matches(it) }

    val prootBinary get() = File(nativeDir, "libproot.so")

    /** Environment for the host-side proot process itself. */
    // The Play build leaves out the 32-bit loader (it isn't 16 KB page-aligned,
    // which Play requires), so 32-bit guest programs only run in the full build.
    fun hostEnv(): Array<String> = listOfNotNull(
        "PATH=/system/bin:/system/xbin",
        "HOME=${context.filesDir}",
        "TMPDIR=${tmpDir.absolutePath}",
        "PROOT_TMP_DIR=${tmpDir.absolutePath}",
        "PROOT_LOADER=${File(nativeDir, "libproot-loader.so")}",
        File(nativeDir, "libproot-loader32.so").takeIf { it.exists() }?.let { "PROOT_LOADER_32=$it" },
        "LD_LIBRARY_PATH=${nativeDir.absolutePath}",
        "ANDROID_ROOT=/system",
        "ANDROID_DATA=/data",
        "TERM=xterm-256color",
    ).toTypedArray()

    /** Environment seen by programs inside Ubuntu. */
    private fun guestEnv(extra: Map<String, String>): List<String> {
        val env = linkedMapOf(
            "HOME" to "/root",
            "USER" to "root",
            "LOGNAME" to "root",
            "SHELL" to "/bin/bash",
            "LANG" to "C.UTF-8",
            "TERM" to "xterm-256color",
            "COLORTERM" to "truecolor",
            "TMPDIR" to "/tmp",
            "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        )
        env.putAll(extra)
        return env.map { (k, v) -> "$k=$v" }
    }

    /** Where Android shared storage appears inside Ubuntu (/sdcard), per distribution channel. */
    private fun sharedStorage(): File? {
        val dir = if (BuildConfig.FULL_ACCESS) {
            Environment.getExternalStorageDirectory()
        } else {
            context.getExternalFilesDir(null)
        }
        return dir?.takeIf { it.canRead() }
    }

    /**
     * Full argv (argv[0] included) that starts [command] inside Ubuntu as (fake) root.
     */
    fun prootCommand(command: List<String>, extraEnv: Map<String, String> = emptyMap()): List<String> {
        tmpDir.mkdirs()
        val args = mutableListOf(
            prootBinary.absolutePath,
            "--kill-on-exit",
            "--link2symlink",
            "--root-id",
            "--sysvipc",
            "--kernel-release=6.2.1-sudoos",
            "--rootfs=${rootfs.absolutePath}",
            "--bind=/dev",
            "--bind=/proc",
            "--bind=/sys",
            "--bind=/dev/urandom:/dev/random",
            "--bind=/proc/self/fd:/dev/fd",
            "--bind=/proc/self/fd/0:/dev/stdin",
            "--bind=/proc/self/fd/1:/dev/stdout",
            "--bind=/proc/self/fd/2:/dev/stderr",
            "--bind=${File(rootfs, "tmp").absolutePath}:/dev/shm",
        )
        // Android hides parts of /proc from apps; give Ubuntu plausible stand-ins.
        FakeProc.entries.forEach { (procPath, _) ->
            if (!readable(procPath)) {
                args += "--bind=${File(fakeProcDir, procPath.removePrefix("/proc/")).absolutePath}:$procPath"
            }
        }
        sharedStorage()?.let { args += "--bind=${it.absolutePath}:/sdcard" }
        args += "--cwd=/root"
        args += "/usr/bin/env"
        args += "-i"
        args += guestEnv(extraEnv)
        args += command
        return args
    }

    /** Like [prootCommand], but runs [command] as the SudoOS user when one has been created. */
    fun userCommand(command: List<String>, extraEnv: Map<String, String> = emptyMap()): List<String> {
        val user = userName ?: return prootCommand(command, extraEnv)
        // su -l starts from a clean login environment, so pass our variables explicitly
        val inner = (listOf("env") + extraEnv.map { (k, v) -> "$k=$v" } + command)
            .joinToString(" ") { shellQuote(it) }
        return prootCommand(listOf("/bin/su", "-l", user, "-c", inner))
    }

    /** argv for an interactive login shell (as the SudoOS user, if any). */
    fun loginShell(): List<String> =
        userName?.let { prootCommand(listOf("/bin/su", "-l", it)) } ?: prootCommand(listOf("/bin/bash", "--login"))

    /** argv that runs [script] in a login shell, then leaves the user in an interactive shell. */
    fun shellRunning(script: String): List<String> {
        val command = listOf("/bin/bash", "--login", "-c", "$script; exec /bin/bash --login")
        val user = userName ?: return prootCommand(command)
        // Not `su -c`: it calls setsid(), so the shell loses the terminal and sudo can't ask for
        // the password. --session-command runs the same command but keeps the terminal.
        return prootCommand(
            listOf("/bin/su", "-l", user, "--session-command", command.joinToString(" ") { shellQuote(it) }),
        )
    }

    fun writeFakeProc() {
        FakeProc.entries.forEach { (procPath, content) ->
            val f = File(fakeProcDir, procPath.removePrefix("/proc/"))
            f.parentFile?.mkdirs()
            if (!f.exists() || f.readText() != content) f.writeText(content)
        }
    }

    private fun readable(path: String): Boolean = try {
        File(path).inputStream().use { it.read() }
        true
    } catch (_: Exception) {
        false
    }
}

/** Contents for /proc entries that Android 8+ does not let apps read. */
private object FakeProc {
    val entries = mapOf(
        "/proc/loadavg" to "0.12 0.07 0.02 2/165 765\n",
        "/proc/uptime" to "7713.67 61218.45\n",
        "/proc/version" to "Linux version 6.2.1-sudoos (sudoos@localhost) (gcc) #1 SMP PREEMPT_DYNAMIC\n",
        "/proc/sys/kernel/cap_last_cap" to "40\n",
        "/proc/stat" to buildString {
            append("cpu  1957 0 2877 93280 262 342 254 87 0 0\n")
            for (i in 0 until Runtime.getRuntime().availableProcessors()) {
                append("cpu$i 245 0 360 11660 33 43 32 11 0 0\n")
            }
            append("intr 0\nctxt 1234567\nbtime 1700000000\nprocesses 4321\n")
            append("procs_running 1\nprocs_blocked 0\nsoftirq 0 0 0 0 0 0 0 0 0 0 0\n")
        },
        "/proc/vmstat" to listOf(
            "nr_free_pages 146031", "nr_zone_inactive_anon 196744", "nr_zone_active_anon 0",
            "nr_zone_inactive_file 69384", "nr_zone_active_file 0", "nr_mlock 0",
            "nr_dirty 0", "nr_writeback 0", "pgpgin 890508", "pgpgout 0",
            "pswpin 0", "pswpout 0", "pgfault 176973", "pgmajfault 488",
        ).joinToString("\n", postfix = "\n"),
    )
}

/** Valid Linux user names for the SudoOS account (Debian's default rule, lowercase). */
val USER_NAME = Regex("^[a-z][a-z0-9_-]{0,31}$")

/** Names that already belong to Ubuntu's system accounts. */
val RESERVED_USER_NAMES = setOf(
    "root", "daemon", "bin", "sys", "sync", "games", "man", "lp", "mail", "news", "uucp", "proxy",
    "www-data", "backup", "list", "irc", "gnats", "nobody", "messagebus", "systemd-network",
    "systemd-resolve", "systemd-timesync", "syslog", "_apt", "ubuntu", "admin", "sudo", "users",
)

private fun shellQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"
