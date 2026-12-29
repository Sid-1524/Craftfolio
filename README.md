# Craftfolio

Craftfolio is an experimental Android app that brings PDF, document, spreadsheet, and presentation workflows together under one home screen. It combines adapted PdfCraft, WordCraft, and GridCraft Android components with a DeckCraft-based presentation bridge.

> **Development build:** this project is incomplete and is not ready for production or release. It has been smoke-tested on an Android emulator, not comprehensively validated on physical devices or against all document formats.

## What works today

- One Craftfolio launcher, a shared file picker and recent-files list, and direct routing to the appropriate editor within the app.
- An in-app document scanner with a live edge guide, perspective crop, multiple pages, filter previews, and PDF export; text recognition requires the OCR models.
- PDF viewing and editing, document and spreadsheet editing, and opening files through Android's supported intents. Capabilities and format fidelity depend on the upstream engines.
- Basic presentations: open PPT/PPTX, edit supported slide text and formatting, insert pictures and simple charts, delete supported slide objects, and save a PPTX copy.

Presentation support is **not** equivalent to the desktop DeckCraft app. Imports can lose content; read warnings, keep backups and review a saved copy. On-slide text editing and formatting support top-level, unrotated text objects; grouped, rotated, locked or otherwise complex objects may be unavailable. Chart insertion supports a single series, and the current object list can delete supported top-level objects but cannot edit existing chart data. Legacy PPT files are imported and saved as PPTX, not overwritten as PPT. Presentation auto-recovery is not implemented. Scanner edge detection and camera performance vary by device; review the crop and check the saved PDF.

## Get the source

The four upstream repositories are pinned Git submodules and are needed for the Rust engines and build assets. Clone the entire workspace with:

```sh
git clone --recurse-submodules https://github.com/Sid-1524/Craftfolio.git
cd Craftfolio
```

If you already cloned without submodules, run `git submodule update --init --recursive`. See [integration notes](CRAFTFOLIO-INTEGRATION.md) for the pinned revisions.

## Build the Android app

Prerequisites:

- JDK 17; Android SDK Platform 37 and NDK `29.0.14206865`.
- Rust 1.99 with the `aarch64-linux-android` target and `cargo-ndk` 4.1.2.
- An Android SDK location configured through `ANDROID_HOME` or `craftfolio/android/local.properties`.
- Network access for Gradle, Rust dependencies, and any build-time assets required by the upstream projects.

From `craftfolio/android`, run `./gradlew assembleDebug` on macOS/Linux or `gradlew.bat assembleDebug` on Windows. The debug APK is produced at `craftfolio/android/app/build/outputs/apk/debug/app-debug.apk`. The default build targets **arm64-v8a** and Android 10 (API 29) or later; it is a debug build, not a signed production release. The initial native builds can take considerable time and disk space.

Run the Android unit tests with `./gradlew :app:testDebugUnitTest` (or `gradlew.bat :app:testDebugUnitTest` on Windows). Run the presentation bridge tests with `cargo test --locked` from `craftfolio/deck-bridge`. For x86_64 emulator builds, supply `-Pcraftfolio.abi=x86_64 -Ppdfcraft.abis=x86_64 -Pgridcraft.abis=x86_64 -Pwordcraft.abis=x86_64` to Gradle.

`craftfolio/build-local.ps1` describes the original developer's optional local `.tools` layout; it is not required for a normal installation and should be adapted to your machine.

## Project layout

- `craftfolio/android/` — Android app, shared home, and adapted editor modules.
- `craftfolio/deck-bridge/` — Rust and UniFFI bridge for presentation import, rendering, and export.
- `craftfolio/third-party/` — copies of upstream licenses and notices.
- `pdfcraft-android/`, `gridcraft-android/`, `wordcraft-android/`, `deckcraft/` — pinned upstream Git submodules.

## Acknowledgements and licenses

Craftfolio builds on [PdfCraft Android](https://github.com/bearcraft-studios/pdfcraft-android), [GridCraft Android](https://github.com/bearcraft-studios/gridcraft-android), [WordCraft Android](https://github.com/bearcraft-studios/wordcraft-android), and [DeckCraft](https://github.com/storytold/deckcraft). Thank you to their maintainers and contributors. See [ACKNOWLEDGEMENTS.md](ACKNOWLEDGEMENTS.md), [NOTICE](NOTICE), and the corresponding upstream notices and attribution files for details of code, icons, fonts, models, and other third-party material.

The integration's original code is offered under the MIT License or Apache License 2.0, at your option; see [LICENSE-MIT](LICENSE-MIT) and [LICENSE-APACHE](LICENSE-APACHE). Upstream and third-party materials retain their own copyright notices and license terms. Names, logos, and trademarks are not automatically licensed by the code licenses. This project is not represented as an official upstream release or endorsement.
