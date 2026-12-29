package com.tungsten.fcl.activity;

import org.json.JSONObject;
import com.tungsten.fcl.BuildConfig;

class CheckUpdate {
    static int count;
    static void reject(JSONObject json, String name, Object replacement) {
        JSONObject copy = new JSONObject(json.toString()).put(name, replacement);
        try {
            VerityRelease.Companion.parse(copy.toString());
            throw new AssertionError(name);
        } catch (IllegalArgumentException | org.json.JSONException expected) { ++count; }
    }

    public static void main(String[] args) throws Exception {
        int current = BuildConfig.VERSION_CODE;
        String prefix = "https://dl.ggaag.com/verity/releases/";
        JSONObject manifest = new JSONObject().put("packageName", BuildConfig.APPLICATION_ID)
            .put("abi", "arm64-v8a").put("versionName", "0.3.2").put("versionCode", current+1)
            .put("size",94000000).put("sha256","c".repeat(64))
            .put("url",prefix+"0.3.2/Verity-0.3.2.apk");
        VerityRelease next=VerityRelease.Companion.parse(manifest.toString());
        assert next.getCode()==current+1 && next.getSizeMB()==94;
        reject(manifest,"abi","x86_64");
        reject(manifest,"packageName","org.example");
        reject(manifest,"versionName","../");
        reject(manifest,"versionCode",Long.MAX_VALUE);
        reject(manifest,"size",0);
        reject(manifest,"size",311000000);
        reject(manifest,"sha256","x".repeat(64));
        reject(manifest,"url","https://example.org/Verity-0.3.2.apk");
        reject(manifest,"url",prefix+"0.3.1/Verity-0.3.1.apk");
        assert VerityRelease.Companion.parse(manifest.put("versionCode",current).toString())==null;
        assert VerityRelease.Companion.parse(manifest.put("versionCode",current-1).toString())==null;
        System.out.println("PASS valid newer / equal / older + "+count+" rejected cases");
    }
}
