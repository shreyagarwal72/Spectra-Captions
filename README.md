# Spectra Captions

Optional on-device live captions add-on for **[Spectra](https://github.com/shreyagarwal72/Spectra)**.

> **Looking for the main app?** Download **Spectra** from [shreyagarwal72/Spectra/releases](https://github.com/shreyagarwal72/Spectra/releases). This repository is only the optional Captions add-on.

## What it does
- Provides on-device live captioning powered by local speech models (`CaptionModelStore`).
- Integrates directly with the main **Spectra** app via `CaptionControlReceiver`.
- Uses Spectra's Material 3 Expressive (`m3e/`) design components.

## Why a separate repo?
Keeping Captions in its own repository keeps main **Spectra** releases clean (one APK per release, no accidental add-on downloads) and lets Captions ship updates on its own schedule.

## Requirements
- Android device (`arm64-v8a` or `armeabi-v7a`)
- Main **[Spectra](https://github.com/shreyagarwal72/Spectra)** app installed

## Build from source
```bash
git clone https://github.com/shreyagarwal72/Spectra-Captions.git
cd Spectra-Captions
./gradlew assembleRelease
```

## License
Licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See [LICENSE](LICENSE).
