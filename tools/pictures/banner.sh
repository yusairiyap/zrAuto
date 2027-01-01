#!/bin/bash
# Draws docs/banner.webp, the README's banner. The app's real screens draw themselves on the JVM (no phone, no car), playing
# made-up songs with covers of our own; the pictures land in build/pictures. Needs what tools/setup.sh installs, and node with playwright.
#   tools/pictures/banner.sh          everything
#   tools/pictures/banner.sh banner   only docs/banner.html again, with the pictures there are
set -euo pipefail
cd "$(dirname "$0")/../.."
export SHOTS=$PWD/build/pictures
[ "${1:-}" = banner ] || {
    mkdir -p "$SHOTS/covers"
    node tools/pictures/covers.js "$SHOTS/covers"
    # One at a time: each starts the whole app.
    for t in Car Tablet Phone; do tools/gw app-tests --rerun --tests "*${t}PicturesTest"; done
}
node tools/pictures/banner.js
ls -l docs/banner.webp
