package com.tungsten.fcl.activity;

import com.google.gson.*;
import fi.iki.elonen.NanoHTTPD;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class DialogServer extends NanoHTTPD {
    private final LocalDialogue dialogue;
    private final String secret = "sxlocal_"+UUID.randomUUID().toString().replace("-","");

    final File game;
    DialogServer(LocalDialogue dialogue, File game) {
        super("127.0.0.1",0);
        this.dialogue=dialogue;
        this.game=game;
    }

    void connect(File root) throws IOException {
        start(15000,true);
        try { PlayOptions.attach(root, getListeningPort(), secret); }
        catch (IOException | RuntimeException ex) { stop(); throw ex; }
    }

    private Response reject(Response.Status status) {
        Response response=newFixedLengthResponse(status,MIME_PLAINTEXT,"");
        response.closeConnection(true);
        return response;
    }

    volatile java.util.function.Consumer<LocalDialogue.Line> onReply;
    volatile boolean inWorld;
    volatile CloudDialogue cloud;
    volatile java.util.function.Supplier<CloudDialogue> cloudFactory;
    void endWorld() {
        inWorld=false;
        cloud=null;
    }
    volatile Runnable onWorldChanged;

    LocalDialogue.Line fromPhone(String text) {
        JsonObject input = new JsonObject();
        input.addProperty("role", "user");
        input.addProperty("content", "<Player> " + text);
        JsonArray messages = new JsonArray();
        messages.add(input);
        CloudDialogue session=cloud;
        LocalDialogue.Line line=session==null ? null : session.phone(text);
        return line!=null ? line : dialogue.reply(messages);
    }

    private Response message(LocalDialogue.Line text) {
        java.util.function.Consumer<LocalDialogue.Line> listener = onReply;
        if (listener != null) listener.accept(text);
        JsonObject reply = new JsonObject(), choice = new JsonObject(), item = new JsonObject();
        item.addProperty("role","assistant");
        item.addProperty("content",text.subtitle());
        choice.addProperty("index",0);
        choice.add("message",item);
        choice.addProperty("finish_reason","stop");
        JsonArray choices = new JsonArray();
        choices.add(choice);
        reply.addProperty("id","chatcmpl-"+UUID.randomUUID());
        reply.addProperty("object","chat.completion");
        reply.addProperty("created",System.currentTimeMillis()/1000);
        reply.addProperty("model","sx-local");
        reply.add("choices",choices);
        return newFixedLengthResponse(Response.Status.OK,"application/json; charset=utf-8",reply.toString());
    }

    @Override public Response serve(IHTTPSession request) {
        if (request.getMethod()!=Method.POST ||
                !("Bearer "+secret).equals(request.getHeaders().get("authorization")))
            return reject(Response.Status.FORBIDDEN);
        String uri=request.getUri();
        if ("/v1/world/enter".equals(uri) || "/v1/world/leave".equals(uri)) {
            endWorld();
            if(uri.endsWith("/enter")) {
                inWorld=true;
                if(cloudFactory!=null) cloud=cloudFactory.get();
            }
            Runnable notify=onWorldChanged;
            if (notify!=null) notify.run();
            return newFixedLengthResponse(Response.Status.OK,MIME_PLAINTEXT,"ok");
        }
        if (uri.startsWith("/v1/world/cue/")) {
            LocalDialogue.Line line = switch (uri.substring("/v1/world/cue/".length())) {
                case "burn" -> new LocalDialogue.Line("好烫！", "IT BURNS");
                case "escape" -> new LocalDialogue.Line("快把我救出去！", "GET ME OUT OF HERE");
                case "help" -> new LocalDialogue.Line("救我，好烫！", "HELP ME IT BURNS");
                case "fire" -> new LocalDialogue.Line("啊，烫死了！", "AGH IT BURNS");
                case "cry" -> new LocalDialogue.Line("啊！", "AGH");
                case "gone" -> new LocalDialogue.Line("喂，怎么就让我这样消失了？", "Ayo chat why u lettin me despawn like that");
                case "scream" -> new LocalDialogue.Line("啊啊啊！", "AAAAAAAAHHH");
                case "dark" -> new LocalDialogue.Line("黑暗……消失了。谢谢你。", "The darkness... it's gone. Thank you.");
                case "alone" -> new LocalDialogue.Line("只剩我了……你去哪了？", "I'm alone... where did you go?");
                case "hurt" -> new LocalDialogue.Line("哎哟！", "Ouch");
                case "stop" -> new LocalDialogue.Line("别这么做！", "DO NOT DO THAT!");
                case "boom" -> new LocalDialogue.Line("喂，你怎么让我炸了？", "Ayo chat why u let me explode");
                case "trap" -> new LocalDialogue.Line("你可困不住我，小老弟。", "You can't trap me lil bro.");
                default -> null;
            };
            if (line == null) return reject(Response.Status.BAD_REQUEST);
            var listener = onReply;
            if (inWorld && listener != null) listener.accept(line);
            return newFixedLengthResponse(Response.Status.OK,MIME_PLAINTEXT,"ok");
        }
        if (!"/v1/chat/completions".equals(uri)) return reject(Response.Status.FORBIDDEN);
        JsonArray messages;
        try {
            int size=Integer.parseInt(request.getHeaders().get("content-length"));
            if (size<2 || size>1048576) throw new IOException();
            byte[] data=new byte[size];
            new DataInputStream(request.getInputStream()).readFully(data);
            messages=JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("messages");
            if (messages==null || messages.size()<1 || messages.size()>1024) throw new IOException();
        } catch (IOException | RuntimeException ex) {
            return reject(Response.Status.BAD_REQUEST);
        }
        try {
            CloudDialogue session=cloud;
            LocalDialogue.Line result=session==null ? null : session.game(messages);
            if(session!=null && cloud!=session) return reject(Response.Status.SERVICE_UNAVAILABLE);
            return message(result==null ? dialogue.reply(messages) : result);
        }
        catch (RuntimeException ex) { return message(new LocalDialogue.Line("没听清，再说一次好吗？","Could you say that again?")); }
    }
}
