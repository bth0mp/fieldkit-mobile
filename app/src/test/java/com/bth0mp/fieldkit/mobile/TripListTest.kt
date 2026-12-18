package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class TripListTest {
    @Test fun reloadPreservesOrderDuplicatesAndPackedState() {
        val list = TripList().add(" Socks ").add("Socks").toggle(1).rename(1, "  水: 1 L  ")
        val restored = TripList.decode(list.encode())
        assertEquals(listOf(TripItem("Socks"), TripItem("水: 1 L", true)), restored.items)
        assertEquals(listOf(TripItem("水: 1 L")), restored.remove(0).toggle(0).items)
    }

    @Test fun rejectsBlankAndMultilineEntries() {
        val list = TripList().add("Map")
        for (bad in listOf("   ", "a\n1b", "x".repeat(200))) {
            assertEquals(list, list.add(bad))
            assertEquals(list, list.rename(0, bad))
        }
    }

    @Test fun onlyConfirmedClearRemovesItems() {
        val list = TripList().add("Map").toggle(0)
        assertEquals(list, list.clear(confirmed = false))
        assertEquals(TripList(), TripList.decode(list.clear(confirmed = true).encode()))
    }
}
