package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException

class ProjectExportTest {
    private val guide = ShelfSource("map.txt", text = { error("must not read the body") }, identity = "content://private/id")
    private val link = SourceLink(guide.projectKey, fingerprint("map"), 4, 3)
    private val turn = Turn("Where?", "North 🏕", "Small", "Trail notes", "Top secret", "hidden", links = listOf(link))
    private val log = ThreadLog("local-id", listOf(turn), "Route", true, "Trip")
    private val logs = listOf(log, log.copy(project = "trip", title = "private"), log.copy(project = "", title = "private"),
        ThreadLog(project = "Trip", turns = listOf(Turn("When?", "Soon", "Small"))))
    private val pins = FileSelection(mapOf(guide.projectKey to link.digest, "abc" to "def"))

    @Test fun defaultOnlyExportsChatsFromExactGroup() {
        val snapshot = projectExport("Trip", logs)
        assertEquals(2, snapshot.chats)
        assertEquals(2, snapshot.turns)
        val text = snapshot.bytes.decodeToString()
        for (word in listOf("Trip", "Route", "Pinned", "Where?", "North 🏕", "Small", "Soon")) assertTrue(word, word in text)
        for (word in listOf("private", "Trail notes", "Top secret", "local-id", "hidden", link.digest)) assertFalse(word, word in text)
        assertThrows(IllegalArgumentException::class.java) { projectExport("", logs) }
        assertThrows(IllegalArgumentException::class.java) { projectExport("Other", logs) }
    }

    @Test fun referencesAreSnapshotsNotGrantsOrFullFiles() {
        val snapshot = projectExport("Trip", logs, pins, listOf(guide), instruction = "Use miles")
        val text = snapshot.bytes.decodeToString()
        assertEquals(2, snapshot.pins)
        assertEquals(1, snapshot.unknown)
        for (word in listOf("map.txt", "Unknown", "Trail notes", "start 4", "length 3", link.digest, "Use miles")) assertTrue(word, word in text)
        for (word in listOf("content:", guide.projectKey, "Top secret")) assertFalse(word, word in text)
        assertTrue("Top secret" in projectExport("Trip", logs, pins, listOf(guide), excerpts = true).bytes.decodeToString())
        assertThrows(IllegalArgumentException::class.java) { projectExport("Trip", logs, excerpts = true) }
    }

    @Test fun ambiguousNamesAndLegacyTurnsDoNotInventLinks() {
        val old = log.copy(turns = listOf(turn.copy(links = emptyList())))
        val result = projectExport("Trip", listOf(old), pins, listOf(guide, guide), excerpts = true)
        assertEquals(2, result.unknown)
        val text = result.bytes.decodeToString()
        assertFalse("map.txt" in text)
        assertFalse("start 4" in text)
        assertTrue("Trail notes" in text && "Top secret" in text)
    }

    @Test fun rejectsMalformedAndOversizeWithoutTruncation() {
        for (body in listOf("\uD800", "\u0000", "界".repeat(340_000), "a".repeat(1_000_000))) {
            val large = log.copy(turns = listOf(turn.copy(answer = body)))
            assertThrows(IllegalArgumentException::class.java) { projectExport("Trip", listOf(large)) }
            assertEquals(body, large.turns.single().answer)
        }
        assertThrows(CancellationException::class.java) { projectExport("Trip", logs) { throw CancellationException() } }
    }

    @Test fun pinnedAndHistoricalVersionsAreDistinctInPortableFile() {
        val archive = link.copy(edition = "123", cluster = 7, blob = 9)
        val multiple = turn.copy(links = listOf(link, archive), sourceCount = 2, reference = "A\nChat 5")
        val snapshot = projectExport("Trip", listOf(log.copy(turns = listOf(multiple))), pins, listOf(guide))
        val text = snapshot.bytes.decodeToString()
        assertTrue("[1] · File 1" in text)
        assertFalse("[2] · File 1" in text)
        assertTrue("Archive 123 · cluster 7 · blob 9" in text)
        assertTrue("\n  Chat 5" in text)
    }

    @Test fun exactUtf8LimitSurvivesDiskRoundTripAndOneMoreByteFails() {
        fun snapshot(value: String) = projectExport("Trip", listOf(log.copy(turns = listOf(turn.copy(answer = value)))))
        val size = snapshot("🏕").bytes.size
        val answer = "🏕" + "a".repeat(1_000_000 - size)
        val full = snapshot(answer)
        assertEquals(1_000_000, full.bytes.size)
        val file = java.io.File.createTempFile("project", ".txt")
        try {
            assertTrue(ProjectDestination(full).finish { file.outputStream() })
            assertTrue(answer in file.readText())
            assertThrows(IllegalArgumentException::class.java) { snapshot(answer + "b") }
            assertArrayEquals(full.bytes, file.readBytes())
        } finally { file.delete() }
    }

    @Test fun providerCloseFailureConsumesApproval() {
        val destination = ProjectDestination(projectExport("Trip", logs))
        val provider = object : ByteArrayOutputStream() {
            override fun close() { throw IOException("No space") }
        }
        assertThrows(IOException::class.java) { destination.finish { provider } }
        assertFalse(destination.finish { error("must review again") })
    }

    @Test fun destinationIsSingleUseEvenOnCancelAndFailure() {
        val snapshot = projectExport("Trip", logs)
        val sink = ByteArrayOutputStream()
        val canceled = ProjectDestination(snapshot)
        assertFalse(canceled.finish(null))
        assertFalse(canceled.finish { sink })
        val failed = ProjectDestination(snapshot)
        assertThrows(IOException::class.java) { failed.finish { throw IOException() } }
        assertFalse(failed.finish { sink })
        assertEquals(0, sink.size())
        val approved = ProjectDestination(snapshot)
        assertTrue(approved.finish { sink })
        assertFalse(approved.finish { sink })
        assertArrayEquals(snapshot.bytes, sink.toByteArray())
    }
}
