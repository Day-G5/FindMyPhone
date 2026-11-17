# Design Briefs

Visual identity: original. Primary color deep indigo. Keep the look simple, flat, and recognizable at small sizes. The app is about sound and finding a phone, so the imagery should suggest sound waves and a ringing phone. Do not imitate the logos, icons, color schemes, or layouts of any other finder, alarm or converter app. Use only original shapes and the Find My Phone by Sound name.

Suggested palette:
- Primary: #2A2D6B (deep indigo)
- Dark indigo for contrast: #1B1D48
- Light surface: #F3F3FA
- Accent (use sparingly, for the alarm and stop states): #FF6B4A (alert coral)
- Text on light: #151628

## 1. Adaptive app icon

Deliverables:
- Store icon: 512 x 512 px PNG, 32-bit, no transparency, no rounded corners (Play applies its own mask).
- Adaptive icon layers for Android: foreground and background, each 432 x 432 px canvas, with the artwork inside the 288 x 288 px safe zone at the center.
- Monochrome layer for themed icons (Android 13+): single-color silhouette of the foreground, 432 x 432 px.

Concept:
- Background layer: solid indigo #2A2D6B, or a very subtle flat gradient to #1B1D48.
- Foreground layer: a simple original mark, such as a small phone silhouette with two or three concentric sound arcs beside it, the innermost arc in coral. Keep it to 2 to 3 shapes.
- Avoid: literal bell or siren icons that match common alarm apps, generic magnifying glasses, microphone glyphs that look like a voice recorder, and any shape close to a well-known finder icon.

Checks:
- Readable at 48 px.
- Works as a single-color monochrome silhouette.
- Passes a test in circle, squircle, and square masks.

## 2. Feature graphic

- Size: 1024 x 500 px, PNG or JPG, no transparency.
- Text: "Find My Phone by Sound" and a short line: "Whistle, clap or play your own sound."
- Layout: indigo background, the icon mark at left, a stylized phone with sound arcs at right with a coral accent.
- Keep important content away from the edges (at least 40 px margin).
- Do not include Play badges, price text, or claims like "finds any phone", "works when powered off", "guaranteed battery life" or "100% accurate."

## 3. Phone screenshots (4 to 6 required, 1080 x 1920 px or 1080 x 2400 px)

Each screenshot should use the real app UI with a caption bar at the top. Captions are short, plain, and accurate.

1. Caption: "Whistle, clap or play your own sound." Screen: the home screen with the Start listening control and the three sound types (whistle, claps, custom sound) visible.
2. Caption: "Check what the microphone hears." Screen: the Test screen with the live level meter moving and a sensitivity slider visible.
3. Caption: "Record up to 3 sounds of your own." Screen: the record sample screen with one sample saved and the record and delete controls visible.
4. Caption: "Found it! Tap stop when you have the phone." Screen: the full-screen "Found it!" alarm screen with the large stop button and the countdown or auto-stop time visible.
5. Caption: "Set sensitivity for each sound." Screen: the settings screen with per-mode sensitivity sliders and the auto-stop time setting.
6. Caption: "Help for ColorOS and MIUI phones." Screen: the battery help screen with its step-by-step list, shown as text with no third-party logos.

Style rules:
- Caption text: dark text on a light surface (#F3F3FA) or white text on indigo (#2A2D6B). Minimum 48 px font on the 1080 px wide canvas.
- Use the same caption position and device frame on all screenshots.
- Use sample values only. Do not show a real phone name, contact, location, recording or personal data.
- Do not show ads in screenshots, and do not show the alarm screen with an ad.
- Do not show third-party app names, logos, product brands, or competitor comparisons. Phone maker names may appear only as text in the battery help screen, with no logos.

## Accessibility notes for all assets

- Text contrast must meet WCAG AA (4.5:1 for body text, 3:1 for large text).
- Do not rely on color alone to communicate state. For example, the listening state, the stop button and the "Found it!" screen must use an icon or words, not only color.
- The alarm screen's stop button must be at least 48 dp and labelled for screen readers.
