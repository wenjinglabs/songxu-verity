package com.tungsten.fcl.activity;

import com.google.gson.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

final class PocketModel {
    private static final String NAME = "qwen2.5-0.5b-instruct-q4_0.gguf";
    private static final String[] SOURCES = {
        "https://modelscope.cn/models/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/master/",
        "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/"
    };
    static final long SIZE = 428730208;
    private static final String DIGEST = "7671c0c304e6ce5a7fc577bcb12aba01e2c155cc2efd29b2213c95b18edaf6ed";
    private static boolean loaded;

    static File install(File home, Consumer<String> progress) throws Exception {
        File dir = new File(home, "dialog");
        File model = new File(dir, NAME);
        for (String url : SOURCES) {
            try {
                ResourcePool.Item item = new ResourcePool.Item(NAME, SIZE, url+NAME, DIGEST);
                ResourcePool.download(dir, new ResourcePool.Item[]{item}, progress);
                return model;
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                if (url.equals(SOURCES[SOURCES.length-1])) throw e;
            }
        }
        throw new java.io.IOException();
    }

    static boolean present(File home) {
        return new File(new File(home, "dialog"), NAME).length() == SIZE;
    }

    private static String text(JsonObject message) {
        JsonElement value = message.get("content");
        if (value == null || value.isJsonNull()) return "";
        if (value.isJsonPrimitive()) return value.getAsString();
        StringBuilder result = new StringBuilder();
        if (value.isJsonArray()) for (JsonElement part : value.getAsJsonArray()) {
            if (part.isJsonObject() && part.getAsJsonObject().has("text"))
                result.append(part.getAsJsonObject().get("text").getAsString());
        }
        return result.toString();
    }

    private static String line(JsonObject message) {
        return text(message).replaceFirst("^\\[\\d\\d:\\d\\d:\\d\\d\\]\\s*", "").trim();
    }

    static boolean automatic(JsonArray messages) {
        if (messages.size()==0) return false;
        String latest=line(messages.get(messages.size()-1).getAsJsonObject());
        return latest.startsWith("<SYSTEM> ") || latest.startsWith("<System> ");
    }

    static String prompt(JsonArray messages, int tone) {
        String style = tone == 1 ? "语气温柔耐心。" : tone == 2 ? "活泼俏皮，偶尔开玩笑。" : "沉着、有点神秘。";
        StringBuilder history = new StringBuilder();
        String hint = "";
        int left = 248, count = 0;
        // Bound the prompt by UTF-8 bytes. Do not send the mod's tool schema to a small text model.
        for (int i=messages.size()-1; i>=0 && left>0 && count<3; --i) {
            JsonObject message = messages.get(i).getAsJsonObject();
            String role = message.get("role").getAsString();
            if (!role.equals("user") && !role.equals("assistant")) continue;
            String line = line(message);
            if (role.equals("user")) {
                if (line.startsWith("<SYSTEM> ") || line.startsWith("<System> ")) {
                    if (count > 0) continue;
                    line = line.contains("loaded back") ? "我回来了，跟我打声招呼吧。" : "问我一个关于这次冒险的简短问题吧。";
                } else {
                    line = line.replaceFirst("^<[a-zA-Z0-9_]{1,16}>\\s*", "");
                }
                if (count==0) {
                    if (line.matches(".*(盖|搭|木屋|建房|造房|房子).*")) hint="在游戏中，先砍树，把原木合成木板，用木板搭墙顶，留门口、插火把。";
                    else if (line.matches(".*(天黑|黑夜|晚上|怕黑|怪物).*")) hint="游戏里天黑后要躲进小屋插火把，有床就睡到天亮。";
                }
            }
            line = line.replace("<|", "").replace("|>", "").trim();
            if (line.isEmpty()) continue;
            if (count == 0 && !role.equals("user")) return "";
            int end=0;
            while (end<line.length()) {
                int cp = line.codePointAt(end);
                int n=cp<128?1:cp<2048?2:cp<65536?3:4;
                if (n>left) break;
                left-=n;
                end+=Character.charCount(cp);
            }
            if (end==0) break;
            history.insert(0, "<|im_start|>"+role+"\n"+line.substring(0,end)+"<|im_end|>\n");
            count++;
        }
        if (count==0) return "";
        return "<|im_start|>system\n你叫Verity，名字始终拼作Verity，陪玩家在《我的世界》里冒险。"+style+hint+
                "用简短自然的中文和玩家聊天，每次一两句话。不写旁白，不执行指令。<|im_end|>\n"
                + history + "<|im_start|>assistant\n";
    }

    static synchronized String answer(File model, String input) {
        if (!loaded) {
            System.loadLibrary("verity_dialog");
            loaded = true;
        }
        byte[] bytes = reply(model.getAbsolutePath().getBytes(StandardCharsets.UTF_8),input.getBytes(StandardCharsets.UTF_8));
        if (bytes == null) return "";
        String answer = new String(bytes, StandardCharsets.UTF_8).replace("\ufffd", "")
                .replaceAll("[\\[\\]§<>]", "").replaceFirst("^\\s*Verity\\s*[:：]\\s*", "").trim();
        // Keep the character's chosen spelling when the model transliterates its name.
        return answer.replaceFirst("^(我叫|我的名字是|我是)(维特|维尔蒂|维里蒂|维瑞蒂)(?=[，。！,.! ]|$)", "$1Verity");
    }

    static synchronized void close() {
        if (loaded) release();
    }
    private static native byte[] reply(byte[] path, byte[] prompt);
    private static native void release();
}
