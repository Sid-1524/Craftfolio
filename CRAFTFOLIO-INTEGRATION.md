# Craftfolio integration notes

The Android application lives in `craftfolio/android` and the presentation bridge in `craftfolio/deck-bridge`. The four source checkouts at the workspace root are pinned submodules and must be initialized before building.

## Upstream revisions

- [PdfCraft Android](https://github.com/bearcraft-studios/pdfcraft-android): `6873a87e0acecae61c0ac02422deb99e890abdf7`
- [GridCraft Android](https://github.com/bearcraft-studios/gridcraft-android): `72d5bfc0729d0966e9bd966c2eabaa0312eea3ff`
- [WordCraft Android](https://github.com/bearcraft-studios/wordcraft-android): `b2b7cf913c6f61604062e2db30962f32ec921b11`
- [DeckCraft](https://github.com/storytold/deckcraft): `58a253339dbb5ad9c139fe463c035209ef5b14ba`

## Current architecture and limitations

The Android Kotlin files in `craftfolio/android/pdf`, `grid` and `word` that correspond to the upstream Android sources have been modified for Craftfolio integration, including package names and routing. These adapted source files carry modification notices. The original upstream code and its license alternatives remain available in the pinned submodules. Other integration code and build configuration were added or adapted for the combined app; see Git history and the submodules for details.

A shared launcher routes supported URIs to internal editor activities in the same Android application and task. The PDF, spreadsheet and document modules retain their upstream editing engines and much of their interface. DeckCraft is accessed through a Rust/UniFFI presentation bridge. Distinct files can be opened in separate editor sessions. Reopening a tracked source URI resumes the existing session when it can be targeted safely; otherwise the launcher avoids starting a conflicting session. The workspace offers a way to return to the most recently active editor.

The Android `design` module defines Craftfolio's shared light and dark colors and editor header treatment. The launcher and all four editors use these shared design tokens; each editor retains the controls needed for its document type. PDF e-ink mode keeps its high-contrast palette.

Presentation support includes basic slide rendering, top-level unrotated text editing and formatting, picture and single-series chart insertion, deletion of supported top-level slide objects, PPT/PPTX import, and saving a PPTX copy. It is incomplete: grouped or rotated text and objects are not fully editable, existing chart data cannot yet be edited, there is no full desktop feature parity or presentation auto-recovery, and imported content can be lost. A legacy PPT must not be overwritten with PPTX bytes.

The debug build has been smoke-tested on an Android emulator, including a PDF open and failure case, spreadsheet and document saves, and presentation creation and export. More work remains to validate format fidelity, file permissions, process restoration, accessibility, performance, and physical devices. The development build is not release-ready. See the root README for setup and build commands, and ACKNOWLEDGEMENTS.md and the upstream notices for licensing.
