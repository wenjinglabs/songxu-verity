package com.tungsten.fcl.activity;

import com.google.gson.*;
import fi.iki.elonen.NanoHTTPD;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

final class DialogServer extends NanoHTTPD {
    interface Allowance {
        boolean available() throws Exception;
        boolean consume() throws Exception;
        default String exhausted() throws Exception { return EMPTY; }
    }
    interface Generator {
        String generate(String prompt) throws Exception;
    }
    private static final String EMPTY = "今天的对话次数用完啦，明天再聊吧。你可以继续玩游戏。";
    private static final String RETRY = "刚才没听清，再说一次好吗？这次不扣次数。";
    private final String secret = "sxlocal_"+UUID.randomUUID().toString().replace("-","");
    private final Allowance plan;
    private final int tone;
    private final Generator generator;
    private final AtomicBoolean active = new AtomicBoolean();

    DialogServer(Allowance plan, int tone, Generator generator) {
        super("127.0.0.1",0);
        this.plan = plan;
        this.tone = tone;
        this.generator = generator;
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

    private Response message(String text) {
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
        if (!active.compareAndSet(false,true)) return message("等等，先让我想一想。");
        try {
            boolean automatic = PocketModel.automatic(messages);
            if (!automatic && !plan.available()) return message(plan.exhausted());
            String prompt=PocketModel.prompt(messages,tone);
            if (prompt.isEmpty()) return message(RETRY);
            String answer=generator.generate(prompt);
            if (answer.trim().isEmpty()) return message(RETRY);
            if (!automatic && !plan.consume()) return message(plan.exhausted());
            return message(answer);
        } catch (Exception | LinkageError ex) {
            return message(RETRY);
        } finally {
            active.set(false);
        }
    }
}
