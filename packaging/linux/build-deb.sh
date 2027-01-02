#!/bin/bash
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# build-deb.sh - makes the Debian and Ubuntu package
#
# Needs the folder made by "./gradlew :desktop:createDistributable". Writes
# packaging/linux/out/smbcommander-linux-amd64.deb: the name has no version, so the install commands never change.
set -euo pipefail

here=$(dirname "$(readlink -f "$0")")
repo=$here/../..
version=$(sed -n 's/^appVersion=//p' "$repo/gradle.properties")
root=$(mktemp -d)
trap 'rm -rf "$root"' EXIT

"$here/stage.sh" "$repo/desktop/build/compose/binaries/main/app/smbcommander" "$root"
mkdir -p "$root/DEBIAN" "$here/out"
# the libraries are those the window (Skia, AWT) loads; secret-tool keeps the password in the keyring
cat > "$root/DEBIAN/control" <<CONTROL
Package: smbcommander
Version: $version
Architecture: amd64
Maintainer: thamichele <169723012+thamichele@users.noreply.github.com>
Section: utils
Priority: optional
Installed-Size: $(du -sk "$root/opt" | cut -f1)
Depends: libc6, libstdc++6, libgl1, libfontconfig1, fonts-dejavu-core | fonts-liberation | fonts-noto-core, libx11-6, libxext6, libxi6, libxrender1, libxtst6, xdg-utils
Recommends: libsecret-tools
Homepage: https://github.com/thamichele/SMBCommander
Description: File manager per il NAS di casa
 Gestisce i file di un NAS o di un computer che condivide cartelle via SMB 2/3,
 con trasferimenti verificati, cestino e modifica sicura dei file.
CONTROL
dpkg-deb --root-owner-group -Zxz --build "$root" "$here/out/smbcommander-linux-amd64.deb"
