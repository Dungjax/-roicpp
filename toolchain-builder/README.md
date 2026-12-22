# RoiCpp ARM64 Toolchain Builder

Produces modular offline `.tar.zst` toolchain archives targeted at:

- **Package ID:** `com.dungjax.roicpp`
- **PREFIX:** `/data/data/com.dungjax.roicpp/files/usr`
- **Primary ABI:** `arm64-v8a` (`aarch64-linux-android26`)

## Package Layout

Each `.tar.zst` archive unpacks directly into `$PREFIX`:

```text
bin/        # clang, clang++, lld, cmake, ninja, make, git, clangd, lldb-dap, sh
lib/        # libc++_shared.so, libLLVM.so, libclang.so, runtime libs
include/    # c++/v1 headers & Android Bionic sysroot headers
local/      # Prebuilt C++ libraries (fmt, nlohmann-json, Catch2, Eigen, Boost, SQLite, OpenSSL)
```

## Usage

```bash
ROICPP_RELEASE_TAG=toolchain-v1.0.0 \
ROICPP_PACKAGES=core-clang,cmake-ninja,clangd,lldb-dap,git \
./toolchain-builder/build-toolchain.sh
```

Outputs are written to `toolchain-builder/out/`:
- `roicpp-<pkg>-arm64-v8a.tar.zst`
- `manifest.json` (consumed by `ToolchainManager`)
- `SHA256SUMS.txt`

Users can either download directly from GitHub Releases inside RoiCpp or import any `.tar.zst` / `.tar.xz` / `.tar.gz` archive offline via **Toolchain Manager → Import**.
