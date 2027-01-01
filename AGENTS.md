# Working on Orion Viewer

Start with the relevant section of [the architecture notes](docs/architecture.md).

## Code and compatibility

- Keep document logic, geometry and layout in `common/src/commonMain`. Put platform
  implementations in `androidMain` and `jvmMain`. The Android UI, preferences and
  instrumentation tests live in `orion-viewer`.
- Use Kotlin for new application code. Follow nearby conventions and keep changes
  focused. Write code comments and commit messages in English.
- Orion supports Android 4.0 (API 14). Check Android and Java API availability in
  both application and test code, including collection methods. Check whether
  desugaring covers a newer API before relying on it.
- Preserve existing preference keys, defaults and per-book XML when changing
  settings. If a format changes, handle previously saved data.
- For settings that support inheritance, change the global default and verify
  the result. A book set to inherit should use the new default. A book with
  its own value for that setting should keep that value.
- On API 14–20, `SharedPreferences.Editor.putString(key, null)` can leave the key
  present with a null value. Use `remove(key)` to delete it, including when
  restoring an absent preference in a test.

## Reading and rendering

- Keep file I/O off the UI thread. Avoid allocations and preference reads in
  `onDraw` and other per-frame code. Measure the effect of performance changes.
- When changing rendering or caching, check who owns each bitmap and native
  resource, including during cancellation, book switches and activity teardown.

## UI and design

- Orion's visual style is still evolving. For substantial design changes, explore
  a few alternatives and show previews when practical. Compare the same content
  across variants and check the result in screenshots of the running app.
- Judge layouts by readability, contrast, visual hierarchy and how easy controls
  are to find and tap. Consider narrow phones and tablets. For edge-to-edge
  changes, check fullscreen, system bars, rotation and display cutouts.
- Keep the UI theme and the book's day/night reading colors independent. Check
  affected themes, including the classic themes and E-Ink.
- Put user-facing text in Android string resources. Keep translation keys and
  placeholders stable for Weblate and allow room for longer translations.

## Build and tests

Use the Gradle wrapper and JDK 17. See the [build instructions](README.md#setting-up-build-and-working-environment)
and [SDK and NDK versions](build.gradle).

- Prepare missing native sources with
  `./gradlew -b thirdparty_build.gradle downloadAndPatchDjvu downloadAndMakeMupdf`.
  Keep changes to upstream MuPDF and DjVuLibre sources as
  [numbered patches](nativeLibs/patches/README.md) so they survive a fresh checkout.
- Build with `./gradlew :orion-viewer:assembleDebug` (API 16+, NDK 23.2.8568313).
  For API 14–15, add `-Porion.build.android40=true` to Android build and test
  commands and use NDK 17.2.4988734. See the README when switching builds.
- Run `./gradlew :common:jvmTest` for platform-independent changes. For Android
  behavior, use `./gradlew :orion-viewer:connectedDebugAndroidTest`. To run one
  class, append `-Pandroid.testInstrumentationRunnerArguments.class=<fully.qualified.Class>`.
- Cover regressions with a focused test when practical. Wait for observable state
  or use Espresso idling resources. Restore changed settings even if a test fails.
- When changing test setup, check how many tests were discovered as well as how
  many passed, failed or were skipped. Some suites enumerate books on the device
  before the first test runs.
