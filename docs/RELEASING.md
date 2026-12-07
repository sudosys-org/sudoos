# Releasing SudoOS

For maintainers.

## Signing

Create a `keystore.properties` file in the repo root (git-ignored):

```properties
storeFile=/absolute/path/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Never sign a release with a different key than the one already published: Android only keeps a
user's data (their whole Ubuntu) when the update is signed with the same key.

## Steps

Ubuntu-side fixes (scripts in `assets/guest/`, Firefox settings) are re-applied every time the app
starts, so they reach users with the app update.

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. **Google Play:** `./gradlew bundlePlayRelease`, then upload
   `app/build/outputs/bundle/playRelease/app-play-release.aab` in the Play Console. When SudoOS is
   open, a card on Home offers the update (Play in-app updates). Listing text, release notes and
   review notes are in [play-store/README.md](play-store/README.md).
3. **Website APK:** `./gradlew assembleFullRelease`, copy
   `app/build/outputs/apk/full/release/app-full-release.apk` to the website as
   `public/sudoos/sudoos.apk`, and raise `versionCode`, `versionName` and `notes` in
   `public/sudoos/version.json` (website repo). Deploy. The app reads
   `https://sudosys.org/sudoos/version.json` once per launch and shows an "Update available" card
   that opens the download. It only follows links on `https://sudosys.org/`.
4. Tag the release (`git tag v0.1.2`) and create a GitHub release with the APK attached.

## Google Play review

Play's policy limits apps that download executable code. Apps like this one are on Play, but
review can still flag the Ubuntu download: explain in the listing and review notes that the user
installs a Linux distribution on purpose. The foreground service uses the `specialUse` type,
which also needs a justification in the Play Console.
