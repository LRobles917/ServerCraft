#!/bin/sh
# Checks the macOS disk image on a Mac: the app runs from a copy, and opened the way
# Finder opens it, it gets a PATH where Docker is found.
#
#   check-dmg.sh <.dmg file>
set -eu

DISK_IMAGE=$1
CHECK_DIRECTORY=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
WORK_DIRECTORY=$(mktemp -d)
MOUNT_DIRECTORY="$WORK_DIRECTORY/mount"
APPLICATION="$WORK_DIRECTORY/ServerCraft.app"

hdiutil attach -quiet -nobrowse -readonly -mountpoint "$MOUNT_DIRECTORY" "$DISK_IMAGE"
cp -R "$MOUNT_DIRECTORY/ServerCraft.app" "$APPLICATION"
hdiutil detach -quiet "$MOUNT_DIRECTORY"
codesign --verify --deep "$APPLICATION" || echo "warning: the app's signature does not verify"

"$CHECK_DIRECTORY/check-installed-app.sh" "$APPLICATION/Contents/MacOS/ServerCraft"

# "open" hands its own environment on, so it gets an empty one, as from Finder.
env -i HOME="$HOME" USER="$(id -un)" /usr/bin/open -n "$APPLICATION"
sleep 10
APPLICATION_PROCESS=$(pgrep -f "$APPLICATION/Contents/MacOS/ServerCraft" | head -n 1)
[ -n "$APPLICATION_PROCESS" ] || { echo "FAILED: the app did not stay open" >&2; exit 1; }
APPLICATION_PATH=$(ps eww -o command= -p "$APPLICATION_PROCESS" | tr ' ' '\n' | grep '^PATH=' || true)
kill "$APPLICATION_PROCESS"
case "$APPLICATION_PATH" in
    *Docker.app*) echo "ok: opened like Finder does, with $APPLICATION_PATH" ;;
    *) echo "FAILED: Docker is not on the app's PATH: $APPLICATION_PATH" >&2; exit 1 ;;
esac
