# AppLock TV

PIN-locks the Android TV apps you choose. Everything is driven with the remote — four digit
slots, `▲▼` to change a digit, `◀▶` to move, `OK` to confirm.

## How it works

| Concern | Approach |
| --- | --- |
| Knowing which app opened | `AccessibilityService` on `typeWindowStateChanged` / `typeWindowsChanged`. `UsageStatsManager` polling is laggy and `getRunningTasks` has been closed to apps since API 21. |
| Covering the app | A `TYPE_ACCESSIBILITY_OVERLAY` window. It is the one overlay type an accessibility service can add with no extra permission — on Android TV the "draw over other apps" toggle backing `SYSTEM_ALERT_WINDOW` is usually absent from the settings UI, so that permission cannot be granted at all. |
| Getting remote input | The service declares `flagRequestFilterKeyEvents` and consumes every key in `onKeyEvent` while the lock is up, feeding it to the wheel. An accessibility overlay cannot be relied on to take input *focus* on every TV firmware, so the wheel never depends on focus — which is also why a wheel rather than a focus-traversal keypad. |
| If a firmware refuses the overlay | `LockActivity` is launched as a fallback full-screen blocker, and the chosen path is logged. |
| PIN at rest | PBKDF2-HMAC-SHA256, 12 000 iterations, random 16-byte salt, constant-time compare. Only the hash is stored, in app-private storage with `allowBackup=false`. |
| Why only 12 000 iterations | Measured on a Chromecast HD: 150 000 iterations take **7.6 s**, which ANRs the app if run on the main thread and feels broken even off it. A high work factor buys little for a 4-digit PIN — an attacker holding the hash has 10 000 candidates regardless. The salt stops precomputation; the attempt backoff is what defends the live device. 12 000 iterations cost ~880 ms here. |
| Where the hashing runs | Always off the main thread (`PinWorker`), with the wheel showing "Checking…" and swallowing keys. Doing it in the key handler is what caused an "Input dispatching timed out" ANR during development. |
| Brute force | After 4 wrong tries: 30 s, 60 s, 2 min, 5 min, then 15 min. During a cooldown even the correct PIN is refused, and refused attempts do not count as new failures. The deadline is tracked on both wall-clock and elapsed-realtime, so changing the TV clock cannot shorten it, and a reboot cannot stretch it. |
| Re-locking | An unlocked app stays unlocked while in the foreground, then for a grace period (default 30 s) so bouncing to the home screen does not re-prompt. Screen off drops all unlocks. |
| Apps that cannot be locked | Only the default launcher. Not every `CATEGORY_HOME` responder — on Google TV `com.android.tv.settings` answers that intent too, and excluding all of them would silently make the "lock the TV's own Settings app" option a no-op. |

## Build

```bash
./gradlew :app:assembleDebug
```

Requires a `local.properties` with `sdk.dir=` pointing at your Android SDK (already present
here). The Gradle wrapper is checked in; it was generated against Gradle 8.11.1.

## Releases

CI (`.github/workflows/ci.yml`) runs unit tests, lint and a debug build on every push and pull
request, and uploads the debug APK as a build artifact.

To cut a release, push a tag — `.github/workflows/release.yml` builds the release APK, stamps the
version from the tag, and publishes a GitHub release with the APK attached:

```bash
git tag v1.0.0 && git push origin v1.0.0
```

Signing is optional and comes entirely from repository secrets, so no keystore is ever committed.
Without them the APK is built **unsigned** and the release notes say so. To publish signed builds,
create a keystore and add four secrets:

```bash
keytool -genkeypair -v -keystore release.keystore -alias applocktv \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 release.keystore    # value for ANDROID_KEYSTORE_BASE64
```

| Secret | Meaning |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | base64 of the keystore file |
| `ANDROID_KEYSTORE_PASSWORD` | keystore password |
| `ANDROID_KEY_ALIAS` | key alias (`applocktv` above) |
| `ANDROID_KEY_PASSWORD` | key password |

Keep the keystore file and its passwords backed up: losing them means future releases cannot
upgrade an already-installed copy in place.

## Install on a TV

```bash
adb connect <TV_IP>:5555          # or plug it in over USB
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then, on the TV: open **AppLock TV** and work down the checklist — set a PIN, turn the service
on under Accessibility, pick the apps to lock.

The accessibility toggle can also be flipped from the host, which is faster than driving the TV
settings UI:

```bash
adb shell settings put secure enabled_accessibility_services \
  dev.vcretu.applocktv/dev.vcretu.applocktv.service.AppLockAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

## Watching it work

```bash
adb logcat -s AppLockTV:V
```

Logs every foreground decision, which blocking path was used, and each unlock or cancel.

## Recovery

There is deliberately no PIN reset on the TV itself. If the PIN is lost — or you locked the
TV's own Settings app and now cannot reach Accessibility — recover over adb:

```bash
adb shell pm clear dev.vcretu.applocktv                          # wipe PIN and lock list
adb shell settings put secure enabled_accessibility_services ""  # stop the service
```

Failing that: uninstall the app, or factory reset.

## Tests

```bash
./gradlew :app:testDebugUnitTest
```

35 tests covering the parts worth covering on the JVM: PIN hashing and verification, the backoff
schedule (including clock tampering and reboot), the settings auth token, and the unlock/grace
state machine.

## Verified on hardware

Run end to end on a Chromecast HD (Google TV, API 34):

- Accessibility overlay blocks a locked app — `blocking <pkg> with accessibility overlay`, no
  activity fallback needed on this firmware.
- Remote input reaches the wheel through the service key filter; the app underneath gets nothing.
- Correct PIN unlocks in place; `BACK` cancels to the home screen.
- Grace period holds: relaunching within 30 s does not re-prompt, later does.
- Backoff holds: 5 wrong PINs start a 30 s cooldown, during which even the correct PIN is
  refused and the failure count stops rising.
- Settings screen requires the PIN.
- PIN check costs ~600–900 ms, off the main thread.

Two behaviours worth knowing:

- Screenshots of the lock screen come out blank. `LockActivity` sets `FLAG_SECURE` on purpose, so
  the PIN screen cannot be captured or screen-recorded.
- Launching a locked app can log `blocking` twice, because the launcher briefly takes the
  foreground mid-launch. The overlay is torn down and re-added; the end state is correct.
