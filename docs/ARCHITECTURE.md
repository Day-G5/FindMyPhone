# Architecture

Single-module Android app (Kotlin, Compose, minSdk 26). Manual DI (`AppContainer`), no ViewModels, no navigation library, no
ML runtime. All signal processing is plain Kotlin with no Android imports, so JVM unit tests drive it with synthetic audio.

```
com.dextral.findphone
├── FindPhoneApp / AppContainer     lazy singletons: Prefs, SampleStore, BillingManager, AdsManager
├── MainActivity                    edge-to-edge, billing + UMP consent, hosts AppRoot (screen enum, back handling);
│                                   singleTop, takes "start listening" requests from notifications and the tile
├── AlarmActivity                   "Found it!" over the lock screen; STOP; no ads
├── audio/   (pure JVM, tested)
│   ├── Fft.kt                      radix-2 FFT, Hann window
│   ├── Params.kt                   16 kHz / 512-sample hop; Sensitivity (slider 0-100 -> thresholds)
│   ├── WhistleDetector.kt          1-4 kHz dominant narrow peak, pitch continuity, duration
│   ├── ClapDetector.kt             4 ms energy onsets + spectral flatness + fast decay
│   ├── ClapSequence.kt             N claps within 1.5 s (timing window)
│   ├── CustomSound.kt              Mfcc, Dtw, Segmenter (trim), CustomSoundMatcher
│   ├── DetectionEngine.kt          noise floor + energy gate + the three detectors + segment capture
│   └── SilenceMonitor.kt           10 s of exact zeros = the microphone is muted or taken by another app
├── service/
│   ├── DetectionSession.kt         AudioRecord thread -> engine; ListenState (run/ringing/live) shared with the UI
│   ├── ListenService.kt            microphone foreground service, notification, pause/resume, alarm orchestration
│   ├── AlarmController.kt          AudioTrack/MediaPlayer on USAGE_ALARM, torch blinking, vibration, auto-stop
│   ├── ListenTileService.kt        Quick Settings tile (starting goes through MainActivity)
│   └── BootReceiver.kt             optional resume after reboot
├── data/   Settings, Prefs (SharedPreferences -> StateFlow), SampleStore (the user's 3 samples, private files), QuietHours
├── permissions/ PermState, hasMic/notificationState, settings intents: the only place that reads permission state
├── ads/ billing/                   AdMob + UMP, interstitial frequency cap; Play Billing "remove ads" (copied from UnitConverter)
└── ui/     AppRoot, HomeScreen, TestScreen, SamplesScreen, SettingsScreen, BatteryScreen, PermissionUi
```

## Audio pipeline and CPU budget

`AudioRecord` (MIC, 16 kHz mono PCM16) is read in 512-sample blocks (32 ms, about 31 wake-ups/s). Per block:

1. RMS and an adaptive noise floor (falls fast, rises over ~15 s so steady noise stops opening the gate). Cost: ~1 k multiplies.
2. **Energy gate** (open when RMS > 3x floor and above an absolute minimum from the sensitivity, 256 ms hold). While closed,
   the whistle FFT and the custom-sound capture do nothing. Quiet rooms cost almost nothing.
3. **Clap** onset detection runs on every block regardless of the gate (4 ms sub-block energies only); an FFT (256 points) is only
   taken at an onset candidate.
4. **Whistle**: 1024-point FFT every 32 ms, only while the gate is open.
5. **Custom sound**: audio is collected while the gate is open; when the gate closes, a 0.25-3 s segment is trimmed, MFCC'd and
   DTW-matched against the 3 templates (tens of ms on a low-end CPU, once per sound, not continuously).

True duty-cycling of the microphone itself was rejected: it would miss claps and the start of whistles. The microphone is released
only during "Pause 1 hour".

### Whistle
Hann-windowed 1024-point FFT. A window counts when the strongest bin in 1-4 kHz carries at least `peakRatio` (25-60%, from the
slider) of the 100 Hz-7.5 kHz energy within +-3 bins, the level is above the minimum, and there is no strong component at half the
frequency (voice harmonics). Consecutive windows whose parabolic-interpolated pitch moves under 300 Hz per hop form a run
(one dropout tolerated); a run of 320-500 ms triggers. After a trigger it waits for the whistle to stop (no machine-gun retriggers).

### Clap
Sub-block energy must exceed (attackRatio)^2 x the mean of the previous 24 ms (attack 5-16x from the slider) and a minimum level;
the 256 samples around the onset must be noise-like (spectral flatness over 300 Hz-6 kHz >= 0.12, rejecting tones and voiced
speech); 36-48 ms later the energy must have decayed below 25% (rejects sustained sounds). `ClapSequence` then requires 2 (or 3)
claps within 1.5 s, ignoring detections closer than 120 ms (echo).

### Custom sound: MFCC + DTW, not YAMNet
Chosen because: (1) the user's own sound or phrase is by definition not in YAMNet's 521 classes; an embedding + cosine similarity
would match "speech" rather than "this phrase", while DTW over MFCCs matches the specific temporal pattern from just 3 examples;
(2) no model asset or TFLite runtime: YAMNet is ~4 MB plus ~2-5 MB of native runtime per ABI and 1 s inference windows,
which is heavy for continuous use on a Helio P35 class phone, while MFCC+DTW runs only on gated segments and adds zero APK size;
(3) fully offline and inspectable, easy to unit test. Cost: it is speaker/sound dependent and weaker against noise, mitigated by
cepstral mean normalisation, a 40 dB mel floor (so background noise in empty bands matters little), calibration from the spread
of the 3 templates (threshold = mean pairwise template distance, at least 1.5 and at most 3.5, times a sensitivity factor
1.15-2.4; the cap stops one bad recording from making unrelated sounds match) and a length-ratio constraint. YAMNet as a
second check for whistle/clap was also skipped: the DSP detectors are cheap and the size/CPU budget is better spent elsewhere.
It could be added later behind the same `DetectionEngine` interface.

Recording a sample rejects clips that are too quiet/short, clips with no quiet moment around the sound (steady background noise),
and clips that are too far from the nearest existing sample (a different sound). This keeps the template set consistent, which
is what the calibration above relies on.

Features: 16 ms hop, 32 ms Hann frames, pre-emphasis 0.97, 24 mel bands (100 Hz-7 kHz), 12 cepstra (c1-c12), per-utterance mean removal.
DTW: Euclidean frame distance, Sakoe-Chiba band, normalised by n+m; the mean of the best two template distances is compared.

## Service and Android rules

- `ListenService` has `foregroundServiceType="microphone"`. Since Android 11 a microphone FGS may only start while the app is
  visible (or from a user-tapped notification), so `ListenService.start` is called only from the Start button (or the
  tap-to-resume notification that opens the app). If `startForeground` or the first `AudioRecord` fails, the service reports
  why in `ListenState.error` and shuts down: the home screen shows the reason next to the Start button, because a silent
  failure is indistinguishable from "the user never pressed Start".
- **Boot:** Android 9-10 can start it from `BOOT_COMPLETED` directly. Android 11+ cannot (and Android 14 throws for microphone FGS from
  boot), so `BootReceiver` posts a "Tap to resume listening" notification; the user must open the app once after each reboot, which
  resumes listening by itself. That path does not depend on the notification, so it still works when notifications are denied.
- The notification offers Stop and Pause 1 hour (pause releases the mic and sets an `AlarmManager.setAndAllowWhileIdle` timer that resumes
  from within the running service; Resume now is the same path). A partial wake lock (optional) keeps the CPU running with the screen off.
- Settings changes (modes, sensitivities) restart the session inside the running service, so the Test screen sliders act live.
  A trigger posted by a session that has since been stopped or replaced is ignored, so a restart cannot ring the alarm.
- If the microphone stream fails (some phones drop it when the alarm starts, or another app takes it), the service rebuilds
  the session and never gives up, because it could not be started again from the background. `MicRetryPolicy` retries after
  1 s, then every 5 s, then every 15 s; from the third failure the notification and home screen say the microphone is
  unavailable, and after a minute a separate notification alerts the user once. It recovers once a session has run for 5 s.
- A start nobody is watching (boot on Android 10 and below, or the system bringing back a killed service) that fails posts the
  "Tap to resume listening" notification.
- "Pause 1 hour" releases the microphone and the wake lock. The resume alarm is inexact, so listening may come back a few
  minutes late on a sleeping phone.
- The alarm preview in Settings and sample playback mute detection while they play, so they cannot set off the real alarm.
- A microphone that opens but delivers only digital silence (privacy toggle, or another app on Android 10+) is shown as
  unavailable after 10 s, with the same one-off alert after a minute.
- Detection is ignored while the audio mode is not normal (ringing, phone or internet call) and during quiet hours. The
  microphone stays open in both, because a released microphone service could not reliably take it back from the background.
  An app that leaves the audio mode stuck would keep detection off.
- When charging/screen-on skipping applies, or while ringing, audio is read and discarded and the engine reset.

## Staying on

The intended use is "leave it listening until I lose the phone", so listening is continuous by design: no timeout on the microphone
foreground-service type, `START_STICKY`, an optional partial wake lock (on by default) and the skip-when-charging/screen-on rules off by
default. Stop and Pause are the only things that end it, and `listeningWanted` records the user's intent so the app can restore it.

A microphone foreground service may only start while the app is visible, so there are exactly two moments the app can come back by
itself, and both are handled on `ON_RESUME`:

- The user asked to start (tapped Start, or a permission grant arrived late): `pendingStart`.
- A session died while the phone kept running (OEM battery killer, crash, system reclaim) and the user never pressed Stop:
  `listeningWanted` is still true. A stored boot counter tells this apart from a reboot, where the "resume after restart" setting
  (on by default) decides instead - a reboot is not a crash, and the setting has to stay honest.

Anything else (the app is force-stopped, or the service dies while the app is never opened again) cannot be recovered by the app:
Android will not let it start a microphone service from the background. A periodic `AlarmManager` nudge could only post a notification,
not restart listening, which is why there is none.

## Permissions

The microphone is the only thing that can stop the app working, and Android gives an app very little room to recover:
`shouldShowRequestPermissionRationale` is false both before the first request and after a permanent denial (two denials on
Android 11+, or "Don't ask again" on 6-10), and after that the system answers `denied` without showing anything at all. So:

- `PermState` (GRANTED / CAN_ASK / BLOCKED) is derived from the grant, `shouldShowRequestPermissionRationale`, and a persisted
  `micAsked`/`notifAsked` flag that distinguishes "never asked" from "blocked". The truth table is unit tested.
- The app explains the microphone before the system dialog (a Compose `AlertDialog`), and when the state is BLOCKED it never
  calls `requestPermissions` again: it offers the app settings plus an "Ask again" escape, because Android 11+ auto-resets the
  permissions of long-unused apps and can leave a stale "blocked" verdict behind.
- Permission state is re-read on every `ON_RESUME`; a start the user already asked for is completed as soon as the grant
  arrives, so granting in the system settings and pressing Back starts listening without another tap.
- `POST_NOTIFICATIONS` is asked for separately and only after listening starts: it is not needed to listen, only to see and
  stop it from the shade. On Android 12 and below notifications are a plain settings toggle, so the state there is either
  GRANTED or BLOCKED (see `NotificationManagerCompat.areNotificationsEnabled`).
- The home screen shows a card for every missing permission, and Settings -> Access repeats them. Full-screen intents (Android 14+)
  are a "special app access" the app cannot request, only link to, so that one is a plain card with a settings link rather than a
  request; without it the alarm still rings but cannot wake the screen over the lock screen.

## Alarm

`AlarmController` plays a synthesised siren/beeps/two-tone loop (`AudioTrack`, MODE_STATIC, looped) or a chosen alarm ringtone
(`MediaPlayer`) with `USAGE_ALARM`, so it follows the alarm volume, not the ring/media volume, and sounds in silent and vibrate mode.
Do Not Disturb: alarms pass through the default and "priority only" modes; "Total silence" and "Alarms off" mute them. The app does not
ask for DND access and does not try to override the user's rule. The torch uses `CameraManager.setTorchMode` (no camera permission), vibration
uses alarm attributes. The alarm stops after N seconds, from the notification, or from the "Found it!" screen.
That screen opens via a full-screen-intent notification (and a direct start on Android 9). Android 14+ may need the user to allow
full-screen intents (a Settings button is provided). Own-sound immunity: while `ListenState.ringing` and for 2.5 s afterwards audio is discarded.

## Ads and billing

Same pattern as UnitConverter: UMP consent, `AdsManager` (interstitial frequency cap: at least 2 settings changes and 5 minutes apart,
triggered only when leaving Settings after a change), a banner under every normal screen, `BillingManager` for `remove_ads`.
`AlarmActivity` never loads ads. Debug builds use Google test IDs.

## Testing

`./gradlew testDebugUnitTest`: `DetectorsTest` (FFT, whistle: steady/sweep/edges/noise/duration/out-of-band/speech/clap rejection; clap:
single, double, triple, too far apart, steady noise, tones, speech-like, slow-onset noise burst, whistle; gate and level meter;
sensitivity monotonicity), `ClapSequenceTest` (timing window), `CustomSoundTest` (DTW, matcher accepts repetitions, rejects other
sounds/noise/speech/tones, and finds the sound in a continuous stream via the engine).
