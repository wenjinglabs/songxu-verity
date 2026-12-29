#!/bin/bash
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
src="$root/dialog/forge"
out="$root/dialog/build/forge"
mkdir -p "$out/META-INF"
javac --release 17 -proc:none -encoding UTF-8 -cp "$1/*" -d "$out" "$src/JoinChat.java" "$src/WorldVoice.java"
cp "$src/mods.toml" "$out/META-INF/mods.toml"
cp "$src/pack.mcmeta" "$out/pack.mcmeta"
jar --create --file "$root/FCL/src/main/assets/songxu-dialog.jar" -C "$out" .
