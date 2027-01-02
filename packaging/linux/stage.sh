#!/bin/bash
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# stage.sh - lays out the files of the Linux app as they go on the system
#
# Used by both packages, so that Debian and Arch install the same files:
#   stage.sh <app folder made by createDistributable> <destination root>
set -euo pipefail

app=$1
root=$2
here=$(dirname "$(readlink -f "$0")")

mkdir -p "$root/opt" "$root/usr/bin"
cp -r "$app" "$root/opt/smbcommander"
ln -s /opt/smbcommander/bin/smbcommander "$root/usr/bin/smbcommander"
install -Dm644 "$here/smbcommander.desktop" "$root/usr/share/applications/smbcommander.desktop"
install -Dm644 "$here/../../fdroid/icon.png" "$root/usr/share/icons/hicolor/512x512/apps/smbcommander.png"
chmod -R u=rwX,go=rX "$root"
