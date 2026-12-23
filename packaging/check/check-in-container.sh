#!/bin/sh
# Installs a Linux installer in a clean container without Java, checks it with
# check-installed-app.sh, then removes it and makes sure the app folder is gone and the
# settings are not.
#
#   check-in-container.sh <image> <installer file, relative to the project folder>
#   e.g. check-in-container.sh debian:12 dist/ServerCraft-1.0.0-linux-amd64.deb
set -eu

IMAGE=$1
INSTALLER=$2
PROJECT_DIRECTORY=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
CONTAINER_RUNTIME=$(command -v podman || command -v docker)

case "$INSTALLER" in
    *.rpm)
        INSTALL_COMMAND="dnf -yq install /project/$INSTALLER xorg-x11-server-Xvfb"
        REMOVE_COMMAND="dnf -yq remove servercraft" ;;
    *.deb)
        # --no-install-recommends proves that the package itself asks for all it needs.
        # Every desktop has the applications folder; a bare container doesn't, and
        # xdg-desktop-menu then fails the installation.
        INSTALL_COMMAND="mkdir -p /usr/share/applications && apt-get -qq update && DEBIAN_FRONTEND=noninteractive apt-get -yqq install --no-install-recommends /project/$INSTALLER xvfb xauth"
        REMOVE_COMMAND="apt-get -yqq remove servercraft" ;;
    *) echo "not an .rpm or .deb: $INSTALLER" >&2; exit 2 ;;
esac

"$CONTAINER_RUNTIME" run --rm --security-opt label=disable -v "$PROJECT_DIRECTORY:/project:ro" "$IMAGE" sh -euc "
    { $INSTALL_COMMAND; } > /tmp/install.log 2>&1 || { tail -n 30 /tmp/install.log; exit 1; }
    ! command -v java > /dev/null || { echo 'FAILED: this image has its own Java'; exit 1; }
    # xdg-desktop-menu picks whichever of the two folders is first on this distro.
    ls /usr/share/applications /usr/local/share/applications 2>/dev/null | grep -qi servercraft \
        || { echo 'FAILED: no app menu entry'; exit 1; }
    /project/packaging/check/check-installed-app.sh /opt/servercraft/bin/ServerCraft
    mkdir -p /root/.config/servercraft && echo '{}' > /root/.config/servercraft/server.json
    { $REMOVE_COMMAND; } > /tmp/remove.log 2>&1 || { tail -n 30 /tmp/remove.log; exit 1; }
    ! ls /usr/share/applications /usr/local/share/applications 2>/dev/null | grep -qi servercraft \
        || { echo 'FAILED: the app menu entry is still there'; exit 1; }
    [ ! -e /opt/servercraft ] || { echo 'FAILED: /opt/servercraft is still there'; exit 1; }
    [ -f /root/.config/servercraft/server.json ] || { echo 'FAILED: the settings were deleted'; exit 1; }
    echo 'ok: uninstalled, settings kept'
"
