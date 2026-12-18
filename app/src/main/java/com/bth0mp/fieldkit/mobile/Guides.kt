package com.bth0mp.fieldkit.mobile

// Each guide fits in one reader passage. Sources and editorial scope: docs/guides.md.
internal val guides = listOf(
    Passage("Day hiking", """
        Before leaving, give someone your trailhead, route, vehicle details and expected return time. Agree on when they should call for help if you miss check-in. Tell them when you’re back.

        Pick a turnaround time that leaves daylight for the return, even at the slowest person’s pace. Check closures, weather and water sources. Choose a shorter route if conditions change.

        Pack a paper map and compass you know how to use, water, extra food, sun protection, layers, rain shell, first aid supplies, emergency shelter, a headlamp and spare power. Open your offline map at the trailhead and check that it also covers the route back.

        Reference: National Park Service · Ten Essentials
    """.trimIndent()),
    Passage("Camping", """
        Before you go, save your reservation, directions and campground rules. Check drinking water, fire restrictions and food storage requirements. Bring a meal you can eat without cooking and a backup plan if the site is closed.

        Walk the site in daylight. Pitch your tent on a permitted, level spot away from dead branches, low spots and flood channels. Keep cooking separate from the sleeping area. Never use a fuel stove or charcoal grill inside a tent.

        Before dark, put a light where you can reach it. Store food and rubbish as the site requires, using a wildlife locker where provided. Check the ground for scraps before leaving.

        Reference: National Park Service · Finding and Setting Up a Campsite
    """.trimIndent()),
    Passage("Power outage", """
        Before an outage, write down your utility number, a household contact and a place to go if the temperature becomes unsafe. If someone relies on powered medical equipment, arrange backup power and a relocation plan with their care team in advance.

        When the lights go out, use a flashlight instead of candles. Note the time, keep fridge and freezer doors closed and check local alerts on a battery radio. Save phone power for calls and updates.

        Carbon monoxide can kill. Never run a generator in a house or garage, even with the door open. Keep it outdoors, at least 20 feet from the house, away from doors, windows and vents. Point the exhaust away from buildings. Never use a gas oven to heat a room.

        References: American Red Cross · Power Outage Safety; U.S. CPSC · Generator Safety
    """.trimIndent()),
    Passage("Check this phone offline", """
        On Wi-Fi, download a small chat model and run it once. Save a guide on the phone or link a local Kiwix file. A cloud placeholder is not an offline copy. Keep the memory card inserted if it holds a linked file.

        When it’s safe to miss calls, turn on airplane mode and make sure Wi-Fi is off. Reopen the app. Search for a known title, open it and ask about a passage. Tap the source in the reply and compare it with the original. Try a second question and reopen the chat from history.

        Restore your connections after the test. If a file failed, save a local copy and repeat the check. Keep essential contacts and directions on paper too.
    """.trimIndent()),
    Passage("Save a guide for offline use", "Open Library and tap the plus sign. Select a plain text file, Markdown guide or Kiwix archive stored on your phone. Fieldkit saves a private copy.\n\nOpen the copy once before leaving coverage. Search for a familiar term and read a passage to check that the file works. A Kiwix search matches article titles, not every word in the archive."),
    Passage("Check an answer against a source", "Open a guide or article. Tap the question button below a passage, then ask a specific question about that text.\n\nCompare names, dates and units in the reply with the original passage. A language model can invent details even when given a source.")
)

// Deliberately narrow: suggest a reader page, never silently attach or send one.
private val topics = mapOf(
    "Day hiking" to setOf("hike", "hiking", "trailhead", "turnaround", "daypack"),
    "Camping" to setOf("camping", "campsite", "tent", "campground"),
    "Power outage" to setOf("blackout", "outage", "outages", "generator"),
    "Check this phone offline" to setOf("offline", "airplane")
)

internal fun suggestedGuide(question: String): Passage? {
    val words = question.lowercase().split(Regex("[^a-z]+")).toSet()
    val match = topics.entries.singleOrNull { (_, tags) -> tags.any { it in words } } ?: return null
    return guides.firstOrNull { it.title == match.key }
}