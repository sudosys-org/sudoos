# Contributing to SudoOS

Thanks for helping make SudoOS better! Bug reports, ideas, docs and code are all welcome.

## Ways to help
- **Report a bug:** open an issue with the *Bug report* template. Include your phone model, Android version and the SudoOS version (Settings → About).
- **Suggest a feature:** open an issue with the *Feature request* template and describe the problem it solves.
- **Send code:** fix an open issue or something you've hit yourself. For bigger changes, open an issue first so we can agree on the approach.

## Build and run
Requirements: Android SDK (platform 36) and JDK 17.

```bash
./gradlew assembleFullDebug     # sideload build -> app/build/outputs/apk/full/debug/
./gradlew assemblePlayDebug     # Play build     -> app/build/outputs/apk/play/debug/
```

See [README.md](README.md) for how SudoOS works and how the pieces fit together.

## Pull requests
1. Fork the repo and create a branch from `main`.
2. Keep each pull request focused on one change.
3. Make sure `./gradlew assembleFullDebug assemblePlayDebug` builds.
4. Test on a real device or emulator (arm64-v8a or x86_64) and say what you tested in the PR.
5. **Adding a dependency?** Add it to `THIRD_PARTY_NOTICES.md` and `about/Credits.kt`, and make sure its license is compatible with Apache-2.0.
6. Never commit signing keys, `keystore.properties` or `local.properties`.

By contributing, you agree that your contributions are licensed under the [Apache License 2.0](LICENSE).

## Code of conduct
Please be kind and respectful. This project follows the [Contributor Covenant](CODE_OF_CONDUCT.md).
