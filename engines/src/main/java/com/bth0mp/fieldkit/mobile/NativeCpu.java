package com.bth0mp.fieldkit.mobile;

final class NativeCpu {
    static { System.loadLibrary("fieldkit_cpu"); }
    interface Sink { boolean emit(byte[] piece); }
    static void chat(String file, byte[] prompt, int limit, float temperature, Sink sink) {
        generate(file, prompt, limit, temperature, 1f, false, sink);
    }
    // 0 = end token, 1 = length, 2 = sink cancelled.
    static native int generate(String file, byte[] prompt, int limit, float temperature,
                               float penalty, boolean trial, Sink sink);
    static native void trial(Runnable body);
    static native boolean retained();
    static native long residentBytes();
    static byte[] transcribe(String file, short[] pcm) {
        return transcribe(file, pcm, "auto", () -> false);
    }
    // A language code the speech model knows, such as "en". Anything else, including "auto", is detected,
    // which takes about twice as long.
    static byte[] transcribe(String file, short[] pcm, String language, java.util.function.BooleanSupplier cancelled) {
        return decodeSpeech(file, pcm, language, cancelled);
    }
    private static native byte[] decodeSpeech(String file, short[] pcm, String language,
                                              java.util.function.BooleanSupplier cancelled);
    // 0 = end token, 1 = length, 2 = sink cancelled.
    static native int describe(String file, String projector, byte[] rgb, int width, int height,
                               byte[] question, Sink sink);
    private NativeCpu() {}
}