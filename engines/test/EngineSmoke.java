package com.bth0mp.fieldkit.mobile;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.io.ByteArrayOutputStream;

// Run on the host with the same JNI bridge, pinned model files and a 16 kHz mono PCM fixture.
public final class EngineSmoke {
    public static void main(String[] args) throws Exception {
        byte[] prompt = ("<|im_start|>system\nYou are a helpful assistant.<|im_end|>\n" +
            "<|im_start|>user\nWhat is the capital of France?<|im_end|>\n" +
            "<|im_start|>assistant\n").getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        NativeCpu.chat(args[0], prompt, 48, 0f, piece -> { output.writeBytes(piece); return true; });
        String result = output.toString(StandardCharsets.UTF_8);
        System.out.println(result);
        if (!result.contains("Paris")) throw new AssertionError("Unexpected answer");
        try {
            NativeCpu.chat(args[0], " hello".repeat(4300).getBytes(StandardCharsets.UTF_8), 128, 0f, piece -> true);
            throw new AssertionError("Oversized prompt accepted");
        } catch (IllegalArgumentException expected) { /* context overflow is recoverable */ }
        int[] calls = {0};
        NativeCpu.chat(args[0], prompt, 32, 0f, piece -> ++calls[0] < 2);
        if (calls[0] != 2) throw new AssertionError("Stop did not interrupt generation");
        byte[] pcm = Files.readAllBytes(Path.of(args[2]));
        short[] audio = new short[pcm.length / 2];
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(audio);
        String text = new String(NativeCpu.transcribe(args[1], audio), StandardCharsets.UTF_8);
        System.out.println(text);
        if (!text.toLowerCase(java.util.Locale.ROOT).contains("country")) throw new AssertionError("Speech not decoded");
    }
}
