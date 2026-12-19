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
    // As generate, but the model and its context stay loaded afterwards. The next call with the same file and
    // stamp decodes only the part of its prompt that the context has not seen. Give a new stamp when the file
    // changes. While another reply uses what is kept, this call loads its own copy and keeps nothing.
    static native int converse(String file, long stamp, byte[] prompt, int limit, float temperature,
                               float penalty, Sink sink);
    // Frees what converse keeps: at once, or when the reply that is using it ends.
    static native void release();
    static native boolean kept();
    // Prompt tokens that the last generate or converse call had to decode.
    static native int decoded();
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