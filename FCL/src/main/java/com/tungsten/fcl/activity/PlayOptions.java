package com.tungsten.fcl.activity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class PlayOptions {
    private static final String[] STYLES = {
        "", "请用温柔、耐心的语气和我说话。", "请用轻快活泼的语气和我说话，偶尔开个玩笑。"
    };

    static final String RESOLUTION = "render_height";
    static int resolution(Map<String, ?> prefs) {
        Object value = prefs.get(RESOLUTION);
        return Integer.valueOf(540).equals(value) ? 540 : Integer.valueOf(720).equals(value) ? 720 : 1080;
    }

    static void apply(File root, File files, Map<String, ?> prefs) throws IOException {
        apply(root, files, prefs, 1080, 3, true);
    }

    static void apply(File root, File files, Map<String, ?> prefs, int shortSide, int distance, boolean highRefresh) throws IOException {
        Path options = new File(root, "options.txt").toPath();
        List<String> lines = read(options);
        if (!Boolean.FALSE.equals(prefs.get("large_gui"))) {
            option(lines, "guiScale", 0);
            option(lines, "chatScale", 1.0);
        }
        option(lines, "renderDistance", distance);
        option(lines, "simulationDistance", 5);
        option(lines, "particles", 2);
        option(lines, "graphicsMode", 0);
        option(lines, "entityShadows", false);
        option(lines, "biomeBlendRadius", 0);
        option(lines, "renderClouds", "\"false\"");
        option(lines, "ao", false);
        option(lines, "mipmapLevels", 0);
        option(lines, "entityDistanceScaling", 0.5);
        option(lines, "maxFps", 260); // Unlimited in the 1.20.1 options slider.
        option(lines, "enableVsync", false);
        if (prefs.containsKey("jump")) option(lines, "autoJump", prefs.get("jump"));
        save(options, lines);

        // Keep the game UI legible on smaller displays and cap the rendering workload on high-DPI ones.
        {
            Path menu = new File(files, "menu_setting.json").toPath();
            String source = String.join("\n", read(menu)).trim();
            JsonObject obj = source.isEmpty() ? new JsonObject() : JsonParser.parseString(source).getAsJsonObject();
            if (prefs.containsKey("turn")) obj.addProperty("mouseSensitivity", (int) prefs.get("turn") / 100.0);
            if (prefs.containsKey("opacity")) obj.addProperty("controlsOpacity", (int) prefs.get("opacity"));
            obj.addProperty("requestMaxRefreshRate", highRefresh);
            obj.addProperty("forceResolution", false);
            obj.addProperty("windowScale", Math.min(1.0, (double) resolution(prefs) / Math.max(1, shortSide)));
            save(menu, java.util.Collections.singletonList(obj.toString()));
        }

        if (prefs.containsKey("called") || prefs.containsKey("tone")) {
            Path config = new File(root, "config/verity-common.toml").toPath();
            List<String> toml = read(config);
            if (prefs.containsKey("called"))
                set(toml, "GeneralSettings", "requireVerity", prefs.get("called").toString());
            if (prefs.containsKey("tone"))
                set(toml, "Custom", "customPersonality", "\"" + STYLES[(int) prefs.get("tone")] + "\"");
            save(config, toml);
        }
    }

    // Snapshot the pre-managed file once, in private non-backed-up storage. Never forward it.
    static void managed(File root, File privateDir) throws IOException {
        Path path=new File(root,"config/verity-common.toml").toPath();
        Path backup=privateDir.toPath().resolve("before-managed-verity.toml");
        if (Files.isRegularFile(path) && !Files.exists(backup)) {
            Files.createDirectories(privateDir.toPath());
            Path temp=Files.createTempFile(privateDir.toPath(),"previous",".tmp");
            try {
                Files.copy(path,temp,StandardCopyOption.REPLACE_EXISTING);
                Files.move(temp,backup,StandardCopyOption.ATOMIC_MOVE);
            } finally { Files.deleteIfExists(temp); }
        }
        // Forge restores the rest of its version-pinned defaults. Do not carry over
        // external model, speech service, endpoint, custom prompt or API key settings.
        List<String> lines=new ArrayList<>();
        set(lines,"AISettings","aiProvider","\"OPENAI\"");
        set(lines,"AISettings","apiKey","\"\"");
        set(lines,"AISettings","aiEndpoint","\"\"");
        set(lines,"AISettings","aiModel","\"\"");
        set(lines,"AISettings","aiModelPreset","\"SMART\"");
        set(lines,"AISettings","useCustomAiModel","false");
        set(lines,"AISettings","aiThink","false");
        set(lines,"VoiceSettings","useTTS","false");
        set(lines,"VoiceSettings","ttsProvider","\"LOCAL\"");
        set(lines,"SpeechSettings","sttProvider","\"NATIVE\"");
        set(lines,"Custom","devMode","false");
        save(path,lines);
    }

    static boolean acceptsLocal(File root) throws IOException {
        List<String> lines = read(new File(root,"config/verity-common.toml").toPath());
        String section="";
        for (String raw : lines) {
            String line=raw.trim();
            if (line.startsWith("[")) section=line.split("#",2)[0].trim();
            if (!section.equals("[AISettings]") || line.startsWith("#")) continue;
            String[] pair=line.split("=",2);
            if (pair.length<2) continue;
            String value=pair[1].trim();
            switch (pair[0].trim()) {
                case "apiKey":
                    if (!value.matches("\"(sxlocal_[0-9a-f]{32})?\"")) return false;
                    break;
                case "aiEndpoint":
                    if (!value.matches("\"(http://127\\.0\\.0\\.1:[0-9]+/v1/)?\"")) return false;
                    break;
                case "aiProvider":
                    if (!value.equals("\"OPENAI\"")) return false;
                    break;
                case "aiModel":
                    if (!value.equals("\"\"") && !value.equals("\"sx-local\"")) return false;
                    break;
            }
        }
        return true;
    }

    static void detach(File root) throws IOException {
        Path config = new File(root,"config/verity-common.toml").toPath();
        if (!Files.isRegularFile(config) || !acceptsLocal(root)) return;
        List<String> lines=read(config);
        if (lines.stream().noneMatch(line -> line.contains("sxlocal_"))) return;
        set(lines,"AISettings","apiKey","\"\"");
        set(lines,"AISettings","aiEndpoint","\"\"");
        set(lines,"AISettings","aiModel","\"\"");
        set(lines,"AISettings","useCustomAiModel","false");
        save(config,lines);
    }

    static void attach(File root, int port, String token) throws IOException {
        if (port<=0 || port>65535 || !token.matches("sxlocal_[0-9a-f]{32}") || !acceptsLocal(root))
            throw new IOException("Invalid local configuration");
        Path config = new File(root,"config/verity-common.toml").toPath();
        List<String> lines = read(config);
        set(lines,"AISettings","aiProvider","\"OPENAI\"");
        set(lines,"AISettings","aiEndpoint","\"http://127.0.0.1:"+port+"/v1/\"");
        set(lines,"AISettings","apiKey","\""+token+"\"");
        set(lines,"AISettings","useCustomAiModel","true");
        set(lines,"AISettings","aiModel","\"sx-local\"");
        set(lines,"AISettings","aiThink","false");
        set(lines,"VoiceSettings","useTTS","false");
        save(config,lines);
    }

    private static void option(List<String> lines, String key, Object value) {
        lines.removeIf(line -> line.startsWith(key + ":"));
        lines.add(key + ":" + value);
    }

    // Modify only the selected Forge settings, preserving service credentials and other sections.
    private static void set(List<String> lines, String section, String key, String value) {
        String entry = key + " = " + value;
        boolean inside = false;
        int i = 0;
        for (; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.startsWith("[")) {
                if (inside) break;
                inside = line.startsWith("[" + section + "]");
            } else if (inside && line.startsWith(key) && line.substring(key.length()).trim().startsWith("=")) {
                lines.set(i, "\t" + entry);
                return;
            }
        }
        if (!inside) lines.add(i++, "[" + section + "]");
        lines.add(i, "\t" + entry);
    }

    private static List<String> read(Path path) throws IOException {
        return Files.exists(path) ? Files.readAllLines(path) : new ArrayList<>();
    }

    private static void save(Path path, List<String> lines) throws IOException {
        if (Files.exists(path) && lines.equals(read(path))) return;
        Files.createDirectories(path.getParent());
        Path tmp = Files.createTempFile(path.getParent(), "play", ".tmp");
        try {
            Files.write(tmp, lines);
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
