#!/bin/bash
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# smoke-test.sh - checks that the installed app starts: its version, then its window on a virtual screen
set -euo pipefail

MAX_WAIT_SEC=40

smbcommander --version

# a virtual screen has no graphics card: without this the log fills with the failed attempts to use one
export SKIKO_RENDER_API=SOFTWARE

xvfb-run -a bash -euc '
    smbcommander > /tmp/smbcommander.log 2>&1 &
    for ((i = 0; i < '"$MAX_WAIT_SEC"'; i++)); do
        if xwininfo -root -tree | grep -q "\"SMBCommander\""; then
            # a window that opens and then fails to draw ends the program soon after
            sleep 3
            kill -0 $! && ! grep -iE "exception|error" /tmp/smbcommander.log && echo "Finestra aperta" && kill $! && exit 0
            break
        fi
        sleep 1
    done
    cat /tmp/smbcommander.log
    exit 1
'
