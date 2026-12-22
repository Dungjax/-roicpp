# RoiCpp — Offline C++ IDE for Android

**RoiCpp** (`com.dungjax.roicpp`) is a native Android C++ IDE built with **Kotlin + Jetpack Compose**, **Sora Editor**, **JNI POSIX PTY**, and a modular offline **ARM64 Clang/LLVM toolchain** (`PREFIX=/data/data/com.dungjax.roicpp/files/usr`).

## Architecture (All 6 Phases Implemented)
- **`:app`** — Adaptive VS Code-style IDE UI (Phone Drawer / Tablet Split-Pane), Activity Rail (`Explorer` / `Git` / `Packages`), Hilt DI, `IdeRuntimeService` foreground service, and English UI with 4 Editor Themes (`One Dark`, `Dracula`, `Monokai`, `GitHub Light`).
- **`:core:common` / `:core:ui` / `:core:data`** — Coroutines, Material 3 IDE Theme, Preferences DataStore, Room DB.
- **`:core:native-pty`** — JNI C++17 POSIX PTY (`openpt`/`fork`/`setsid`/`execve`/`TIOCSWINSZ`) & `wait4`/`rusage` resource profiler (`arm64-v8a`, `x86_64`).
- **`:feature:toolchain`** — Modular ARM64 bootstrapper, `manifest.json` SHA-256 verification, symlink-preserving `.tar.zst`/`.tar.xz` extractor with path traversal protection, offline archive import, and Curated ARM64 Package Manager (`fmt`, `nlohmann-json`, `Catch2`, `Eigen`, `Boost`, `SQLite3`, `OpenSSL`, `cmake-ninja`, `git`, `clangd`, `lldb-dap`).
- **`:feature:workspace`** — `roicpp.json` config UI, CMake/Makefile target discovery, 4 project templates, ZIP Import/Export, and full Git CLI integration (status v2, visual diff, branches, Android Keystore AES-256-GCM PAT & SSH keys).
- **`:feature:editor`** — Sora Editor with C++20 highlighting, live `clangd` diagnostics squiggles, autocomplete hook, breakpoint gutter icons, debug line highlighting, and touch Symbol Input Bar (`● BP`, `Format`, `Hover`, `Def`).
- **`:feature:build`** — Single-file Clang++, CMake + Ninja (`compile_commands.json`), Makefile engine, and Clang/LLD diagnostic parser.
- **`:feature:terminal`** — Multi-tab interactive PTY Terminal (`Run` & `Shell`) with VT100/ANSI buffer and Extra Keys bar.
- **`:feature:lsp`** — LSP 3.17 JSON-RPC 2.0 `clangd` client (Smart Mobile Profile: `--pch-storage=disk --malloc-trim --limit-results=50 -j=2`, 2-min background auto-suspend) & `clang-format`.
- **`:feature:testrunner`** — File-based test cases (`.roicpp/tests/<target>/`), `TestJudgeEngine` (Wall/CPU time & Peak RSS via `wait4`), Token/Exact comparator, color-coded WA diff, and `AC`/`WA`/`TLE`/`MLE`/`RE`/`CE` verdicts.
- **`:feature:debugger`** — `lldb-dap` Debug Adapter Protocol (DAP) client with Interactive PTY (`runInTerminal`) or Test Case `.in` stdin redirect, conditional breakpoints, stepping, call stack, expandable variables tree, watch expressions, and debug console evaluator.

## Build & Verify
```bash
# Run JVM Unit Tests across all modules
./gradlew testDebugUnitTest testSideloadDebugUnitTest

# Build Sideload Debug APK (compiles JNI C++ for arm64-v8a & x86_64)
./gradlew assembleSideloadDebug

# Run Android Lint
./gradlew lintSideloadDebug
```

## Dual Distribution Flavors
- `sideload` (`targetSdk = 28`): Full POSIX `execve()` for on-device compilation, CMake, Git, `clangd`, and `lldb-dap`.
- `playstore` (`targetSdk = 35`): Extensible flavor for future Play Store packaging.
