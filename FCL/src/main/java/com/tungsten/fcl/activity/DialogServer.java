package com.tungsten.fcl.activity;

import com.google.gson.*;
import fi.iki.elonen.NanoHTTPD;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class DialogServer extends NanoHTTPD {
    private final LocalDialogue dialogue;
    private final String secret = "sxlocal_"+UUID.randomUUID().toString().replace("-","");

    DialogServer(LocalDialogue dialogue) {
        super("127.0.0.1",0);
        this.dialogue=dialogue;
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

    volatile java.util.function.Consumer<String> onReply;

    String fromPhone(String text) {
        JsonObject input = new JsonObject();
        input.addProperty("role", "user");
        input.addProperty("content", "<Player> " + text);
        JsonArray messages = new JsonArray();
        messages.add(input);
        return dialogue.reply(messages);
    }

    private Response message(String text) {
        java.util.function.Consumer<String> listener = onReply;
        if (listener != null) listener.accept(text);
        JsonObject reply = new JsonObject(), choice = new JsonObject(), item = new JsonObject();
        item.addProperty("role","assistant");
        item.addProperty("content",text);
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
        if (request.getMethod()!=Method.POST || !"/v1/chat/completions".equals(request.getUri()) ||
                !("Bearer "+secret).equals(request.getHeaders().get("authorization")))
            return reject(Response.Status.FORBIDDEN);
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
        try { return message(dialogue.reply(messages)); }
        catch (RuntimeException ex) { return message("没听清，再说一次好吗？"); }
    }
}
