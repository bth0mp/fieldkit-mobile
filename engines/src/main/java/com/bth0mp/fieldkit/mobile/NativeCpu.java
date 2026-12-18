package com.bth0mp.fieldkit.mobile;

final class NativeCpu {
    static { System.loadLibrary("fieldkit_cpu"); }
    interface Sink { boolean emit(byte[] piece); }
    static native void chat(String file, byte[] prompt, int limit, float temperature, Sink sink);
    static native byte[] transcribe(String file, short[] pcm);
    private NativeCpu() {}
}
