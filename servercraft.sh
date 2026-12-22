#!/bin/sh
# ServerCraft bootstrap (Linux and macOS): checks that Java 25+ is installed, builds the
# app when needed, then opens the launcher window or runs a --headless command.
# The container-runtime check is NOT here: the app itself does it, because the runtime
# differs per OS (Podman or Docker on Linux, Docker Desktop on Windows and macOS).
#
# Optional: ./servercraft.sh --install-menu-entry writes a GNOME/app-grid entry that
# points at this checkout.
set -eu

SCRIPT_DIRECTORY=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
APPLICATION_SCRIPT="$SCRIPT_DIRECTORY/build/install/servercraft/bin/servercraft"

fail() {
    echo "servercraft: $1" >&2
    exit 1
}

# --- Java 25+ (it runs the launcher; the server container brings its own Java 17) ---
if ! command -v java >/dev/null 2>&1; then
    echo "servercraft: Java 25 or newer is required, but 'java' was not found."
    echo "  Fedora:        sudo dnf install java-25-openjdk"
    echo "  Debian/Ubuntu: sudo apt install openjdk-25-jdk"
    echo "  macOS:         brew install openjdk@25"
    exit 1
fi
JAVA_VERSION_LINE=$(java -version 2>&1 | head -n 1)
echo "$JAVA_VERSION_LINE" | grep -qE 'version "(25|[3-9][0-9])' \
    || fail "Java 25 or newer is required. Found: $JAVA_VERSION_LINE"

# --- Build when the installed copy is missing or out of date ---
NEEDS_BUILD=0
[ -x "$APPLICATION_SCRIPT" ] || NEEDS_BUILD=1
if [ "$NEEDS_BUILD" -eq 0 ]; then
    NEWER_SOURCE=$(find "$SCRIPT_DIRECTORY/src" \
        "$SCRIPT_DIRECTORY/build.gradle.kts" "$SCRIPT_DIRECTORY/settings.gradle.kts" \
        -newer "$APPLICATION_SCRIPT" -print -quit 2>/dev/null || true)
    [ -n "$NEWER_SOURCE" ] && NEEDS_BUILD=1
fi
if [ "$NEEDS_BUILD" -eq 1 ]; then
    echo "servercraft: building with ./gradlew installDist (the first run downloads Gradle and JavaFX)..."
    (cd "$SCRIPT_DIRECTORY" && ./gradlew --quiet installDist)
fi

# --- Optional: install the app-grid entry for this checkout ---
if [ "${1:-}" = "--install-menu-entry" ]; then
    APPLICATIONS_DIRECTORY="${XDG_DATA_HOME:-$HOME/.local/share}/applications"
    mkdir -p "$APPLICATIONS_DIRECTORY"
    sed -e "s|@SCRIPT@|$SCRIPT_DIRECTORY/servercraft.sh|" \
        -e "s|@DIRECTORY@|$SCRIPT_DIRECTORY|" \
        "$SCRIPT_DIRECTORY/servercraft.desktop" \
        > "$APPLICATIONS_DIRECTORY/servercraft.desktop"
    echo "servercraft: menu entry installed: $APPLICATIONS_DIRECTORY/servercraft.desktop"
    exit 0
fi

# The app runs this same script when it starts the server at boot ("Start when this
# PC boots" in the server screen), so tell it where the script is.
SERVERCRAFT_LAUNCHER="$SCRIPT_DIRECTORY/servercraft.sh"
export SERVERCRAFT_LAUNCHER

exec "$APPLICATION_SCRIPT" "$@"
