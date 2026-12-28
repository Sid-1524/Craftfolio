# Craftfolio Android development workspace

This is an unfinished integration. `android` contains a shared Android application and adapted PDF, spreadsheet and document editor modules; `deck-bridge` connects presentation import, export and slide rendering to DeckCraft. Presentation editing currently covers new slides and title/content placeholders; full DeckCraft editing and comprehensive device testing remain outstanding. The checkouts alongside `craftfolio` are required by the build for the Rust engines and their assets.

Craftfolio has one shared home for opening files, creating documents, and returning to recent files. The editors open directly within the same Android application and task; closing an editor returns to the shared home. To protect unsaved work, an external open request is blocked while another editor is active. Files opened through the home and successful document, spreadsheet, and presentation saves can appear in the shared recent list when access is available.

The Android project defaults to arm64-v8a. Build with a JDK 17, Android SDK 37, NDK 29.0.14206865, Rust 1.99 and cargo-ndk 4.1.2: run `gradlew assembleDebug` in `android`. Each editor builds its Rust native library and generates matching UniFFI bindings. The presentation bridge does the same. A first build downloads dependencies and can take considerable time and disk space. The `pdfcraft.abis`, `gridcraft.abis` and `wordcraft.abis` Gradle properties select the three editor ABIs; the application and presentation bridge are currently configured for arm64 only.

Run the bridge tests with `cargo test --locked` in `deck-bridge`. The presentation screen opens legacy PPT and PPTX, can create slides and edit placeholder text, and writes a new PPTX copy; it must not overwrite a PPT source with PPTX bytes. Imports can lose content: review their warnings before saving a copy. Changing placeholder text resets its formatting.

Upstream sources are distributed under MIT OR Apache-2.0; see `third-party` and each source checkout's NOTICE and asset attribution before redistributing. This development project has been smoke-tested on an Android emulator, but not verified for release or tested on a physical device.

For an x86_64 emulator, pass `-Pcraftfolio.abi=x86_64 -Ppdfcraft.abis=x86_64 -Pgridcraft.abis=x86_64 -Pwordcraft.abis=x86_64` to Gradle. Use the arm64 defaults for a phone. Presentation placeholder edits replace the placeholder's text formatting, and this development version has no presentation auto-recovery; save copies regularly.
