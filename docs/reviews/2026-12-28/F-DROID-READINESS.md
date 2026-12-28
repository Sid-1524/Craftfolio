# Craftfolio F-Droid, dependency, and attribution review

**Reviewed:** 28 December 2026  
**Source snapshot:** `6191ce47918f54b979cce0539351f2cc7cba268e` (the public repository's initial commit)  
**Distribution target:** the main F-Droid repository, as requested.  
**Verdict:** **not ready to submit**. The current source is public, but no isolated F-Droid build or complete release-license audit has been performed. F-Droid maintainers and, where needed, counsel make the final decisions.

## Scope and evidence

This review inspected the checked-in Gradle/Cargo configuration, the merged manifest and contents of the local arm64 debug APK, the four pinned upstream projects' notices, the resolved Gradle debug runtime graph, and Cargo dependency graphs. It is a source and artifact review, not a formal legal opinion, trademark clearance, penetration test, F-Droid acceptance decision, or verification of every individual dependency's copyright and license files. Generated graphs are inventories, not an SBOM or proof that each listed crate is shipped. Release builds and other ABIs may differ.

- APK inspected: `craftfolio/android/app/build/outputs/apk/debug/app-debug.apk`, 158,709,592 bytes; SHA-256 `6ac3a80011dad93e47806d26e0a0cf99279175f49568ba19de74a54c13318371`.
- Application ID `io.github.sid1524.craftfolio`, min SDK 29, target SDK 36, version code 1, version name `0.1.0-dev`.
- [Rust dependency inventory](rust-dependencies.md) and [Gradle debug runtime graph](gradle-debug-runtime.txt). Cargo used `cargo tree --locked --target aarch64-linux-android -p <package> -e normal --prefix none --format '{p}|{l}' --offline`; this includes proc-macros and may omit build-only dependencies. Gradle used `:app:dependencies --configuration debugRuntimeClasspath`.
- A Windows `:app:assembleRelease --offline` build succeeded using previously cached inputs, producing `app-release-unsigned.apk`. Gradle offline mode does not prevent all custom network requests. This is not a clean F-Droid build, a signed release, or a reproducibility test.
- `fdroid` / `fdroidserver` was not installed in this environment. No `fdroid lint`, source scanner, F-Droid build server, clean Linux build, release signing audit, or binary reproducibility comparison was run.

## Priority findings

### 1. F-Droid packaging and source build — open

F-Droid reviews source, binary dependencies, licenses, buildability, privacy and whether an app offers meaningful value; decisions belong to its maintainers. [F-Droid inclusion policy](https://f-droid.org/docs/Inclusion_Policy/) and [submission guide](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/).

- **No tagged release or F-Droid/Fastlane listing metadata was found.** The only current version is `0.1.0-dev` / 1. Prepare truthful descriptions, icon and screenshots, a real version and tag, and a tested metadata recipe. Do not claim support or fidelity not actually provided.
- **Public-development history needs clarification.** The current repository was recreated on 28 December 2026 with one initial commit; the current F-Droid policy describes a three-month public-development criterion with exceptions. Earlier work in upstream projects or demonstrated users might be relevant, but eligibility is F-Droid's decision. Deleting the repository history means that this repository alone does not document earlier Craftfolio development.
- **A clean F-Droid/Linux build is unverified.** The build requires four pinned Git submodules, Gradle 9.5.1, JDK 17, Android SDK 37, NDK 29, Rust and cargo-ndk. Availability and compatibility of those versions in F-Droid's builder are unverified. An F-Droid recipe must initialize the pinned sources and account for the native toolchains; no working recipe is claimed here.
- **External build inputs need a reviewed plan.** Grid and Word download font files and a Liberation font archive directly during Gradle tasks; the scripts verify pinned SHA-256 values. Gradle and Cargo also resolve dependencies from repositories. Confirm how F-Droid will fetch or pre-stage each input and build under its isolation rules; do not assume Gradle `--offline` controls direct URL downloads.
- **The PDF submodule includes prebuilt OCR model weights and the source contains a Gradle wrapper JAR.** Their provenance and licenses are documented, but F-Droid must assess whether and how these binaries can be accepted or rebuilt. The OCR author publishes model and training information; this review did not independently verify training data, model conversion, or reproducibility. [Model card](https://huggingface.co/robertknight/ocrs/blob/df0edd170279ab971b53e094c627255a87e1a503/README.md).
- **Release configuration needs work.** The app uses an arm64-only default and the DeckCraft bridge task calls `cargo build` without `--release`, even when Gradle builds a release variant. The current APK is debug-signed. Test the unsigned release artifact on devices, establish supported ABI policy, repeatable dependency resolution, signing and an upgrade path before distribution. Reproducible builds are encouraged by F-Droid but are not universally mandatory. [F-Droid reproducible-build guidance](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/).
- **Lock enforcement is inconsistent.** The PDF and deck bridge commands use `--locked`; the Grid and Word `cargo build` commands do not. Existing lockfiles usually constrain resolution, but enforce and verify locked resolution for release builds. F-Droid's accepted source/build input policy must also be satisfied.

### 2. Attribution and licenses — open

The repository preserves upstream MIT and Apache-2.0 license texts and `NOTICE`/`ATTRIBUTION` files under `craftfolio/third-party/`. Each upstream codebase says MIT OR Apache-2.0; this does not relicense all third-party assets or transitive dependencies. Cargo reports additional expressions including MPL-2.0, BSD, ISC, Unicode-3.0, OFL-1.1 and Ubuntu Font Licence 1.0. The Gradle graph contains AndroidX, Kotlin, JNA and other components; the graph itself does not establish each artifact's complete license obligations.

- **Modified-file notices:** the adapted PDF, Word and Grid source files inspected carry changed package names and other integration changes but do not have individual prominent modification notices at their starts. Apache-2.0 section 4(b) requires modified files to carry prominent notices when that license applies. Where upstream offers MIT OR Apache-2.0, document the applicable license election and still review Apache-only dependencies and any modified files governed by Apache. [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
- **Unified user-facing notices are incomplete:** the PDF module has its own license screen, but the Craftfolio home has no direct unified credits/licenses entry. The PDF screen shows selected names and license texts, not a verified complete inventory for all four modules and native/Gradle dependencies. Package and expose a complete, readable, build-specific notice bundle with the required license texts, copyright notices, sources, and modifications where applicable. Verify the F-Droid source offer and MPL requirements for the exact distributed artifacts.
- **OCR:** the debug APK contains two `.rten` model files, their CC BY-SA 4.0 license texts, and `assets/models/ATTRIBUTION.txt`, which credits Robert Knight, names the models and links to their source. The PDF license screen names the models and author. Verify that the full attribution/source links and license terms are reasonably accessible to APK recipients and that the shipped model files are unchanged from the credited source. Share-alike conditions apply to adapted material; they do not automatically apply to unrelated components. [CC BY-SA 4.0 legal code](https://creativecommons.org/licenses/by-sa/4.0/legalcode.en).
- **Fonts and icons:** the APK contains Lucide, Inter, Dancing Script, Carlito, Caladea, Courier Prime, Liberation and STIX Two Math license texts. The presentation dependency graph also identifies `epaint_default_fonts` with OFL and Ubuntu Font Licence terms. Confirm which embedded fonts actually reach the compiled APK and provide their notices if required. Verify Foxit/PDFium and Adobe CMap notices for the actual build.
- **Brand and source provenance:** DeckCraft's separate ArtCraft trademark terms do not grant general use of that name or marks for a derivative product. The current app is named Craftfolio and has its own vector icon; upstream names are retained as attribution. Verify all included assets and listing graphics, and independently check Craftfolio name/icon rights. [DeckCraft brand terms](https://github.com/storytold/deckcraft/blob/58a253339dbb5ad9c139fe463c035209ef5b14ba/docs/brand/LICENSE-brand.txt).

### 3. Privacy and F-Droid anti-features — needs verification

The merged debug APK requests `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, and `READ_EXTERNAL_STORAGE` through API 32, plus an AndroidX signature-level receiver permission. It does **not** declare Android's `INTERNET` permission. This is evidence about this APK's declared permissions, not proof that all user data stays on-device in every workflow.

Code inspected shows PDF voice comments requesting microphone permission; PDF working copies, recents, bookmarks, signatures and digital IDs stored in app-private files or cache; a user-initiated Android share flow; opening links with other apps; and Word dictation delegated through Android's speech-recognition intent. Depending on the installed speech provider, voice data may be processed outside Craftfolio or sent to a service. Other apps and document providers have their own behavior. Document retention/deletion, microphone handling, speech providers, and third-party code must be verified on real devices before making privacy claims or drawing anti-feature conclusions.

No Firebase, Google Play Services, advertising or analytics SDK was identified by name in the inspected Gradle debug runtime graph. That search does not establish that all transitive/native code has been audited. F-Droid maintainers decide applicable anti-features. [F-Droid anti-features](https://f-droid.org/en/docs/Anti-Features/).

The app does not currently have a unified privacy-policy screen or published privacy policy in this repository. Whether a particular policy is legally required depends on the distribution and data practices. Independently, produce an accurate privacy explanation and support contact before public app distribution, and review any additional rules for the chosen jurisdiction and F-Droid submission.

### 4. Quality and publication claims — open

This is an experimental integration, not a release-ready office suite. Presentation editing is basic; imports can lose content; there is no presentation auto-recovery; editor UIs are not fully unified. The README discloses these limits. Confirm all claimed file formats against representative fixtures, file permissions, save/reopen, process restoration, accessibility, low storage and physical devices. F-Droid requires functionality to match its description and may consider meaningful differentiation and maintenance history. Do not submit the existing debug APK as a production release.

The public Git commit metadata includes the Git-configured author email. If a private email should not be public, choose an appropriate public or no-reply address for future commits; altering existing history requires a separate decision and cannot guarantee removal of prior copies.

## Suggested order

1. Decide whether to ship the OCR models; document their provenance and ask F-Droid maintainers how they classify the weights and build process. Keep their attribution and license text either way unless the files are removed.
2. Prepare a build-specific, accessible third-party notices bundle; resolve modified-file notices and review all transitive dependency/license texts, including MPL source obligations.
3. Make source builds deterministic enough to audit: pin/enforce Cargo resolution, handle submodules and font inputs in an F-Droid-compatible recipe, and test a clean Linux build with `fdroidserver` and scanner.
4. Validate actual data flows and providers; write privacy and retention information based on evidence. Avoid assuming all device services are offline.
5. Test and tag an honest release with F-Droid metadata; check the public-development/exception criteria, signing and upgrade strategy, and submit for maintainer review.

## Official references

- [F-Droid inclusion policy](https://f-droid.org/docs/Inclusion_Policy/)
- [F-Droid submission quick start](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/)
- [F-Droid anti-features](https://f-droid.org/en/docs/Anti-Features/)
- [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)
- [CC BY-SA 4.0 legal code](https://creativecommons.org/licenses/by-sa/4.0/legalcode.en)

Google Play was not assessed as the primary store because the intended destination is F-Droid. Policies, package graphs and release artifacts can change; repeat this review for the actual release.
