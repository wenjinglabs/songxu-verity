#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include "c-api.h"

// All calls are serialized on the voice worker. No microphone or network access here.
#define VOICE(name) Java_com_tungsten_fcl_activity_VoiceNative_##name
struct Paths {
    char encoder[1024], decoder[1024], joiner[1024], tokens[1024], data[1024], model[1024];
    bool init(JNIEnv* env, jstring root) {
        const char *dir = env->GetStringUTFChars(root, nullptr);
        if (!dir) return false;
        snprintf(encoder,sizeof encoder,"%s/encoder.onnx",dir);
        snprintf(decoder,sizeof decoder,"%s/decoder.onnx",dir);
        snprintf(joiner,sizeof joiner,"%s/joiner.onnx",dir);
        snprintf(tokens,sizeof tokens,"%s/tokens.txt",dir);
        snprintf(data,sizeof data,"%s/espeak-ng-data",dir);
        int n = snprintf(model,sizeof model,"%s/en_US-ryan-medium.onnx",dir);
        env->ReleaseStringUTFChars(root,dir);
        return n>0 && n<sizeof model;
    }
};
extern "C" JNIEXPORT jlong JNICALL VOICE(createRecognizer)(JNIEnv *env,jclass,jstring dir) {
    Paths p;
    if (!p.init(env,dir)) return 0;
    SherpaOnnxOnlineRecognizerConfig cfg{};
    cfg.feat_config.sample_rate=16000;
    cfg.feat_config.feature_dim=80;
    cfg.model_config.transducer.encoder=p.encoder;
    cfg.model_config.transducer.decoder=p.decoder;
    cfg.model_config.transducer.joiner=p.joiner;
    cfg.model_config.tokens=p.tokens;
    cfg.model_config.num_threads=1;
    cfg.model_config.provider="cpu";
    cfg.decoding_method="greedy_search";
    return reinterpret_cast<jlong>(SherpaOnnxCreateOnlineRecognizer(&cfg));
}
extern "C" JNIEXPORT void JNICALL VOICE(disposeRecognizer)(JNIEnv*,jclass,jlong ptr) {
    if (ptr) SherpaOnnxDestroyOnlineRecognizer(reinterpret_cast<const SherpaOnnxOnlineRecognizer*>(ptr));
}
extern "C" JNIEXPORT jstring JNICALL VOICE(decode)(JNIEnv *env,jclass,jlong ptr,jshortArray pcm,jint n) {
    const auto *r=reinterpret_cast<const SherpaOnnxOnlineRecognizer*>(ptr);
    if (!r || !pcm || n<1 || n>16000*12 || n>env->GetArrayLength(pcm)) return nullptr;
    // The model lives across nearby turns, but the decoder state and PCM never do.
    jstring result=nullptr;
    const auto *s=SherpaOnnxCreateOnlineStream(r);
    if (s) {
        float samples[1600];
        jshort chunk[1600];
        for(int pos=0;pos<n;pos+=1600) {
            int size=n-pos<1600?n-pos:1600;
            env->GetShortArrayRegion(pcm,pos,size,chunk);
            for(int i=0;i<size;i++) samples[i]=chunk[i]/32768.0f;
            SherpaOnnxOnlineStreamAcceptWaveform(s,16000,samples,size);
            while(SherpaOnnxIsOnlineStreamReady(r,s)) SherpaOnnxDecodeOnlineStream(r,s);
        }
        float tail[9600]={};
        SherpaOnnxOnlineStreamAcceptWaveform(s,16000,tail,9600);
        SherpaOnnxOnlineStreamInputFinished(s);
        while(SherpaOnnxIsOnlineStreamReady(r,s)) SherpaOnnxDecodeOnlineStream(r,s);
        auto *out=SherpaOnnxGetOnlineStreamResult(r,s);
        if(out) {
            if(out->text) result=env->NewStringUTF(out->text);
            SherpaOnnxDestroyOnlineRecognizerResult(out);
        }
        SherpaOnnxDestroyOnlineStream(s);
    }
    return result;
}
extern "C" JNIEXPORT jlong JNICALL VOICE(create)(JNIEnv *env,jclass,jstring dir) {
    Paths p;
    if(!p.init(env,dir)) return 0;
    SherpaOnnxOfflineTtsConfig cfg{};
    cfg.model.vits.model=p.model;
    cfg.model.vits.tokens=p.tokens;
    cfg.model.vits.data_dir=p.data;
    cfg.model.num_threads=1;
    cfg.model.provider="cpu";
    cfg.max_num_sentences=1;
    cfg.silence_scale=0.2f;
    return reinterpret_cast<jlong>(SherpaOnnxCreateOfflineTts(&cfg));
}
extern "C" JNIEXPORT jfloatArray JNICALL VOICE(render)(JNIEnv *env,jclass,jlong ptr,jstring text,jintArray rate) {
    if(!ptr || env->GetArrayLength(rate)<1) return nullptr;
    const char *line=env->GetStringUTFChars(text,nullptr);
    if(!line) return nullptr;
    SherpaOnnxGenerationConfig gen{};
    gen.sid=0;
    gen.speed=1.0f;
    gen.silence_scale=0.2f;
    auto *out=SherpaOnnxOfflineTtsGenerateWithConfig(reinterpret_cast<const SherpaOnnxOfflineTts*>(ptr),line,&gen,nullptr,nullptr);
    env->ReleaseStringUTFChars(text,line);
    if(!out) return nullptr;
    jfloatArray data=nullptr;
    if(out->n>0 && out->samples && out->sample_rate>0 && out->n<=30*out->sample_rate) {
        env->SetIntArrayRegion(rate,0,1,&out->sample_rate);
        data=env->NewFloatArray(out->n);
        if(data) env->SetFloatArrayRegion(data,0,out->n,out->samples);
    }
    SherpaOnnxDestroyOfflineTtsGeneratedAudio(out);
    return data;
}
extern "C" JNIEXPORT void JNICALL VOICE(dispose)(JNIEnv*,jclass,jlong ptr) {
    if(ptr) SherpaOnnxDestroyOfflineTts(reinterpret_cast<const SherpaOnnxOfflineTts*>(ptr));
}
