# Minimal Watch Face

[<img src="https://play.google.com/intl/en_us/badges/images/generic/en_badge_web_generic.png"
      alt="Download from Google Play"
      height="80">](https://play.google.com/store/apps/details?id=com.eamo5.minimalwatchface)
[<img src=".github/assets/direct-apk-download.png"
      alt="Direct apk download"
      height="80">](https://github.com/Eamo5/MinimalWatchFace/releases/latest)

Minimal Watch Face offers a sleek, customizable design for Wear OS. Enjoy a distraction-free experience with an intuitive, clean interface. Perfectly blending style, functionality, and efficiency for your smartwatch.

## Screenshots

| <img src=".github/assets/watchface.png" alt="Watch Face"> | <img src=".github/assets/complications.png" alt="Watch Face Complications"> | <img src=".github/assets/settings.png" alt="Watch Face Settings"> |
| --------------------------------------------------------- | --------------------------------------------------------------------------- | ----------------------------------------------------------------- |

## Minimalist Design

A clean and customizable design that balances simplicity with functionality, providing a distraction-free experience. The minimalist aesthetic seamlessly adapts to any style, making it both practical and versatile.

## Customizable Display

Personalize your watch face with various color themes, complications, and optional information like the current weather or battery percentage.

## Modern, Performant & Efficient

Built using Google's watch face format, the watch face was designed from the ground up with a core focus on maximizing performance and battery efficiency.

## Watch Faces

This project builds several watch faces. Each one is a separate app that can be installed alongside the others.

| Watch face | Layout                                                  | Application ID                       |
| ---------- | ------------------------------------------------------- | ------------------------------------ |
| `classic`  | Single line clock with complications above              | `com.eamo5.minimalwatchface`          |
| `material` | Stacked hours and minutes with complications either side | `com.eamo5.minimalwatchface.material` |

To add a watch face:

1. Add its name and application ID suffix to `watchFaces` in `watchface/build.gradle.kts`.
2. Create `watchface/src/<name>Wear<version>/res/raw/watchface.xml` for each Wear OS version it supports (4, 5 or 6).
3. Add its `app_name` and `watch_face_preview.png` under `watchface/src/<name>/res`.

Building, validation and CI pick it up automatically. For example, `./gradlew watchface:assembleMaterialWear6Debug` builds a single version.
