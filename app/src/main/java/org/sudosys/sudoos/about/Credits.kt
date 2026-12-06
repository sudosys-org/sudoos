package org.sudosys.sudoos.about

/**
 * Open-source software SudoOS is built on. Shown on the About screen; keep in sync with
 * THIRD_PARTY_NOTICES.md and app dependencies. License texts live in assets/licenses/.
 */
data class Credit(
    val name: String,
    val usedFor: String,
    val copyright: String,
    val license: String,
    val licenseFiles: List<String>,
    val url: String,
)

object Credits {

    /** Shipped inside the SudoOS app. */
    val bundled = listOf(
        Credit(
            name = "PRoot (Termux fork)",
            usedFor = "Runs Ubuntu without root by translating file paths and system calls.",
            copyright = "Copyright © STMicroelectronics, Cédric Vincent and PRoot contributors; " +
                "Android changes © Termux contributors.",
            license = "GNU General Public License v2.0 or later",
            licenseFiles = listOf("GPL-2.0.txt"),
            url = "https://github.com/termux/proot",
        ),
        Credit(
            name = "talloc",
            usedFor = "Memory allocator used by PRoot.",
            copyright = "Copyright © Andrew Tridgell, Stefan Metzmacher and the Samba Team.",
            license = "GNU Lesser General Public License v3.0 or later",
            licenseFiles = listOf("LGPL-3.0.txt", "GPL-3.0.txt"),
            url = "https://talloc.samba.org",
        ),
        Credit(
            name = "libandroid-shmem",
            usedFor = "System V shared memory for Linux programs on Android.",
            copyright = "Copyright © 2013 Sergii Pylypenko; © 2017 Fredrik Fornwall.",
            license = "BSD 3-Clause License",
            licenseFiles = listOf("BSD-3-Clause-libandroid-shmem.txt"),
            url = "https://github.com/termux/libandroid-shmem",
        ),
        Credit(
            name = "Termux terminal-emulator and terminal-view",
            usedFor = "The terminal emulator and its on-screen view.",
            copyright = "Copyright © Termux developers and contributors.",
            license = "Apache License 2.0",
            licenseFiles = listOf("Apache-2.0.txt"),
            url = "https://github.com/termux/termux-app",
        ),
        Credit(
            name = "Apache Commons Compress, IO, Lang and Codec",
            usedFor = "Unpacking the Ubuntu image.",
            copyright = "Copyright © 2001-2024 The Apache Software Foundation. This product includes " +
                "software developed at The Apache Software Foundation (https://www.apache.org/).",
            license = "Apache License 2.0",
            licenseFiles = listOf("Apache-2.0.txt"),
            url = "https://commons.apache.org",
        ),
        Credit(
            name = "Android Jetpack (AndroidX, Jetpack Compose, Material 3, Material Icons)",
            usedFor = "App user interface and Android integration.",
            copyright = "Copyright © The Android Open Source Project / Google LLC.",
            license = "Apache License 2.0",
            licenseFiles = listOf("Apache-2.0.txt"),
            url = "https://developer.android.com/jetpack",
        ),
        Credit(
            name = "Kotlin and kotlinx.coroutines",
            usedFor = "Programming language and concurrency library.",
            copyright = "Copyright © JetBrains s.r.o. and Kotlin contributors.",
            license = "Apache License 2.0",
            licenseFiles = listOf("Apache-2.0.txt"),
            url = "https://kotlinlang.org",
        ),
        Credit(
            name = "Guava ListenableFuture, JetBrains Annotations",
            usedFor = "Small support libraries pulled in by AndroidX and Kotlin.",
            copyright = "Copyright © Google LLC; © JetBrains s.r.o.",
            license = "Apache License 2.0",
            licenseFiles = listOf("Apache-2.0.txt"),
            url = "https://github.com/google/guava",
        ),
    )

    /** Downloaded from their official sources when you choose to install them; not shipped in the app. */
    val downloaded = listOf(
        Credit(
            name = "Ubuntu 24.04 LTS",
            usedFor = "The Linux operating system you run in SudoOS, downloaded from cdimage.ubuntu.com.",
            copyright = "Ubuntu and Canonical are registered trademarks of Canonical Ltd. " +
                "Each Ubuntu package carries its own license, listed in /usr/share/doc inside Ubuntu.",
            license = "Various free and open-source licenses",
            licenseFiles = emptyList(),
            url = "https://ubuntu.com",
        ),
        Credit(
            name = "Xfce",
            usedFor = "The desktop environment, installed from the Ubuntu archive.",
            copyright = "Copyright © The Xfce development team.",
            license = "GNU GPL v2.0 / LGPL and others",
            licenseFiles = listOf("GPL-2.0.txt"),
            url = "https://xfce.org",
        ),
        Credit(
            name = "TigerVNC",
            usedFor = "The VNC server (Xvnc) that shows the desktop in the app, installed from the Ubuntu archive.",
            copyright = "Copyright © TigerVNC team and contributors.",
            license = "GNU General Public License v2.0",
            licenseFiles = listOf("GPL-2.0.txt"),
            url = "https://tigervnc.org",
        ),
        Credit(
            name = "Mozilla Firefox",
            usedFor = "The web browser, installed from Mozilla's package repository when you first open it.",
            copyright = "Copyright © Mozilla Foundation and contributors. Firefox and the Firefox logo " +
                "are trademarks of the Mozilla Foundation.",
            license = "Mozilla Public License 2.0",
            licenseFiles = listOf("MPL-2.0.txt"),
            url = "https://www.mozilla.org/firefox/",
        ),
        Credit(
            name = "PulseAudio",
            usedFor = "Sound in the desktop: mixes the sound of Linux apps so SudoOS can play it on the phone. " +
                "Installed from Ubuntu with the desktop and browser.",
            copyright = "Copyright © Lennart Poettering, Pierre Ossman and the PulseAudio contributors.",
            license = "GNU LGPL v2.1",
            licenseFiles = listOf("LGPL-2.1.txt"),
            url = "https://www.freedesktop.org/wiki/Software/PulseAudio/",
        ),
        Credit(
            name = "FFmpeg (libavcodec)",
            usedFor = "H.264 and AAC video/audio decoding for Firefox (live streams, news and social sites). " +
                "Installed from Ubuntu with the browser.",
            copyright = "Copyright © the FFmpeg developers.",
            license = "GNU LGPL v2.1+ / GPL v2+ (Ubuntu build)",
            licenseFiles = listOf("LGPL-2.1.txt", "GPL-2.0.txt"),
            url = "https://ffmpeg.org/",
        ),
        Credit(
            name = "Noto fonts",
            usedFor = "Text in Hindi and the other Indian scripts, most world languages, and emoji. " +
                "Installed from Ubuntu with the desktop and browser.",
            copyright = "Copyright © Google LLC and the Noto project authors.",
            license = "SIL Open Font License 1.1 (emoji images: Apache 2.0)",
            licenseFiles = listOf("OFL-1.1.txt", "Apache-2.0.txt"),
            url = "https://fonts.google.com/noto",
        ),
        Credit(
            name = "noVNC",
            usedFor = "Shows the desktop in a web browser for Wi-Fi display (optional), installed from the Ubuntu archive.",
            copyright = "Copyright © The noVNC authors.",
            license = "Mozilla Public License 2.0",
            licenseFiles = listOf("MPL-2.0.txt"),
            url = "https://novnc.com",
        ),
        Credit(
            name = "websockify",
            usedFor = "Connects web browsers to the VNC server for Wi-Fi display (optional), installed from the Ubuntu archive.",
            copyright = "Copyright © The noVNC authors.",
            license = "GNU Lesser General Public License v3.0",
            licenseFiles = listOf("LGPL-3.0.txt", "GPL-3.0.txt"),
            url = "https://github.com/novnc/websockify",
        ),
    )
}
