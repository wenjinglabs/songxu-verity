package com.tungsten.fcl.activity;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.net.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

public class CheckDialog {
    private static String send(Path root,String line,boolean valid) throws Exception {
        var config = Files.readAllLines(root.resolve("config/verity-common.toml"));
        String key = config.stream().filter(s->s.trim().startsWith("apiKey")).findFirst().get().split("\"")[1];
        String base = config.stream().filter(s->s.trim().startsWith("aiEndpoint")).findFirst().get().split("\"")[1];
        HttpURLConnection c=(HttpURLConnection)new URL(base+"chat/completions").openConnection();
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Authorization","Bearer "+(valid ? key : "untrusted"));
        c.setRequestProperty("Content-Type","application/json");
        String req="{\"model\":\"sx-local\",\"messages\":[{\"role\":\"system\",\"content\":\"Example world\"},{\"role\":\"user\",\"content\":\"[22:11:55] "+line+"\"}]}";
        try(var stream=c.getOutputStream()) {stream.write(req.getBytes(StandardCharsets.UTF_8));}
        if (!valid) {assert c.getResponseCode()==403; c.disconnect();return "";}
        try(var stream=c.getInputStream()){
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject()
                    .getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
        } finally {c.disconnect();}
    }
    public static void main(String[] args) throws Exception {
        var root=Files.createTempDirectory("dialog");
        var tick=new AtomicLong(ChatPlan.DAY*1000+15*3600000L);
        var plan=new ChatPlan(root.toFile(),true,tick::get);
        assert plan.status().remaining()==20;
        var server=new DialogServer(new DialogServer.Allowance(){
            public boolean available() throws Exception {return plan.status().remaining()>0;}
            public boolean consume() throws Exception {return plan.use();}
        },1, input-> {
            if (input.contains("故障")) throw new IOException();
            return args.length>0 ? PocketModel.answer(new File(args[0]),input) : "测试成功";
        });
        server.connect(root.toFile());
        try {
            send(root,"<Alex> hello",false);
            assert send(root,"<Alex> 故障",true).contains("不扣");
            assert !send(root,"<System> welcome",true).isBlank();
            assert plan.status().remaining()==20;
            for(String line:new String[]{"你好，你叫什么名字？","我想建个小木屋，该怎么开始？","天黑了怎么办？"}){
                String reply=send(root,"<Alex> "+line,true);
                System.out.println(line+" -> "+reply);
                assert !reply.isBlank() && !reply.contains("不扣") && !reply.contains("明天再聊");
            }
            assert plan.status().remaining()==17;
            long n=IntStream.range(0,30).parallel().filter(i->{try{return plan.use();}catch(Exception ex){throw new IllegalStateException(ex);}}).count();
            assert n==17;
            assert send(root,"<Alex> 你好",true).contains("明天再聊");
            assert plan.startPreview().remaining()==180;
            var saved=new ChatPlan(root.toFile(),true,tick::get);
            assert saved.status().remaining()==180;
            assert new ChatPlan(root.toFile(),false,tick::get).status().remaining()==0;
            tick.addAndGet(3600000L);
            assert saved.status().remaining()==200;
            assert saved.use();
            tick.addAndGet(23*3600000L);
            assert saved.startPreview().remaining()==19;
            assert PlayOptions.acceptsLocal(root.toFile());
            Path cfg=root.resolve("config/verity-common.toml");
            Files.write(cfg,"[AISettings]\napiKey = \"custom\"\n".getBytes(StandardCharsets.UTF_8));
            assert !PlayOptions.acceptsLocal(root.toFile());
            System.out.println("Dialog checks passed");
        } finally {server.stop(); PocketModel.close();}
    }
}
