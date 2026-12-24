# Aperture Launcher

English · [日本語](README.ja.md)

An Android home screen built around **one-handed app discovery**: pull open an alphabet index from either side, keep dragging to a letter, then find the app. It combines a vertical app list, on-device Japanese reading search, and a customizable glass renderer.

**Version 0.4.2 · Android 8.0+ · MIT (original code)**


[![Android CI](https://img.shields.io/badge/Android%20build%20%26%20lint-passed-brightgreen)](https://github.com/dodode725/ApertureLauncher/actions/runs/51562036204) — [Verified source commit `47ded8d` (2026-12-24)](https://github.com/dodode725/ApertureLauncher/actions/runs/51562036204). Device execution not covered.

## What it offers

- **One-handed A–Z navigation:** swipe from either side in empty space, then move up and down without lifting your finger.
- **App search:** Japanese labels, kana and romanized readings (e.g. `dentaku` finds 電卓, Calculator). Readings use an on-device Kuromoji dictionary and may be imperfect for proper nouns.
- **Home customization:** change the clock, favorites, wallpaper, five glass themes and optical settings in Glass Lab.
- **Per-app actions:** swipe an app row or long-press it for app info, favorites, hide/restore and other supported actions.
- **Optional notification previews:** after you explicitly grant Android notification access, an app's action panel can show its notification titles and text. No previews while the device is locked; secret notifications are excluded. The system permission can be revoked in Android Settings.

The app's interface is currently primarily Japanese. See [Japanese instructions](README.ja.md) for screen labels and detailed gestures.

## Try it without replacing your home screen

1. Build the debug APK below, then open Aperture Launcher from your existing launcher like a normal app. Do not select it as the default Home if you are only evaluating it.
2. Swipe sideways in an empty area, drag the visible A–Z index, and tap an app row to open it. Swipe diagonally to search.
3. In `壁紙とガラス` (Wallpaper and glass), use `写真を選ぶ` (Choose photo) for a local image. Glass Lab lets you adjust its optics; select `操作 → ホームのガラスに適用` to use the preset on Home.
4. To use it as your home screen, choose `既定のホーム` (Default Home) in `操作と設定` (Controls and settings). You can switch back to your previous launcher in Android's default-app settings.

**Existing installation:** application ID `jp.aperture.launcher`; 0.4.2 uses version code `10`. A new debug signature may not match an older APK. Do not uninstall your current launcher merely to install this one; app data may be lost. The current public source is a preview, not a Google Play release.

## Glass rendering

Android 13+ (API 33) uses AGSL for the supported refraction path, and Android 12 uses the RenderEffect-based fallback where supported. Older Android versions use a simpler rendering path. The refractive surface samples a photo selected within the app; system wallpaper mode uses transparency and highlights rather than direct access to wallpaper pixels. No system-wide compositor or screen-capture overlay is required.

Developers who want just the glass renderer can explore [ApertureGlass](https://github.com/dodode725/ApertureGlass), a separate Android library extracted from the same renderer lineage. This launcher currently embeds its own rendering code; it does not consume that project's AAR.

## Build from source

Requirements: JDK 17 (or 21), Gradle 8.9 and Android SDK Platform 35. The public snapshot does not include the binary Gradle Wrapper; install Gradle 8.9 or open the project in Android Studio.

```bash
gradle :app:assembleDebug :app:lintDebug
```

- APK output: `app/build/outputs/apk/debug/app-debug.apk`
- Min SDK: API 26 (Android 8.0); compile/target SDK: 35.
- Compose, Kotlin and the Android Gradle Plugin supply the UI/build toolchain. Japanese reading extraction uses Kuromoji/IPADIC.

## What has actually been tested

The historical **0.4.2 debug build** was checked on a Galaxy S26 (SM-S942C, Android 17) on 6 December 2026. ADB-driven checks covered app-row actions, favorites, A–Z and hidden-app restoration, the photo picker, live home preview, search state retention and entry to notification-access settings. At that time, `assembleDebug` and `lintDebug` succeeded (0 lint errors, 7 warnings). Details and earlier-version tests are recorded in [PERFORMANCE.md](PERFORMANCE.md).

This evidence does not establish bit-identical public builds or performance for the exact public checkout. 0.4.2 FPS, sustained battery usage, broad device compatibility and TalkBack traversal remain unverified. Earlier-version FPS measurements are not benchmarks of this release.

## Privacy and feedback

The source manifest does not declare Internet access. Search uses the local dictionary, photos selected by the user are kept in app storage, and setting the system wallpaper requires a separate confirmation. Notification access is optional and uses Android's settings screen. A launcher handles sensitive information by design; review the source, and grant only the permissions you want.

Found an issue? [Report it](https://github.com/dodode725/ApertureLauncher/issues/new) with Android version, launcher version, expected behavior and reproducible steps. Redact notification content, app names and personal wallpaper before attaching screenshots. Contributions and reproducible device-test results are welcome.

## More

- [Architecture](ARCHITECTURE.md) · [Rendering](GLASS_RENDERING.md) · [Glass parameters](GLASS_PARAMETERS.md)
- [Technical research](TECHNICAL_RESEARCH.md) · [Validation and historical benchmarks](PERFORMANCE.md)
- [MIT license](LICENSE) for original project code; fonts and dependencies retain their individual terms. [Third-party notices](THIRD_PARTY_NOTICES.md) · [License details](LICENSE-NOTES.md)
