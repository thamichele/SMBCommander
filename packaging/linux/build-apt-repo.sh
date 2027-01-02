#!/bin/bash
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# build-apt-repo.sh - makes the index apt reads, next to the .deb in packaging/linux/out
#
# The repository has no folders, because its files are the attachments of a GitHub release. sign-repo.sh signs it.
set -euo pipefail

cd "$(dirname "$(readlink -f "$0")")/out"
apt-ftparchive packages . | sed 's|^Filename: \./|Filename: |' > Packages
# written elsewhere first: a Release file in the folder would list itself
release=$(mktemp)
apt-ftparchive -o APT::FTPArchive::Release::Origin=SMBCommander -o APT::FTPArchive::Release::Label=SMBCommander \
    -o APT::FTPArchive::Release::Suite=stable -o APT::FTPArchive::Release::Architectures=amd64 \
    -o APT::FTPArchive::Release::Patterns::=Packages release . > "$release"
install -m644 "$release" Release
rm "$release"
