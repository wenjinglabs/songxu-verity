package com.tungsten.fcl.activity;

import java.nio.file.*;
import java.util.Map;
import com.google.gson.JsonParser;

class CheckPlayOptions {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("check-play");
        var root = dir.toFile();
        var options = dir.resolve("options.txt");
        var menu = dir.resolve("menu_setting.json");
        var chat = dir.resolve("config/verity-common.toml");
        PlayOptions.apply(root, root, Map.of());
        assert Files.readAllLines(options).contains("maxFps:260");
        assert JsonParser.parseString(Files.readString(menu)).getAsJsonObject().get("windowScale").getAsDouble()==1.0;
        assert PlayOptions.resolution(Map.of(PlayOptions.RESOLUTION,400))==1080;
        PlayOptions.apply(root, root, Map.of("called", true));
        assert Files.readString(chat).contains("requireVerity = true");
        Files.writeString(chat, "[AISettings]\nkey = \"preserved\"\n[Custom]\ncustomPersonality = \"\"\n[GeneralSettings]\nother = 1\n");
        Files.writeString(options, "lang:zh_cn\nmaxFps:50\n");
        Files.writeString(menu, "{\"extra\":true}");
        for (int i=0; i<3; i++) {
            int height = new int[]{540,720,1080}[i];
            var p = Map.of(PlayOptions.RESOLUTION,height, "turn", 135, "opacity", 55,
                    "jump", true, "tone", i, "called", i==1);
            PlayOptions.apply(root, root, p);
            var text = Files.readString(chat);
            PlayOptions.apply(root, root, p);
            assert Files.readString(chat).equals(text);
            assert text.contains("preserved") && text.contains("other = 1") && text.contains("requireVerity = " + (i==1));
            assert text.contains(new String[]{"= \"\"", "温柔", "活泼"}[i]);
            var lines = Files.readAllLines(options);
            assert lines.contains("lang:zh_cn") && lines.contains("autoJump:true");
            assert lines.contains("renderDistance:3");
            assert lines.contains("maxFps:260");
            assert lines.stream().filter(l -> l.startsWith("maxFps:")).count() == 1;
            var obj = JsonParser.parseString(Files.readString(menu)).getAsJsonObject();
            assert obj.get("windowScale").getAsDouble()==height/1080.0 && obj.get("requestMaxRefreshRate").getAsBoolean();
            assert obj.get("extra").getAsBoolean() && obj.get("controlsOpacity").getAsInt()==55;
            assert obj.get("mouseSensitivity").getAsDouble()==1.35;
        }
        System.out.println("PlayOptions OK");
    }
}
