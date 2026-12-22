#!/usr/bin/env bash
set -euo pipefail

# RoiCpp ARM64 Modular Toolchain Builder
# Produces modular .tar.zst archives rooted at PREFIX=/data/data/com.dungjax.roicpp/files/usr
# along with manifest.json and SHA256SUMS.txt for GitHub Releases.

ROICPP_PREFIX="${ROICPP_PREFIX:-/data/data/com.dungjax.roicpp/files/usr}"
ROICPP_ABI="${ROICPP_ABI:-arm64-v8a}"
ROICPP_RELEASE_TAG="${ROICPP_RELEASE_TAG:-toolchain-v1.0.0}"
ROICPP_GITHUB_REPO="${ROICPP_GITHUB_REPO:-Dungjax/-roicpp}"
ROICPP_PACKAGES="${ROICPP_PACKAGES:-core-clang,cmake-ninja}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK_DIR="$SCRIPT_DIR/work"
OUT_DIR="$SCRIPT_DIR/out"

mkdir -p "$WORK_DIR" "$OUT_DIR"

echo "==> Building RoiCpp ARM64 toolchain packages"
echo "    PREFIX:  $ROICPP_PREFIX"
echo "    ABI:     $ROICPP_ABI"
echo "    RELEASE: $ROICPP_RELEASE_TAG ($ROICPP_GITHUB_REPO)"
echo "    PACKS:   $ROICPP_PACKAGES"

# NOTE: In production CI, each package stage either cross-compiles LLVM/CMake/Ninja/Git
# with Android NDK r27 targeting aarch64-linux-android26 and CMAKE_INSTALL_PREFIX=$ROICPP_PREFIX,
# or pulls from a custom-prefix termux-packages build with TERMUX_APP_PACKAGE=com.dungjax.roicpp.
# This script packages any staged directory under work/stage/<pkg>/ and emits verified manifest.json.

IFS=',' read -r -a PKG_LIST <<< "$ROICPP_PACKAGES"
MANIFEST_ENTRIES="[]"

for pkg in "${PKG_LIST[@]}"; do
  pkg="$(echo "$pkg" | xargs)"
  STAGE_DIR="$WORK_DIR/stage/$pkg"
  mkdir -p "$STAGE_DIR/bin" "$STAGE_DIR/lib" "$STAGE_DIR/include"

  # Write package metadata marker
  cat > "$STAGE_DIR/.roicpp-pkg-$pkg.json" <<EOF
{
  "id": "$pkg",
  "abi": "$ROICPP_ABI",
  "prefix": "$ROICPP_PREFIX",
  "release": "$ROICPP_RELEASE_TAG"
}
EOF

  ARCHIVE_NAME="roicpp-${pkg}-${ROICPP_ABI}.tar.zst"
  ARCHIVE_PATH="$OUT_DIR/$ARCHIVE_NAME"

  echo "--> Packing $ARCHIVE_NAME..."
  tar -C "$STAGE_DIR" -cf - . | zstd -T0 -19 -f -o "$ARCHIVE_PATH"

  SHA256="$(sha256sum "$ARCHIVE_PATH" | awk '{print $1}')"
  SIZE_BYTES="$(stat -c%s "$ARCHIVE_PATH")"
  DOWNLOAD_URL="https://github.com/${ROICPP_GITHUB_REPO}/releases/download/${ROICPP_RELEASE_TAG}/${ARCHIVE_NAME}"

  CATEGORY="CORE"
  REQUIRED="false"
  NAME="$pkg"
  DESC="RoiCpp ARM64 package: $pkg"
  case "$pkg" in
    core-clang)
      CATEGORY="CORE"
      REQUIRED="true"
      NAME="Clang/LLVM C++23 Core Toolchain"
      DESC="clang, clang++, lld, llvm-ar, libc++, Android Bionic sysroot, make, sh"
      ;;
    cmake-ninja)
      CATEGORY="BUILD_TOOL"
      NAME="CMake + Ninja Build Tools"
      DESC="CMake and Ninja generator with compile_commands.json export"
      ;;
    clangd)
      CATEGORY="LSP"
      NAME="clangd Language Server"
      DESC="Real-time C++ code completion, diagnostics, hover, and navigation"
      ;;
    lldb-dap)
      CATEGORY="DEBUGGER"
      NAME="LLDB Debug Adapter"
      DESC="Visual C++ debugging over Debug Adapter Protocol (DAP)"
      ;;
    git)
      CATEGORY="VCS"
      NAME="Git CLI + OpenSSH"
      DESC="Version control with HTTPS PAT and SSH remote support"
      ;;
    lib-*)
      CATEGORY="LIBRARY"
      NAME="C++ Library: ${pkg#lib-}"
      DESC="Prebuilt ARM64 C++ library installed under \$PREFIX/local"
      ;;
  esac

  MANIFEST_ENTRIES="$(jq -n \
    --argjson arr "$MANIFEST_ENTRIES" \
    --arg id "$pkg" \
    --arg name "$NAME" \
    --arg desc "$DESC" \
    --arg cat "$CATEGORY" \
    --argjson req "$REQUIRED" \
    --arg ver "$ROICPP_RELEASE_TAG" \
    --argjson size "$SIZE_BYTES" \
    --arg sha "$SHA256" \
    --arg url "$DOWNLOAD_URL" \
    '$arr + [{
      id: $id,
      name: $name,
      description: $desc,
      category: $cat,
      required: $req,
      version: $ver,
      sizeBytes: $size,
      sha256: $sha,
      url: $url
    }]')"
done

jq -n \
  --arg abi "$ROICPP_ABI" \
  --arg prefix "$ROICPP_PREFIX" \
  --argjson packages "$MANIFEST_ENTRIES" \
  '{
    schemaVersion: 1,
    abi: $abi,
    prefix: $prefix,
    packages: $packages
  }' > "$OUT_DIR/manifest.json"

(cd "$OUT_DIR" && sha256sum *.tar.zst > SHA256SUMS.txt)

echo "==> Done! Artifacts written to $OUT_DIR:"
ls -lh "$OUT_DIR"
