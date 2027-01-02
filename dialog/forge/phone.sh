#!/bin/bash
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
src="$root/dialog/forge"
out="$root/dialog/build/display"
mkdir -p "$out/META-INF"
javac --release 17 -proc:none -encoding UTF-8 -cp "$out:$1" -d "$out" "$src/PhoneScale.java" "$src/IntroBlit.java" "$src/LightTick.java" "$src/SphereDraw.java" "$src/DemonDraw.java" "$src/RoomHost.java" "$src/RoomGuest.java" "$src/ManagedConfig.java"
cp "$src/display.toml" "$out/META-INF/mods.toml"
cp "$src/pack.mcmeta" "$out/pack.mcmeta"
printf 'MixinConfigs: songxu-phone.mixins.json\n\n' > "$out/phone.mf"
cat > "$out/songxu-phone.mixins.json" <<'JSON'
{"required":false,"minVersion":"0.8","package":"cn.songxu.verity.display.mixin","compatibilityLevel":"JAVA_17","client":["PhoneScale","IntroBlit","LightTick","SphereDraw","DemonDraw","RoomHost","RoomGuest","ManagedConfig"],"injectors":{"defaultRequire":0}}
JSON
jar --create --file "$root/FCL/src/main/assets/songxu-display.jar" --manifest "$out/phone.mf" -C "$out" META-INF/mods.toml -C "$out" pack.mcmeta -C "$out" songxu-phone.mixins.json -C "$out" cn/songxu/verity/display
