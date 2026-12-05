package com.sudosys.sudoos.linux

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.util.Locale

/**
 * What SudoOS needs from the phone, and whether this phone has it.
 *
 * Installs are refused when the phone is below the minimum: running Ubuntu (or its desktop)
 * on too little memory makes Android kill apps, and a full storage makes the whole phone
 * misbehave.
 */
object Requirements {
    /** What is being installed: Ubuntu itself (terminal) or the desktop on top of it. */
    enum class Target(val label: String) { Ubuntu("Ubuntu"), Desktop("the desktop") }

    data class Item(
        val name: String,
        /** What this phone has, e.g. "3.6 GB". */
        val have: String,
        /** What is needed, e.g. "needs 3 GB · 6 GB recommended". */
        val need: String,
        val ok: Boolean,
        /** Below the recommended amount, but still allowed. */
        val low: Boolean = false,
    )

    // Phones report a little less memory than the size on the box (the kernel keeps some), so a
    // "3 GB" phone shows about 2.7 GB: compare with these margins.
    private const val GB = 1024L * 1024 * 1024
    private fun ramMin(t: Target) = if (t == Target.Desktop) 2.5 * GB else 1.6 * GB
    private fun ramMinLabel(t: Target) = if (t == Target.Desktop) "3 GB" else "2 GB"
    private const val RAM_RECOMMENDED = 5.4 * GB // "6 GB"

    /** Free storage needed to install (download + unpack + room to work). */
    private fun storageMin(t: Target) = if (t == Target.Desktop) 3L * GB else 1L * GB
    private fun storageMinLabel(t: Target) = if (t == Target.Desktop) "3 GB" else "1 GB"

    fun check(context: Context, target: Target): List<Item> {
        val am = context.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val ram = mem.totalMem
        val free = context.filesDir.usableSpace
        val abi = Ubuntu.deviceAbi
        val abiOk = abi == "arm64-v8a" || abi == "x86_64"
        val lowRamDevice = am.isLowRamDevice // Android Go phones

        return listOf(
            Item(
                "Memory (RAM)",
                gb(ram),
                "needs ${ramMinLabel(target)} · 6 GB recommended",
                ok = ram >= ramMin(target) && !lowRamDevice,
                low = ram < RAM_RECOMMENDED,
            ),
            Item(
                "Free storage",
                gb(free),
                "needs ${storageMinLabel(target)}" + if (target == Target.Ubuntu) " · 3 GB for the desktop" else "",
                ok = free >= storageMin(target),
            ),
            Item(
                "Processor",
                "${if (abiOk) "64-bit" else abi} · ${Runtime.getRuntime().availableProcessors()} cores",
                "needs 64-bit (arm64 or x86_64)",
                ok = abiOk,
            ),
            Item(
                "Android",
                Build.VERSION.RELEASE,
                "needs 8 or later · 12+ recommended",
                ok = true, // minSdk 26 already guarantees it
                low = Build.VERSION.SDK_INT < 31,
            ),
        )
    }

    /** Why [target] can't be installed on this phone, or null if it can. */
    fun blocker(context: Context, target: Target): String? {
        val failed = check(context, target).filter { !it.ok }
        if (failed.isEmpty()) return null
        return "This phone doesn't have enough resources for ${target.label}:\n\n" +
            failed.joinToString("\n") { "• ${it.name}: ${it.have} (${it.need})" } +
            if (failed.any { it.name == "Free storage" }) "\n\nFree up some space in Android, then try again." else ""
    }

    private fun gb(bytes: Long) = String.format(Locale.US, "%.1f GB", bytes / GB.toDouble())
}
