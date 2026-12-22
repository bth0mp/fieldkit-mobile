package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class HomeTest {
    @Test fun noteHandoffProtectsAnUnsavedEditor() {
        val home = HomeComposer().apply { mode = HomeMode.Note; input = "New note" }
        assertTrue(home.replacesNote("Unsent"))
        assertEquals("New note", home.input)
        assertFalse(home.replacesNote(null))
        assertFalse(home.replacesNote(""))
        assertFalse(home.replacesNote("New note"))
    }

    @Test fun homeLeadsTheTabBar() {
        assertEquals(listOf("Home", "Chats", "Models", "Library", "Tools"), mainTabs.map { it.title })
        mainTabs.forEach { assertNotNull(Mark.valueOf(it.name)) }
    }
    @Test fun homeShortcutsReturnToHome() {
        for (page in listOf(Page.Images, Page.Notes, Page.Library, Page.Models, Page.Chats, Page.Tools)) {
            assertEquals(Page.Home, page.backTo(Page.Home))
        }
        assertEquals(Page.Library, Page.Notes.backTo(Page.Library))
        assertEquals(Page.Chats, Page.Images.backTo(Page.Chats))
        assertEquals(Page.Tools, Page.Distance.backTo(Page.Home))
    }

    @Test fun homeModesKeepIndependentDraftsAndSources() {
        val home = HomeComposer()
        assertEquals(HomeMode.Chat, home.mode)
        home.input = "Question"
        val ref = Passage("Guide", "Excerpt")
        home.attach(ref)
        home.mode = HomeMode.Note
        assertEquals("", home.input)
        assertNull(home.attachment)
        home.input = "Note body"
        home.mode = HomeMode.Library
        home.input = "Title"
        home.mode = HomeMode.Chat
        assertEquals("Question", home.input)
        assertEquals(ref, home.attachment)
        home.consume()
        assertNull(home.attachment)
        assertEquals("", home.input)
        home.mode = HomeMode.Note
        assertEquals("Note body", home.input)
        home.mode = HomeMode.Library
        assertEquals("Title", home.input)
    }

    @Test fun homeRejectsBlankQuestionsAndOversizePrompts() {
        val home = HomeComposer()
        home.input = "  "
        assertFalse(home.ready)
        home.input = "x".repeat(1500)
        assertTrue(home.ready)
        home.input += "!"
        assertFalse(home.ready)
        home.mode = HomeMode.Image
        home.input = "x".repeat(361)
        assertFalse(home.ready)
        home.mode = HomeMode.Library
        assertTrue(home.ready)
        home.mode = HomeMode.Note
        assertFalse(home.ready)
        home.input = "Offline"
        assertTrue(home.ready)
    }
}
