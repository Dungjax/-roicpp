# RoiCpp — Offline C++ IDE for Android

**RoiCpp** (`com.dungjax.roicpp`) is a native Android C++ IDE built with **Kotlin + Jetpack Compose**, **Sora Editor**, **JNI POSIX PTY**, and a modular offline **ARM64 Clang/LLVM toolchain** (`PREFIX=/data/data/com.dungjax.roicpp/files/usr`).

## Architecture Highlights
- **Multi-Module Gradle Project**:
  - `:app` — Adaptive VS Code-style IDE UI (Phone Drawer / Tablet Split-Pane), Hilt DI, `IdeRuntimeService` foreground service.
  - `:core:common`, `:core:ui`, `:core:data` — Coroutines, Material 3 IDE Theme, Preferences DataStore, Room DB.
  - `:core:native-pty` — JNI C++17 POSIX PTY (`openpt`/`fork`/`setsid`/`execve`/`TIOCSWINSZ`) & `wait4`/`rusage` resource profiler (`arm64-v8a`, `x86_64`).
  - `:feature:toolchain` — Modular ARM64 bootstrapper, `manifest.json` SHA-256 verification, symlink-preserving `.tar.zst`/`.tar.xz` extractor with path traversal protection, and offline archive import.
  - `:feature:workspace` — `roicpp.json` config, starter templates, File Explorer CRUD, external-storage build routing.
  - `:feature:editor` — Sora Editor with C++20 lexical highlighting, 4 themes (One Dark, Dracula, Monokai, GitHub Light), touch Symbol Input Bar, and diagnostic jump.
  - `:feature:build` — Single-file Clang++, CMake + Ninja (`compile_commands.json`), Makefile engine, and Clang/LLD diagnostic parser.
  - `:feature:terminal` — Multi-tab interactive PTY Terminal (`Run` & `Shell`) with VT100/ANSI buffer and Extra Keys bar.
- **Dual Distribution Flavors**:
  - `sideload` (`targetSdk = 28`): Full POSIX `execve()` for on-device compilation, CMake, Git, `clangd`, and `lldb-dap`.
  - `playstore` (`targetSdk = 35`): Extensible flavor for future Play Store packaging.

## Build & Verify
```bash
# Run JVM Unit Tests across all modules
./gradlew testSideloadDebugUnitTest

# Build Sideload Debug APK (compiles JNI C++ for arm64-v8a & x86_64)
./gradlew assembleSideloadDebug

# Run Android Lint
./gradlew lintSideloadDebug
```
