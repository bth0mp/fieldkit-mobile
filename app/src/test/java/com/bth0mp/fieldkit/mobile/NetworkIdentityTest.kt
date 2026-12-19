package com.bth0mp.fieldkit.mobile

import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class NetworkIdentityTest {
    // The opener only. That the catalogue, the downloads, Hub search and the OCR language file all use it is
    // checked by the next test, which reads the sources.
    @Test fun theOpenerSendsOnlyTheAppNameAndVersion() {
        val connection = openFieldkitConnection(URL("https://huggingface.co/api/models"))
        val agent = connection.getRequestProperty("User-Agent")
        assertEquals(USER_AGENT, agent)
        assertTrue(agent.startsWith("FieldkitAI/"))
        assertFalse(agent.contains("Android", ignoreCase = true))
        assertFalse(agent.contains("Dalvik", ignoreCase = true))
        assertFalse(agent.contains("Java", ignoreCase = true))
        connection.disconnect()
    }

    // A connection opened anywhere else would send Android's own agent, with the phone model and build.
    @Test fun noOtherPlaceOpensAConnection() {
        val direct = java.io.File("src/main/java/com/bth0mp/fieldkit/mobile").listFiles().orEmpty()
            .filter { it.extension == "kt" }
            .flatMap { file -> file.readLines().filter { "openConnection(" in it }.map { "${file.name}: ${it.trim()}" } }
        assertEquals(1, direct.size)
        assertTrue(direct.single().startsWith("Models.kt:"))
    }

    // Every address the app calls is https. An http address is refused before anything is sent.
    @Test fun plainHttpIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { openFieldkitConnection(URL("http://huggingface.co/api/models")) }
        assertThrows(IllegalArgumentException::class.java) { openFieldkitConnection(URL("ftp://huggingface.co/file")) }
    }
}
