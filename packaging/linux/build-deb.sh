#!/bin/bash
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# build-deb.sh - makes the Debian and Ubuntu package
#
# Needs the folder made by "./gradlew :desktop:createDistributable". Writes into packaging/linux/out.
set -euo pipefail

here=$(dirname "$(readlink -f "$0")")
repo=$here/../..
version=$(sed -n 's/^appVersion=//p' "$repo/gradle.properties")
root=$(mktemp -d)
trap 'rm -rf "$root"' EXIT

"$here/stage.sh" "$repo/desktop/build/compose/binaries/main/app/smbcommander" "$root"
mkdir -p "$root/DEBIAN" "$here/out"
# the libraries are those the window (Skia, AWT) loads; secret-tool keeps the password in the keyring;
# libmpv plays videos and music inside the app, and Ubuntu 22.04 has only its version 1; libheif
# opens the photos of recent phones: since 1.16 its decoder is a package of its own, before it is inside
cat > "$root/DEBIAN/control" <<CONTROL
Package: smbcommander
Version: $version
Architecture: amd64
Maintainer: thamichele <169723012+thamichele@users.noreply.github.com>
Section: utils
Priority: optional
Installed-Size: $(du -sk "$root/opt" | cut -f1)
Depends: libc6, libstdc++6, libgl1, libfontconfig1, fonts-dejavu-core | fonts-liberation | fonts-noto-core, libx11-6, libxext6, libxi6, libxrender1, libxtst6, xdg-utils, libmpv2 | libmpv1, libheif1, libheif-plugin-libde265 | libheif1 (<< 1.16)
Recommends: libsecret-tools
Homepage: https://github.com/thamichele/SMBCommander
Description: File manager per il NAS di casa
 Gestisce i file di un NAS o di un computer che condivide cartelle via SMB 2/3,
 con trasferimenti verificati, cestino e modifica sicura dei file.
CONTROL
dpkg-deb --root-owner-group -Zxz --build "$root" "$here/out/smbcommander_${version}_amd64.deb"
