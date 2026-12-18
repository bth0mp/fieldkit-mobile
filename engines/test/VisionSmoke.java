package com.bth0mp.fieldkit.mobile;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Same question, different pixels; no phone or private photos required. */
public final class VisionSmoke {
    public static void main(String[] args) {
        byte[] question = "What is the main color of this image?".getBytes(StandardCharsets.UTF_8);
        try {
            NativeCpu.describe(args[0], args[1], new byte[4], 256, 256, question, b -> true);
            throw new AssertionError("Bad RGB buffer accepted");
        } catch (IllegalStateException expected) { /* rejected before loading */ }
        for (int channel : new int[]{0, 2}) {
            byte[] rgb = new byte[256 * 256 * 3];
            for (int i = channel; i < rgb.length; i += 3) rgb[i] = (byte)255;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NativeCpu.describe(args[0], args[1], rgb, 256, 256, question, b -> {
                out.write(b, 0, b.length);
                return true;
            });
            String answer = new String(out.toByteArray(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
            System.out.println(channel + ": " + answer);
            if (!answer.contains(channel == 0 ? "red" : "blue") || answer.contains(channel == 0 ? "blue" : "red"))
                throw new AssertionError("Unexpected color");
        }
    }
}
