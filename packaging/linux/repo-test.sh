#!/bin/bash
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# repo-test.sh - on a clean Debian or Arch: updates an older version from the repository, then starts the app
#
#   repo-test.sh <Debian|Arch> <address of the repository> <fingerprint of its key>
#
# The commands are those of release-notes.md, read from there: what is tested is what the user is told to type. Only
# the address and the key change, as the real ones exist after the release.
set -euo pipefail

system=$1
address=$2
fingerprint=$3
here=$(dirname "$(readlink -f "$0")")
work=$(mktemp -d)

# documented() - the commands written under the heading of this system
documented() {
    awk -v start="^[*][*]$system" '$0 ~ start {on=1} on && /^```$/ {exit} on && code {print} on && /^```bash/ {code=1}' \
        "$here/release-notes.md" |
        sed -e "s|https://github.com/thamichele/SMBCommander/releases/latest/download|$address|g" \
            -e "s|36D6C8D8F7694FB7C39880067BB4BF995A49B6A4|$fingerprint|g" -e 's/pacman -Syu/pacman --noconfirm -Syu/'
}

# install_older() - installs the package of the repository relabelled as version 0.0.1, without the libraries of the
# players, as versions up to 1.32.1 were: the update has to bring them
install_older() {
    if [ "$system" = Debian ]; then
        dpkg-deb -R "$here"/out/smbcommander_*.deb "$work/old"
        sed -i -e 's/^Version: .*/Version: 0.0.1/' -e '/^Depends: /s/, libmpv2.*//' "$work/old/DEBIAN/control"
        dpkg-deb -Znone -b "$work/old" "$work/old.deb"
        apt-get install -qy "$work/old.deb"
    else
        mkdir "$work/old"
        bsdtar -xf "$here"/out/smbcommander-*.pkg.tar.zst -C "$work/old"
        sed -i -e 's/^pkgver = .*/pkgver = 0.0.1-1/' -e '/^depend = \(mpv\|libheif\)$/d' "$work/old/.PKGINFO"
        (cd "$work/old" && bsdtar -cf "$work/old.pkg.tar" .PKGINFO .BUILDINFO .MTREE opt usr)
        pacman -U --noconfirm "$work/old.pkg.tar"
    fi
}

installed_version() {
    if [ "$system" = Debian ]; then dpkg-query -W -f '${Version}' smbcommander; else pacman -Q smbcommander; fi
}

# has_players() - true when the libraries for videos, music and the photos of phones are all installed
has_players() {
    if [ "$system" = Debian ]; then
        dpkg-query -W -f '${db:Status-Status} ${Package} ${Version}\n' libmpv2 libheif1 libheif-plugin-libde265
    else
        pacman -Q mpv libheif libde265
    fi
}

install_older
if has_players; then echo "Le librerie dei lettori c'erano già: la prova non dice nulla" >&2; exit 1; fi
echo "Prima: $(installed_version)"
documented > "$work/commands.sh"
grep -q smbcommander "$work/commands.sh"
cat "$work/commands.sh"
bash -euo pipefail "$work/commands.sh"
echo "Dopo: $(installed_version)"
if [[ $(installed_version) == *0.0.1* ]]; then exit 1; fi
has_players

bash "$here/smoke-test.sh"
