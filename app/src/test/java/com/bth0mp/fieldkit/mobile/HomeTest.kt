package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class HomeTest {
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
        assertEquals(Page.Tools, Page.Signal.backTo(Page.Home))
    }
}
