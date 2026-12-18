package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class ChatTest {
    @Test fun allowOnlyPublicModelPaths() {
        assertTrue(safeModelPath("example/Smol-2", "cpu/fast.litertlm"))
        assertFalse(safeModelPath("example/models", "../file.litertlm"))
        assertFalse(safeModelPath("other/x?token", "file.litertlm"))
        assertFalse(safeModelPath("example/model", "bad.gguf"))
    }

    @Test fun rejectTruncatedAndTamperedDownloads() {
        val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        fun check(s: String) = runCatching {
            verifiedCopy(s.byteInputStream(), ByteArrayOutputStream(), 3L, hash) {}
        }.isSuccess
        assertTrue(check("abc")); assertFalse(check("abd")); assertFalse(check("ab")); assertFalse(check("abcd"))
    }
}
