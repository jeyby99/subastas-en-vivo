#!/usr/bin/env bash
# Opens the .dmg files, copies the app out like a user does and checks its signature (GPW-221).
# The build for the processor of this Mac is also started, and its window is saved in <folder>/mac-window.png.
#   bash scripts/check-mac-dmg.sh <folder with the .dmg files>
set -euo pipefail

folder="${1:?usage: check-mac-dmg.sh <folder with the .dmg files>}"
work="$(mktemp -d)"
[ "$(uname -m)" = "arm64" ] && own_arch="arm64" || own_arch="x64"

for arch in arm64 x64; do
  dmg="$(ls "$folder"/*-mac-"$arch".dmg)"
  hdiutil attach -quiet -nobrowse -readonly -mountpoint "$work/dmg-$arch" "$dmg"
  mkdir "$work/$arch"
  cp -R "$work/dmg-$arch"/*.app "$work/$arch/"
  hdiutil detach -quiet "$work/dmg-$arch"
  app="$(ls -d "$work/$arch"/*.app)"
  codesign --verify --deep --strict "$app"
  echo "$(basename "$dmg"): $(basename "$app"), signature valid"

  if [ "$arch" = "$own_arch" ]; then
    "$app/Contents/MacOS/$(basename "$app" .app)" > "$work/app.log" 2>&1 &
    pid=$!
    sleep 10
    if ! kill -0 "$pid" 2>/dev/null; then
      cat "$work/app.log"
      echo "::error::The macOS app closed by itself."
      exit 1
    fi
    kill "$pid"
    echo "The $arch app starts and stays open"

    # Nobody in the team has a Mac: the picture shows how the window looks. It never fails the check.
    open "$dmg" && sleep 8 && screencapture -x "$folder/mac-window.png" ||
      echo "::warning::No picture of the macOS window."
  fi
done
