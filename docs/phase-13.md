# Field kits

Home → Offline readiness → My kits → New kit. Choose an installed supported GGUF chat model, 1–12 private TXT, Markdown or ZIM copies and a known body phrase. Review the versions before saving. Kits share existing files; removing one deletes only its references and checks. Provider links aren't kit sources. Home and project chat stay separate.

## Preparation

Use Models → Offline setup for optional downloads and to review interrupted requests. Use Library → open a ZIM → Index article text for body search. My kits also lists pending index requests.

**When you switch apps.** Fieldkit pauses model downloads and ZIM index builds. When you return, it names the interrupted work and offers Resume. After a restart, review downloads or reopen the archive to resume. A field kit reply stops when you leave.

Other work you started can continue. Examples include a regular chat reply, importing a model or an offline map, copying a file into the Library, creating an image and recognizing text on a scanned page. Saving a PDF copy can also continue if the reader stays open. Closing the reader can interrupt that copy. No service keeps this work alive. If Android ends the app before a chat reply finishes, the reply is lost. With draft recovery on, the question can return in the message field at the next start, except in a temporary chat.

**Screen timeout.** Fieldkit keeps the screen on during a download, an index build, a reply, a check, a voice session or reading an answer aloud. A reply waiting for your choice after Stop or a failed save does not keep the screen on.

**Resuming setup.** Model downloads and index builds require your approval. There is no background scheduler or automatic network retry. Remaining bytes count a shared file once. Resume checks the pinned source, revision, size and hash identity; servers may restart at zero. Publication requires the whole-file SHA-256. Discard unrecognized partials in Models. Free space or restore access before retrying. Discard an incompatible index in Library before approving a rebuild.

## Rehearsal

Kit questions and generated answers go through the same literal evidence checks as Ask library. If a closing time is missing or a reply contains an unsupported number, the rehearsal shows a warning, keeps the question and leaves earlier check results unchanged. These checks cannot guarantee accuracy.

Before packing, use Test local reply or Models → Test on this phone. The fixed capital question flags a missing expected word and six or more repeated four-word groups. These are warnings, not a grader: a wrong answer can still include the expected word. Inspect the actual output. Neither a timing nor “Ran here” means a reply was useful.

Make Radio and Workshop with the same model and different guides. Disconnect manually, cold-start and use each kit. Search selected bodies, check two files, reopen a matching citation, ask about that passage and send a follow-up. Restart and reopen the citation again. Remove a guide and check the named repair action; the other kit should still work. Repeat on the Galaxy and older hardware.

A kit keeps one verified body match per file, not a list of all hits. TXT and Markdown use case-insensitive substring search. ZIM search uses the ordered article index (1–32 tokens) and checks whole words against the original body, not titles. It reads four candidates per page until a match or exhaustion; a common phrase may take many pages. Stop cancels between operations. Skipped articles or a truncated legacy lookup mean limited coverage, even if a match was found. A missing index is not a negative result.

Recheck versions looks for the saved article, edition, body digest and range in the selected file. A different match cannot keep that search current. If the index disappears, the search is outdated but the original citation can still be reopened independently if its bytes and edition verify. A fresh search replaces citations and resets reply checks. Editing resets all checks.

Kit replies use the reopened excerpt (up to 950 characters), a question of up to 500 characters and at most the previous complete exchange on that passage. The output cap is Medium (384 tokens), and the instruction asks for two or three sentences. Active battery limits lower the cap to Short (128 tokens) and reduce the follow-up memory budget from Standard to Brief. If the previous turn will not fit, the request fails rather than silently omitting it. Output that stops at the cap is shown marked as incomplete after passing the same evidence checks. It is not counted as a successful reply and is never used as the previous exchange. Leaving the foreground requests cancellation. A completed reply does not establish accuracy or disconnection.

The saved kit includes its name, known phrase, model and file references, check times, statuses and citation coordinates, not excerpts or chat history. The question, passage and replies live in memory across rotation, not across closing the session or process loss.
