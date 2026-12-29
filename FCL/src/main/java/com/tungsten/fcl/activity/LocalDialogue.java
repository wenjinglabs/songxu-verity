package com.tungsten.fcl.activity;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** Session-only dialogue. The asset includes alternative replies for each topic. */
final class LocalDialogue {
    record Line(String subtitle, String speech) {}
    private final Map<String,String[]> speech = new HashMap<>();
    private record Entry(String[] keywords, String[] replies) {}
    private final Map<String,Entry> entries = new LinkedHashMap<>();
    private final Map<String,Integer> next = new HashMap<>();
    private final int style;
    private String lastTopic="";
    private String nickname="";
    private int story=0;
    private static final Pattern PREFIX=Pattern.compile("^\\s*(?:\\[\\d{1,2}:\\d{2}(?::\\d{2})?\\]\\s*)?");
    private static final Pattern PLAYER=Pattern.compile("^<[^>]{1,64}>\\s*");
    private static final Pattern CLEAN=Pattern.compile("[\\p{P}\\p{Z}\\s]+");

    LocalDialogue(InputStream asset, InputStream english, int tone) throws IOException {
        try (BufferedReader input=new BufferedReader(new InputStreamReader(english,StandardCharsets.UTF_8))) {
            for (String line; (line=input.readLine())!=null;) {
                String[] cols=line.split("\\|",-1);
                speech.put(cols[0],Arrays.copyOfRange(cols,1,cols.length));
            }
        }
        style=Math.max(0,Math.min(2,tone));
        try (BufferedReader input=new BufferedReader(new InputStreamReader(asset,StandardCharsets.UTF_8))) {
            for (String line; (line=input.readLine())!=null;) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] cols=line.split("\\|",-1);
                if (cols.length<5) throw new IOException("Incomplete local dialogue row");
                entries.put(cols[0],new Entry(cols[1].split(","),Arrays.copyOfRange(cols,2,cols.length)));
            }
        }
    }

    private Line say(String topic) {
        Entry entry=entries.get(topic);
        if (entry==null) return new Line("我在听。你想聊点什么？","I am listening. What is on your mind?");
        int index=next.getOrDefault(topic,style)%entry.replies().length;
        next.put(topic,index+1);
        String name=nickname.matches("[a-z]{1,12}") ? nickname : "my friend";
        String[] voices=speech.get(topic);
        return new Line(entry.replies()[index].replace("{你}",nickname.isEmpty()?"朋友":nickname),
            voices!=null && index<voices.length ? voices[index].replace("{you}",name) : "");
    }

    private static String content(JsonObject obj) {
        JsonElement value=obj.get("content");
        if (value==null) return "";
        if (value.isJsonPrimitive()) return value.getAsString();
        StringBuilder out=new StringBuilder();
        if (value.isJsonArray()) for (JsonElement part:value.getAsJsonArray()) {
            if (part.isJsonObject() && part.getAsJsonObject().has("text"))
                out.append(part.getAsJsonObject().get("text").getAsString());
        }
        return out.toString();
    }

    synchronized Line reply(JsonArray messages) {
        String raw="";
        for (int i=messages.size()-1;i>=0;i--) {
            if (!messages.get(i).isJsonObject()) continue;
            JsonObject obj=messages.get(i).getAsJsonObject();
            if (!obj.has("role") || !"user".equals(obj.get("role").getAsString())) continue;
            raw=PREFIX.matcher(content(obj)).replaceFirst("").trim();
            break;
        }
        if (raw.startsWith("<SYSTEM>") || raw.isEmpty()) {
            if (raw.contains("loaded back") || raw.contains("joined")) return say("back");
            return say("ambient");
        }
        raw=PLAYER.matcher(raw).replaceFirst("");
        if (raw.length()>512) raw=raw.substring(0,512);
        String text=CLEAN.matcher(raw).replaceAll("").toLowerCase(Locale.ROOT);
        String plain=text.replaceFirst("^verity","");
        if (plain.matches("(我叫|叫我|我的名字是)[a-z0-9\\p{IsHan}]{1,12}") &&
            !plain.contains("什么") && !plain.contains("啥")) {
            nickname=plain.replaceFirst("^(我叫|叫我|我的名字是)","");
            return say("named");
        }
        if (plain.contains("我叫什么") || plain.contains("我的名字") || plain.contains("我叫啥"))
            return nickname.isEmpty() ? new Line("还没告诉我呢。说一句「我叫小木」试试。","You have not told me yet. Tell me your name.") : say("remember");
        if ((story>0 && plain.matches("好|好的|想|要|想听|跟上去")) || plain.matches("然后呢|接着呢|继续|还有呢|后来呢|接着讲|再讲|下一步呢")) {
            if (story>0) {
                Line part=say("part"+story);
                if (++story>2) story=0;
                return part;
            }
            if (!lastTopic.isEmpty()) return say(lastTopic);
        }
        int score=0;
        String topic="other";
        for (Map.Entry<String,Entry> row:entries.entrySet()) {
            for (String key:row.getValue().keywords()) {
                if (key.isEmpty()) continue;
                boolean exact=key.startsWith("=");
                String token=exact ? key.substring(1) : key;
                if (exact ? !text.equals(token) && !plain.equals(token) : !text.contains(token)) continue;
                int rank=token.length()+(exact?1000:0);
                if (rank>score) { topic=row.getKey(); score=rank; }
            }
        }
        story=topic.equals("story")?1:0;
        lastTopic=topic;
        return say(topic);
    }
}
