#!/bin/sh
# Checks an installed ServerCraft on Linux or macOS: the headless mode answers, and the
# window opens and stays open with nothing in the error log. It uses a temporary home, so
# the machine's real settings are never read.
#
#   check-installed-app.sh <path to the ServerCraft binary>
#
# On Linux it needs xvfb-run, which provides a screen where there is none.
set -eu

APPLICATION_BINARY=$1
WINDOW_SECONDS=20

TEMPORARY_HOME=$(mktemp -d)
HOME="$TEMPORARY_HOME"
XDG_CONFIG_HOME="$HOME/.config"
XDG_DATA_HOME="$HOME/.local/share"
XDG_CACHE_HOME="$HOME/.cache"
XDG_STATE_HOME="$HOME/.local/state"
# Java finds the home folder in the user database, not in HOME, so it is told directly.
JAVA_TOOL_OPTIONS="-Duser.home=$HOME"
export HOME XDG_CONFIG_HOME XDG_DATA_HOME XDG_CACHE_HOME XDG_STATE_HOME JAVA_TOOL_OPTIONS
unset SERVERCRAFT_LAUNCHER

fail() {
    echo "FAILED: $1" >&2
    exit 1
}

STATUS_OUTPUT=$("$APPLICATION_BINARY" --headless status 2>&1) \
    || fail "--headless status did not succeed: $STATUS_OUTPUT"
echo "$STATUS_OUTPUT" | grep -q '^status: ' || fail "--headless status gave no status: $STATUS_OUTPUT"
echo "ok: $(echo "$STATUS_OUTPUT" | grep '^status: ')"

WINDOW_OUTPUT="$TEMPORARY_HOME/window-output.txt"
if [ "$(uname)" = "Darwin" ]; then
    "$APPLICATION_BINARY" > "$WINDOW_OUTPUT" 2>&1 &
    WINDOW_PROCESS=$!
else
    xvfb-run -a "$APPLICATION_BINARY" > "$WINDOW_OUTPUT" 2>&1 &
    WINDOW_PROCESS=$!
fi
sleep "$WINDOW_SECONDS"
kill -0 "$WINDOW_PROCESS" 2>/dev/null || fail "the window closed on its own: $(cat "$WINDOW_OUTPUT")"
kill "$WINDOW_PROCESS" 2>/dev/null || true
grep -qiE 'exception|unsatisfied|error' "$WINDOW_OUTPUT" \
    && fail "the window reported a problem: $(cat "$WINDOW_OUTPUT")"
ERROR_LOG=$(find "$TEMPORARY_HOME" -name servercraft.log -size +0c)
[ -z "$ERROR_LOG" ] || fail "servercraft.log has entries: $(cat "$ERROR_LOG")"
echo "ok: the window stayed open for $WINDOW_SECONDS seconds with no errors"
