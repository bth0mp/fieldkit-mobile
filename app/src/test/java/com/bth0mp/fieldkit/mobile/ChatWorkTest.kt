package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class ChatWorkTest {
    private val attachment = Passage("manual", "Do not discard this source")

    @Test fun leavingRequiresExactConsentForTextOrAttachmentOrBoth() {
        for (draft in listOf("", " ", "  work\n")) for (source in listOf(null, attachment)) {
            val work = ChatWork("active", draft, source)
            val occupied = draft.isNotEmpty() || source != null
            assertEquals(occupied, work.occupied)
            assertEquals(!occupied, work.permits(null))
            assertEquals(occupied, work.losesOnDelete("active"))
            assertFalse(work.losesOnDelete("other"))
            assertTrue(work.permits(work.copy()))
            assertEquals(draft, work.draft)
            assertSame(source, work.source)
        }
    }

    @Test fun staleOrReplayedConsentCannotDiscardAnotherDraft() {
        val consent = ChatWork("active", " hello  ", attachment)
        assertFalse(consent.copy(id = "new").permits(consent))
        assertFalse(consent.copy(draft = "hello").permits(consent))
        assertFalse(consent.copy(source = attachment.copy(body = "new")).permits(consent))
        assertFalse(ChatWork("new", "", null).permits(consent))
    }
}
