#!/bin/bash
# Draws docs/banner.png, the README's banner. The app's real screens draw themselves on the JVM (no phone, no car), playing
# made-up songs with covers of our own; the pictures land in build/pictures. Needs what tools/setup.sh installs, and node with playwright.
#   tools/pictures/banner.sh          everything
#   tools/pictures/banner.sh banner   only docs/banner.html again, with the pictures there are
set -euo pipefail
cd "$(dirname "$0")/../.."
export SHOTS=$PWD/build/pictures
[ "${1:-}" = banner ] || {
    mkdir -p "$SHOTS/covers"
    node tools/pictures/covers.js "$SHOTS/covers"
    tools/gw app-tests --rerun --tests "*PicturesTest"
}
node tools/pictures/banner.js
ls -l docs/banner.png
