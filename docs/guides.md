# Get guides

In **Library** (clear the search box), choose **Get guides**. Search by title, publisher or subject, or pick a category, then tap **Download** on a guide. Each row shows the publisher, year, pages, size and the site the file comes from. Nothing is contacted until you tap Download. After that only the site named on the row is contacted, and it sees your phone's internet address. Some files are copies kept by the Internet Archive (web.archive.org).

- **Download all** fetches every guide in the list you see: all of them, one category or a search. It shows the total size and the sites first. A guide that fails is named at the end; three failures in a row end the batch.
- One guide downloads at a time, and only while Fieldkit is on screen. **Pause**, leaving the app or locking the phone keeps the part already saved: tap **Resume**, or **Discard** it. A metered connection asks first.
- The file's size and SHA-256 checksum are checked before it is added. A file that does not match is not kept.
- **Open** shows the guide in the PDF reader. It is stored with your private PDF copies, so you can remove it there and download it again later.
- Guides marked **Scanned pages, text can't be searched** are pictures of pages. They have no text for the PDF reader to show. To get text from one, go to **Library → Scan or import**, enter the page number, tap **Use this page number in a Library PDF** and pick the guide, then tap **Recognize English offline** and check the text against the page. The first time, tap **Download English** there to get the 4 MB language file.
- On Android 15 or newer a downloaded guide is made searchable right away, so Library search and Ask library can find its pages. On older versions, and for scans, a PDF can be read but not searched.
- Old editions may be out of date. Medical guides do not replace professional care.

The list is part of the app and changes only with an app update. It holds PDFs of at most 32 MiB that are public domain, mostly as works of the US government. [guide-sources.json](guide-sources.json) records, guide by guide, the address, the checksum and the reason it is treated as public domain. Some of those reasons rest on who wrote the document, not on a statement printed in it.

# Guide resources

Clear the Library search box and choose **Guide resources**. Filter by topic or type a few words like `radio PDF` or `water hygiene`. This searches the directory on your phone, not the contents of websites. Open a site to choose your files. The site sees your visit, not your Fieldkit search, notes or chats. Some sites require verification, charge for certain formats or change their links.

## Before going offline

1. On Wi-Fi, check the publisher, edition and available storage. Save files locally, not just to a cloud account. Older manuals may be outdated. Clinical references are written for trained professionals.
2. For **UTF-8 TXT and Markdown**, use **Library → Import guide pack**. Preview up to 20 files, 1 MB each and 5 MB total. Accepted files become private copies; existing files are not overwritten. Text guides saved by previous versions remain searchable.
3. For **ZIM**, save complete archives in a dedicated folder and use **Library → Link ZIM folder**. Refresh after changes and build an index to search article bodies. For local **PDFs** up to 32 MiB, use **Library → PDF reader**. For larger documents, EPUB and map files, use a compatible reader. Unpack ZIP files first. Files from websites are not imported automatically.
4. Open the files and try a search in airplane mode before relying on them. The directory itself stays available without a connection; visiting a site requires internet.

## Manuals

- [T.REX ARMS Field Manual Vault](https://www.trex-arms.com/field-manual-vault) (PDF · EPUB) — Navigation, first aid and radio manuals. Pick a title, then a format. Verification may be required.
- [Survivor Library](https://www.survivorlibrary.com/index.php/main-category-index/) (ZIP) — Historical books on trades, farming and engineering. Choose a subject archive and unzip it before travel.
- [Maritime manuals](https://legacy.maritime.org/doc/index.php) (PDF) — Naval maintenance, electrical systems and electronics. Look for PDF links beside the titles.

## Emergencies

- [Ready.gov](https://www.ready.gov/publications) (PDF) — Family plans, emergency kits and disaster checklists in multiple languages. Choose a brochure.
- [FEMA Building Science](https://www.fema.gov/emergency-managers/risk-management/building-science/publications) (PDF) — Flood, earthquake and storm protection for buildings. Filter by hazard and open a publication.
- [FEMA Planning Guides](https://www.fema.gov/emergency-managers/national-preparedness/plan) (PDF) — Community preparedness and evacuation. Select a planning topic and save its guide.

## Health & water

- [MSF Medical Guidelines](https://medicalguidelines.msf.org/en) (PDF) — Clinical references for health professionals. Select a language and check the edition before saving.
- [WHO publications](https://www.who.int/publications/i) (PDF) — Public health and disease prevention. Search the catalogue and open a title for download options.
- [WHO Water & Sanitation](https://www.who.int/teams/environment-climate-change-and-health/water-sanitation-and-health/publications) (PDF) — Drinking water, hygiene and sanitation. Open a topic, then choose a publication.

## Maps & navigation

- [National Park Service maps](https://www.nps.gov/subjects/gisandmapping/nps-maps.htm) (PDF · JPG) — Find a park by state. Save a trail or visitor map and check its scale before leaving.
- [USGS Publications Warehouse](https://pubs.usgs.gov/) (PDF · Maps) — Search by place for geology, water and maps. Choose a report or map sheet.
- [FAA aviation handbooks](https://www.faa.gov/regulations_policies/handbooks_manuals/aviation) (PDF) — Weather, flight and navigation references. Choose a handbook or chapter.

## Food & farming

- [National Center for Home Food Preservation](https://nchfp.uga.edu/resources/category/usda-guide) (PDF) — USDA home canning references. Save the sections you need and verify the current edition.
- [Sustainable Agriculture Research & Education](https://www.sare.org/resources/) (PDF) — Soil, crops and farm management. Pick a book or bulletin and look for a free digital edition.
- [Oregon State Extension](https://extension.oregonstate.edu/catalog) (PDF · Web) — Gardens, livestock and trees. Look for free downloads; some editions cost money.
- [Virginia Cooperative Extension](https://www.pubs.ext.vt.edu/) (PDF · Web) — Agriculture, housing and pest management. Browse by topic and choose a printable edition.
- [FAO publications](https://www.fao.org/publications/en) (PDF · Ebooks) — Food security, forestry and fisheries. Choose a title and language to see available formats.

## Repair & radio

- [iFixit](https://www.ifixit.com/Guide) (PDF · Web) — Phone, vehicle and equipment repairs. Find your exact model and use PDF or print where available.
- [Solar irrigation toolbox](https://energypedia.info/wiki/Toolbox_on_SPIS) (PDF · Worksheets) — Solar power and water pumps. Choose a module and download its worksheets or manual.
- [ARRL public service resources](https://www.arrl.org/public-service-resources) (PDF · Forms) — Amateur radio and emergency communications. Open the field references or reporting forms.
- [ITU radio handbooks](https://www.itu.int/pub/R-HDB) (PDF) — Antennas, spectrum and communications. Check language and access options; some titles are restricted.

## Books & archives

- [Kiwix Hub](https://hub.kiwix.org/downloads/) (ZIM) — Wikipedia and other offline collections. Save a single archive to a dedicated folder, then use Link ZIM folder.
- [Project Gutenberg](https://www.gutenberg.org/ebooks/) (TXT · EPUB) — Books and historical manuals. Choose Plain Text UTF-8 for import, or EPUB for another reader.
- [Open Textbook Library](https://open.umn.edu/opentextbooks/) (PDF · EPUB) — Science, math and technology. Check the formats on each book page for a downloadable copy.
- [OpenStax](https://openstax.org/subjects) (PDF) — Free course textbooks, including biology and physics. Choose a subject, then a book and its PDF.
- [GovInfo](https://www.govinfo.gov/browse-a-z) (PDF) — U.S. government publications. Browse a collection by letter, select an edition and look for PDF.
