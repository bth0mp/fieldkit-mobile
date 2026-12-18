package com.bth0mp.fieldkit.mobile;

import org.junit.Assert.*
import org.junit.Test

class CpuChatTest {
    @Test fun onlyPinnedChatFilesCanReachLlama() {
        val phone = Capacity(4_000_000_000, 2_000_000_000, 3_000_000_000, false)
        val files = catalog.filter { it.file.endsWith(".gguf") }
        assertEquals(5, files.size)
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

    @Test fun largerAndSpecializedModelsHaveDistinctRoles() {
        val coder = ggufChat.single { it.repo.contains("Coder") }
        assertTrue(coder.matchesModel("code"))
        assertFalse(coder.advice().contains("Community"))
        val small = ggufChat.single { it.name.contains("360M") }
        assertTrue(small.size < 300_000_000L)
        val larger = ggufChat.single { it.name.contains("1.5B") }
        assertTrue(larger.matchesModel("multilingual"))
        assertFalse(Capacity(2_000_000_000, 900_000_000, 5_000_000_000, false).fit(larger).allowed)
        val phone = Capacity(4_000_000_000L, coder.memoryBudget(), 5_000_000_000L, false)
        assertNotEquals(coder, phone.recommended())
        for (model in ggufChat) assertEquals(listOf(model), modelFiles(model.repo))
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
