#!/bin/bash
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
src="$root/dialog/forge"
out="$root/dialog/build/forge"
mkdir -p "$out/META-INF"
javac --release 17 -proc:none -encoding UTF-8 -cp "$1/*" -d "$out" "$src/JoinChat.java" "$src/WorldVoice.java" "$src/StoryVoice.java"
cp "$src/mods.toml" "$out/META-INF/mods.toml"
cp "$src/pack.mcmeta" "$out/pack.mcmeta"
printf 'MixinConfigs: songxu-voice.mixins.json\n\n' > "$out/voice.mf"
cat > "$out/songxu-voice.mixins.json" <<'JSON'
{"required":false,"minVersion":"0.8","package":"cn.songxu.verity.voice.mixin","compatibilityLevel":"JAVA_17","client":["StoryVoice"],"injectors":{"defaultRequire":0}}
JSON
jar --create --file "$root/FCL/src/main/assets/songxu-dialog.jar" --manifest "$out/voice.mf" -C "$out" META-INF/mods.toml -C "$out" pack.mcmeta -C "$out" songxu-voice.mixins.json -C "$out" cn/songxu/verity
