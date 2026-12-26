# Google Play Data Safety and Declarations (draft)

Use this as a worksheet when filling in the Play Console forms. Google's definitions take precedence. Recheck the form against the current Play Console help pages before submitting.

Key Play definitions used below:
- "Collected" means data is transmitted off the device to the developer or a third party. Data that stays on the device is not "collected."
- "Shared" means transferred to a third party.

## 1. Data collected and shared

Find My Phone by Sound itself collects no personal data. Microphone audio is processed on the device in real time and never stored or transmitted. The only audio kept is the user's own custom-sound samples (up to 3), stored in app-private storage on the device. Sensitivity settings, the custom samples and cached state stay on the device. The Google AdMob SDK (ads) collects some data on the device. Answer as follows, following Google's AdMob data-disclosure guidance:

| Data type (Play category) | Collected | Shared | Purpose | Notes |
|---|---|---|---|---|
| Device or other IDs (advertising ID) | Yes | Yes | Advertising or marketing | Collected and shared by AdMob for ads and measurement. Resettable by the user in Android settings. |
| Approximate location | Yes (AdMob, derived from IP address) | Yes | Advertising or marketing | Ad SDK only. The app itself does not use location. |
| App interactions | Yes | Yes | Advertising or marketing | Ad interactions as reported by AdMob. |
| App info and performance (diagnostics) | Yes | Yes | Analytics, advertising or marketing | Crash and diagnostic data as reported by AdMob or the Google SDKs in the build. Confirm against the final SDK list. |

Data NOT collected by the developer:
- Microphone audio. It is processed on the device in real time and never stored (except the user's 3 custom samples, which stay on the device) and never sent anywhere or shared.
- Listening state, alarm history, sensitivity settings and the custom samples (stored only on the device).
- Contacts, messages, photos, files, and installed apps.
- Personal info, account info, financial info, health info.
- Purchase details (Google Play Billing processes the "Remove ads" purchase; the developer does not receive payment details).

Declare "No" for the developer collecting personal info or audio. Declare the ad SDK data above, because it is collected by a third-party SDK integrated in the app. Recheck the "Audio" category answer: the app does not transmit audio off the device, so it is not declared as collected.

## 2. Data encrypted in transit

Answer for the data the app transmits off the device: "Yes, all data is encrypted in transit." Confirm that AdMob and Play Billing endpoints are called over HTTPS before submitting. If any endpoint is plain HTTP, change the answer.

## 3. Data deletion

- Users can delete their custom-sound samples in the app at any time, and stop or reset sensitivity settings.
- Uninstalling the app removes its data on the device, including the custom samples and settings.
- Developer-side deletion: not applicable, because the developer does not store user data. Advertising data is handled by Google under its own policies, and users can reset or delete their advertising ID in Android settings.

## 4. Account

- Does the app allow account creation? No.
- Does the app provide a way to request account deletion? Not applicable. No accounts exist.

## 5. Play Console declarations

### Ads declaration

- Does the app contain ads? Yes.
- Ads are shown through Google AdMob: a banner on some screens and an occasional full-screen interstitial after settings changes. Ads are never shown on the alarm screen.
- Google UMP consent is used where required.

### Target audience and content

- Suggested target age group: 13 and over (general audience).
- Do not designate the app as primarily directed at children. Do not opt into the Designed for Families program.
- Keep AdMob child-directed treatment set to "no" (not child-directed).

### In-app purchases

- Contains in-app purchases: Yes. One-time "Remove ads" purchase through Google Play Billing.

### Permissions declared and used

- RECORD_AUDIO: listen for whistles, claps and custom sounds on the device.
- FOREGROUND_SERVICE_MICROPHONE: run the listening service in the foreground while listening is on (see section 8).
- POST_NOTIFICATIONS: show the persistent listening notification with Stop and Pause 1 hour actions, and alerts when listening has stopped or the microphone is unavailable.
- VIBRATE: vibrate during the alarm.
- WAKE_LOCK: keep the listening service and the alarm running while the screen is off.
- RECEIVE_BOOT_COMPLETED: restore the listening service after a reboot if the user had it on. Confirm this behaviour in the build before submitting, and remove the permission if it is not used.
- USE_FULL_SCREEN_INTENT: show the full-screen "Found it!" alarm screen (see section 8).
- INTERNET: load ads and ad consent, and process the "Remove ads" purchase.
- Billing (com.android.vending.BILLING): "Remove ads" purchase.
- Added by libraries in the merged manifest (verify in the release build): AdMob advertising-ID permissions. Declare the Advertising ID in Play Console's Ads ID question as used for advertising.

Not used, and must not be declared:
- Camera, location, contacts, storage and media permissions.
- MANAGE_EXTERNAL_STORAGE ("All files access") and QUERY_ALL_PACKAGES.

Check the merged manifest before submission. If any "not used" permission is present, remove it or justify it.

## 6. Permissions rationale (for the Play Console and reviewers)

- Microphone (RECORD_AUDIO, foreground microphone service): the core function. The app listens for whistles, claps and the user's own recorded sound, only after the user starts listening. Audio is processed on the device, never stored (except the user's own samples) and never sent anywhere.
- Notifications: the persistent notification shows the listening state and gives Stop and Pause controls.
- Vibrate, wake lock and full-screen intent: part of the alarm, which the user triggers by sound or can stop at any time.
- Boot completed: restores listening after a reboot, only if the user turned it on.
- Internet: ads and the one-time purchase. The listening and alarm features work without the internet.
- Billing: the one-time "Remove ads" purchase.
- No location, contacts, camera, storage or media permissions.

## 7. Store listing requirements

- Privacy policy URL: the published version of PRIVACY_POLICY.html. Fill in [CONTACT EMAIL] and [EFFECTIVE DATE] first. It must state the microphone processing and the custom-sample storage described above.
- App access: no login needed; all features are available without an account.
- Ads: declared (see above).
- Contact details: use the placeholder contact address (support@example.com) until the real one is set.

## 8. Permissions declaration

### Foreground service type: microphone

Play requires a declaration for foreground services with a microphone type.

- Service type: microphone. Used for the listening service.
- Core functionality: listening for whistles, claps and the user's custom sound is the app's primary purpose. The listening service runs only after the user starts it, shows a persistent notification, and stops when the user taps Stop. Pause 1 hour releases the microphone; the service stays running so it can resume by itself. The user can also start and stop it from a Quick Settings tile (starting opens the app first).
- Demo video note: record a short screen capture (under 2 minutes) showing the user tapping Start listening, the persistent notification appearing, a whistle or clap triggering the alarm, and the Stop action in the notification. Upload it as the demo video in the declaration. Do not show private data or real ads in the video.
- Describe in the form that audio is processed on the device in real time and is not stored or sent off the device, except the user's own 3 custom samples, which stay in app-private storage.

### Full-screen intent (USE_FULL_SCREEN_INTENT)

Play requires a declaration when the app uses the full-screen intent permission.

- Use: the alarm. When the alarm triggers, the app shows its full-screen "Found it!" screen with a large stop button, so a phone that is lying face down or in a bag still shows the alarm.
- Scope: used only for the alarm screen. It is not used for ads, promotions or general notifications.
- Demo video note: include the alarm screen in the same demo video, showing the full-screen "Found it!" screen appearing from a locked phone and the stop button.
- If Play does not accept the use case, switch the alarm screen to a high-priority notification with a full-screen action and remove the permission.
