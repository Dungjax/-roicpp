#!/usr/bin/env bash
set -euo pipefail

# RoiCpp ARM64 Modular Toolchain Builder
# Produces real Bionic ARM64 .tar.zst archives rooted at
# PREFIX=/data/data/com.dungjax.roicpp/files/usr along with manifest.json
# and SHA256SUMS.txt for GitHub Releases.

ROICPP_PREFIX="${ROICPP_PREFIX:-/data/data/com.dungjax.roicpp/files/usr}"
ROICPP_ABI="${ROICPP_ABI:-arm64-v8a}"
ROICPP_RELEASE_TAG="${ROICPP_RELEASE_TAG:-toolchain-v1.0.2}"
ROICPP_GITHUB_REPO="${ROICPP_GITHUB_REPO:-Dungjax/-roicpp}"
ROICPP_PACKAGES="${ROICPP_PACKAGES:-core-clang,cmake-ninja,git,lldb-dap}"
ROICPP_SKIP_FETCH="${ROICPP_SKIP_FETCH:-0}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK_DIR="$SCRIPT_DIR/work"
OUT_DIR="$SCRIPT_DIR/out"

mkdir -p "$WORK_DIR" "$OUT_DIR"

echo "==> Building RoiCpp ARM64 toolchain packages"
echo "    PREFIX:  $ROICPP_PREFIX"
echo "    ABI:     $ROICPP_ABI"
echo "    RELEASE: $ROICPP_RELEASE_TAG ($ROICPP_GITHUB_REPO)"
echo "    PACKS:   $ROICPP_PACKAGES"

IFS=',' read -r -a PKG_LIST <<< "$ROICPP_PACKAGES"
MANIFEST_ENTRIES="[]"

for pkg in "${PKG_LIST[@]}"; do
  pkg="$(echo "$pkg" | xargs)"
  [ -z "$pkg" ] && continue
  STAGE_DIR="$WORK_DIR/stage/$pkg"

  if [ "$ROICPP_SKIP_FETCH" != "1" ]; then
    for tool in python3 dpkg-deb patchelf readelf curl zstd tar sha256sum jq; do
      if ! command -v "$tool" >/dev/null 2>&1; then
        echo "ERROR: Required host tool '$tool' is missing." >&2
        exit 1
      fi
    done

    python3 "$SCRIPT_DIR/repackage-termux.py" \
      --package "$pkg" \
      --stage-dir "$STAGE_DIR" \
      --work-dir "$WORK_DIR" \
      --prefix "$ROICPP_PREFIX" \
      --print-version
  else
    mkdir -p "$STAGE_DIR"
  fi

  # Guard against ever publishing an empty/stub archive again
  case "$pkg" in
    core-clang)
      for req in bin/clang bin/clang++ bin/ld.lld bin/make bin/sh; do
        test -e "$STAGE_DIR/$req" || { echo "ERROR: Missing $req in $STAGE_DIR" >&2; exit 1; }
      done
      ;;
    cmake-ninja)
      for req in bin/cmake bin/ninja; do
        test -e "$STAGE_DIR/$req" || { echo "ERROR: Missing $req in $STAGE_DIR" >&2; exit 1; }
      done
      ;;
    git)
      test -e "$STAGE_DIR/bin/git" || { echo "ERROR: Missing bin/git in $STAGE_DIR" >&2; exit 1; }
      ;;
    clangd)
      test -e "$STAGE_DIR/bin/clangd" || { echo "ERROR: Missing bin/clangd in $STAGE_DIR" >&2; exit 1; }
      ;;
    lldb-dap)
      test -e "$STAGE_DIR/bin/lldb-dap" || { echo "ERROR: Missing bin/lldb-dap in $STAGE_DIR" >&2; exit 1; }
      ;;
  esac

  PKG_VERSION="$ROICPP_RELEASE_TAG"
  if [ -f "$STAGE_DIR/.upstream-version" ]; then
    PKG_VERSION="$(cat "$STAGE_DIR/.upstream-version")"
    rm -f "$STAGE_DIR/.upstream-version"
  fi

  # Write package metadata marker
  cat > "$STAGE_DIR/.roicpp-pkg-$pkg.json" <<EOF
{
  "id": "$pkg",
  "abi": "$ROICPP_ABI",
  "prefix": "$ROICPP_PREFIX",
  "release": "$ROICPP_RELEASE_TAG",
  "version": "$PKG_VERSION"
}
EOF

  ARCHIVE_NAME="roicpp-${pkg}-${ROICPP_ABI}.tar.zst"
  ARCHIVE_PATH="$OUT_DIR/$ARCHIVE_NAME"

  echo "--> Packing $ARCHIVE_NAME (version $PKG_VERSION)..."
  tar -C "$STAGE_DIR" -cf - . | zstd -T0 -12 -f -o "$ARCHIVE_PATH"

  SHA256="$(sha256sum "$ARCHIVE_PATH" | awk '{print $1}')"
  SIZE_BYTES="$(stat -c%s "$ARCHIVE_PATH")"

  # Reject suspiciously tiny archives (< 100 KB) for known binary packages
  if [[ "$pkg" =~ ^(core-clang|cmake-ninja|git|clangd|lldb-dap)$ ]] && [ "$SIZE_BYTES" -lt 102400 ]; then
    echo "ERROR: Archive $ARCHIVE_NAME is unexpectedly small ($SIZE_BYTES bytes) — aborting!" >&2
    exit 1
  fi

  DOWNLOAD_URL="https://github.com/${ROICPP_GITHUB_REPO}/releases/download/${ROICPP_RELEASE_TAG}/${ARCHIVE_NAME}"

  CATEGORY="CORE"
  REQUIRED="false"
  NAME="$pkg"
  DESC="RoiCpp ARM64 package: $pkg"
  case "$pkg" in
    core-clang)
      CATEGORY="CORE"
      REQUIRED="true"
      NAME="Clang/LLVM Core Toolchain"
      DESC="clang, clang++, clangd, clang-format, lld, llvm-ar, libc++, Bionic sysroot, make, sh"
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
      NAME="Git CLI + TLS"
      DESC="Full Git CLI with curl, OpenSSL, and CA certificates for HTTPS PAT remotes"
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
    --arg ver "$PKG_VERSION" \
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
