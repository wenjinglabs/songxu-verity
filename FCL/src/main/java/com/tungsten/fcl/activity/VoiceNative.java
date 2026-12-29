package com.tungsten.fcl.activity;

final class VoiceNative {
    private VoiceNative() {}
    static native String recognize(String dir, short[] samples, int length);
    static native long create(String dir);
    static native float[] render(long engine, String english, int[] sampleRate);
    static native void dispose(long engine);
}
