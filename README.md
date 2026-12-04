# SudoOS

By **SudoSys Private Limited** · brand colour `#E96E00`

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
 Ubuntu 24.04 rootfs in /data/data/com.sudosys.sudoos/files/ubuntu
   /usr/local/bin/sudoos-install-desktop   apt install xfce4 + tigervnc (about 400 MB)
   /usr/local/bin/sudoos-desktop           Xvnc :1 on 127.0.0.1:5901 + startxfce4
```

On first run the app downloads Ubuntu Base 24.04.5 (about 30 MB) from `cdimage.ubuntu.com`,
checks it against a hard-coded SHA-256, and unpacks it.

## Build

Requirements: Android SDK (platform 35) and JDK 17.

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

## Using it

- **Terminal:** tap to show the keyboard. Pinch or tap A−/A+ to change the font size. Tap `+` for
  a new session, and long-press a tab to close it. You are root, so `apt install ...` works, and
  `sudo` is a shim.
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
- **Wi-Fi display** (sideload build): turn it on from the home screen to see the desktop on a PC,
  laptop, TV or tablet on the same Wi-Fi. Use a VNC viewer (TigerVNC, RealVNC) at `PHONE_IP:5901`
  with the password shown. Or tap **Install browser access** to open
  `http://PHONE_IP:6080/vnc.html` in any browser. Use this when the phone has no video output (for
  example the Samsung Galaxy A14 and most budget phones). It also works over the phone's hotspot.
  Only use it on networks you trust: VNC passwords are at most 8 characters and the stream is not
  encrypted.

## Known limitations (proot)

- No systemd and no services started at boot. Start daemons by hand.
- No kernel modules, Docker, snap, or raw sockets (`ping` may fail). You can't bind to ports
  below 1024.
- No GPU acceleration. XFCE's compositor is turned off.
- XFCE logs harmless `ICE ... Authentication Rejected` warnings. The desktop works normally.
- **Android 12 and later**: the "phantom process killer" may kill busy sessions (it allows at
  most 32 child processes per app). Turn it off from a computer:
  ```bash
  adb shell "settings put global settings_enable_monitor_phantom_procs false"   # Android 12L/13+
  adb shell "/system/bin/device_config set_sync_disabled_for_tests persistent; \
             /system/bin/device_config put activity_manager max_phantom_processes 2147483647"
  ```

## Licenses and acknowledgements

SudoOS is © 2026 SudoSys Private Limited. It builds on open-source software. See
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for every component, its copyright and license,
and the GPL source offer. The same credits and full license texts are in the app under **About**
(the ⓘ icon on the home screen).

When you add a dependency, also add it to `about/Credits.kt` and `THIRD_PARTY_NOTICES.md`.
