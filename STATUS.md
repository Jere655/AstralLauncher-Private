# STATUS - AstralLauncher / ZalithLauncher2-Source

## Repository verified

- Real Android project present at:
  `/Users/Francis/Documents/AstralLauncher/ZalithLauncher2-Source`
- Protected files were not modified, replaced, or repacked:
  - `ZalithLauncher/zalith_launcher.jks`
  - `ZalithLauncher/libs/lwjgl-3.3.3-natives-release.aar`
  - `ZalithLauncher/libs/lwjgl-3.4.1-natives-release.aar`
  - `/Users/Francis/Documents/AstralLauncher/Astral-Launcher-play-release-v23-SIGNED.aab`

## Verified build and tests

- `./gradlew :ZalithLauncher:testDebugUnitTest` -> successful (`BUILD SUCCESSFUL`)
- `./gradlew :ZalithLauncher:assembleDebug` -> successful

Evidence:
- Gradle exit code 0 for both commands.
- The current project compiles in Kotlin/Java and assembles a debug APK.

## Release-signing comparison (verified)

- Protected AAB certificate SHA-256 fingerprint extracted from the official signed bundle:
  `17:12:06:90:23:17:F0:F1:82:6E:A9:30:4F:E1:65:9E:EE:F4:74:BA:02:26:C0:06:FA:76:54:24:9E:59:48:03`
- Subject / issuer extracted from the same bundle:
  `CN=jeremie lavalliere`
- The project keystore `zalith_launcher.jks` was tested using the available project credentials; it did not open successfully.
- The failure is consistent with the actual Gradle Release build message: the keystore password is invalid for the existing keystore.
- Result: no verified certificate match could be established with the current local keystore in this environment; the official release signer remains unconfirmed without the correct credentials.

## Release build blocker (confirmed)

- `./gradlew :ZalithLauncher:assembleRelease` fails with:
  - `Failed to read key movtery_zalith from store .../ZalithLauncher/zalith_launcher.jks`
  - `keystore password was incorrect`
  - `javax.crypto.BadPaddingException: Given final block not properly padded`

This is not a fake dependency issue and not an app-code build failure; it is a real signing mismatch.

## Secure verification of signing material

- `ZalithLauncher/gradle.properties` contains the project defaults and they were used only as a local validation input, not printed or exposed.
- The current keystore does not open with the available credentials.
- No secret values were printed, logged, copied, or replaced.
- No new keystore was created.
- No protected release AAB or original LWJGL native AARs were modified.

## Keystore backup search

- Additional local keystore candidates were enumerated without reading their secret contents.
- The only repository keystore candidates were the project release/debug keystores.
- No confirmed official release backup matching the protected AAB certificate was found in the accessible project or local user workspace.
- The release signature remains blocked until the correct official keystore/credential pair is provided or recovered from the authorized signing environment.

## Reorderable dependency check

- The earlier `sh.calvin.reorderable:reorderable-android:3.1.0` concern was checked.
- The Maven artifact exists and resolves from Maven Central.
- `curl -fsSLI https://repo1.maven.org/.../reorderable-3.1.0.pom` returned HTTP 200.
- The actual release failure is therefore the signing mismatch, not a missing Maven artifact.

## Android 16 KB status

- The earlier LWJGL-only report is not the same workload as the real AstralLauncher source tree in this checkout. The actual app project has been validated directly against its generated native outputs.
- The real app build currently contains bundled third-party native libraries that remain noncompliant with Android 16 KB page-size requirements. Direct inspection of the generated merged native libraries shows the following measured `PT_LOAD` alignments:
  - `libshaderconv.so`: `0x1000` (4 KB)
  - `libzink_dri.so`: `0x1000` (4 KB)
  - `libng_gl4es.so`: `0x1000` (4 KB)
  - `libSDL2.so`: `0x1000` (4 KB)
  - `libspirv-cross-c-shared.so`: `0x1000` (4 KB)
  - `libSDL3.so`: `0x1000` (4 KB)
  - `libgl4es_114.so`: `0x1000` (4 KB)
  - `libopenal.so`: `0x4000` (16 KB)
- The project has `-Wl,-z,max-page-size=16384` configured in `ZalithLauncher/src/main/jni/Application.mk`, but the actual shipped runtime libraries are still 4 KB aligned in the generated merge output. This shows the current app state is not yet 16 KB compliant even though the linker flag is present.
- Root cause: the app is still depending on bundled prebuilt native archives and merged runtime libraries whose ELF alignment is not rebuilt to 16 KB-compatible values. The app code and Java/Kotlin layers are stable, but the native payload is still the publication blocker.
- No protected AAR or AAB was repacked or replaced in order to hide this incompatibility.

## LWJGL 3.3.3 isolated Android build (2026-11-14)

- Built the isolated LWJGL 3.3.3 source stage for `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64` on macOS Intel with NDK `28.2.13676358`, Ant `1.10.15`, JDK 21, and the installed JDK 8 release toolchain. Ant compilation and release packaging completed for all four ABIs.
- The source-stage audit inspected 11 shared libraries per ABI: **36 pass, 4 fail**. All JNI libraries and the FreeType outputs have `PT_LOAD p_align=0x4000`; each failing file is the prebuilt `libshaderc.so` with `0x1000` segments. The script correctly exits nonzero rather than report success.
- The selected OpenAL inputs came from the existing Debug merge output. All four passed the 16 KB ELF check; their SHA-256 values were checked before the builds.
- Re-audited the two protected LWJGL native AARs read-only:
  - LWJGL 3.3.3: **32/32** contained native ELF files fail the 16 KB segment-alignment check.
  - LWJGL 3.4.1: **36/36** contained native ELF files fail the same check.
- Compared the isolated 3.3.3 outputs with the JNI methods in the launcher's embedded Java JARs and the protected native AAR, for all four ABIs. The rebuilt core is missing 13 old JNI exports and adds 101; the rebuilt STB library is missing 11 and adds 20. Missing core methods include `ThreadLocalUtil.nsetupEnvData`, `LibCErrno.getErrno`, `FCNTL.fcntl`, `MMAN.mmap`, `Socket.socket`, `UNISTD.close`/`sysconf`, and six `JNI.invoke...UV` overloads. The STB misses 11 `STBImageResize` methods. They are declared native by the Java classes in the app, so the binaries are **not safe to integrate**. The JAR SHA-256 values also differ from official Maven JARs of the same version; these runtimes are customized, and swapping in an unmodified Maven build is not a valid fix.
- Also tested an arm64 shared Shaderc build from the NDK-bundled Shaderc 2022.3 source. It passed ELF alignment, but has fewer public API exports than the runtime prebuilt and adds a `libc++_shared.so` dependency. The other existing source-built 32-bit outputs remain at 4 KB alignment. None is eligible for replacement.
- **No native output was integrated** into the launcher, and no APK/AAB or device runtime test was produced in this pass. The original AAB and both AARs remain unchanged. Current SHA-256:
  - Official AAB: `89c5eae83d676e879d8111ff4acc10cd4c75ffae69e04901fd8a82ce3fc7607d`
  - LWJGL 3.3.3 AAR: `ec26f2008e5c4b73605d5f401e8f3df8f4e0eb74d2e66fbba7d349a1f530552f`
  - LWJGL 3.4.1 AAR: `6324e76c4fcc26712053f86a2e1a6b75f112b3a69c10053d7673c40d33c741c5`
- Validation: the Android 16 KB checker regression suite passed **7/7** tests. The full launcher test suite, Debug package, APK ZIP alignment, and Android runtime were not rerun or validated as part of this LWJGL-only pass.
- The working LWJGL source copy and isolated outputs are under `/Users/Francis/Documents/Astral-LWJGL-Work`; targeted pre-edit copies are retained in the session backup directory.

## NDK restoration and continued JNI/Shaderc investigation (2026-11-14)

- Restored the official Android NDK `28.2.13676358` to `/Users/Francis/Library/Android/sdk/ndk/28.2.13676358` from Google's `android-ndk-r28c-darwin.zip`; the archive SHA-1 `fc20a6bf15a30fb3428c9b60a7308793a362dc6d` matches the official package metadata.
- Verified the NDK revision and all four Android compiler triples (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`), plus `llvm-readelf` and `llvm-nm`. JDK 8 `1.8.0_504` and Ant `1.10.15` are available.
- `ci_build_android.bash` now supplies the default NDK 28 and JDK 8 paths and exports `ANDROID_NDK_HOME`, `ANDROID_NDK_ROOT`, and `JAVA8_HOME`. `bash -n` passes, and a clean-environment bootstrap reached the expected missing-OpenAL input check after validating its NDK/JDK setup; that smoke test did not compile LWJGL.
- Resolved the JNI mismatch precisely from the embedded Java classes: `ThreadLocalUtil.nsetupEnvData`, `LibCErrno.getErrno`, `FCNTL.fcntl`, `MMAN.mmap`, `Socket.socket`, `UNISTD.close` and `UNISTD.sysconf` are native declarations with no matching rebuilt core export. All 11 missing rebuilt STB exports belong to `STBImageResize`. Do not change Java declarations to conceal this mismatch.
- The isolated LWJGL source available for native builds is 3.3.3. The app's 3.3.3 and 3.4.1 Java JARs are customized (their SHA-256 values differ from official Maven JARs); no matching source/generation recipe for those customized classes, especially the 3.4.1 runtime, was found. No 3.4.1 LWJGL JNI rebuild was attempted, and the 3.3.3 outputs must not be used to replace either AAR.
- Located and rebuilt the exact Shaderc source behind the pinned `0.0.2` binary release: `AngelAuraMC/shaderc` commit `7bcc56743fc0c50398dfe5cd1172defd3d2d4302`, Apache-2.0, source-archive SHA-256 `da0cda8e88b9420d7a05dfa07f5f7eb877937ed0e3f8aa1f28a310f17dc16720`. All seven dependency checkouts match their pinned `DEPS` revisions. All four NDK 28 builds completed; the isolated candidates pass the ELF checker with every `PT_LOAD` at `0x4000`.
- For both protected AAR versions, all four existing `libshaderc.so` files have matching SHA-256 values and the same 45 `shaderc_*` API exports as the corresponding rebuilt candidates; `DT_NEEDED` and SONAME also match, and neither uses `libc++_shared.so`. The candidates are retained separately under `/Users/Francis/Documents/Astral-LWJGL-Work/builds/shaderc-angel-0.0.2-7bcc56743fc0/candidates`. Their full dynamic symbol sets still differ (145-151 old symbols missing and 109-163 additional exports, depending on ABI), and no Android runtime test was performed; they have **not** been integrated into the launcher or either protected AAR.
- The isolated CMake build required a small build-only correction to evaluate Shaderc's glslang install-skip option as a boolean; without it, CMake attempted to export a target outside its export set. No upstream runtime source or launcher code was changed by this correction.
- Stripped candidate SHA-256 values: arm64-v8a `64b6fb8018a7262ea15256e6d1dfe73edfbb361c79fc8dc6e7a99c29070f020a`; armeabi-v7a `47b922b3030bbf8366755cfb9c2cff9c544cbdd228fc541d65a443abf499143d`; x86 `030cd5c32a580d199cd5d4e3124db71341bde93ce4e81d96998d49a7c45775f8`; x86_64 `79937eacddcbf6ee3fdc8dc7de342d8c7beeab395e59e1024a8de8bdb719f783`.

## Verified isolated native rebuilds

The following libraries were rebuilt in dedicated temporary copies, not by modifying the protected app or AAR files:

- `libffi` (source: LWJGL tree `lwjgl3/libffi`, version 3.4.6, MIT/Libffi license): built for Android arm64 with NDK 28.2.13676358 and `-Wl,-z,max-page-size=16384`.
  - Evidence: `llvm-readelf -l` shows `LOAD` segments aligned to `0x4000`.
  - Result: compliant for the arm64 rebuild test.

- `freetype` (source: LWJGL tree `lwjgl3/freetype`, version 2.13.3, FreeType license): built for Android arm64 with NDK 28.2.13676358 and `-Wl,-z,max-page-size=16384`.
  - Evidence: `llvm-readelf -l` shows `LOAD` segments aligned to `0x4000`.
  - Result: compliant for the arm64 rebuild test.

- `shaderc` (source: Android NDK 28.2.13676358 `sources/third_party/shaderc`, version from NDK bundled Shaderc): rebuilt in a standalone Android.mk project.
  - Evidence: arm64 and x86_64 outputs are aligned to `0x4000`.
  - Result: 16 KB-compliant for arm64 and x86_64 in the isolated build.
  - Important: the same isolated rebuild still shows 4 KB alignment for `armeabi-v7a` and `x86`. This means the Shaderc source is not yet uniformly 16 KB-compliant across all 4 ABIs in the standalone rebuild path.

## Current app-level 16 KB verdict

- `libopenal.so` in the actual app merged libs is already aligned at `0x4000`.
- The active noncompliant set in the real app still includes the following merged libs from the project build output:
  - `libshaderconv.so`
  - `libzink_dri.so`
  - `libng_gl4es.so`
  - `libSDL2.so`
  - `libspirv-cross-c-shared.so`
  - `libSDL3.so`
  - `libgl4es_114.so`
- These remain at `0x1000` when inspected by `llvm-readelf -l` in the real merged native output.

## Verified status after the pass

- Java/Kotlin compilation is valid and debug APK assembly is successful.
- The app’s debug unit tests pass in this checkout.
- Some isolated native dependencies were rebuilt and validated as 16 KB-aligned for specific ABIs, but the real app still contains critical native libraries that remain at 4 KB alignment.
- The Release build remains blocked by the invalid signing credentials and the app is not yet publish-ready.
- The final release cannot be declared build-complete or Play-ready until both the signing material and the remaining native runtime payloads are fixed.

## Current real-world status after continuation

- Debug Kotlin/Java build: successful.
- Debug unit tests: successful.
- Release build: blocked by invalid signing credentials for `ZalithLauncher/zalith_launcher.jks`.
- Android 16 KB ELF audit: not yet compliant in the real app payload.
- Verified audit result from `tools/check_android_16kb.py` on the merged native libs:
  - `68` compliant
  - `87` non-compliant
  - `155` total inspected
- The non-compliant set includes the critical graphics/runtime libraries still bundled in the app payload, including:
  - `libshaderconv.so`
  - `libzink_dri.so`
  - `libng_gl4es.so`
  - `libSDL2.so`
  - `libspirv-cross-c-shared.so`
  - `libSDL3.so`
  - `libgl4es_114.so`
  - plus additional graphics and runtime libraries such as `libOSMesa_2121.so`, `libbytehook.so`, `libc++_shared.so`, `libglapi.so`, `libglxshim.so`, `libvirglrenderer_1.so`, `libunpack200.so`, and related dependencies.

The current project therefore remains in the following state:
- The Java/Kotlin app and offline/local install logic are valid and buildable.
- The most important remaining technical blockers are precisely the official release signing credentials and the 16 KB-native compatibility of the actual packaged libraries.
- No protected AAB or original native AARs were altered.

## Required inputs to reach publication

To continue the Release build and final Google Play validation, the following must be supplied securely and explicitly:

1. The valid official Release keystore password and key password for the real signing keystore.
2. The certificate or signer identity that matches the protected AAB.
3. Trusted upstream sources or rebuilt binaries for the remaining 16 KB-noncompliant native library set.

Without the official signing material and a validated 16 KB native rebuild, the launcher cannot be declared publication-ready.

## Continuation — JNI, Shaderc, and merged ELF inventory

### LWJGL JNI comparison

- An isolated build from the pinned upstream LWJGL 3.3.3 source completed for all four ABIs. Its `liblwjgl.so` `PT_LOAD` segments are aligned to `0x4000`, but its exports are not compatible with the launcher’s customized runtime: 883 candidate core JNI exports versus 1,961 in the protected 3.3.3 AAR, with 1,078 missing exports on every ABI. All missing exports belong to `org.lwjgl.system.JNI`; no native was integrated.
- The embedded 3.3.3 Java runtime is customized: `org.lwjgl.system.JNI` declares 1,605 native methods, including 1,017 `call*` overloads. The available upstream 3.3.3 source has 472 such overloads; the locally identified fork source has 1,028. The matching patch/generation source for the shipped JAR has not been recovered. Do not replace these natives with upstream output or mix them with 3.4.1.
- The embedded 3.4.1 JAR is also customized: its JNI class declares 1,721 native methods, including 931 `call*` overloads. No matching 3.4.1 source/generation recipe was found and no 3.4.1 native rebuild was attempted.
- The isolated 3.3.3 `liblwjgl_stb.so` has exactly the same 215 JNI exports as the protected AAR for all four ABIs. Static export equality does not prove runtime compatibility; it was not integrated or run on Android.
- The complete 1,078-symbol missing-core list is retained at `/Users/Francis/Documents/Astral-LWJGL-Work/builds/lwjgl3-upstream-3.3.3-16kb/jni-export-comparison/arm64-v8a-liblwjgl.so.missing.txt`. Earlier 13/101 and 11/20 counts in this file describe an earlier isolated build attempt, not this later upstream-source comparison.

### Shaderc comparison

- The isolated `AngelAuraMC/shaderc` 0.0.2 build (commit `7bcc56743fc0c50398dfe5cd1172defd3d2d4302`) passes the 16 KB ELF check for all four ABIs. All 45 `shaderc_*` API export names, SONAME, and `DT_NEEDED` entries match the shipped 3.3.3 library.
- The complete dynamic symbol tables are not identical. Per ABI, old defined export names missing from the candidate / candidate-only defined export names are: arm64-v8a `145/163`; armeabi-v7a `151/115`; x86 `141/109`; x86_64 `145/161`. The candidate also has one or two fewer undefined dynamic symbol names per ABI. Exact per-ABI names and library hashes are in `/Users/Francis/Documents/Astral-LWJGL-Work/builds/shaderc-angel-0.0.2-7bcc56743fc0/candidates/shaderc-export-diff.txt`.
- No `adb` or Android emulator executable/device is available in this environment. The previously compiled Android smoke-test executables therefore remain unrun; shaderc runtime behavior is unverified and no candidate was integrated.

### Exhaustive inventory of the 87 failing merged ELF entries

- The current merged-native inventory contains 155 entries: 68 pass and 87 fail. All 87 failing entries have `PT_LOAD p_align = 0x1000`; the complete per-library ABI/path/provenance table is appended to `ANDROID_16KB_REPORT.md`.
- SHA-256 matching attributes 36 entries to four local AARs and 39 to checked-in `jniLibs` files (including the Terracotta module). Twelve entries still lack a matching binary source: `libbytehook.so` and `libc++_shared.so` on all four ABIs, plus `libfishnet.so` and `libmmkv.so` on armeabi-v7a and x86. The Gradle artifact cache is absent, so the exact AAR payloads for those entries could not be matched.
- Gradle coordinates identify ByteHook 1.0.10 (MIT), Fishnet 1.1.0 (Apache-2.0), and MMKV 1.3.14 (BSD-3-Clause). The merged `libc++_shared.so` hashes do not match the NDK 28.2.13676358 prebuilts; its actual origin/version is unresolved. The local SDL/Mesa/GL4ES AARs and direct JNI binaries do not provide enough version/build metadata to establish exact upstream revisions for every library.
- Separately, the protected LWJGL AAR audits counted 32 failing ELF files in 3.3.3 and 36 in 3.4.1. Those embedded runtime assets are outside the 87-entry merged-`jniLibs` inventory and remain unchanged.
- No APK is currently present in the project build outputs, so this continuation did not establish APK ZIP alignment or full-package ELF compliance. No native replacement, APK, or AAB was produced.

### ByteHook 1.0.10 isolated reconstruction

- Downloaded official ByteHook source tag `v1.0.10` (MIT) from `bytedance/bhook`; source archive SHA-256 is `874d751c3fe3f095947475e652289799a95a4afb6374ab02e54b1ea7e2216ba4`.
- Built isolated candidates with NDK `28.2.13676358`, API 26, and `-Wl,-z,max-page-size=16384` for all four ABIs.
- The isolated source copy had build-only compatibility adjustments for NDK 28: warning diagnostics from `-Werror`, declaration style, unsafe-buffer checks, nullability checks, and switch-default checks were adjusted; runtime page alignment in `bh_util.c` was changed to use `sysconf(_SC_PAGESIZE)` instead of removed fixed Linux macros. No app source or protected binary was changed.
- `llvm-readelf` and the 16 KB checker report every candidate `PT_LOAD p_align = 0x4000`. Candidate SHA-256 values: arm64-v8a `52977f48d9ba4523be2f2db183ae313808ac7ae41397cb6d5c5791752429b7fe`; armeabi-v7a `e3f2034b5324627a46825e7ff824b094ced33f146f5f22ad76fc9de2b1d2bf40`; x86 `9bc86aee38d4d3f48d88365cdf0be75f6e9c735661f55788368ce199e4136c9e`; x86_64 `66956702cb34b48cbed85a9366afc839eff7b79967267ce2f04bda74b1528dc5`.
- Comparison with the shipped `libbytehook.so` files found exactly 20 public exported names in both old and candidate binaries on every ABI and no missing or extra public export names. SONAME `libbytehook.so` and `DT_NEEDED` (`liblog.so`, `libm.so`, `libdl.so`, `libc.so`) match.
- Candidate undefined-symbol tables differ; 32-bit builds in particular differ because the isolated NDK 28 build resolves additional symbols. No device/emulator/runtime test is available, so these candidates remain isolated and not integrated.
- Exact ELF entries changed in this pass: 4 ByteHook entries move from unresolved to reconstructed-candidate status. They are not counted as runtime-validated or integrated.

## Publication continuation — CurseForge, combined search, SDK and release validation

### Real fixes completed

- Root cause of the CurseForge navigation problem: the official CurseForge REST endpoint requires `x-api-key` and returned HTTP 403 in this environment because no `CURSEFORGE_API_KEY` is configured. The launcher correctly has mirror support, but it was not enabled unconditionally outside mainland China. It could therefore fail or route to an unavailable official endpoint instead of the working MCIM mirror.
- `mirroredCurseForgeSource()` and `mirroredModrinthSource()` now use official-first/mirror-first candidates according to the configured preference while preserving mirror fallback. `mirroredPlatformSearcher()` no longer stops at the first mirror-related `FileNotFoundException`; it continues through the candidate set.
- Mod search now supports independent selection of Modrinth and CurseForge with checkboxes. Both platforms are enabled by default. Modrinth is the default primary platform for compatibility with existing platform-state code.
- A combined search path queries both platforms concurrently, tolerates a failure from either platform, and merges both result sets. Duplicate results are removed by normalized slug, with normalized title as a fallback.
- Result origin remains attached to each item because `PlatformSearchData` now exposes the platform slug and the result cards receive the item platform and platform project ID. A Modrinth result cannot be opened with the CurseForge project-ID route.
- CurseForge 404 handling was inspected at the API and detail layers. The live MCIM detail route for project `394468` returns Sodium, and the live mirror search route returns a valid result. No unexplained navigation route or fake 404 redirect was retained.
- Added unit regressions for cross-platform slug/title deduplication and separation of server plugin project types from client mod types.
- Native build blockers introduced by NDK 28 were corrected surgically:
  - `nsbypass.c` now uses `sysconf(_SC_PAGESIZE)` instead of undeclared `PAGE_SIZE`.
  - `awt_bridge.c` now uses `JNI_ABORT` instead of passing `NULL` as the JNI array-release mode.
- Target SDK was changed from 34 to 36. Google Play target API verification is now target 36 for app updates/new submissions according to the official Google Play policy starting August 31, 2026.

### Verified live platform probes

- Modrinth official search: HTTP 200, found project `AANobbMI`.
- CurseForge mirror search: HTTP 200, found `glowing-trims`.
- CurseForge mirror project detail `394468`: HTTP 200, slug `sodium`.
- Official CurseForge search/detail without a configured API key: HTTP 403.

These probes verify API routing, not UI interaction on a physical device. No Android device/emulator was available.

### Plugin and JAR finding

- The project has no existing Bukkit/Spigot/Paper plugin catalog or server-plugin search screen. It does have Android `PluginLoader`, APK plugin managers, and a general SAF file manager import that preserves manual JAR/APK imports.
- Hangar's public API was checked and is viable for server-plugin discovery. Modrinth's plugin search is not safe to use as an exclusive plugin source because returned project classifications and project-type behavior are ambiguous for server plugins.
- No server-plugin catalog or Bukkit/Spigot/Paper manager was fabricated. No Android `PluginLoader` or manual JAR import was removed.
- The existing plugin-type regression ensures plugin/datapack/bukkit project strings are not interpreted as client mods.

### Tests and Debug artifact

- Full unit suite: **83 tests, 0 failures, 0 errors, 5 skipped**.
- Kotlin/Java compilation: successful.
- Debug APK assembly: successful.
- APK application ID: `com.movtery.zalithlauncher.v2.debug`.
- Version: `2.5.3-debug`, version code `200040`.
- minSdk/targetSdk/compileSdk: `26/36/37`.
- ABI packages: arm64-v8a, armeabi-v7a, x86, x86_64.
- Native `.so` entries: 155.
- APK signature: Debug V2, one signer.
- ZIP alignment: passed `zipalign -c -P 16 -v 4`.
- No ELF 16 KB work was integrated in this pass.
- Final Debug APK: `/Users/Francis/Documents/AstralLauncher/Astral-Launcher-publication-output/debug/ZalithLauncher-Debug-2.5.3.apk`
- Final Debug APK SHA-256: `a2429d3e93ac6b1517269dc42ff20165a735c6ce93fd5f355f04e4b71f9710c9`

### Release and Play blockers

- The Release APK and AAB builds both reach packaging and fail at signing:
  - `assembleRelease`: keystore password was incorrect.
  - `bundleRelease`: keystore password was incorrect at `signReleaseBundle`.
- No Release APK/AAB was produced or copied to the publication output folder.
- The official signing credentials remain unresolved. The keystore is not modified and no fake key or temporary key was created.
- Google Play target API requirement: target SDK 36 is now configured.
- Human-required Play Console items remain:
  - provide valid official `STORE_PASSWORD` and `KEY_PASSWORD` or authorized signing environment;
  - confirm MANAGE_EXTERNAL_STORAGE declaration and Play review eligibility;
  - confirm broad storage permission declarations and privacy/data declarations;
  - configure release listing metadata and screenshots;
  - device runtime validation for the combined search and NDK fixes;
  - Android 16 KB native reconstruction is still a separate publication blocker and was explicitly suspended from this mission.

### Protected hashes unchanged

- Official AAB: `89c5eae83d676e879d8111ff4acc10cd4c75ffae69e04901fd8a82ce3fc7607d`
- LWJGL 3.3.3 AAR: `ec26f2008e5c4b73605d5f401e8f3df8f4e0eb74d2e66fbba7d349a1f530552f`
- LWJGL 3.4.1 AAR: `6324e76c4fcc26712053f86a2e1a6b75f112b3a69c10053d7673c40d33c741c5`
- Official keystore: `d865642a785bfbaecd09307d535d0cf3b3c219e5beefaeadd6cd7f7a311398cc`

### Android Lint and Play-impact audit

- `lintDebug` generated reports successfully but exited with project findings.
- Exact lint summary: 1471 errors, 218 warnings and 2 hints.
- Dominant categories:
  - `MissingTranslation`: 1414
  - `IconLocation`: 70
  - `MissingPermission`: 51
  - `NewerVersionAvailable`: 25
  - `ObsoleteSdkInt`: 25
  - `Aligned16KB`: 15
- The 51 `MissingPermission` findings originate mainly in vendored SDL HID/Bluetooth controller code and require runtime permission review; they were not hidden or silently accepted.
- The 15 `Aligned16KB` findings reproduce native 4 KB alignment concerns in bundled vendor libraries. Android 16 KB reconstruction remains suspended and outside this publication-correction pass.
- The lint reports are retained in `/Users/Francis/Documents/AstralLauncher/Astral-Launcher-publication-output/reports/`.

## Final validation — 2026-11-22

### Feature and test verification

- Combined Modrinth/CurseForge search: implemented concurrently and covered by 11 combined-search and Hangar regression tests.
- Deduplication: same-platform projects are matched by platform project ID; cross-platform merges require matching normalized slug and title.
- CurseForge fallback: official and MCIM mirror candidates are preserved; official 403/404 responses fall through to the mirror without cancelling the other platform.
- Hangar: separate server-plugin screen; live search, Paper/Velocity version metadata and direct JAR download were checked.
- Local server-plugin JAR import: JAR display name is read through SAF; the file is copied only after it passes ZIP/JAR validation and contains `plugin.yml`, `paper-plugin.yml`, or `velocity-plugin.json`.
- `PluginLoader`: unchanged and validated as an Android APK plugin loader, separate from server JAR plugins.
- Offline archive import: ZIP traversal, duplicate-entry rejection, path-traversal protection, SHA-1 verification, existing-file collision protection and missing-dependency reporting are tested.
- Full unit suite: **95 tests, 0 failures, 0 errors, 5 skipped**.
- `compileDebugKotlin`: successful.
- `assembleDebug`: successful.

### Android runtime limitation

- `adb devices -l` returned no attached device.
- The configured `Medium_Phone_API_37.0` AVD could not load because its Google Play x86_64 system image is missing.
- Installation, launch, Compose navigation, runtime permissions, storage prompts, downloads, JAR imports and Minecraft launch were therefore not performed on an emulator or physical device.
- No claim of physical-device validation is made.

### Final Debug APK

- Path: `/Users/Francis/Documents/AstralLauncher/Astral-Launcher-publication-output/continuation-2026-11-22/debug/ZalithLauncher-Debug-2.5.3.apk`
- SHA-256: `c22a70e5c828b06461d5aa5a4711f70d8c2e5ecc2bcc5a70f5ae782bd7c9f8a9`
- Application ID: `com.movtery.zalithlauncher.v2.debug`
- Version: `2.5.3-debug`
- Version code: `200040`
- min/target/compile SDK: `26/36/37`
- ABIs: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`
- Debug APK Signature Scheme v2: verified.
- Debug signer certificate SHA-256: `8adad0d5a36ab18719a2331846a2c3373123cae8b77c86b69f556c7a342d091d`
- `zipalign -c -P 16 -v 4`: passed.

### Gradle variants and Release commands

- `debug`: application ID `com.movtery.zalithlauncher.v2.debug`, version `2.5.3-debug`, code `200040`, debug signing, four ABI packages in the universal build, not a Play release.
- `release` universal: application ID `com.movtery.zalithlauncher.v2`, version `2.5.3`, code `200040`, release signing configuration, four ABI packages.
- `release` ABI variants: use `-Darch=arm64`, `-Darch=arm`, `-Darch=x86`, or `-Darch=x86_64`.
- APK generation: `./gradlew :ZalithLauncher:assembleRelease -Darch=all`
- AAB generation: `./gradlew :ZalithLauncher:bundleRelease -Darch=all`
- Per-ABI APK examples:
  - `./gradlew :ZalithLauncher:assembleRelease -Darch=arm64`
  - `./gradlew :ZalithLauncher:assembleRelease -Darch=arm`
  - `./gradlew :ZalithLauncher:assembleRelease -Darch=x86`
  - `./gradlew :ZalithLauncher:assembleRelease -Darch=x86_64`
- No Release APK or AAB output exists in the current build outputs.

### Signing final status

- `validateSigningRelease` is the only Release signing operation that completed successfully; it validates the configuration, not the official certificate.
- `assembleRelease` and `bundleRelease` remain blocked because `zalith_launcher.jks` does not open with the available Release credentials.
- A second legitimate keystore backup was found at `/Users/Francis/Documents/Astral-Signing-Backup/astral-upload.jks`; no passwords or credentials accompany it in the accessible workspace.
- Its SHA-256 is `48cf6a10782ceb3990e69107c29a1253d19311d40b4023ddc5f60d3629280931`.
- No keystore password was guessed or logged and no key was created or replaced.
- Required recovery: provide the authorized store password and key password, or supply the correct official keystore plus credentials and an authorized signing environment. Then compare the backup/AAB certificate SHA-256 before running signed Release tasks.

### Protection and final Play status

- Protected AAB SHA-256: `89c5eae83d676e879d8111ff4acc10cd4c75ffae69e04901fd8a82ce3fc7607d`.
- LWJGL 3.3.3 AAR SHA-256: `ec26f2008e5c4b73605d5f401e8f3df8f4e0eb74d2e66fbba7d349a1f530552f`.
- LWJGL 3.4.1 AAR SHA-256: `6324e76c4fcc26712053f86a2e1a6b75f112b3a69c10053d7673c40d33c741c5`.
- Release keystore SHA-256: `d865642a785bfbaecd09307d535d0cf3b3c219e5beefaeadd6cd7f7a311398cc`.
- No protected file changed.
- No candidate native rebuild was integrated.
- Android 16 KB native compliance is not reached and 83 ELF were not rerun or reconstructed in this final pass.
- Status classifications:
  - Debug APK: built and structurally verified.
  - Signed Release APK: not produced.
  - Signed Release AAB: not produced.
  - Artifact ready for Google Play: no.

## Continuation on 2026-11-22

### Combined search verification

- The combined Modrinth/CurseForge implementation was rechecked after the previous continuation.
- Cross-platform deduplication now requires matching slug and title for a cross-platform merge; different projects with the same title or slug are preserved.
- Same-platform projects are deduplicated by exact platform project ID.
- Partial platform failure remains a usable successful partial result; all-platform failure remains an error.
- Modrinth and CurseForge category/mod-loader filters are translated into each platform's own API representation.
- Mirror routing now treats mirrors as fallbacks outside China rather than enabling mirror-first unconditionally.
- Cancellation and interrupted I/O are propagated instead of being converted into search failures.

### Server-plugin catalog

- Added a separate `Server Plugins` download category backed by the public Hangar API.
- The implementation only exposes actual Paper/Velocity server plugins from Hangar. It does not present Android plugins or random client mods as server plugins.
- Search, project listing, version listing, platform compatibility, direct JAR download and local JAR import were implemented.
- A live Hangar search and version probe succeeded.
- Verified live ViaBackwards version `5.12.3-SNAPSHOT+673`, direct Paper JAR filename `ViaBackwards-5.12.3-SNAPSHOT.jar`, and API-declared SHA-256 `b202e99d20b11a16c3491223c5aa10bb9d0bb691cc89a7ff8f21ebbf198cd71a`.
- Local JAR import copies the selected JAR into the launcher private `files/imported_server_plugins` archive; it does not falsely claim installation into an unknown server `plugins/` directory.
- No Bukkit/Spigot catalog was fabricated; Hangar support is limited to the server platforms actually returned by its API.

### Final validation on 2026-11-22

- Full unit suite: **93 tests, 0 failures, 0 errors, 5 skipped**.
- `compileDebugKotlin`: successful.
- `assembleDebug`: successful.
- The four APK ABI packages remain: arm64-v8a, armeabi-v7a, x86, x86_64.
- Final APK metadata: application ID `com.movtery.zalithlauncher.v2.debug`, version `2.5.3-debug`, version code `200040`, target SDK `36`, compile SDK `37`.
- `zipalign -c -P 16 -v 4`: successful.
- APK Signature Scheme v2: verified.
- Debug signer certificate SHA-256: `8adad0d5a36ab18719a2331846a2c3373123cae8b77c86b69f556c7a342d091d`.
- Final APK SHA-256: `e2f2e08bfea73c75fdfabbb2579a3bf8d5bf3a6e415e863036d25cfda29960cb`.
- APK path: `/Users/Francis/Documents/AstralLauncher/Astral-Launcher-publication-output/continuation-2026-11-22/debug/ZalithLauncher-Debug-2.5.3.apk`.
- No Android device or emulator was attached: `adb devices -l` returned no devices. UI interactions and runtime plugin downloads were not claimed as device-tested.

### Remaining publication blockers

- The official Release keystore password remains incorrect. No Release APK/AAB was produced.
- Android 16 KB native compliance remains unresolved and must not be hidden or declared complete.
- Lint still reports 1471 errors, 218 warnings and 2 hints, including translations and native alignment findings.
- The new server-plugin catalog is live-API and unit-test verified, but it still requires final device validation.
