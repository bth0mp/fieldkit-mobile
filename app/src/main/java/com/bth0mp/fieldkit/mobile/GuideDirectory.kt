package com.bth0mp.fieldkit.mobile

import java.net.URI

internal data class GuideSite(
    val topic: String,
    val name: String,
    val url: String,
    val description: String,
    val formats: String
) {
    val host: String = URI(url).host.removePrefix("www.")
    val searchText = "$name $host $description $formats $topic".lowercase()
    val readingHint: String = when {
        "ZIM" in formats -> "Link a folder in Library"
        "TXT" in formats -> "Import TXT up to 1 MB to search in Fieldkit"
        "ZIP" in formats -> "Extract files before choosing a reader"
        "EPUB" in formats -> "Open PDFs up to 32 MiB in Library → PDF reader. EPUB needs a separate reader"
        "PDF" in formats -> "Open PDFs up to 32 MiB in Library → PDF reader"
        else -> "Use a separate reader"
    }
}

private val separator = Regex("[^a-z0-9]+")

internal fun guideMatches(query: String, topic: String? = null): List<GuideSite> {
    val words = separator.split(query.lowercase()).filter { it.isNotEmpty() }
    if (words.isEmpty() && query.isNotBlank()) return emptyList()
    return guideSites.filter { site ->
        (topic == null || topic == site.topic) && words.all { it in site.searchText }
    }
}

internal val guideSites = listOf(
    GuideSite("Manuals", "T.REX ARMS Field Manual Vault",
        "https://www.trex-arms.com/field-manual-vault",
        "Navigation, first aid and radio manuals. Pick a title, then a format. Verification may be required.", "PDF · EPUB"),
    GuideSite("Manuals", "Survivor Library",
        "https://www.survivorlibrary.com/index.php/main-category-index/",
        "Historical books on trades, farming and engineering. Choose a subject archive and unzip it before travel.", "ZIP"),
    GuideSite("Manuals", "Maritime manuals",
        "https://legacy.maritime.org/doc/index.php",
        "Naval maintenance, electrical systems and electronics. Look for PDF links beside the titles.", "PDF"),
    GuideSite("Emergencies", "Ready.gov",
        "https://www.ready.gov/publications",
        "Family plans, emergency kits and disaster checklists in multiple languages. Choose a brochure.", "PDF"),
    GuideSite("Emergencies", "FEMA Building Science",
        "https://www.fema.gov/emergency-managers/risk-management/building-science/publications",
        "Flood, earthquake and storm protection for buildings. Filter by hazard and open a publication.", "PDF"),
    GuideSite("Emergencies", "FEMA Planning Guides",
        "https://www.fema.gov/emergency-managers/national-preparedness/plan",
        "Community preparedness and evacuation. Select a planning topic and save its guide.", "PDF"),
    GuideSite("Health & water", "MSF Medical Guidelines",
        "https://medicalguidelines.msf.org/en",
        "Clinical references for health professionals. Select a language and check the edition before saving.", "PDF"),
    GuideSite("Health & water", "WHO publications",
        "https://www.who.int/publications/i",
        "Public health and disease prevention. Search the catalogue and open a title for download options.", "PDF"),
    GuideSite("Health & water", "WHO Water & Sanitation",
        "https://www.who.int/teams/environment-climate-change-and-health/water-sanitation-and-health/publications",
        "Drinking water, hygiene and sanitation. Open a topic, then choose a publication.", "PDF"),
    GuideSite("Maps & navigation", "National Park Service maps",
        "https://www.nps.gov/subjects/gisandmapping/nps-maps.htm",
        "Find a park by state. Save a trail or visitor map and check its scale before leaving.", "PDF · JPG"),
    GuideSite("Maps & navigation", "USGS Publications Warehouse",
        "https://pubs.usgs.gov/",
        "Search by place for geology, water and maps. Choose a report or map sheet.", "PDF · Maps"),
    GuideSite("Maps & navigation", "FAA aviation handbooks",
        "https://www.faa.gov/regulations_policies/handbooks_manuals/aviation",
        "Weather, flight and navigation references. Choose a handbook or chapter.", "PDF"),
    GuideSite("Food & farming", "National Center for Home Food Preservation",
        "https://nchfp.uga.edu/resources/category/usda-guide",
        "USDA home canning references. Save the sections you need and verify the current edition.", "PDF"),
    GuideSite("Food & farming", "Sustainable Agriculture Research & Education",
        "https://www.sare.org/resources/",
        "Soil, crops and farm management. Pick a book or bulletin and look for a free digital edition.", "PDF"),
    GuideSite("Food & farming", "Oregon State Extension",
        "https://extension.oregonstate.edu/catalog",
        "Gardens, livestock and trees. Look for free downloads; some editions cost money.", "PDF · Web"),
    GuideSite("Food & farming", "Virginia Cooperative Extension",
        "https://www.pubs.ext.vt.edu/",
        "Agriculture, housing and pest management. Browse by topic and choose a printable edition.", "PDF · Web"),
    GuideSite("Food & farming", "FAO publications",
        "https://www.fao.org/publications/en",
        "Food security, forestry and fisheries. Choose a title and language to see available formats.", "PDF · Ebooks"),
    GuideSite("Repair & radio", "iFixit",
        "https://www.ifixit.com/Guide",
        "Phone, vehicle and equipment repairs. Find your exact model and use PDF or print where available.", "PDF · Web"),
    GuideSite("Repair & radio", "Solar irrigation toolbox",
        "https://energypedia.info/wiki/Toolbox_on_SPIS",
        "Solar power and water pumps. Choose a module and download its worksheets or manual.", "PDF · Worksheets"),
    GuideSite("Repair & radio", "ARRL public service resources",
        "https://www.arrl.org/public-service-resources",
        "Amateur radio and emergency communications. Open the field references or reporting forms.", "PDF · Forms"),
    GuideSite("Repair & radio", "ITU radio handbooks",
        "https://www.itu.int/pub/R-HDB",
        "Antennas, spectrum and communications. Check language and access options; some titles are restricted.", "PDF"),
    GuideSite("Books & archives", "Kiwix Hub",
        "https://hub.kiwix.org/downloads/",
        "Wikipedia and other offline collections. Save a single archive to a dedicated folder, then use Link ZIM folder.", "ZIM"),
    GuideSite("Books & archives", "Project Gutenberg",
        "https://www.gutenberg.org/ebooks/",
        "Books and historical manuals. Choose Plain Text UTF-8 for import, or EPUB for another reader.", "TXT · EPUB"),
    GuideSite("Books & archives", "Open Textbook Library",
        "https://open.umn.edu/opentextbooks/",
        "Science, math and technology. Check the formats on each book page for a downloadable copy.", "PDF · EPUB"),
    GuideSite("Books & archives", "OpenStax",
        "https://openstax.org/subjects",
        "Free course textbooks, including biology and physics. Choose a subject, then a book and its PDF.", "PDF"),
    GuideSite("Books & archives", "GovInfo",
        "https://www.govinfo.gov/browse-a-z",
        "U.S. government publications. Browse a collection by letter, select an edition and look for PDF.", "PDF")
)
