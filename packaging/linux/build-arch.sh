#!/bin/bash
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# build-arch.sh - makes the Arch package and the index pacman reads, inside an archlinux container
#
# Runs as root with the repository in /repo, and writes into packaging/linux/out.
set -euo pipefail

pacman -Syu --noconfirm --needed base-devel
# makepkg refuses to run as root
useradd -m builder
cp -r /repo /home/builder/repo
chown -R builder /home/builder/repo
cd /home/builder/repo/packaging/linux
su builder -c "makepkg --nodeps"

cd /repo/packaging/linux/out
install -m644 /home/builder/repo/packaging/linux/smbcommander-*-x86_64.pkg.tar.zst .
repo-add smbcommander.db.tar.gz smbcommander-*-x86_64.pkg.tar.zst
# repo-add makes links to the archives: a GitHub release holds only plain files, and pacman asks for these names
for index in db files; do
    rm "smbcommander.$index"
    mv "smbcommander.$index.tar.gz" "smbcommander.$index"
done
