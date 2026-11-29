# Agent Guidelines

Harmonic for Hacker News is a Kotlin Multiplatform app with Android as its default target.

- Keep commits small and descriptive.
- Check release tags before adding settings migrations. Settings introduced since the latest
  release tag can be revised directly; do not migrate intermediate development defaults or
  formats that have not shipped in a tagged release.
- Keep generated build logs, benchmark output, diagnostic captures, and temporary research or
  asset-source notes outside the repository (use the system temporary directory or the task's
  visualization directory). Do not add standalone documentation artifacts unless requested or
  required by the project. Before finishing, inspect `git status --short` and remove any incidental
  files you created so they cannot be accidentally committed; preserve pre-existing user files.
- See [Build Verification](#build-verification) for build and test tasks by change type.
- If Git reports dubious ownership because Codex is running as a sandbox user, use a per-command safe-directory override such as `git -c safe.directory=C:/Users/Simon/Documents/GitHub/Harmonic-HN status --short` instead of changing global Git config.

## Kotlin Multiplatform Boundaries

- `app/`, `ios_app/`, and `desktop_app/` are the platform hosts. Shared assets belong in `resources/`.
- `core/` targets Android, iOS, and desktop. It owns platform-neutral models, parsing,
  filtering, formatting, repositories, state machines, settings contracts, suspend-first networking,
  and portable filesystem implementations. Keep `commonMain` free of Android, AndroidX, Foundation,
  and JVM-only APIs.
- `ui/` targets Android, iOS, and desktop and owns the Compose screens and navigation.
  Platform source sets should contain only host-specific UI integration.
- Put platform facilities behind the contracts in
  `core/src/commonMain/kotlin/com/simon/harmonichackernews/platform/`; Android
  implementations belong in the app module's Android main source set. iOS Kotlin adapters
  belong in `core/src/iosMain/`, and native host services belong in `ios_app/`.
- Prefer coroutines and suspend APIs for portable networking. Ktor engines, native directory choices,
  credential/keychain access, notifications, intents, native browser views, and background-work
  schedulers stay in platform code.
- Use `HarmonicPersistentStorageFactory` for production story/article/PDF storage graphs. Hosts
  provide app-owned file/cache roots and key-value adapters; they should not recreate file layouts,
  cache metadata callbacks, or naming policies.
- Use `WebContentPagePolicy` and `ReaderModeFontResourcePolicy` in browser hosts so PDF/error-page
  routing, cache fallbacks, reader eligibility, and reader-font pairing remain consistent.
- Use `FileLocalModelStorage`, `LocalModelFilePolicy`, and
  `FileResumableDownloadDestination` for downloadable model files. Hosts retain free-space APIs,
  background scheduling, notifications, and native inference runtime delivery.
- iOS must supply `IosPlatformBindings` with an atomic, Keychain-backed
  `HackerNewsAccountRepository`; do not derive account persistence from separate credential reads.
  `IosHostRuntimeBindings` must receive the native files and cache directory paths.
- For feature and release-readiness reviews, trace host capability flags through the shared UI
  and runtime guards. See the [iOS README](ios_app/README.md) for the cloud AI example.
- `core/src/commonTest/` and `ui/src/commonTest/` are active test source sets;
  `core/src/desktopMain/`, both modules' `iosMain/` directories, and desktop sources are not
  placeholders.

## Icon Guidelines

When adding or replacing app icons, use **Material Symbols**, not legacy Material Icons. Prefer the **Rounded** style and the official Android vector export. Match the repo's current default symbol settings unless there is a specific selected/filled state: Fill `0`, Weight `400`, Grade `0`, Optical Size `24`, 24dp size. Use source-aligned drawable names such as `ic_thumb_up.xml`, preserve the existing tint/alpha behavior for the target context, and avoid replacing custom branded/provider/badge assets with generic symbols.

Prefer fetching the official Android vector from Google's Material Symbols repository:

```
https://raw.githubusercontent.com/google/material-design-icons/master/symbols/android/<symbol_name>/materialsymbolsrounded/<symbol_name>_24px.xml
```

For selected or filled states, use the same path with `<symbol_name>_fill1_24px.xml` when that filled source asset is appropriate. If the raw Android vector is unavailable, use Google Fonts Material Symbols with the same settings above and export/download the Android vector; do not substitute a different icon family or style without checking with the user.

## Build Verification

Use Android Studio's bundled JBR for every Gradle invocation on this machine. For example,

```sh
/bin/zsh -lc 'PATH="/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin:$PATH" ./gradlew assembleDebug'
```

- For substantive changes, run `assembleDebug`. Add `lintDebug` for changes to UI, resources,
  manifests, or Android configuration that lint checks.
- For tiny, low-risk edits (copy, spacing, styling, constants, or simple local Kotlin changes),
  inspect the diff and mention that the build was skipped. Run build or lint if requested or if
  there is a concrete compile, resource, or API concern.
- For portable changes in `core` or `ui`, run focused tests with both `:<module>:desktopTest`
  and `:<module>:testAndroidHostTest`. For core logic, also run `:core:compileCommonMainKotlinMetadata`.
  Compile affected adapters with `:core:compileKotlinIosSimulatorArm64`, `:ui:compileKotlinIosSimulatorArm64`,
  or `:desktop_app:compileKotlinDesktop` as applicable.
- When changing tests or the APIs they exercise, run the affected test task. Android app unit
  tests use `:app:testDebugUnitTest`. Use `--tests` to focus on affected classes. See
  [the push workflow](.github/workflows/push.yml) for CI checks.
- Android host tests use stub Android APIs. Keep portable logic tests in `commonTest`, desktop
  Compose runtime tests in `ui/src/desktopTest`, and Android runtime tests in an Android-capable environment.

## Device Verification

Use an Android emulator when the user asks for emulator interaction, device verification, or a
screenshot or recording of the running Android app. A request to show the UI or an animation
authorizes starting an emulator, installing the app, and capturing it without further confirmation.
Use a physical device only when the user specifically requests one. For build or code-review
requests alone, leave devices and emulators untouched.

When device use is authorized, use Google's Android CLI as the primary interface. It is installed as `android` (normally `/Users/simon/.local/bin/android`) together with its agent skill.

- Use `android emulator list` and `android emulator start <avd>` for AVD discovery and startup. Do not start a duplicate when the requested AVD is already running.
- Use `adb devices -l` only when needed to confirm connected state and obtain serials, because the current Android CLI does not reliably expose connected-device serials. If more than one target is connected, pass `--device=<serial>` to every device-specific `android` command and `-s <serial>` to every fallback `adb` command.
- Deploy and launch APKs with `android run --apks=<path> --device=<serial>`, or use `android install` when installation should not launch a component.
- Default to the `debugLLMFast` variant when installing on Simon's physical device. It retains debug settings and LLM support while disabling debugging overhead that can make Stories scrolling laggy. Use a debuggable variant only when explicitly requested or required for debugger-based investigation.
- For physical-device deployment, build `:app:assembleDebugLLMFast` and `:local_ai_runtime:assembleDebugLLMFast` with Android Studio's bundled JBR, then install both matching APKs: `app/build/outputs/apk/debugLLMFast/app-debugLLMFast.apk` and `local_ai_runtime/build/outputs/apk/debugLLMFast/local_ai_runtime-debugLLMFast.apk`. Pass both paths, comma-separated, to `android run --apks=... --device=<serial>` (or `android install`). Build verification with `assembleDebug` does not change this deployment default.
- Inspect UI state with `android layout --device=<serial> --pretty`. Re-observe after every action and prefer `--diff` for subsequent checks. Use semantic text, content descriptions, interactions, state, bounds, and center coordinates instead of raw hierarchy dumps.
- When layout data is insufficient, use `android screen capture --annotate`, visually inspect the image, and resolve a verified label with `android screen resolve --screenshot=<path> --string='tap #N'`.
- Keep ADB as a narrow fallback for capabilities Android CLI does not yet provide: discovering connected serials, `adb shell input` taps/text/swipes/key events, launching an already-installed package without reinstalling it, and screen recording. Confirm a text field is focused before typing, scroll slowly, and re-inspect with `android layout` after each input.

If a required ADB fallback is not on `PATH`, use `/Users/simon/Library/Android/sdk/platform-tools/adb` rather than searching the system repeatedly.

### Settings from the CLI

On development builds, use `with-settings` to apply temporary preferences for a command
and restore them afterward, including on failure or interruption.

```sh
tools/harmonic-dev --device=emulator-5554 with-settings integrated-browser=false -- \
  android layout --device=emulator-5554 --pretty
```

For interactive testing, use `settings snapshot NAME` before changing preferences, then
`settings restore NAME` and `settings delete NAME` after a successful restore. If `with-settings`
reports a restore failure, retry with the snapshot name it prints. See `tools/harmonic-dev settings --help`.

### Debug Fixtures

Before searching live Hacker News content or adding temporary debug hooks, check Settings -> Debug. Its Sample content section provides repeatable link posts, reference-link posts, polls, internal HN links, and video examples. It also provides direct access to dialogs and arbitrary HN item IDs. Prefer these fixtures when they cover the behavior being tested. Do not duplicate their hardcoded item IDs in `AGENTS.md`; `ui/settings/DebugSettingsScreen.kt` is the source of truth.

### Device State Restoration

When testing on a physical device, keep it awake for the duration of verification. Record its
existing stay-awake setting, enable staying awake while connected to power, and restore the
original setting when finished. Do not disable the user's screen lock.
Verify that staying awake is effective: a device-admin timeout can override the setting. If the
setting is overridden, keep the unlocked device active during long builds/profiling with occasional
harmless input (for example, a paired Shift key press), and stop any helper when finished. If the
device locks, ask the user to unlock it rather than changing the device-admin policy.

Before changing device or app state for verification, note the original state. Restore any connectivity mode, animation scales, orientation, app preferences, and other persistent changes when verification is complete. Do not clear app data, caches, accounts, or user content unless the user explicitly authorizes it.

### Screenshot and Animation Capture

Prefer Android CLI capture over raw ADB, desktop, or computer screenshots. Use desktop or computer screenshot tools only when the user explicitly requests them or the relevant surface cannot be captured from the device.

- For static screenshots and before/after comparisons, use `android screen capture --device=<serial> --output=<name>.png`, then visually inspect the resulting image before acting on it.
- For before/after comparisons, match the content, theme, and settings except for the change being shown. Reuse the original “before” capture throughout the iteration unless the user requests a different baseline.
- For animations or transitions, prefer `adb shell screenrecord /sdcard/<name>.mp4`, followed by `adb pull` and frame extraction from the video. This is faster and more consistent than repeatedly invoking `screencap`.
- For subtle animations, temporarily slow the emulator's animation scales, normally to 5x, and restore their original values afterward.
- Avoid high-frequency screenshot loops when a screen recording will work; rapid captures can interfere with rendering or produce black GPU tiles.
- When screenshots will be shown in the final response, save representative images in the current task's visualization directory rather than `/tmp` so the evidence remains available. Bulk diagnostic captures and extracted frames may remain in `/tmp`.
