# SudoOS

[![Build](https://github.com/sudosys-org/sudoos/actions/workflows/build.yml/badge.svg)](https://github.com/sudosys-org/sudoos/actions/workflows/build.yml)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)

By **SudoSys Private Limited** · brand colour `#E96E00` · open source under the [Apache License 2.0](LICENSE)

An Android app that runs **Ubuntu 24.04 LTS** with a terminal and a lightweight **XFCE desktop**.
It doesn't need root.

Ubuntu runs in user space through [proot](https://github.com/termux/proot) on Android's own kernel,
so programs run at native CPU speed. The desktop runs on TigerVNC (`Xvnc`) inside Ubuntu, and the
app shows it with a built-in VNC viewer that only connects over loopback.

## How it works

```
Android app (Kotlin, Compose)
 ├─ MainActivity           install / open terminal / set up + start desktop / reset
 ├─ TerminalActivity       termux terminal-view (Apache-2.0), session tabs, extra-keys row
 ├─ DesktopActivity        built-in RFB client (RfbClient) + touch-to-mouse VncView
 └─ LinuxService           foreground service owning all sessions and the desktop process
        │
        ▼
 libproot.so  (in the APK's native lib dir, the only place an API 29+ app may exec from)
        │  --root-id --link2symlink --sysvipc, binds /dev /proc /sys /sdcard, fake /proc files
        ▼
 Ubuntu 24.04 rootfs in /data/data/org.sudosys.sudoos/files/ubuntu
   /usr/local/bin/sudoos-install-desktop   apt install xfce4 + tigervnc (about 400 MB)
   /usr/local/bin/sudoos-desktop           Xvnc :1 on 127.0.0.1:5901 + startxfce4
```

On first run the app downloads Ubuntu Base 24.04.5 (about 30 MB) from `cdimage.ubuntu.com`,
checks it against a hard-coded SHA-256, and unpacks it.

## Build

Requirements: Android SDK (platform 36) and JDK 17.

```bash
./scripts/fetch-proot.sh          # only needed if app/src/main/jniLibs is missing
./gradlew assembleFullDebug       # sideload build  -> app/build/outputs/apk/full/debug/
./gradlew assemblePlayDebug       # Play build      -> app/build/outputs/apk/play/debug/
./gradlew bundlePlayRelease       # AAB for the Play Console (needs keystore.properties)
./gradlew assembleFullRelease     # signed release APK for direct distribution
```

`scripts/fetch-proot.sh` downloads Termux's prebuilt `proot`, `libtalloc` and
`libandroid-shmem` for arm64-v8a and x86_64. It checks them against the Termux repo's SHA-256s,
then renames and patches them into `lib*.so` files.

For release signing, create a `keystore.properties` file in the repo root (git-ignored):

```properties
storeFile=/absolute/path/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

## Distribution channels

| | `full` (APK, sideload) | `play` (Google Play) |
|---|---|---|
| `/sdcard` inside Ubuntu | all of shared storage (with "All files access") | the app's own `Android/data/...` folder |
| Battery-optimisation exemption prompt | yes | no |
| Everything else | same | same |

The `full` build has more capabilities. Use it for direct APK downloads (website, GitHub releases,
F-Droid-style repos).

**Play Store review risk:** Google Play's policy limits apps that download executable code.
Apps like this one (UserLAnd, Andronix) are on Play, but review can still flag the Ubuntu download.
Expect to explain in the listing and review notes that the user installs a Linux distribution
on purpose. The foreground service uses the `specialUse` type, so you must also justify that in the
Play Console.

## Releasing an update

Users keep their Ubuntu (files, apps, account) when they update: Android keeps an app's data
when a newer version signed with the **same key** is installed. Ubuntu-side fixes (scripts in
`assets/guest/`, Firefox settings) are re-applied every time the app starts, so they reach users
with the app update.

1. Raise `versionCode` (and `versionName`) in `app/build.gradle.kts`.
2. **Google Play:** `./gradlew bundlePlayRelease`, then upload `app-play-release.aab` in Play
   Console. Users get the update from Play; when SudoOS is open, a card on Home offers to
   download it in the background, then "Restart and update" (Play's in-app updates).
3. **Website APK:** `./gradlew assembleFullRelease`, copy
   `app/build/outputs/apk/full/release/app-full-release.apk` to the website as
   `public/sudoos/sudoos.apk`, and raise `versionCode`/`versionName`/`notes` in
   `public/sudoos/version.json` (sudosys-ui repo). Deploy. The app reads
   `https://sudosys.org/sudoos/version.json` once per launch and shows an "Update available" card
   that opens the download. It only follows links on `https://sudosys.org/`.

**When users lose data:** uninstalling (Android 10+ asks "Keep app data?" because the app sets
`hasFragileUserData`), switching between the Play and website versions (different signing keys,
so an uninstall is needed), Settings → Reset Ubuntu, or "Clear storage" in Android settings.
Never sign a release with a different key than the one already published.
In all those cases (and for a lost or broken phone) users can bring their Ubuntu back from a
backup; see **Backup and restore** below.

## Backup and restore

**Settings → Back up Ubuntu** saves a `.tar.gz` to a place the user picks with Android's file
picker (Downloads, a USB drive, Google Drive…):

- **Everything:** the whole Ubuntu (programs, settings, users and files), except `/proc`, `/sys`,
  `/dev`, the contents of `/tmp`, `/var/tmp` and `/run`, and apt's download cache.
- **Home folders only:** `/home` and `/root`.

The terminal and desktop are stopped first so files don't change halfway. The archive starts
with `sudoos-backup.json` (kind, CPU architecture, user, size, date), followed by the files
under `rootfs/`. Symlinks that proot's hard-link emulation points at the phone's own path to
Ubuntu are stored relative to Ubuntu, so they work again after a restore elsewhere.

**Restore** is in Settings, and on the first screen ("Restore from a backup") for a new phone or
after a reinstall. It checks the file, the CPU architecture (an arm64 backup can't go on an
x86_64 emulator) and free storage. A full restore unpacks into `files/ubuntu-restore` and only
then swaps it in for the current Ubuntu, so a failed or cancelled restore leaves the current one
untouched; if the app is killed during the swap, the next start puts things back. A home restore
writes into the existing Ubuntu, replacing files with the same name.

## Using it

The app has three tabs: **Home** (start the terminal and desktop), **Display** (monitor, TV
mirroring, scaling, Wi-Fi display) and **Settings** (account, permissions, backup and restore, reset, about).

- **Your account:** on Home, **Create your account** makes a normal Linux user in the `sudo` group.
  The terminal and desktop then run as that user, and admin commands use `sudo` with your password.
  The app never stores the password. Until you create an account, you work as root.
- **Terminal:** tap to show the keyboard. Pinch or tap A−/A+ to change the font size. Tap `+` for
  a new session, and long-press a tab to close it.
- **Desktop:** first tap **Set up desktop** (it installs in a terminal so you can watch). After that,
  tap **Start desktop**.
  - tap: left click
  - long press or two-finger tap: right click
  - drag: drag
  - two-finger drag: scroll (or pan when zoomed in or while the keyboard is open)
  - pinch: zoom
  - toolbar: keyboard, Esc, Tab, sticky Ctrl/Alt/Super, arrows, Paste (Android to Ubuntu clipboard),
    Fit, Stop
- Text you copy in Ubuntu goes to the Android clipboard automatically.
- **Web browser:** click the globe in the dock (or run `firefox`). The first time, SudoOS installs
  Firefox from Mozilla's own repository (about 110 MB with video codecs and sound; Ubuntu's
  `firefox`/`chromium` packages are snaps, which can't run in proot), then opens it. It asks for
  your password (sudo) to install. Firefox runs with `MOZ_SHM_NO_SEALS=1` (without it every tab
  crashes) and without its security sandbox, which needs kernel features proot can't provide.
  SudoOS also sets Firefox to use only a few processes (see the phantom process killer below).
- **Sound:** the desktop plays sound on the phone. PulseAudio inside Ubuntu mixes all apps into a
  "Phone speaker" output, and the app plays it through Android. Volume keys work as for any media.
  (Without a sound device, YouTube refuses to play live streams.)

### Keyboard, mouse and monitor

- **Keyboard** (USB-OTG or Bluetooth): every key goes to Linux, including Ctrl/Alt/Super, F1 to F12,
  the numpad and the arrows. The terminal hides its extra-keys row while a keyboard is connected.
  Terminal shortcuts:
  - Ctrl+Shift+C / V: copy / paste
  - Ctrl+Shift+T / W: new / close tab
  - Ctrl+Tab and Ctrl+PageUp/PageDown: switch tabs
  - Ctrl+Shift++ / −: font size
- **Mouse:** hovering moves the Linux pointer, the right button right-clicks, the middle button
  middle-clicks, and the wheel scrolls. Tap **MOUSE** to capture it for relative movement (good for
  games). Ctrl+Alt releases it. In the terminal, a right click pastes.
- **Monitor** (USB-C to HDMI on phones with video out, or Android/Samsung DeX desktop mode): the
  desktop opens full-screen on the monitor at its own resolution, and the phone becomes a touchpad.
  - one finger: move
  - tap / two-finger tap / three-finger tap: left / right / middle click
  - two-finger drag: scroll
  - long press, then move: drag
  - buttons at the bottom: L / M / R
  
  Tap **PHONE** / **MONITOR** in the toolbar to switch screens. In desktop mode (DeX), the terminal
  and the desktop each get their own resizable window, and the desktop resizes to fit the window.
  Choose **Desktop scale** (Auto, 100% to 200%) on the home screen. Auto picks 125% for 1440p and
  150% for 4K.
- **TV mirroring (16:9):** phones without video output (like the Galaxy A14) can still mirror
  their screen to a TV with Smart View, a Miracast dongle (₹800–1,500) or a USB "mirror" cable. Turn
  on **TV mirroring (16:9)** on the home screen, or tap **TV 16:9** on the desktop toolbar. The
  desktop then stays at 1920×1080 and is letterboxed on the phone, so the TV shows a full desktop.
  On Samsung, also set Smart View → *Phone aspect ratio* → *Full screen on connected device*. If
  the phone exposes the Miracast TV as a real second display, monitor mode starts on its own.
- **Wi-Fi display** (sideload build): turn it on in the **Display** tab to see the desktop on a PC,
  laptop, TV or tablet on the same Wi-Fi. Use a VNC viewer (TigerVNC, RealVNC) at `PHONE_IP:5901`
  with the password shown. Or tap **Install browser access** to open
  `http://PHONE_IP:6080/vnc.html` in any browser. Use this when the phone has no video output (for
  example the Samsung Galaxy A14 and most budget phones). It also works over the phone's hotspot.
  Only use it on networks you trust: VNC passwords are at most 8 characters and the stream is not
  encrypted.

## Recommended phones and performance

| | Minimum | Recommended |
|---|---|---|
| Android | 8.0 (API 26), arm64 or x86_64 | 12 or later (turn off the process limit, below) |
| RAM | 3 GB (terminal: 2 GB) | 6 GB or more. 4 GB works for the desktop and light browsing |
| CPU | Any 64-bit 8-core | Cortex-A76 or newer big cores (2020 mid-range and up) |
| Free storage | 1 GB for Ubuntu, 3 GB with the desktop | 6 GB or more for your own apps and files |

The app shows how this phone compares (Settings → **This phone**, and on the install screen) and
refuses to install Ubuntu or the desktop below the minimum, so it can't run the phone out of memory
or storage. The desktop and Firefox installers also stop early if storage is short.

Ubuntu with the desktop and Firefox takes about 2 GB. Firefox alone uses about 1 GB of RAM, so on a
4 GB phone keep to one or two tabs and close other Android apps.

There is no GPU inside proot: the CPU draws everything, Firefox and video included. To keep the
desktop smooth:

- Install a **release** build. Debug builds run the app's display code several times slower.
- **Display → Performance:** *Screen updates* at 30 per second (the default below 8 GB of RAM)
  leaves more CPU for your apps. *Desktop size* "Faster · 1280" draws about a third fewer pixels.
- YouTube: pick 480p or 720p in the player's settings. SudoOS turns off AV1, the codec that is
  hardest to decode, so YouTube sends VP9 or H.264 instead.
- Turn off the Android 12+ process limit (see the next section), or Android may close the desktop
  when memory is low.

## Known limitations (proot)

- No systemd and no services started at boot. Start daemons by hand.
- No kernel modules, Docker, snap, or raw sockets (`ping` may fail). You can't bind to ports
  below 1024.
- Users and file permissions are not a security boundary: proot can't enforce them, so your user
  can still change any file in Ubuntu. Accounts and `sudo` keep everyday work tidy and safe from
  mistakes, not from malicious programs.
- No GPU acceleration. XFCE's compositor is turned off.
- XFCE logs harmless `ICE ... Authentication Rejected` warnings. The desktop works normally.
- **Android 12 and later**: the "phantom process killer" stops an app's background processes once
  it has more than 32 of them, which kills Linux programs at random (sound stops, the desktop
  closes). The desktop plus Firefox is close to that limit. Turn it off once:
  - **Android 14 and later:** Settings → Developer options → **Disable child process
    restrictions**.
  - **Android 12–13**, from a computer:
  ```bash
  adb shell "settings put global settings_enable_monitor_phantom_procs false"   # Android 12L/13+
  adb shell "/system/bin/device_config set_sync_disabled_for_tests persistent; \
             /system/bin/device_config put activity_manager max_phantom_processes 2147483647"
  ```

## Contributing

Contributions are welcome! Read [CONTRIBUTING.md](CONTRIBUTING.md) to get started, and please follow our
[Code of Conduct](CODE_OF_CONDUCT.md). To report a security problem, see [SECURITY.md](SECURITY.md).

## License

SudoOS is © 2026 SudoSys Private Limited and is licensed under the [Apache License 2.0](LICENSE).

It builds on open-source software that keeps its own licenses. See
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for every component, its copyright and license,
and the GPL source offer. The same credits and full license texts are in the app under **About**
(the ⓘ icon on the home screen).

When you add a dependency, also add it to `about/Credits.kt` and `THIRD_PARTY_NOTICES.md`.
