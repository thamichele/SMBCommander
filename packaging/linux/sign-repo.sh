#!/bin/bash
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# sign-repo.sh - signs the pacman and apt repositories in a folder, and puts the public key next to them
#
#   RELEASE_KEYSTORE_PASSWORD=... sign-repo.sh <folder> <keystore.p12> [fingerprint the key must have]
#
# The key is the one that already signs the F-Droid repository (alias "repo"), dressed as an OpenPGP key: no second
# secret to keep. The OpenPGP fingerprint comes from that key and from KEY_DATE: changing either would make every
# PC that installed the app refuse its updates.
set -euo pipefail

KEY_DATE=20270102T000000
KEY_NAME='SMBCommander repository'
IMPORT_TRIES=5

folder=$1
keystore=$2
expected=${3:-}

# private folder: for a moment it holds the key, protected by a password that lives as long as this script. GnuPG
# refuses a PKCS#12 file with a password over 31 characters, and the one of the keystore may be longer
TEMP_PASSWORD=$(openssl rand -hex 15)
export TEMP_PASSWORD
GNUPGHOME=$(mktemp -d)
export GNUPGHOME
trap 'gpgconf --kill gpg-agent; rm -r "${GNUPGHOME:?}"' EXIT
echo allow-loopback-pinentry > "$GNUPGHOME/gpg-agent.conf"

# only the alias "repo" leaves the keystore: the key that signs the APK must not enter GnuPG
keytool -importkeystore -srckeystore "$keystore" -srcstorepass:env RELEASE_KEYSTORE_PASSWORD -srcalias repo \
    -destkeystore "$GNUPGHOME/repo.p12" -deststoretype pkcs12 -deststorepass:env TEMP_PASSWORD -noprompt

# run_gpg() - runs a GnuPG program with the password on a descriptor of its own, never among the arguments
# @1: gpg or gpgsm; the rest are its arguments
run_gpg() {
    local program=$1
    shift
    "$program" --batch --yes --quiet --pinentry-mode loopback --passphrase-fd 3 "$@" 3<<< "$TEMP_PASSWORD"
}

# import_key() - gives the key of repo.p12 to GnuPG
#
# GnuPG cannot read the newer encryption of keytool, so the key goes through the older one. About one file in thirty
# still fails to decrypt: gpgsm stumbles on some of the random salts, always on the same ones. The next try has a new salt.
#
# Return: 0 once imported, 1 when every try failed.
import_key() {
    local i
    for ((i = 1; i <= IMPORT_TRIES; i++)); do
        openssl pkcs12 -in "$GNUPGHOME/repo.p12" -passin env:TEMP_PASSWORD -nodes |
            openssl pkcs12 -export -legacy -keypbe PBE-SHA1-3DES -certpbe PBE-SHA1-3DES -macalg sha1 \
                -passout env:TEMP_PASSWORD -out "$GNUPGHOME/legacy.p12"
        if run_gpg gpgsm --import "$GNUPGHOME/legacy.p12" 2> "$GNUPGHOME/import.log"; then return 0; fi
    done
    cat "$GNUPGHOME/import.log" >&2
    return 1
}

import_key
grip=$(basename "$GNUPGHOME"/private-keys-v1.d/*.key .key)
run_gpg gpg --generate-key <<KEY
Key-Type: RSA
Key-Grip: $grip
Key-Usage: sign,cert
Name-Real: $KEY_NAME
Creation-Date: $KEY_DATE
Expire-Date: 0
%commit
KEY

fingerprint=$(gpg --batch --with-colons --list-secret-keys | sed -n 's/^fpr:*\([0-9A-F]*\):$/\1/p')
echo "Impronta della chiave: $fingerprint"
if [ -n "$expected" ] && [ "$fingerprint" != "$expected" ]; then
    echo "::error::La chiave dei repository Linux non è $expected: i PC già configurati rifiuterebbero gli aggiornamenti"
    exit 1
fi

cd "$folder"
gpg --batch --armor --export "$fingerprint" > smbcommander.asc
run_gpg gpg --clearsign --output InRelease Release
for file in smbcommander-*.pkg.tar.zst smbcommander.db smbcommander.files; do
    run_gpg gpg --detach-sign --output "$file.sig" "$file"
done
