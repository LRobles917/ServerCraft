#!/bin/sh
# Renders servercraft.svg into the icon each installer uses. Run it after changing the
# SVG and commit the results. Needs ImageMagick and Python 3 with Pillow.
set -eu

ICON_DIRECTORY=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
SOURCE_IMAGE="$ICON_DIRECTORY/servercraft.svg"
WORK_DIRECTORY=$(mktemp -d)
trap 'rm -rf "$WORK_DIRECTORY"' EXIT

# 1024 px is what macOS shows on a high-resolution screen.
magick -background none -density 192 "$SOURCE_IMAGE" -resize 1024x1024 "PNG32:$WORK_DIRECTORY/large.png"
magick "$WORK_DIRECTORY/large.png" -resize 512x512 "PNG32:$ICON_DIRECTORY/servercraft.png"
python3 - "$WORK_DIRECTORY/large.png" "$ICON_DIRECTORY" <<'PYTHON'
import sys
from pathlib import Path

from PIL import Image

large_image = Image.open(sys.argv[1]).convert("RGBA")
icon_directory = Path(sys.argv[2])
ico_sizes = [(size, size) for size in (16, 24, 32, 48, 64, 128, 256)]
large_image.resize((256, 256), Image.LANCZOS).save(icon_directory / "servercraft.ico", sizes=ico_sizes)
large_image.save(icon_directory / "servercraft.icns")
PYTHON
echo "icons written to $ICON_DIRECTORY"
