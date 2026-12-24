# This fork

A personal fork of [YegorkaPomidorka/headswap](https://github.com/YegorkaPomidorka/headswap). It adds one thing: Android Auto's
head unit server is switched on for every trip and off afterwards. Where this file and `CLAUDE.md` or an ADR disagree, this
file wins. Fork decisions are written here and not as numbered ADRs, because the numbers would collide with the original's.

## The automatic head unit server

ADR 0002 removed the accessibility service because it can worry people who install a published app. Nobody but the owner uses this
fork, so it is back, smaller. Without root there is no other way: the server's component is not exported.

- The only signal is a failed connection of the bridge (`ServerFailures.needsStart()`), so cable, Wi-Fi and boxes work the same and
  the port is never probed separately (ADR 0003). A server that accepts but does not answer is stopped and started.
- The phone has to be unlocked with the screen on. Until then the car's screen asks for it.
- A trip lasts from the car's connection until the bridge has closed Android Auto. Five minutes later the server is stopped, or at
  the next unlock if the phone is locked then. A stop that is interrupted is tried again at the next unlock, three times at most.
  Whether an idle server uses battery was never measured. If it does not, revert the commit that adds the stop.
- After two starts in one trip the original's manual instruction is shown until ten minutes after the first one.
- Labels are read from Android Auto's own resources and have to match exactly. If an item is not found, nothing else is pressed and
  the log says what was on the screen (lines with `AASERVER`).
- The accessibility switch in Android's settings is the only switch. With it off the app behaves like the original.
- The app's own launcher (Desktop mode) is not covered: it neither starts the server for its navigation hints nor keeps it on.
- `docs/ARCHITECTURE.md` and comments in the original's code still say that the app cannot restart the server. Here it can.

Code: package `aaserver` (`HeadUnitServer` decides, `ServerMenu` is the sequence of presses, `ServerTapService` touches the phone).
Edits in the original's files:

- `aa/AaBridge.kt`: `AaConnector` calls `startServer` where it would show the manual instruction.
- `BridgeService.kt`: `createHost` passes `startServer` and reports the start and end of the trip.
- `ui/HeadswapState.kt`, `ui/HomeScreen.kt`: the home screen does not ask for the server and does not probe it.
- `AndroidManifest.xml`: the service.

Setup on the phone, once: switch on Android Auto's developer mode and its option to start while the phone is locked, then
Settings → Accessibility → Headswap. If Android calls that switch restricted: App info → ⋮ → Allow restricted settings.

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
"$ANDROID_HOME/platform-tools/adb" install --user 0 -r app/build/outputs/apk/release/app-release.apk
```

- Certificates: both sets from the README in `android/app/src/main/assets/aa/{jvc,hur}/{cert,key}.pem` (not in git). Without them
  the connector tests are skipped silently and the release build stops.
- Signing: `~/.android-keys/headswap-release.properties` with `storeFile` (absolute path), `storePassword`, `keyAlias` and
  `keyPassword` (the same password). Without it the APK is unsigned and cannot be installed. Back up the keystore: with another key
  the app has to be uninstalled first, and its settings are lost.
- Install release builds only. Debug builds have another signature.
- `--user 0` is the personal profile. Without it adb also installs the app into a work profile.

## Merging the original

```bash
git fetch upstream --tags
git merge upstream/main
```

Then run the tests and the release build before installing.
