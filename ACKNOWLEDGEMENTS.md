# Acknowledgements

Craftfolio is possible thanks to the maintainers and contributors of the following projects. The exact revisions used by this workspace are pinned by its Git submodules.

- [PdfCraft for Android](https://github.com/bearcraft-studios/pdfcraft-android), based on [PdfCraft](https://github.com/storytold/pdfcraft): PDF engine and Android interface.
- [GridCraft for Android](https://github.com/bearcraft-studios/gridcraft-android), based on [GridCraft](https://github.com/storytold/gridcraft): spreadsheet engine and Android interface.
- [WordCraft for Android](https://github.com/bearcraft-studios/wordcraft-android), based on [WordCraft](https://github.com/storytold/wordcraft): document engine and Android interface.
- [DeckCraft](https://github.com/storytold/deckcraft): presentation model, PPT/PPTX processing, fonts, and slide rendering used by the bridge.

These upstream projects identify the ArtCraft Team and their respective contributors as copyright holders. Their code is generally available under MIT OR Apache-2.0; other material has its own terms. Preserved license and notice copies live in [`craftfolio/third-party`](craftfolio/third-party/). The submodules include their `NOTICE`, `ATTRIBUTION.md`, license, and asset files; consult them for complete and current attributions, including Lucide icons, typefaces, PDF resources, OCR models, and Rust dependencies. The notices and licenses packaged with a build depend on the build inputs. Do not assume that trademark or logo rights are included in a source code license.

Additional technologies include AndroidX and Jetpack Compose, Kotlin, Rust, UniFFI, and JNA. Each dependency retains its own license. See the Android modules and Cargo lockfiles for the actual dependency versions.

Craftfolio's home screen provides **Credits and open-source licenses**, available offline. The bundled collection includes upstream notices, OCR model attribution and licenses, known font and icon licenses, and a snapshot of dependency metadata and license files. See [the attribution review](docs/ATTRIBUTION-REVIEW.md) for the snapshot's scope and outstanding checks. Recheck the collection against each release: a dependency graph or license field alone does not establish the complete notices required by a distributed binary.
