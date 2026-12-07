# Publishing SudoOS on Google Play

Everything needed for the Play Console: what to upload, what to type into each form, and the
order to do it in.

| File | Use |
|---|---|
| `app/build/outputs/bundle/playRelease/app-play-release.aab` | The app bundle to upload (build: `./gradlew bundlePlayRelease`) |
| `graphics/icon-512.png` | App icon (512 × 512, 32-bit PNG) |
| `graphics/feature-graphic-1024x500.png` | Feature graphic |
| `graphics/1-home.png` … `4-phone.png` | Phone screenshots (portrait) |
| `graphics/5-desktop.png` | Phone screenshot (landscape) |
| `privacy-policy.md` | Privacy policy text (published at `https://sudosys.org/sudoos/privacy`) |

## Signing

Releases are signed with the **upload key** in `~/sudoos-signing/` (`upload.jks` plus
`keystore.properties` with its password). The project's own `keystore.properties` points to it
and is git-ignored. With Play App Signing, Google signs what users install with its own app
signing key; the upload key only proves an upload came from you.

- Back up `~/sudoos-signing/` somewhere safe and offline (a password manager or an encrypted
  drive). Never commit it.
- If the upload key is ever lost or leaked, Google can replace it (Play Console → Test and
  release → App integrity → Request upload key reset).

Upload certificate SHA-256 (Play Console may show it for checking):
`AC:59:1E:D3:0F:B9:DE:9C:C2:36:CC:D5:BC:67:A5:C8:82:9B:B6:D7:88:89:7D:97:FA:C1:55:69:D2:71:9E:B7`

Every new upload needs a higher `versionCode` in `app/build.gradle.kts` (the first is `1`).

## Steps

1. **Developer account** (<https://play.google.com/console/signup>, one-time US$25).
   - An **organisation** account (for SudoSys Private Limited) needs a D-U-N-S number and
     the company's verification documents.
   - A **personal** account created after November 2023 must run a **closed test with at least
     12 testers for 14 days in a row** before it can publish to production.
2. **Privacy policy:** deploy the sudosys-ui branch `feature/sudoos-pages`; the policy is then
   at `https://sudosys.org/sudoos/privacy` (source: `src/pages/SudoOSPrivacy.tsx`;
   `privacy-policy.md` here is the same text).
3. **Create app:** name `SudoOS`, default language English, App, Free.
4. **Store listing** (Grow → Store presence → Main store listing): text below, plus the graphics.
5. **App content** (Policy → App content): answers below.
6. **Release:** upload the `.aab` to a testing track first (Internal testing for yourself;
   Closed testing if your account needs the 12 testers), then promote to Production.
7. In the release, paste the **release notes** below. The first review usually takes a few days;
   apps like this one can take longer.

## Store listing

**App name** (30 max): `SudoOS: Linux on Android` (keeps Canonical's "Ubuntu" trademark out of the title)

**Short description** (80 max):
`Run Ubuntu 24.04 Linux on your phone: terminal, XFCE desktop and apps. No root.`

**Full description:**

```
SudoOS puts a full Ubuntu 24.04 LTS Linux system on your Android phone or tablet. No root, no
custom ROM: it installs inside the app in a few minutes.

TERMINAL
• Real bash with apt, so you can install thousands of Ubuntu packages
• Your own Linux user with sudo
• Multiple tabs, adjustable text size, extra keys for Ctrl, Esc, Tab and arrows

DESKTOP
• Lightweight XFCE desktop with Firefox, a file manager and a text editor
• Sound from Linux apps through your phone's speaker
• Touch controls: tap to click, long-press to right-click, two fingers to scroll, pinch to zoom

BIG SCREENS
• Plug in a USB-C or HDMI monitor: the desktop goes full-screen and your phone becomes the
  touchpad
• Works with TVs through screen mirroring
• USB and Bluetooth keyboards and mice

BUILT FOR PHONES
• Checks your phone's memory and storage before installing
• Performance settings for slower phones
• Back up Ubuntu to a file and restore it later or on a new phone

GOOD TO KNOW
• Needs about 1 GB free to install Ubuntu, and 3 GB with the desktop. 4 GB of RAM or more
  is recommended for the desktop.
• Ubuntu and its programs are downloaded from Ubuntu's official servers when you choose to
  install them.
• Runs in user space (proot): no systemd, Docker or kernel modules.
• No ads, no tracking, no data collection.

SudoOS is not affiliated with or endorsed by Canonical Ltd. Ubuntu is a registered trademark of
Canonical Ltd. Firefox is a trademark of the Mozilla Foundation.
```

**App category:** Tools. **Tags:** Developer tools, Terminal, Productivity.
**Contact details:** your support email (required), website (optional).

**Release notes for version 0.1.2:**
```
SudoOS is now open source under the Apache License 2.0. About now links to the source code on GitHub.
```

**Release notes for version 0.1.0:**
```
First release: Ubuntu 24.04 with terminal, XFCE desktop, Firefox, sound, external monitor and
keyboard/mouse support.
```

## App content answers

**Privacy policy:** `https://sudosys.org/sudoos/privacy`

**Ads:** No, the app does not contain ads.

**App access:** All functionality is available without special access (no login).

**Content rating** (IARC questionnaire): category *Utility, Productivity, Communication, or
Other*. Violence, sexual content, language, controlled substances, gambling: **No**. User
interaction or sharing between users: **No**. Shares the user's location: **No**. **Allows
users to access unrestricted internet content (for example a web browser): Yes**, because
Firefox can be installed. Expect a rating with an "Unrestricted internet" note.

**Target audience:** 18 and over. Don't include under-13 ages, to stay outside the Families
policy.

**News app:** No. **Government app:** No. **Financial features:** None. **Health:** None.

**Data safety:**
- Does your app collect or share any of the required user data types? **No.**
- (The developer receives nothing. Downloads go directly from Ubuntu's and Mozilla's servers and
  carry no user data; what the user does inside Ubuntu stays on the device.)
- Account deletion: not applicable (there are no accounts with us).

**Foreground service permissions** (declaration for `FOREGROUND_SERVICE_SPECIAL_USE`):
> SudoOS runs a Linux (Ubuntu) environment that the user starts on purpose: terminal sessions,
> long commands such as package installs, and a desktop session. These must keep running when the
> user switches to another app or the screen turns off, otherwise the commands are killed halfway
> through. The service starts only when the user opens the terminal or desktop, shows a persistent
> notification with an Exit action, and stops when the user exits. No standard foreground service
> type covers running a user-controlled Linux environment.

Google may ask for a short video: record opening the terminal, starting `sudo apt update`,
switching to another app and coming back to show it still running, then the notification.

## Review risk and what to tell the reviewer

Google Play's **Device and Network Abuse** policy restricts apps that download executable code
from outside Google Play. SudoOS downloads Ubuntu Linux, which is its whole purpose. Similar apps
(UserLAnd, Andronix) are on Play, but a reviewer may still flag it. To reduce the risk:

- The app never updates or changes its own Android code: the app is updated only by Google Play.
- Linux programs run inside a separate Linux user space (proot), not as Android components, and
  get no Android permissions beyond the app's own.
- Everything is downloaded from official sources (Ubuntu and Mozilla), only after the user
  taps Install, and is checked against published SHA-256 checksums.

If the app is rejected, appeal with that explanation (Policy status → the rejection → Appeal).
Paste it into the **"Notes for review"** box when you send the first release for review:

```
SudoOS is a Linux environment app (similar to UserLAnd and Andronix). When the user taps
"Install", it downloads the official Ubuntu 24.04 base system from cdimage.ubuntu.com and verifies
its SHA-256 checksum. Ubuntu programs then run in user space through proot, isolated from Android
and with no Android permissions beyond the app's own. The app never downloads or replaces its own
Android code (DEX or native libraries); app updates come only through Google Play. No login is
needed: open the app, tap Install, then Terminal.
```

## The Play build vs the sideload APK

The Play build (`play` flavour) leaves out the permissions Google restricts: "All files access"
(Ubuntu's `/sdcard` is the app's own folder instead) and the battery-optimisation exemption. It
also has no Wi-Fi display. Keep publishing the `full` APK separately (website or GitHub) for users
who need those.
