# Find the right passage

Library and combined archive search use ordered FTS4 phrases, then check literal whole words against the original. Next results advances by article ID and file, not hit count. Up to four postings per archive per page, 32 files, 60 hits, 12 titles per archive; use Titles only for more titles. Gaps identify unchecked text, including missing indexes and queries outside 1–32 words of at most 128 characters each. Cancel stops the page; Retry rechecks it. The session retains the last 16 navigation steps, not a result database.

Find in text searches the entire open text before slicing, with up to 1,000 non-overlapping highlights. Pages prefer whitespace within 950 UTF-16 units; long tokens can wrap. Saved citations still use absolute offsets and verified original text.

Ask library ranks contiguous term coverage, order, proximity and titles with light English ending normalization. Up to 16 indexed candidates plus four title candidates per archive, three displayed results and, when it would otherwise be missing, the article the question names. Words about the asking (make, build, best and similar) count toward ranking but are not required. Title words are kept in memory per edition after the first question, up to two million words in total. No automatic selection. Negated queries, incomplete coverage and reference-only matches can produce read-only suggestions. Project choices remain version-pinned. A topic match is not proof of an answer.

## WikiCiv JVM comparison

PassageSearchTest uses the pinned real ZIM and in-memory token postings, not Android SQLite. Same 16 phrases and 13 questions before and after. Single host runs including phrase truth checks, not device latency: baseline 1,708 ms phrases / 385 ms questions; green intermediate run 930 / 268 ms. Timings varied (another run 2,816 / 677 ms); no speed claim.

- Resolved phrase destinations: 53/205 before, 205/205 after, no extra destinations or duplicates. The baseline raw label comparison counted an Iron Ore redirect as a miss and extra; totals above resolve it. Heat source 0 → 6: Food preservation, Iron, Lye, Seawater, Still, Tea. Materials used 0 → 16; used for 4 → 90; start fire remained 0/0.
- Air: suitable split at the old cut and missed; found after. Tests include an emoji, long token and reopening an old 950-unit span.
- Steam engine ranked third for the short query and absent for the full question before, first for both after. That article points to Engine rather than explaining the mechanism. Bloomery furnace replaced Heat at #1; smelting returned Iron and safe drinking water returned Water. Fire without matches and soap at home still had no selectable match. Suggestions can be noisy (Wound Disinfection for soap). Clay was a newly wrong passing mention for the furnace question; a follow-up rule demotes unrelated archive titles for mechanism questions. Device UI and Android FTS execution are separate integration checks.
