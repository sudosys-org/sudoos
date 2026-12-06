# Third-party notices

SudoOS © 2026 SudoSys Private Limited.

SudoOS is built on the open-source software listed below. We thank their authors and contributors.
The full license texts ship inside the app (`app/src/main/assets/licenses/`), and users can read
them in **SudoOS → About**.

## Included in the app

| Component | Used for | Copyright | License |
|---|---|---|---|
| [PRoot](https://github.com/termux/proot) (Termux fork, v5.1.107) | runs Ubuntu without root | © STMicroelectronics, Cédric Vincent and PRoot contributors; Android changes © Termux contributors | GPL-2.0-or-later |
| [talloc](https://talloc.samba.org) 2.5.0 | memory allocator used by PRoot | © Andrew Tridgell, Stefan Metzmacher, the Samba Team | LGPL-3.0-or-later |
| [libandroid-shmem](https://github.com/termux/libandroid-shmem) 0.7 | System V shared memory | © 2013 Sergii Pylypenko, © 2017 Fredrik Fornwall | BSD-3-Clause |
| [Termux terminal-emulator / terminal-view](https://github.com/termux/termux-app) v0.118.1 | terminal emulator and view | © Termux developers | Apache-2.0 |
| [Apache Commons Compress / IO / Lang / Codec](https://commons.apache.org) | unpacking the Ubuntu image | © 2001-2024 The Apache Software Foundation | Apache-2.0 |
| [Android Jetpack](https://developer.android.com/jetpack) (AndroidX, Compose, Material 3, Material Icons) | app UI | © The Android Open Source Project / Google LLC | Apache-2.0 |
| [Kotlin](https://kotlinlang.org), kotlinx.coroutines, JetBrains Annotations | language and runtime | © JetBrains s.r.o. and contributors | Apache-2.0 |
| [Guava ListenableFuture](https://github.com/google/guava) | AndroidX dependency | © Google LLC | Apache-2.0 |
| [Google Play In-App Updates](https://developer.android.com/guide/playcore/in-app-updates) (`com.google.android.play:app-update`, Play build only) | update prompts from Google Play | © Google LLC | [Play Core SDK Terms of Service](https://developer.android.com/guide/playcore#license) (not open source) |

### Apache NOTICE files

```
Apache Commons Compress / Apache Commons IO / Apache Commons Codec
Copyright 2002-2024 The Apache Software Foundation

Apache Commons Lang
Copyright 2001-2024 The Apache Software Foundation

This product includes software developed at
The Apache Software Foundation (https://www.apache.org/).
```

### GPL source offer

The PRoot, talloc and libandroid-shmem binaries are unmodified Termux builds, fetched and
repackaged by `scripts/fetch-proot.sh`. You can get the corresponding source from
https://github.com/termux/proot, https://www.samba.org/ftp/talloc/ and
https://github.com/termux/libandroid-shmem, or by asking SudoSys Private Limited for a copy.

## Downloaded at the user's request (not bundled)

| Component | Source | License |
|---|---|---|
| Ubuntu 24.04 LTS (Ubuntu Base) | cdimage.ubuntu.com | various; each package lists its own in `/usr/share/doc/*/copyright` |
| Xfce desktop | Ubuntu archive | GPL-2.0 / LGPL and others |
| TigerVNC (Xvnc) | Ubuntu archive | GPL-2.0 |
| Mozilla Firefox (optional, web browser) | packages.mozilla.org | MPL-2.0; Firefox is a trademark of the Mozilla Foundation |
| PulseAudio (sound, installed with the desktop/browser) | Ubuntu archive | LGPL-2.1 |
| FFmpeg libavcodec (H.264/AAC for Firefox) | Ubuntu archive | LGPL-2.1+ / GPL-2.0+ |
| Noto fonts and Noto Color Emoji (Indian scripts, world languages, emoji) | Ubuntu archive | OFL-1.1 (emoji images Apache-2.0) |
| noVNC (optional, browser access) | Ubuntu archive | MPL-2.0 |
| websockify (optional, browser access) | Ubuntu archive | LGPL-3.0 |

## Trademarks

Ubuntu and Canonical are registered trademarks of Canonical Ltd. SudoOS is an independent product
of SudoSys Private Limited and is not affiliated with or endorsed by Canonical, the Xfce project,
the TigerVNC project or Termux.
