#!/usr/bin/env bash
# Fetches prebuilt proot (Termux fork, GPL-2.0) + its deps for Android and repackages
# them as lib*.so files under app/src/main/jniLibs/<abi>/.
#
# Why: since Android 10 (targetSdk >= 29) apps may not execve() files in their data dir.
# Files in the APK's native library dir *are* executable, so we ship every binary there.
#
# Output per ABI:
#   libproot.so            proot executable
#   libproot-loader.so     proot's loader (64-bit guests)
#   libproot-loader32.so   proot's loader (32-bit guests)
#   libtalloc.so           talloc (renamed from libtalloc.so.2)
#   libandroid-shmem.so    SysV shm emulation
#
# Requires: curl, ar, tar, python3 (pip) for patchelf.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/jniLibs"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

REPO=https://packages.termux.dev/apt/termux-main
PKGS=(proot libtalloc libandroid-shmem)
declare -A ABI=( [aarch64]=arm64-v8a [x86_64]=x86_64 )

PATCHELF="$(command -v patchelf || true)"
if [[ -z "$PATCHELF" ]]; then
  pip install --quiet --target "$WORK/pe" patchelf
  PATCHELF="$WORK/pe/bin/patchelf"
fi

for arch in "${!ABI[@]}"; do
  abi="${ABI[$arch]}"
  echo "==> $arch ($abi)"
  curl -fsSL "$REPO/dists/stable/main/binary-$arch/Packages" -o "$WORK/Packages-$arch"
  for p in "${PKGS[@]}"; do
    file=$(awk -v p="$p" '$0=="Package: "p{f=1} f&&/^Filename:/{print $2; exit}' "$WORK/Packages-$arch")
    sha=$(awk -v p="$p" '$0=="Package: "p{f=1} f&&/^SHA256:/{print $2; exit}' "$WORK/Packages-$arch")
    d="$WORK/$arch/$p"; mkdir -p "$d"
    curl -fsSL "$REPO/$file" -o "$d.deb"
    echo "$sha  $d.deb" | sha256sum -c --quiet
    (cd "$d" && ar x "../$p.deb" && tar xf data.tar.*)
    echo "    $file"
  done
  usr="data/data/com.termux/files/usr"
  dst="$OUT/$abi"; mkdir -p "$dst"
  cp "$WORK/$arch/proot/$usr/bin/proot"                 "$dst/libproot.so"
  cp "$WORK/$arch/proot/$usr/libexec/proot/loader"      "$dst/libproot-loader.so"
  if [[ -f "$WORK/$arch/proot/$usr/libexec/proot/loader32" ]]; then
    cp "$WORK/$arch/proot/$usr/libexec/proot/loader32"  "$dst/libproot-loader32.so"
  fi
  cp "$(ls "$WORK/$arch/libtalloc/$usr/lib/"libtalloc.so.2.*)" "$dst/libtalloc.so"
  cp "$WORK/$arch/libandroid-shmem/$usr/lib/libandroid-shmem.so" "$dst/libandroid-shmem.so"

  "$PATCHELF" --replace-needed libtalloc.so.2 libtalloc.so "$dst/libproot.so"
  "$PATCHELF" --set-soname libtalloc.so "$dst/libtalloc.so"
  for f in libproot.so libtalloc.so libandroid-shmem.so; do
    "$PATCHELF" --remove-rpath "$dst/$f"
  done
  chmod 755 "$dst"/*.so
done

echo "Done. Native libs in $OUT"
