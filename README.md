# Find My Phone by Sound (working name)

Android app that rings your phone when you whistle, clap 2-3 times, or play/say a sound you recorded yourself.
Kotlin + Jetpack Compose, minSdk 26, target/compile SDK 37. Free with ads (AdMob banner + an interstitial after settings
changes, never on the alarm screen) and a one-time "Remove ads" purchase.

Package `com.dextral.findphone` and the name are placeholders (change `namespace`/`applicationId` in `app/build.gradle.kts`).

## Features

- Foreground service (type `microphone`) with a persistent notification: **Stop** and **Pause 1 hour** (pause releases the mic),
  also available on the home screen. If another app takes the microphone, the app says so and keeps retrying.
- Detection modes (pick any): **whistle** (FFT, sustained narrow peak 1-4 kHz for 0.3-0.5 s), **clap** (sharp broadband
  transients, 2 or 3 within 1.5 s), **my sound** (3 recorded samples, MFCC + DTW).
- Per-mode sensitivity slider; **Test** screen with a live level meter and detection lights (works while the service runs).
- Alarm: loud sound on the alarm stream (rings in silent/vibrate mode), blinking flashlight, vibration, full-screen "Found it!" with
  a huge STOP button, auto-stop after N seconds, ignores its own sound while ringing (+2.5 s cool-down).
- Options: not while charging, not while the screen is on, quiet hours, keep CPU awake, resume after reboot (on by default).
- Sounds are ignored during phone and internet calls. A warning appears if the microphone only delivers silence.
- Quick Settings tile to stop, resume or start listening.
- Recorded samples can be played back; "My sound" turns on by itself once all three exist.
- All text is in `res/values/strings.xml`, ready to translate (only English so far).
- Battery help screen for ColorOS / MIUI / etc. (battery optimisation, auto-start, lock in Recents).
- Permission handling that survives Android's rules: an explanation before the system dialog, a home-screen card for a missing
  permission, a direct link to the app settings once Android stops showing the dialog, and an automatic start when the user
  comes back from granting it. Notifications are asked for separately, after listening starts.

## Build

Windows (Git Bash). JDK and SDK are not on PATH; set them per shell:

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"
./gradlew testDebugUnitTest   # JVM unit tests (detectors, DTW, clap timing)
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

`local.properties` (git-ignored) holds `sdk.dir`. Release signing, real AdMob IDs and the privacy URL work exactly as in
UnitConverter: `keystore.properties` (git-ignored) for signing; `ADMOB_APP_ID`, `ADMOB_BANNER_ID`, `ADMOB_INTERSTITIAL_ID`,
`IAP_REMOVE_ADS_ID`, `PRIVACY_POLICY_URL` in `~/.gradle/gradle.properties`. Without them, release builds use Google test IDs
(`-PSTRICT_RELEASE=true` turns that into an error). `./gradlew bundleRelease` builds the AAB. Debug builds always use test IDs.

## Verified vs needs a device

Verified on the dev machine: 40+ JVM unit tests pass (whistle/clap/DTW/engine on synthetic signals: sine, sweeps, impulse trains,
noise, speech-like noise, clap timing window); `assembleDebug` succeeds.

**Not verifiable without a phone** (please test on the Oppo A12):
1. Real whistles/claps/voice through the actual microphone: thresholds were tuned on synthetic audio. Use the Test screen and the sliders.
2. Service survival with the screen off for 30+ minutes on ColorOS (follow the in-app Battery help); CPU/battery cost.
3. Alarm: volume, flashlight, vibration in silent mode; the full-screen "Found it!" over the lock screen (Android 9 opens it directly; 10+ uses a full-screen notification).
4. Pause/Resume, Stop from the notification, auto-stop, the ignore-own-alarm cool-down.
5. Custom sound: quality of matching with real recordings (recording needs the service stopped).
6. Boot resume (Android 9-10: automatic; 11+: tap the "Phone restarted" notification or just open the app), and resume after the
   service is killed in the background: start listening, let the OEM battery manager kill it, then open the app - it should come back
   by itself unless you pressed Stop. Consent form, ads, billing (needs a Play test track).
7. The "Found it!" screen over the lock screen: on Android 14+ check Settings -> Access says the full-screen alert is allowed, then
   ring it with the screen off. With the alert off the alarm still rings, vibrates and flashes, and the notification opens the screen
   when tapped.
8. Permissions: on a fresh install the explanation dialog appears before the system one; deny twice and the home card must offer
   "Open settings", and returning after granting must start listening on its own. Also check the Access tab, and that a phone
   with the microphone blocked shows the reason instead of doing nothing.

## Play notes

- Permissions: `RECORD_AUDIO`, `FOREGROUND_SERVICE(_MICROPHONE)`, `POST_NOTIFICATIONS`, `VIBRATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`,
  `USE_FULL_SCREEN_INTENT` (alarm use; needs a Play Console declaration), `INTERNET` (ads).
- A microphone foreground-service declaration (with demo video) is needed in Play Console. Data safety and listing text: `store/`.
  Policy: `PRIVACY_POLICY.html` (fill the placeholders and host it publicly).
- The alarm does not request Do Not Disturb access; DND "total silence"/"alarms off" mutes it by design.

Architecture: `docs/ARCHITECTURE.md`.
