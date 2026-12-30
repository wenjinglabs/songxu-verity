#!/bin/bash
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
src="$root/dialog/forge"
out="$root/dialog/build/display"
mkdir -p "$out/META-INF"
javac --release 17 -proc:none -encoding UTF-8 -cp "$1/*" -d "$out" "$src/RoomAuto.java" "$src/Companion.java" "$src/HudLink.java" "$src/IntroBackdrop.java" "$src/IntroFrames.java" "$src/LightBudget.java" "$src/SphereCache.java" "$src/DemonMesh.java" "$src/DemonDetail.java"
cp "$src/display.toml" "$out/META-INF/mods.toml"
cp "$src/pack.mcmeta" "$out/pack.mcmeta"
bash "$src/phone.sh" "$1/*"
