package com.bth0mp.fieldkit.mobile

import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class NetworkIdentityTest {
    @Test fun everyRequestSendsOnlyTheAppNameAndVersion() {
        val connection = openFieldkitConnection(URL("https://huggingface.co/api/models"))
        val agent = connection.getRequestProperty("User-Agent")
        assertEquals(USER_AGENT, agent)
        assertTrue(agent.startsWith("FieldkitAI/"))
        assertFalse(agent.contains("Android", ignoreCase = true))
        assertFalse(agent.contains("Dalvik", ignoreCase = true))
        assertFalse(agent.contains("Java", ignoreCase = true))
        connection.disconnect()
    }
}
