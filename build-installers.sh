#!/bin/sh
# Fills dist/ with the installers for Windows, Linux and macOS. GitHub builds and checks
# them (.github/workflows/installers.yml), because each can only be built on its own OS;
# this starts that build for the current branch, waits for it and downloads the results.
#
#   ./build-installers.sh             build the pushed state of this branch
#   ./build-installers.sh <run id>    download a build that already finished
#
# Needs the GitHub CLI (gh), signed in. For this PC's installer alone, without GitHub:
# ./gradlew packageInstaller
set -eu

PROJECT_DIRECTORY=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
DIST_DIRECTORY="$PROJECT_DIRECTORY/dist"
WORKFLOW_FILE="installers.yml"
cd "$PROJECT_DIRECTORY"

fail() {
    echo "build-installers: $1" >&2
    exit 1
}

# Starts the build and prints its run id.
start_build() {
    BRANCH=$(git branch --show-current)
    [ -n "$BRANCH" ] || fail "check out a branch first."
    git fetch --quiet origin "$BRANCH" || fail "'$BRANCH' is not on GitHub yet; push it first."
    COMMIT=$(git rev-parse HEAD)
    [ "$COMMIT" = "$(git rev-parse FETCH_HEAD)" ] \
        || fail "'$BRANCH' differs from GitHub's copy, and GitHub builds its own; push or pull first."
    [ -z "$(git status --porcelain)" ] \
        || echo "build-installers: note: uncommitted changes are not in this build." >&2
    PREVIOUS_RUN=$(get_newest_run_id)
    gh workflow run "$WORKFLOW_FILE" --ref "$BRANCH" >/dev/null || fail "GitHub did not start the build."
    ATTEMPT=0
    while [ "$ATTEMPT" -lt 30 ]; do
        sleep 2
        NEWEST_RUN=$(get_newest_run_id)
        if [ -n "$NEWEST_RUN" ] && [ "$NEWEST_RUN" != "$PREVIOUS_RUN" ]; then
            echo "$NEWEST_RUN"
            return
        fi
        ATTEMPT=$((ATTEMPT + 1))
    done
    fail "the build did not show up on GitHub; see: gh run list --workflow $WORKFLOW_FILE"
}

get_newest_run_id() {
    gh run list --workflow "$WORKFLOW_FILE" --branch "$BRANCH" --event workflow_dispatch \
        --limit 1 --json databaseId --jq '.[0].databaseId // empty'
}

command -v gh >/dev/null 2>&1 || fail "the GitHub CLI (gh) is not installed."
RUN_ID=${1:-}
[ -n "$RUN_ID" ] || RUN_ID=$(start_build)
echo "build-installers: waiting for build $RUN_ID: $(gh run view "$RUN_ID" --json url --jq .url)"
gh run watch "$RUN_ID" --interval 15 --exit-status >/dev/null \
    || fail "the build failed; see: gh run view $RUN_ID --log-failed"

DOWNLOAD_DIRECTORY=$(mktemp -d)
trap 'rm -rf "$DOWNLOAD_DIRECTORY"' EXIT
gh run download "$RUN_ID" --pattern 'installer-*' --dir "$DOWNLOAD_DIRECTORY"
for INSTALLER_TYPE in msi rpm deb; do
    find "$DOWNLOAD_DIRECTORY" -name "*.$INSTALLER_TYPE" | grep -q . \
        || fail "the build has no .$INSTALLER_TYPE; dist/ was left as it was."
done

# Only what this script puts there is replaced, so an older version doesn't linger.
mkdir -p "$DIST_DIRECTORY"
rm -f "$DIST_DIRECTORY"/ServerCraft-*.msi "$DIST_DIRECTORY"/ServerCraft-*.rpm \
    "$DIST_DIRECTORY"/ServerCraft-*.deb "$DIST_DIRECTORY"/ServerCraft-*.dmg
find "$DOWNLOAD_DIRECTORY" -type f -name 'ServerCraft-*' -exec mv {} "$DIST_DIRECTORY/" \;
# The repo is private, so the friend who hosts gets the guides along with the installer.
cp "$PROJECT_DIRECTORY/docs/hosting.md" "$DIST_DIRECTORY/HOSTING.md"
cp "$PROJECT_DIRECTORY/docs/joining.md" "$DIST_DIRECTORY/JOINING.md"
if command -v sha256sum >/dev/null 2>&1; then
    CHECKSUM_COMMAND="sha256sum"
else
    CHECKSUM_COMMAND="shasum -a 256"
fi
(cd "$DIST_DIRECTORY" && $CHECKSUM_COMMAND ServerCraft-* > SHA256SUMS && $CHECKSUM_COMMAND --check --quiet SHA256SUMS)

echo "build-installers: dist/ now has:"
ls -1sh "$DIST_DIRECTORY"
find "$DIST_DIRECTORY" -name '*.dmg' | grep -q . \
    || echo "build-installers: note: the Mac build failed, so there is no .dmg this time."
