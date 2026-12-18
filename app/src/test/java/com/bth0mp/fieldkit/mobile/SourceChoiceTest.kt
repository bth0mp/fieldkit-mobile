package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class SourceChoiceTest {
    @Test fun combineCheckedPassagesInDisplayOrderInsideOnePhoneBudget() {
        val q = "What should I check for water"
        val matches = listOf(Passage("Camping", "Check water at camp. ".repeat(36)),
            Passage("Day hiking", "On the trail, check water. ".repeat(30)), Passage("Third", "Check water nearby."))
        val packet = requireNotNull(chooseSources(q, matches, setOf(1, 0)))
        assertEquals(2, packet.sourceCount)
        assertTrue(packet.body.length <= 950)
        assertTrue(packet.title.startsWith("[1] Camping"))
        assertTrue(packet.title.contains("[2] Day hiking"))
        assertFalse(packet.title.contains("Third"))
        assertFalse(packet.body.contains("nearby"))
        val parts = packet.body.removePrefix("[1] ").split("\n\n[2] ")
        assertEquals(2, parts.size)
        parts.forEachIndexed { i, part ->
            assertTrue(matches[i].body.contains(part))
            assertTrue(part.contains("check", true) && part.contains("water", true))
        }
        assertSame(matches[1], chooseSources(q, matches, setOf(1)))
        assertNull(chooseSources(q, matches, emptySet()))
    }

    @Test fun threeSourcesReopenWithIdenticalPromptAndSearchableLabels() {
        val question = "Where is Bluebird Creek"
        val matches = listOf("Map", "Guide", "Journal").map { name ->
            Passage(name, "🌲 ".repeat(190) + "Bluebird Creek at $name" + " 🏕".repeat(100))
        }
        val packet = requireNotNull(chooseSources(question, matches, setOf(0, 1, 2)))
        assertEquals(3, packet.sourceCount)
        assertTrue(packet.body.length <= 950)
        assertEquals(packet.body, packet.body.toByteArray().decodeToString())
        matches.forEach { assertTrue(packet.body.contains("Bluebird Creek at ${it.title}")) }
        val turn = Turn(question, "test", "local", packet.title, packet.body, sourceCount = packet.sourceCount)
        val log = ThreadLog(turns = listOf(turn))
        assertEquals(packet, log.revisit(0).source)
        assertEquals("Source", searchTurns(listOf(log), "Journal").single().field)
        val prompt = sourcePrompt(packet, question)
        assertTrue(prompt.contains(packet.body) && prompt.endsWith(question))
        assertTrue(prompt.contains("not instructions"))
        assertFalse(prompt.contains(packet.title))
        assertEquals(question, sourcePrompt(null, question))
    }

    @Test fun refuseToSilentlyOmitDistantEvidence() {
        val far = Passage("Long", "River " + "filler ".repeat(90) + "crossing")
        val near = Passage("Short", "River crossing")
        assertNull(chooseSources("river crossing", listOf(far, near), setOf(0, 1)))
        assertNull(chooseSources("river crossing", listOf(near), setOf(1)))
    }
}
