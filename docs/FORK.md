# This fork

A personal fork of [YegorkaPomidorka/headswap](https://github.com/YegorkaPomidorka/headswap). It adds one thing: Android Auto's
head unit server is switched on for every trip and off afterwards. Where this file and `CLAUDE.md` or an ADR disagree, this
file wins. Fork decisions are written here and not as numbered ADRs, because the numbers would collide with the original's.

## Rules

- Branches, pushes and pull requests go to `BasharKhouri/headswap` (`origin`) only. The original is `upstream`, read-only.
- Keep the edits in the original's files as few and as small as possible, so that merging stays easy.
- The in-app updater is off (`Updater.ENABLED`): the original's APK has another signature and cannot be installed over this one.
- The application id stays the same. A second id would not allow both apps side by side, because both declare the permission
  `android.car.permission.TEMPLATE_RENDERER`.

## Build

Needs Android Studio (for its Java) and the SDK packages `platforms;android-37.0`, `build-tools;36.0.0`, `platform-tools`.

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ANDROID_HOME="$HOME/Library/Android/sdk"
cd android
sh gradlew :app:testDebugUnitTest
sh gradlew :app:assembleRelease
"$ANDROID_HOME/platform-tools/adb" install -r app/build/outputs/apk/release/app-release.apk
```

- Certificates: both sets from the README in `android/app/src/main/assets/aa/{jvc,hur}/{cert,key}.pem` (not in git). Without them
  the connector tests are skipped silently and the release build stops.
- Signing: `~/.android-keys/headswap-release.properties` with `storeFile` (absolute path), `storePassword`, `keyAlias` and
  `keyPassword` (the same password). Without it the APK is unsigned and cannot be installed. Back up the keystore: with another key
  the app has to be uninstalled first, and its settings are lost.
- Install release builds only. Debug builds have another signature.

## Merging the original

```bash
git fetch upstream --tags
git merge upstream/main
```

Then run the tests and the release build before installing.
