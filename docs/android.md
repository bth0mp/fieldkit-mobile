# Fieldkit AI · Android handbook

[Back to Fieldkit AI](../README.md)

> I want someone to be able to take a five-year-old phone, prepare it once over Wi-Fi, put it in airplane mode, and have a genuinely useful AI assistant and an entire searchable reference library available wherever they go.

That is our acceptance test, not a claim that all phones or archives work today. See [what works and what is left](coverage.md).

Chat with a model on your phone. Search a Kiwix archive, read a guide or bring a passage into a conversation. No subscription or paid feature switches.

## Prepare once over Wi-Fi

1. In **Models → Offline setup**, start with one chat model that fits. Keep the app open. You can add more later.
2. Open **Library → Guide resources** to find sites and save files over Wi-Fi. Use **Import guide pack** for UTF-8 `.txt` or `.md` files (up to 20 files, 1 MB each, 5 MB total). Existing files are not replaced. For Kiwix, use **Link ZIM folder** and build the article index while you have power.
3. Scroll down on **Home → Offline readiness**. **Run file checks** verifies the active model’s size and SHA-256, samples one article per ZIM and checks storage. It doesn't run inference. Linked storage providers may need a network even to read a file.
   - **Test local reply** runs the same fixed 48-token maximum test as Models → Test speed on the active pinned GGUF. Review the output yourself. This updates the speed result and records a successful run, not a chat. Other engines need a manual test in Chats.
   - Enter a known phrase (up to 64 characters) → **Search and reopen**. This searches the first five imported TXT/MD bodies, then titles in the first 30,000 directory entries of the first copied ZIM. It reopens the first match through the citation reader and compares the content before showing an excerpt. It skips linked providers, notes, PDFs and article indexes. The phrase and excerpt stay in this sheet, never in the model prompt. Cancel or leave the foreground to stop a running test; native work may take time to return.
4. Before relying on the phone, switch it to airplane mode yourself, make sure Wi-Fi is off, reopen the app, search for a known passage, and ask a question. Compare the answer to the saved excerpt. Check that any linked storage will travel with you.

## Follow the build

- [Open work](https://github.com/bth0mp/fieldkit-mobile/issues) defines what each feature must do.
- [Pull requests](https://github.com/bth0mp/fieldkit-mobile/pulls) show the changes and verification evidence.
- [Merged work](https://github.com/bth0mp/fieldkit-mobile/pulls?q=is%3Apr+is%3Amerged) records what reached `main`.

## Android review build

**Chats → Reply settings → Battery mode** is off by default. Choose Auto to follow Android Battery Saver, or On to try it manually. Save settings to apply. The fire stops animating on Home and in empty chats. New replies request up to 128 tokens and use at most two earlier exchanges (zero if memory is disabled). This does not switch models, change phone settings or interrupt a running response. Turn it off to resume your normal limits. Battery savings have not been measured.

Use JDK 17, Android SDK 36, NDK 27.1.12297006, CMake 3.22.1 and `ANDROID_HOME`. From the repository root:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :engines:lintDebug :app:assembleDebug
```

On Windows use `gradlew.bat`. The output is `app/build/outputs/apk/debug/app-debug.apk`. The only configured app ID is `com.bth0mp.fieldkit.mobile.review`. The first native build fetches four checksum-pinned source archives. This is an ARM64 debug build, not a release.

**Home → Chat → type a question → up arrow** with no active model opens a local list. Choose a file, review its publisher, size and phone estimate, then tap **Download and wait** to contact Hugging Face. During an existing catalog chat transfer, use **Wait for this file** instead. Keep the app open. Pause stops the whole queue; **Retry download** confirms just the chosen file. **Cancel wait** keeps the text, guide and transfer. Nothing sends automatically. You can edit the question while waiting. After installation, select that same model again if necessary and tap **Send to** with its name. Finish any other draft in Chats first. The model choice and attachment are memory-only; optional draft recovery saves text only.

**Home** opens first. The fire-pit banner shows the phone’s date. Tap its search button to search the library. Use **Chat** to ask a new question directly or **Attach a guide** to pick a passage first. **Library** searches saved material. **Image** and **Note** open the prompt or editor for review before generating or saving. Switching modes keeps each draft separate in memory. Tap a model tile to manage chat models or open the image workspace. Counts reflect what is stored on this phone.

**Home → Chat → Ask library** finds up to three candidate passages for your question. It looks for the main English keywords together in previously saved guides and imported text/Markdown files. It checks up to twelve article candidates per indexed archive. With an incomplete or missing index it also checks up to four candidates by title. It reopens the archive to check the actual passage. Large collections can take time; cancel to keep your draft. Notes are excluded unless you opt in for that search. Select one to three matches. With several checked, the app shortens the passages around the keywords to share one 950-character budget. If the keywords cannot fit, select fewer sources. Review the numbered passages before sending. Tap the source count above the answer to inspect the exact text saved with the chat, even if you later remove the originals. The model is asked to cite numbers, but may omit or misuse them. Tap the reminder under an answer to compare the saved text. It checks standalone `[n]` markers for missing or out-of-range numbers, not factual accuracy. If no passage matches, edit your question; no model or network fallback runs. Keyword matches are not proof that a source supports the answer.

**Chats → source name or count → Open original [n]** checks the selected passage on demand. Read the highlighted match and scroll in either direction for context. Back returns to the text saved with the answer. If the note, imported copy, archive edition or article text differs, you’ll see a change warning instead of a guessed match. If unavailable, check storage and refresh linked folders in Library. Older chats and attachments from **Saved passages** keep just the saved text.

If a ZIM moved, link its new folder or import a private copy in Library. Return to **Open original [n]** and scroll past the saved excerpt to **Check a Library archive**. Tap one listed archive to check its edition stamp, recorded article location, full extracted text fingerprint and exact excerpt. A match opens highlighted for this view only. Back cancels delivery and returns to saved evidence. No automatic search or permanent link change. Linked storage may depend on a provider; use a private copy for offline access.

**Chats → reminder under a sourced answer → Compare answer** shows one answer part at a time above the exact saved passages. Use Previous and Next to compare. The summary counts parts without valid citations, with unclear brackets, with numbers missing from all cited passages or with numbers found in only some. Counts can overlap. **Previous number** and **Next number** step through distinct matches in this part, partial matches first. Read the listed source numbers and highlighted occurrences in the full saved text. A passage not cited in this part never counts as a match. Look for up to five missing question words in Saved evidence (simple English keyword matching, not synonyms). Back returns to the saved evidence and original links. This runs locally without another model call or changing the chat.

Parts split at line breaks and after `. ! ? ;` followed by whitespace. A marker after a sentence break can land in another part. Only `[1]` through the attached count are recognized. Literal numbers use ASCII digits, optional signs, decimal or comma groups and optional `%`; bracketed source numbers are excluded. Formatting, lists, ranges and rounding can mislead. Matches do not verify units, meaning, agreement or safety. Check manually for answers over 8,000 UTF-16 units or 64 parts, excerpts over 950 units, or older bundles without recorded boundaries. The prompt asks the model to acknowledge insufficient evidence or disagreement; it may not comply.

New chat attachments store local fingerprints and offsets alongside the existing excerpt, plus edition and article coordinates for ZIMs. They refer to the private copy for imported guides, not the file outside the app. The link metadata isn’t included in model prompts or text exports. A match verifies the displayed text, not the answer or the authenticity of the file.

**Chats** stays one tap away. Choose a downloaded model or open **Models**. The composer sends to the local CPU only. Chat history retains completed turns in private app storage; the model receives a bounded recent context, not a complete replay. Stop cancels an in-progress turn. Local models can be wrong.

**Chats → Reply settings** controls how many recent exchanges the AI sees: Off, Brief (up to 2), Standard (8) or Longer (16). A second input budget counts UTF-8 bytes and includes the new question, instructions and any new excerpt. An exchange that does not fit and everything before it stay in history but are not sent. Only prior question and answer text is replayed, not earlier attachments. This is not a token count or long-term memory. New replies show elapsed time including load, requested style and reply limit, and how much prior conversation was supplied. Some models may not support all controls.

With a chat model selected, type a draft and open **Chats → Reply settings → Customize this model**. Pick memory, style and reply limit or tap **Quick** for Brief memory, Default sampling and a 128-token cap. The preview counts bytes against the recall allowance, not actual tokens: if new input alone exceeds it, no history is included. GGUF checks a 4,096-token total at send time and reserves 384 tokens for a Default reply. LiteRT-LM uses its own default. Focused and Creative request temperatures of 0.2 and 0.85. **Save settings** stores the preset locally by file digest, including across removal and reinstallation of that file. **Reset preset** then save returns that file to phone defaults. **Reset defaults** leaves presets and separately saved project instructions alone. Dismissing without saving cancels preset and default edits. Phone memory Off always blocks history; battery mode can further reduce memory and reply length. Quick limits work, not CPU threads or guaranteed latency.

Use the edit or retry icons below an answer to start a separate conversation from that point with the same saved passage. Editing lets you review first; retry uses the current model. The copy button places the answer on the system clipboard. Only copy text you are comfortable sharing outside the app.

**Chats → Share answer** (connected dots below a reply), **Notes → open a note → Share saved note**, or **New note or Edit → select text → Share selection** opens a plain-text preview. Use Select all for a whole draft. A collapsed selection never shares the draft. **Cancel** keeps the text here; **Choose app** hands the displayed text to the Android chooser. The receiving app may store or upload it. Nothing else is appended: no question, source record, revision or file. Answers may themselves quote private material. This is not encrypted note export. Blank, malformed or over-limit text (8,000 UTF-16 units), unsupported control characters and directional overrides are refused rather than trimmed. A changed selection requires fresh review. No delivery confirmation; save important drafts before switching apps because unsaved edits live in memory.

**Chat history** → pencil lets you rename a conversation, pin it or group it under a project. Leave the name blank to use the first question. Pick a project to filter the list and search within it. Names are local labels; chats do not share conversation memory.

**Chats → open a grouped chat → type your question → book icon (Project files)**. Pick up to 12 imported TXT/MD or copied or linked ZIM files. **Save versions** pins the current versions of all checked files for that exact, case-sensitive project name, even if you later move every chat out. **Search → Attach to draft → Send** uses only the selected files for retrieval, not notes. Close without saving to discard selection edits. Clear all and save to turn off project search. The short code distinguishes shelf identities, not versions. If access fails or a file changes, check Library before saving new versions. Text uses a full body digest; archives use header, size and available checksum metadata, not a full integrity scan.

**Chats → Chat history → select a project → clear search → Export project**. Check the project, chat and turn counts and UTF-8 byte size. The plain text snapshot includes all loaded chats in that exact group, including chats moved there. References are off by default. Opt in for pinned versions, current file labels where known, saved source titles and available text fingerprints and offsets. Saved passages and the project instruction have separate switches. File contents aren’t fetched or revalidated; messages can still reveal private material. This is a readable record, not a restore package. Limit: 1,000,000 bytes; try individual chat exports for larger projects.

**Choose destination** opens Android’s save picker. Choose local storage to avoid cloud sync. Cancel to leave the project untouched. If interrupted, check for an empty or partial file and review again. Fieldkit does not save export approval across screen recreation.

Project search is a filter, not access control. Library browsing and Home searches remain global. Start an ungrouped chat for direct reader attachments. A reviewed attachment is a snapshot; detach or send before switching project or changing files. Moving chats retains their history, including existing answers and saved excerpts. Edit and retry start separate ungrouped chats with the saved text. Ordinary Send does not run a search.

In the pencil dialog, **Export saved chat** creates a plain UTF-8 text file up to 1 MB. Source names and excerpts are off by default, but answers themselves may contain private text. Choose a local destination. Open it with the [desktop reader](../companions/README.md) after transferring it manually. The optional Chrome extension can save selected page text as a guide; it does not sync.

**Read aloud** asks before sending an answer to the installed Android speech engine. Use an engine you trust. Only voices marked installed and offline are eligible. Stop playback or leave the chat to end it. No microphone is required.

**Chat history** searches custom names, saved questions, answers, source titles and attached excerpts on the phone. Use a word or exact phrase, then tap a result to jump to that exchange. Each matching turn appears once. Clear the search to see conversations or delete a thread. This does not search the rest of an archive, contact a server or require a loaded model.

## Offline voice and GGUF chat

**Models → Text → Filter → GGUF** shows these CPU chat options. Start small if memory is tight.

| Q4 model | Download | Try it for |
| --- | ---: | --- |
| [SmolLM2 135M](https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF) | 106 MB | Simple prompts on limited storage |
| [SmolLM2 360M](https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF) | 271 MB | Short answers on older phones |
| [Qwen 2.5 0.5B](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF) | 492 MB | Multilingual chat |
| [Qwen 2.5 Coder 0.5B](https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF) | 492 MB | Explaining short code snippets |
| [Qwen 2.5 1.5B](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF) | 1,118 MB | Guide summaries and writing on phones with more RAM |

**Test speed** appears under each installed GGUF chat model. Tap **Run test** to ask “What is the capital of France?” without starting a chat or changing models. Compare the time to first visible text and total time, including file verification and loading. The reply is capped at 48 tokens. Cached files and other apps can change the result. Timings are for this prompt, not a quality score. The last completed result stays in memory for the session. **Stop** or leaving the foreground cancels the test.

The table lists download sizes, not RAM requirements. Fieldkit checks the file before loading, then runs on the CPU. The 4,096-token window includes instructions, prior turns, sources and the reply. If a prompt is too long, reduce chat memory or shorten the question. Other GGUF files and templates are not supported.

**To dictate**, download [Whisper Tiny Q5](https://huggingface.co/ggerganov/whisper.cpp) (33 MB) from **Models → Voice**. It does not replace your chat model. In **Chats**, tap the microphone, then **Start**. If Android asks for access, grant it only if you want to record and tap **Start** again. Tap **Finish** or wait up to 30 seconds. Speech recognition runs locally with automatic language detection. Check the draft, particularly names and numbers. It is not sent automatically.

Audio is processed in memory, not saved to a file or uploaded. Cancel or leave the foreground to discard the clip; a transcription already running may finish computing, but its result is ignored. You can type normally without microphone access. Read aloud is a separate Android feature.

## Ask about a photo

1. Over Wi-Fi, open **Models → Image → Photo questions** and download [SmolVLM 256M Q8](https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF). One choice includes both files (279 MB total). It’s optional in **Offline setup**. Resume or remove the pair on the Image tab.
2. Tap **Ask** there, or open **Chats → picture icon → Ask about a photo**. This works without a chat model. **Create image** is a separate tool.
3. Choose a local JPEG, PNG or WebP up to 12 MB, check the preview and ask a short question in English. For example, “What color is the backpack?” Try a closer crop if an object is hard to see.

Fieldkit requests a local file from Android’s picker. It doesn’t use the camera, retain access, upload the photo or add this exchange to your history. Each question is independent. Close the dialog to clear the preview and answer. Cancel stops at an inference checkpoint, not necessarily immediately.

Images are sampled to at most 512 pixels per side. Dimensions over 8192 pixels or aspect ratios over 6:1 are rejected. Replies stop at 96 tokens. This small model can misread text or invent details. Don’t rely on it for identification or safety decisions. Try it offline with a familiar photo before leaving Wi-Fi. The Home readiness check tests your active chat file, not vision.

## Choosing a model

Already have a chat model? In **Models → Text → Import GGUF**, tap the matching catalog filename, then pick the file in Android to start a private copy. Use Downloads, SD or USB storage shown by the picker. Fieldkit requests local files only; a provider may still use its own network. No folder permission or retained link is needed. Only the five listed GGUF chat variants are supported, not arbitrary files with the same extension. Use files you trust and are licensed to use.

Keep Fieldkit open. The copy needs its full size plus 150 MB free. The app checks the GGUF header, exact length and pinned SHA-256 before installation. It won’t replace installed models or resume over a paused download. **Cancel** stops at a copy checkpoint (a blocked provider may take time); retry from the beginning. Interrupted staging is cleaned up on startup. After import the original is independent. Your current model stays selected, or the first import becomes active. Find it under **On this phone** and try **Test speed** before going offline.

In **Models → Text**, tap **Which model?** to see available RAM, the suggested chat model and a smaller alternative. **Smart** puts the recommendation and likely fits first in the local catalog. Try **Fits now**, **Low RAM**, **On this phone** or **Multilingual** to narrow your options. RAM estimates include working space. A small download can still need a lot of memory. **Ran here** means the file produced output on this phone before, not that it will always fit.

**Trending**, **Most downloaded**, **Most liked** and **Newest** sort by Hugging Face repository within each section. Downloads cover the last 30 days across all files in a repository, not installs of a particular variant. Trending uses the Hub score, breaking ties by downloads. Offline figures are a dated snapshot from the [Hugging Face Hub API](https://huggingface.co/docs/hub/api), not a live feed.

Pick a sort, then use **Browse online** for current listings or **Search online** for a specific term. **Check files** shows the available text files and their individual estimates. Switching sort returns to the offline catalog. Language and capability tags help with discovery; check the publisher’s model card for supported languages and limitations.

**Models → Offline setup** offers 19 chat files from SmolLM2 135M through Phi-4 Mini, plus optional dictation, photo questions and image generation. It recommends a general-purpose model using current free memory and disk. **Select all that fit** selects missing chat files from smallest to largest, skipping memory warnings and reserving 150 MB. Review the total before starting. Use Wi-Fi and keep Fieldkit open: the queue runs in the app, not a background service. Stop or retry without losing completed files. Use **Pause** to stop the queue. In **Models → Paused downloads**, resume an individual file or discard it to reclaim space. Setup counts only missing bytes. If the host ignores range requests, the file restarts from zero. The complete file must pass verification before use. This build requires 64-bit ARM Android 8 or later, including on older phones.

**Models → Text / Voice / Image** keeps search above the list. Typing filters locally. Tap the search icon or submit to search Hugging Face. Tap a name marked ↗ to open its publisher page. Use the separate button to download or select a model. **Text** supports the five listed GGUF chat files, public LiteRT-LM files and `owner/repository` lookup. **Voice** offers Whisper Tiny for dictation and links to Android’s voice installer for offline read-aloud. Other speech, transcription, vision and image search results are for browsing only. **Image** supports SmolVLM photo questions and Stable Diffusion generation, not camera capture. Low, Medium and High describe estimated memory demand (under 1.6 GB, under 3 GB, or at least 3 GB), not intelligence. Online browsing, model searches, repository lookups and downloads use the Internet. The server sees those requests. Downloads require confirmation and are checked against the listed size and SHA-256. Trust the publisher separately. Gated models, general GGUF chat files and automatic cloud fallback are not supported. Not every file works on every phone.

The [Qwen3 0.6B builds](https://huggingface.co/litert-community/Qwen3-0.6B) use float KV caches and need more working memory than their downloads suggest. Budget at least 2.5 GB of available memory for them.

The displayed fit is a memory and disk estimate per file, not a benchmark. Capacity is refreshed before downloading or generating. “Ran here” is recorded by file digest only after a nonempty answer or nonuniform image, never on download. Current resource warnings override it. A model may still have unsupported operations or need more memory than predicted.

**Images** opens from the picture icon in Chats or the installed image model in Models. Download the optional [SD 1.5 LCM Q8 model](https://huggingface.co/mpastusiak/sd-1.5-lcm-merged-gguf) first. Both CreativeML Open RAIL-M and RAIL++-M use restrictions apply; see the download dialog. One 384 × 384 image is generated locally at a time, with four CPU sampling steps. Tap **Keep in gallery** before generating again to preserve up to 24 images in the app. Tap a thumbnail to view, save a copy or remove that gallery item. No remote prompt submission or image-editing service.

In **Images → Gallery**, tap a kept image → **Edit a copy**. Compare Silver, Amber print, Violet ink or Block color against the original. Each effect runs directly on the original 384 × 384 pixels without a model or network. Cancel or go back to abandon the preview. **Keep edited copy** adds one private PNG (up to 1 MiB); it never replaces the original or latest generation. A full gallery or changed or missing source blocks saving.

For a photo outside the app, use **Chats → Images → Gallery → Edit a local photo**, even with an empty gallery and no model. The picker requests local files only; choose a local JPEG, PNG or WebP (≤12 MB, up to 8192 pixels per side and 6:1 aspect ratio). Compare the oriented preview with a square crop; choose left/center/right or top/center/bottom and optionally a color effect. The preview uses at most 512 pixels per side, flattens transparency onto white and may enlarge small crops. Only **Keep edited copy** writes the 384 × 384 PNG from pixels, not the source file or its EXIF metadata. Cancel, leave or recreate the screen to discard an unsaved preview. No clips or full-resolution edits.

In **Images → Style**, choose Trail ink, Rain wash, Paper layers or Ember light. These add words to the local prompt, not filters on existing pictures. **No style** removes the added words. The description stays editable and separate; the style is remembered only for this session. Check the full prompt (360 UTF-16 units including style), phone fit and replacement warning before tapping **Generate image**. If the combination is too long, shorten it or remove the style. Results vary and the model may ignore details.

**Discard this result** during drawing keeps the previous image. It does not interrupt native CPU work; wait for it to finish. Once saving begins you can no longer discard. Leaving the screen is not cancellation.

## Using your library

**Compare passages**: open Library directly, read a TXT/MD guide or ZIM article and tap **Add to comparison** under a passage. For PDF text on Android 15+, open **Review page passages** or **Review first match** first. Go back and add a second or third passage, even from another file. Open **Review comparison** at the top. Longer excerpts start centered; move each slider to check earlier or later text. The numbered excerpts share 950 UTF-16 units and may start or end mid-word. Removing a passage redistributes the space, so check the preview again.

**Back** keeps the selection in memory; **Clear comparison** drops it. These snapshots can outlast removal of their originals, but not process death. **Attach to chat** moves the shown excerpts to the current non-project chat without sending, changing your question or replacing an attachment. Ask your question, then check the answer against **Open original [1]**, **[2]** and so on. No automatic source refresh. Saved text-only copies without source links and the Home attachment picker are not comparison inputs.

**Library → Guide resources** searches a [directory of collections](guides.md) by site, subject or format. Filtering is local. Tapping a site opens it outside Fieldkit; the publisher sees the visit. Downloads are not automatically imported. Use a separate reader for large PDFs, EPUB and maps. Previously saved text guides stay in Library.

**Library → PDF reader** (clear the Library query first) → Choose local PDF → name it → Save copy. Up to 16 private copies, 32 MiB each; have 64 MiB free before starting. The picker requests local files only. Copy checks a PDF header, not readability. Open a title to render its original layout in an isolated process. Use Previous, Next, a page number and Go, or Zoom and scroll. Page numbers count from the first PDF page, not printed labels. Remove a copy with its × and confirm; originals stay untouched. Leaving or rotating can interrupt work; a blocked provider may delay cancellation. Check the list before retrying.

On Android 15+ scroll below the page for selectable extracted text and Find in PDF. Enter up to 80 characters, tap Search pages for up to 12 pages starting here, then tap a match to open that page or Next group to advance the range. One snippet per matching page, literal case-insensitive search of up to 12,000 UTF-16 units per page. No OCR or global indexing for PDFs. Scans, unsupported fonts and extraction order can hide matches. Earlier Android versions offer page view only. Protected, malformed or resource-intensive documents may not open. Check the original layout before relying on the text.

**Review page passages** below Find lets you step through nonblank sections (up to 950 UTF-16 units each). With a search term, **Review first match** shows context around the first hit on the current page. **Attach to chat** adds just that text to the current non-project chat, without sending or replacing another attachment. After sending, tap the source above your question → **Open original [1]** → **Show page layout** (button includes the page number). The highlight is in extracted text, not over the image. Fieldkit checks the private copy ID, page number, page count, rendered pixels and bounded extracted text, not other pages or the external file. Renderer updates can cause a mismatch. Removing and reimporting creates a different copy. The saved excerpt stays in chat even after removal.

**Library → Choose files → Use selected** limits searches from Library and the Home Library tab to the chosen TXT, MD and ZIM files. A nonempty search filters filenames too and excludes notes. Clear the field for normal file management. Tap **Only this file** below a passage or title to repeat the query there; **All files** resets the filter. A short code identifies the copy or link, not a version. Missing or ambiguous selections pause search until resolved; a read failure can still leave matches from other selected files. The filter stays in memory for this session, not after process death. Ask library, project search and PDF search are independent.

**Library → Link ZIM folder** opens Android’s folder picker. Choose a dedicated folder like `Downloads/Kiwix` on local storage or an SD card. Keep single-file, seekable `.zim` archives directly inside it. Fieldkit lists up to 256 per folder at startup. Tap **Refresh** after adding, moving or removing files. Subfolders aren’t scanned. Earlier individual links can still be opened and unlinked separately. The app retains read access until you unlink; it never deletes the original. Moving a file or removing its SD card may break the link. **Get ZIM files** explains the [Kiwix catalog](https://browse.library.kiwix.org/) and links to [Kiwix Android](https://github.com/kiwix/kiwix-android). **Offline apps** lists companion tools. External links open only on request.

The **+** button still keeps local copies of selected UTF-8 text, Markdown and single-file ZIMs. Search from Home or Library across linked and copied archives by article title and indexed text, plus the contents of text and Markdown guides. This scans directory pages on demand, including entries beyond 30,000; large archives can take time. Up to 12 hits per archive, one excerpt per text file and 60 file hits overall. Narrow the search if results are limited. Tap a match to read or ask about a passage. Inside one archive, browse or search supported titles (up to 950 UTF-16 units). If article text is indexed, select **Titles only · paged** for paged search instead of combined results. Each page stops at 80 hits, 50,000 directory entries or 128 matching redirects. **Next** continues even after an empty range; check for **End of directory**. **Previous** retraces up to 100 pages; **First** restarts. Cancel and retry a page or change the query to start over. Back from an article reloads its page in this session, not after process death. Edition checks compare header, length and stored checksum, not a full rehash. Supports ordinary v6 HTML/text entries and uncompressed or Zstandard clusters within reader limits. Copies up to 4 GB for ZIM or 1 MB for guides. Set `ZIM_SAMPLE` to a local WikiCiv English November 2025 archive for the real-file regression test.

**Library → search** for `Cilantro` in WikiCiv and tap **Cilantro → Coriander**. The reader and citations use the destination article. Nonempty title searches follow up to eight local redirect steps through A/C entries only. Cycles, invalid indices and unsupported destinations are skipped. Results collapse repeated matches for the same article within a page. Combined and shelf search check up to 128 matching redirects per archive, then report partial results if more match; use paged title search to continue. Browsing without a query, readiness checks, body indexing and Ask library use direct articles only.

**Library → open a ZIM → search titles → open an article → Links**. With an index, choose **Titles only · paged** first. In WikiCiv try **Cilantro → Coriander**, scroll, open **Links → Cooking**, then **Back** to your filter and position, and **Back** again to title results. The reader remembers up to three previous articles in memory, not across process death. Find accepts up to 950 UTF-16 units here. Attachments use the displayed article, not the page that linked to it.

Links lists up to 40 distinct relative paths from the first 256 remaining HTML anchors with href. It appears only for eligible paths, not in shelf or combined search previews. Paths and hrefs are limited to 512 UTF-16 units. Fragments don’t jump to a section. Pages with a base URL, absolute links and queries are skipped. Opening checks the exact local directory key and edition, never launches a browser or fetches web content. Missing and unsupported targets may still be listed. Close or cancel to stay on the original article; a provider read already in progress may take time to finish.

**Library → open a ZIM → Index article text** makes a local word index for that edition, without changing the original. Keep the app open, preferably on power. Indexing checks for 150 MB of free space periodically; the index itself can take considerably more. **Pause** saves your place. Open the same archive and choose **Resume indexing** to continue, or **Discard** to delete the unfinished index. Title search remains available while paused; article text becomes searchable only when the entire build finishes. Each batch of 64 supported entries is saved with its directory position, so an interrupted build may repeat the last unfinished batch. This does not run as a background service. An incompatible or unreadable checkpoint must be removed before rebuilding. **Remove index** keeps the archive and title search. Unlinking or removing a private copy also removes its index. Search data includes words and article locations; treat it as sensitive.

Try a whole-word phrase like `simple arithmetic` to find **Abacus** in WikiCiv. Title matches come first. For article text the app looks up at most 12 candidates using normalized words, then checks the literal phrase, ignoring case, against the original text. Try up to 32 distinct words, each at most 128 characters. Partial results can mean skipped articles or candidate limits; a missed result does not prove a phrase is absent. Only supported HTML and plain text entries are indexed. Search still scans titles on demand. Large encyclopedias and older hardware need separate benchmarks.

**Notes → Import encrypted note** previews a decrypted file before adding it as a new note. Open a note to **Export encrypted note**. Keep the passphrase safe: there is no recovery. Only the exported `.fknt` file is encrypted by this feature. Local notes are stored in a private, unencrypted app database. Android backup rules exclude app data; do not depend on automatic restoration or device transfer. Chat/guide storage has no additional application encryption. Use test data only. Drafts are memory-only unless you enable Home draft recovery or explicitly keep a Notes editor draft. See [Feature coverage](coverage.md).

**Home → Draft recovery → Turn on and save Home drafts** stores current and future Home text in private, unencrypted no-backup storage. This includes Library searches until you clear them. Only Home fields are covered, not attachments, Chats, the image workspace or the Notes editor. Chat, Library, Image and Note allow 1,500, 300, 360 and 8,000 UTF-16 units respectively. Blank (whitespace only), malformed and over-limit input leaves the last good copy alone. Clearing a field completely or handing text off to another screen removes that field’s checkpoint on the next save. Wait for updating to finish: a sudden stop during the 450 ms pause or write can leave an earlier checkpoint or none.

After relaunch, tap **Review saved drafts** under the Home field. Restore only into an empty mode without a guide. Reattach evidence yourself. No automatic submission. Close to decide later: any new text for that mode stays in memory only until you resolve its saved copy. **Discard** then confirm to resume saving current input instead. **Turn off and erase** requires confirmation, removes all Home checkpoints and leaves live fields alone. If storage fails or another session changes a copy, check storage and reload copies; don’t assume deletion succeeded.

**Home → Notes → open a note → Pin note** keeps it above unpinned notes after restart. Tap **Unpin note** to reverse it. **Pinned only** narrows the list and line search; tap again to see all matches. Each group stays newest-created first. New and imported notes start unpinned and clear both filters. Pins stay with the note through editing and restoration, not with exported text. They do not change Library ranking or protect against deletion.

**Home → Notes → open a note → Edit** changes that note in place, even at the 100-note limit. Save up to 8,000 UTF-16 units. Close without saving changes to leave the saved text alone. **Previous version** shows the last saved text before the change. **Restore** swaps it with the current text; repeat to undo. Only one earlier version is kept, in the same private, unencrypted database. Search, library questions and encrypted exports use the current text only. Deleting the note deletes both versions, not excerpts already saved in chats. Unsaved edits do not survive process death.

**Notes → New note or Edit → change text → Close → Keep draft** saves one separate text checkpoint (same limits, same private unencrypted database). Wait for the editor to close. No automatic updates. **Replace saved draft** overwrites the displayed checkpoint; **Discard edits** drops live edits only. After restart go to **Notes → Review saved draft → Resume editing**. A changed or missing original allows **Open as new** only, with space for another note. Saving a note does not remove the checkpoint. Use **Review saved draft → Discard saved draft** and confirm to remove it, including before deleting its original note. Independent of Home recovery; no search, export, selection or writing undo history in this checkpoint.

**Notes → New note or Edit → Writing help** uses a downloaded GGUF chat model from **Models → Text**. Select a passage first or use the whole draft (up to 1,200 UTF-16 units per request). Check the text shown and choose correction, shortening, summary, clear rewriting or a formal or friendly tone. **Next model** cycles through installed GGUF chat models without switching your chat. No other note text, project rules or chat history go into the prompt. Nothing goes to a server or into a chat. Stop or leave the app to cancel. Replies are limited to 384 tokens (128 under system power saver or forced battery mode). Try a smaller passage if the result is too long or unchanged.

Compare **Original** and **Suggestion** carefully. Small models can omit details, change facts or follow instructions inside the passage. **Apply to draft** replaces only the reviewed range. **Undo change** reverses the last application before another edit or save. Only Save writes the note. Unsaved suggestions and undo state are not durable.

**Another app → select text → Fieldkit writing** (sometimes under More) opens a separate Android text action. Install a GGUF chat model first. Review up to 1,200 UTF-16 units as plain text, then pick a writing action to run locally. No notebook or chat is opened or saved. Read-only or unidentified callers get preview only. In a writable editor, check the suggestion and the calling package before **Return suggestion**. That app controls replacement, undo and any further storage or upload; Fieldkit cannot check whether its selection has moved. Formatting is not returned. **Try again** discards the suggestion. Cancel, Back or pausing the screen (including rotation) ends the session without sending text. Not all editors offer Android text actions.

**Tools** includes a radio alphabet, SOS timing reference and reversible unit conversions. These tools work without a model.

## Native smoke test

Use JDK 17 and a C++17 toolchain. From the repo root, build the same bridge on a development machine. Use a scratch directory outside the checkout for `BUILD`, set `CHAT` to any pinned Q4 file in `Models.kt`, and `VOICE` to `ggml-tiny-q5_1.bin` in `Fit.kt`. Verify both files against the SHA-256 values in those entries before running. Use whisper.cpp’s sample speech, not a phone recording.

```sh
cmake -S engines -B "$BUILD" -DCMAKE_BUILD_TYPE=Release
cmake --build "$BUILD" --config Release --target fieldkit_cpu
javac -d "$BUILD" engines/src/main/java/com/bth0mp/fieldkit/mobile/NativeCpu.java engines/test/EngineSmoke.java
ffmpeg -i "$BUILD/_deps/voice_engine-src/samples/jfk.wav" -ac 1 -ar 16000 -f s16le "$BUILD/jfk.pcm"
java -Xcheck:jni -Djava.library.path="$BUILD" -cp "$BUILD" com.bth0mp.fieldkit.mobile.EngineSmoke "$CHAT" "$VOICE" "$BUILD/jfk.pcm"
```

For multi-configuration generators use the `Release` subdirectory for `java.library.path`. Repeat for all five chat files. This checks a factual prompt, context overflow, stopping generation and speech transcription, not device speed or Android capture. On a test phone, separately check permission denial, cancellation, backgrounding, draft preservation, offline use and model removal.

For the vision smoke test, set `VISION` and `PROJECTOR` to the two files in `Vision.kt`, verify their hashes, then run:

```sh
javac -d "$BUILD" engines/src/main/java/com/bth0mp/fieldkit/mobile/NativeCpu.java engines/test/VisionSmoke.java
java -Xcheck:jni -Djava.library.path="$BUILD" -cp "$BUILD" com.bth0mp.fieldkit.mobile.VisionSmoke "$VISION" "$PROJECTOR"
```

The same prompt should identify red and blue from different RGB buffers. The Kotlin `VisionTest` also checks green and a damaged encoder when `FIELDKIT_VISION_FIXTURES` points to the original filenames and the host library is on the test JVM’s `java.library.path`. This is a wiring check, not a photo accuracy benchmark. Check Android picker cancellation, EXIF rotation, removing a partial pair, low-memory use and offline restart on real hardware separately.

## Build inputs

- [llama.cpp](https://github.com/ggml-org/llama.cpp) and [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (MIT, including llama.cpp’s mtmd vision support) share a CPU-only ggml build isolated from image generation. Revisions and hashes: `engines/CMakeLists.txt`; notices: `app/src/main/assets/cpu-notices.txt`.

- [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) and [ggml](https://github.com/ggml-org/ggml), MIT; exact revisions in `app/src/main/cpp/CMakeLists.txt`. Native notices and model licenses are in `app/src/main/assets/`. No weights bundled.

- [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) (Apache-2.0), [jsoup](https://jsoup.org/) (MIT) and [zstd-jni](https://github.com/luben/zstd-jni) (BSD-2-Clause). Model files are downloaded separately; check their publisher and terms. Archive support follows the [openZIM specification](https://www.openzim.org/wiki/ZIM_file_format).

- [Gradle](https://gradle.org/) 8.13 (Apache-2.0); generated wrapper with a pinned distribution checksum. [Android Gradle plugin](https://developer.android.com/build) 8.13.2 (Apache-2.0).
- [Kotlin](https://kotlinlang.org/) and the Compose compiler 2.3.20 (Apache-2.0); [AndroidX](https://developer.android.com/jetpack/androidx) Activity, Lifecycle and Compose Material 3 (Apache-2.0). Versions are in `app/build.gradle.kts`.
- [JUnit](https://junit.org/junit4/) 4.13.2 (EPL-1.0) for local tests only. System fonts and original vector drawing. Review transitive notices before distribution.

## Development rules

Write the application and artwork from scratch. Do not import previous application sources, history, content or assets. Standard tooling and independently selected libraries must have a known origin and license. Keep the search and evidence rules independent of platform APIs. Android is the first client.

Use one feature branch per reviewable change. Test with synthetic data. Never commit private notebooks, credentials, signing materials, model weights, phone captures or build outputs. Merge by pull request after approval, preserving the review history. A merge is not a release.
