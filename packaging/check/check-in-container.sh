#!/bin/sh
# Installs a Linux installer in a clean container without Java, checks it with
# check-installed-app.sh, has it update itself to a newer installer and checks that too,
# then removes it and makes sure the app folder is gone and the settings are not.
#
#   check-in-container.sh <image> <installer file> <newer installer file>
#   e.g. check-in-container.sh debian:12 dist/ServerCraft-1.1.0-linux-amd64.deb \
#            build/update/ServerCraft-99.0.0-linux-amd64.deb
#
# The files are relative to the project folder. Needs python3, to pretend to be GitHub.
set -eu

IMAGE=$1
INSTALLER=$2
UPDATE_INSTALLER=$3
UPDATE_VERSION=$(basename "$UPDATE_INSTALLER" | cut -d- -f2)
UPDATE_SERVER_PORT=8137
PROJECT_DIRECTORY=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
CONTAINER_RUNTIME=$(command -v podman || command -v docker)

case "$INSTALLER" in
    *.rpm)
        INSTALL_COMMAND="dnf -yq install /project/$INSTALLER xorg-x11-server-Xvfb"
        VERSION_COMMAND="rpm -q --qf '%{version}' servercraft"
        REMOVE_COMMAND="dnf -yq remove servercraft" ;;
    *.deb)
        # --no-install-recommends proves that the package itself asks for all it needs.
        INSTALL_COMMAND="apt-get -qq update && DEBIAN_FRONTEND=noninteractive apt-get -yqq install --no-install-recommends /project/$INSTALLER xvfb xauth"
        VERSION_COMMAND="dpkg-query -W -f '\${Version}' servercraft"
        REMOVE_COMMAND="apt-get -yqq remove servercraft" ;;
    *) echo "not an .rpm or .deb: $INSTALLER" >&2; exit 2 ;;
esac

python3 "$PROJECT_DIRECTORY/packaging/check/serve_pretend_release.py" \
    "$PROJECT_DIRECTORY/$UPDATE_INSTALLER" "$UPDATE_SERVER_PORT" &
UPDATE_SERVER_PROCESS=$!
trap 'kill "$UPDATE_SERVER_PROCESS" 2>/dev/null || true' EXIT

# --network host lets the installed app reach the pretend GitHub on 127.0.0.1.
"$CONTAINER_RUNTIME" run --rm --network host --security-opt label=disable \
    -v "$PROJECT_DIRECTORY:/project:ro" "$IMAGE" sh -euc "
    { $INSTALL_COMMAND; } > /tmp/install.log 2>&1 || { tail -n 30 /tmp/install.log; exit 1; }
    ! command -v java > /dev/null || { echo 'FAILED: this image has its own Java'; exit 1; }
    # xdg-desktop-menu picks whichever of the two folders is first on this distro.
    has_menu_entry() {
        ls /usr/share/applications /usr/local/share/applications 2>/dev/null | grep -qi servercraft
    }
    has_menu_entry || { echo 'FAILED: no app menu entry'; exit 1; }
    /project/packaging/check/check-installed-app.sh /opt/servercraft/bin/ServerCraft

    SERVERCRAFT_UPDATE_TEST_SERVER=http://127.0.0.1:$UPDATE_SERVER_PORT \
        /opt/servercraft/bin/ServerCraft --headless update \
        || { echo 'FAILED: --headless update did not succeed'; exit 1; }
    INSTALLED_VERSION=\$($VERSION_COMMAND)
    case \"\$INSTALLED_VERSION\" in
        $UPDATE_VERSION*) echo \"ok: updated itself to \$INSTALLED_VERSION\" ;;
        *) echo \"FAILED: still \$INSTALLED_VERSION after the update\"; exit 1 ;;
    esac
    has_menu_entry || { echo 'FAILED: the update removed the app menu entry'; exit 1; }
    /project/packaging/check/check-installed-app.sh /opt/servercraft/bin/ServerCraft

    mkdir -p /root/.config/servercraft && echo '{}' > /root/.config/servercraft/server.json
    { $REMOVE_COMMAND; } > /tmp/remove.log 2>&1 || { tail -n 30 /tmp/remove.log; exit 1; }
    ! has_menu_entry || { echo 'FAILED: the app menu entry is still there'; exit 1; }
    [ ! -e /opt/servercraft ] || { echo 'FAILED: /opt/servercraft is still there'; exit 1; }
    [ -f /root/.config/servercraft/server.json ] || { echo 'FAILED: the settings were deleted'; exit 1; }
    echo 'ok: uninstalled, settings kept'
"
