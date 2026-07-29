# AppLock TV

PIN-locks the Android TV apps you choose. Everything is driven with the remote — four digit
slots, `▲▼` to change a digit, `◀▶` to move, `OK` to confirm. Entered digits are masked.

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
| Shoulder surfing | Entered digits render as `●`. The one slot being dialled shows its digit for 800 ms and is then masked — a wheel is unusable if you cannot see what you are turning to, but nothing you already entered stays on screen. Digits typed on a numeric remote are never echoed at all. `FLAG_SECURE` on the lock activity blocks screenshots and screen recording. There is no public API for the Google TV system PIN pad: `com.android.tv.settings`' parental-control dialog is internal, and `KeyguardManager.createConfirmDeviceCredentialIntent()` authenticates the TV's screen lock rather than an app PIN — and Chromecast devices generally have no screen lock configured. |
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

### Signing

Signing comes entirely from repository secrets, so no keystore is ever committed. Four secrets
drive it; all are already configured on this repository:

| Secret | Meaning |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | base64 of the keystore file |
| `ANDROID_KEYSTORE_PASSWORD` | keystore password |
| `ANDROID_KEY_ALIAS` | key alias (`applock`) |
| `ANDROID_KEY_PASSWORD` | key password |

The keystore is PKCS12, RSA 4096, valid 10 000 days, with certificate
`CN=AppLock TV, OU=yourlogarithm, O=yourlogarithm, C=RO` and SHA-256 fingerprint:

```
83:F9:D8:C2:A2:41:1C:D0:3E:EC:30:EF:ED:DD:14:F9:57:79:84:F1:31:5B:BE:C9:B4:B7:C1:15:94:4D:02:5D
```

The file itself lives at `release.keystore` in the working tree with its passphrase in
`release-signing.txt`; both are gitignored. **Back them up off this machine.** Losing them means
no future build can upgrade an installed copy in place — Android refuses an update signed by a
different key, so the only way out would be uninstall and reinstall, wiping the PIN and lock list.

If the secrets are ever removed, the release workflow still succeeds but produces an **unsigned**
APK and says so in the release notes.

To reproduce a signed build locally:

```bash
export ANDROID_KEYSTORE_PATH="$PWD/release.keystore"
export ANDROID_KEYSTORE_PASSWORD='<from release-signing.txt>'
export ANDROID_KEY_PASSWORD="$ANDROID_KEYSTORE_PASSWORD"
export ANDROID_KEY_ALIAS=applock
./gradlew assembleRelease -PappVersionName=1.0.0 -PappVersionCode=1
```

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
  com.yourlogarithm.applock/com.yourlogarithm.applock.service.AppLockAccessibilityService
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
adb shell pm clear com.yourlogarithm.applock                          # wipe PIN and lock list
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

Run end to end on a Chromecast HD (Google TV, API 34), under the app's previous package name and
before digit masking was added — the blocking, grace and backoff paths are unchanged by either:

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
