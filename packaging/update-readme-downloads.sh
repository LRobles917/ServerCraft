#!/bin/sh
# Points the README's downloads at a release. The release's file names come in on
# standard input, one per line. A platform whose installer is missing from the release
# (the Mac build may fail) keeps its previous link, which still works.
#
#   gh release view --json assets --jq '.assets[].name' \
#       | packaging/update-readme-downloads.sh v1.0.3 README.md
#
# .github/workflows/readme-downloads.yml runs this when a release is published.
set -eu

fail() {
    echo "update-readme-downloads: $1" >&2
    exit 1
}

[ "$#" -eq 2 ] || fail "usage: update-readme-downloads.sh <tag> <readme file>"
RELEASE_TAG=$1
README_FILE=$2
echo "$RELEASE_TAG" | grep -Eqx 'v[0-9]+(\.[0-9]+)+' || fail "'$RELEASE_TAG' is not a version tag like v1.0.3."
[ -f "$README_FILE" ] || fail "$README_FILE does not exist."

VERSION=${RELEASE_TAG#v}
RELEASE_FILES=$(cat)
DOWNLOADS_URL="https://github.com/LRobles917/ServerCraft/releases/download"
UPDATED_README=$(mktemp)
trap 'rm -f "$UPDATED_README"' EXIT
cp "$README_FILE" "$UPDATED_README"

# Replaces what matches the pattern, and stops if the README has nothing that does.
replace_in_readme() {
    grep -Eq "$1" "$UPDATED_README" || fail "$README_FILE has no text matching: $1"
    sed -E "s#$1#$2#g" "$UPDATED_README" > "$UPDATED_README.new"
    mv "$UPDATED_README.new" "$UPDATED_README"
}

UPDATED_INSTALLERS=0
for PLATFORM in windows-x64.msi linux-x86_64.rpm linux-amd64.deb macos-arm64.dmg; do
    INSTALLER="ServerCraft-$VERSION-$PLATFORM"
    if ! echo "$RELEASE_FILES" | grep -Fqx "$INSTALLER"; then
        echo "update-readme-downloads: $RELEASE_TAG has no $INSTALLER; its link stays as it was."
        continue
    fi
    replace_in_readme "\[ServerCraft-[0-9.]+-$PLATFORM\]\($DOWNLOADS_URL/v[0-9.]+/ServerCraft-[0-9.]+-$PLATFORM\)" \
        "[$INSTALLER]($DOWNLOADS_URL/$RELEASE_TAG/$INSTALLER)"
    UPDATED_INSTALLERS=$((UPDATED_INSTALLERS + 1))
done
[ "$UPDATED_INSTALLERS" -gt 0 ] || fail "$RELEASE_TAG has none of the installers."

replace_in_readme 'Latest version: \*\*[0-9.]+\*\*' "Latest version: **$VERSION**"
if echo "$RELEASE_FILES" | grep -Fqx SHA256SUMS; then
    replace_in_readme "$DOWNLOADS_URL/v[0-9.]+/SHA256SUMS" "$DOWNLOADS_URL/$RELEASE_TAG/SHA256SUMS"
fi

cat "$UPDATED_README" > "$README_FILE"
echo "update-readme-downloads: $README_FILE now points at $RELEASE_TAG."
