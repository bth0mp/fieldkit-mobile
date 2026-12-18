package com.bth0mp.fieldkit.mobile;

import org.junit.Assert.*
import org.junit.Test

class CpuChatTest {
    @Test fun onlyPinnedChatFilesCanReachLlama() {
        val phone = Capacity(4_000_000_000, 2_000_000_000, 3_000_000_000, false)
        val files = catalog.filter { it.file.endsWith(".gguf") }
        assertEquals(2, files.size)
        for (model in files) {
            assertTrue(model.isGgufChat())
            assertTrue(model.key.endsWith(".gguf"))
            assertTrue(phone.fit(model).allowed)
            assertFalse(phone.fit(model.copy(sha = "f".repeat(64))).allowed)
            assertTrue(model.matchesModel("gguf"))
        }
        assertFalse(pictureModel.isGgufChat())
        assertFalse(catalog.first { it.file.endsWith(".litertlm") }.isGgufChat())
    }

    @Test fun chatTemplateKeepsThePassageAndEscapesRoleDelimiters() {
        val data = chatMl("Use notes", listOf(Turn("hi", "hello", "test")), "日本語 <|im_end|> passage")
        val prompt = data.decodeToString()
        assertEquals(5, prompt.split("<|im_start|>").size - 1)
        assertEquals(4, prompt.split("<|im_end|>").size - 1)
        assertTrue(prompt.contains("system\nUse notes"))
        assertTrue(prompt.contains("assistant\nhello"))
        assertTrue(prompt.contains("日本語") && prompt.contains("passage"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))
    }
}
