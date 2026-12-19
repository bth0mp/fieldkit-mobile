package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatBudgetTest {
    @get:Rule val folder = TemporaryFolder()

    private fun listed(count: Int, bytes: Long = 1_000L) =
        List(count) { ShelfFile(File("chat-$it.json"), modified = (count - it).toLong(), bytes = bytes) }

    // The first object as save() writes it: compact JSON, with title, pinned and project last.
    private fun firstObject(pinned: Boolean, project: String, question: String = "Where is the map?") =
        """[{"q":"$question","a":"North.","m":"model","r":"","excerpt":"","details":"","sourceCount":1,"linksV1":"[]","partial":false,"evidenceScope":"","partialSearch":false,"passagesOnly":false,"title":"Chat","pinned":$pinned,"project":"$project"}]"""

    @Test fun headReadsPinnedAndProjectFromTheFirstObject() {
        assertEquals(ChatHead(pinned = true, project = true), chatHead(firstObject(pinned = true, project = "Trip")))
        assertEquals(ChatHead(pinned = false, project = true), chatHead(firstObject(pinned = false, project = "Trip")))
        assertEquals(ChatHead(pinned = true, project = false), chatHead(firstObject(pinned = true, project = "")))
    }

    @Test fun headIgnoresTheSameWordsInsideAMessage() {
        val text = """[{"q":"Say \"pinned\":true and \"project\":\"Trip\" please","a":"ok","m":"model","r":"","excerpt":"","details":"","sourceCount":1,"linksV1":"[]","partial":false,"evidenceScope":"","partialSearch":false,"passagesOnly":false,"title":"Plain","pinned":false,"project":""}]"""
        assertEquals(ChatHead(pinned = false, project = false), chatHead(text))
    }

    @Test fun headIsFalseWhenTheKeysAreMissing() {
        assertEquals(ChatHead(pinned = false, project = false), chatHead("""[{"q":"hi","a":"there"}]"""))
    }

    @Test fun headOnlyReadsTheFirstTwoHundredFiftySixKilobytes() {
        val near = folder.newFile("near.json")
        near.writeText("""[{"q":"x","pad":"${"a".repeat(100_000)}","pinned":true,"project":""}]""")
        val far = folder.newFile("far.json")
        far.writeText("""[{"q":"x","pad":"${"a".repeat(SHELF_HEAD + 1_000)}","pinned":true,"project":""}]""")
        assertEquals(ChatHead(pinned = true, project = false), chatHead(near))
        assertEquals(ChatHead(pinned = false, project = false), chatHead(far))
    }

    @Test fun batchStopsAtOneHundredFiftyChats() {
        assertEquals(150, shelfBatchEnd(listed(400)))
        assertEquals(SHELF_COUNT, shelfBatchEnd(listed(400)))
    }

    @Test fun batchStopsAtFourMegabytesOfChatFiles() {
        // 20 files of 200,000 bytes are 4,000,000 bytes. A 21st would reach 4,200,000, past 4 MiB.
        assertEquals(20, shelfBatchEnd(listed(50, bytes = 200_000L)))
    }

    @Test fun batchStartsWhereAskedAndAlwaysTakesAtLeastOneFile() {
        assertEquals(200, shelfBatchEnd(listed(200), from = 50))
        assertEquals(1, shelfBatchEnd(listOf(ShelfFile(File("huge.json"), 1L, 9_000_000L))))
        assertEquals(0, shelfBatchEnd(emptyList()))
    }

    @Test fun startUpParsesTheNewestBatchAndPinnedOrProjectChatsBeyondIt() {
        val files = listed(154)
        val heads = mapOf("chat-150.json" to ChatHead(pinned = true, project = false),
            "chat-151.json" to ChatHead(pinned = false, project = true))
        val asked = mutableListOf<String>()
        val start = shelfStart(files) { file ->
            asked += file.file.name
            heads[file.file.name] ?: ChatHead(pinned = false, project = false)
        }
        assertEquals(files.take(150) + files[150] + files[151], start.load)
        assertEquals(files.drop(152), start.older)
        // Files inside the budget are not opened to look for a pin or a project.
        assertEquals(listOf("chat-150.json", "chat-151.json", "chat-152.json", "chat-153.json"), asked)
    }

    // Pinned and project chats are read at start-up even when they are old. Chats read later can be newer
    // than those, so the list is put in order of file time again: newest first, as after a restart.
    @Test fun chatsReadLaterAreMergedByFileTime() {
        val times = mapOf("new" to 900L, "pinned-old" to 100L, "older" to 500L, "oldest" to 50L)
        assertEquals(listOf("new", "older", "pinned-old", "oldest"),
            mergeChats(listOf("new", "pinned-old"), listOf("older", "oldest"), times) { it })
        // A chat made or changed in this session has no file time here and keeps its place at the top.
        assertEquals(listOf("just-now", "edited", "new", "older", "pinned-old"),
            mergeChats(listOf("just-now", "edited", "new", "pinned-old"), listOf("older"), times) { it })
        // A chat that is already listed is not added twice.
        assertEquals(listOf("new", "pinned-old"), mergeChats(listOf("new", "pinned-old"), listOf("new"), times) { it })
    }

    @Test fun homeCountsTheChatsThatAreNotLoadedYet() {
        assertEquals(150, chatCount(loaded = 150, older = 0))
        assertEquals(460, chatCount(loaded = 152, older = 308))
    }

    @Test fun olderChatsLoadInTheSameBatches() {
        val older = listed(300)
        assertEquals(150, shelfBatchEnd(older))
        assertEquals(300, shelfBatchEnd(older, from = 150))
    }
}
