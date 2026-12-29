package com.tungsten.fcl.activity;

final class VoiceNative {
    private VoiceNative() {}
    static native long createRecognizer(String dir);
    static native String decode(long recognizer, short[] samples, int length);
    static native void disposeRecognizer(long recognizer);
    static native long create(String dir);
    static native float[] render(long engine, String english, int[] sampleRate);
    static native void dispose(long engine);
}
