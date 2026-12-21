# Feature coverage

This is an engineering backlog, not a release announcement. The Android review build has no subscription, entitlement key, advertising or paid feature gate. Keep each capability usable without a paid tier. Separate downloads and user-selected providers can have their own terms and costs. Never enable a paid service automatically.

## Android review builds · phases 10–20

**10 · Protect work and fix imports.** Guard unsent chat work when switching, starting or deleting chats. Show and preserve project scope for Edit and Retry. Single-file and pack imports use the same private, no-replacement publication step instead of hard links. Check on Android with a text-only draft, attachment, both, Cancel, rotation, and a mixed pack including a duplicate, valid TXT and MD, and invalid input. Restart and verify both valid bodies are searchable. JVM file tests do not replace this picker test.

**11 · Find the right passage.** Library checks ordered phrase candidates against the original text and pages through the matches. Read the coverage notices: a missing index, stopped search or unreadable file is not a negative result. Reader offsets remain anchored to the source, not the visible page. Ask library separately ranks questions; weak suggestions are not selectable evidence. Check Android FTS, cancellation and saved citations on a real phone.

### Where to test next

| Feature | Start here | What to check |
| --- | --- | --- |
| [11 · Search](phase-11.md) and [12 · Evidence](phase-12.md) | Home → Ask library | Read exact passages without a model. Ask about missing details, compare conflicting guides, move a source and explicitly relink it. |
| [13 · Field Kits](phase-13.md) | Home → Offline readiness → My kits | Prepare two kits sharing a model. Restart, search by body, reopen a source, ask a follow-up and remove a file. Never infer accuracy from timing or output alone. |
| [14 · Reading](phase-14.md) and [15 · Local replies](phase-15.md) | Chats, Appearance and battery, Models → Test on this phone | Scroll up during output, keep or discard a partial answer, try reduced motion and compare cold and warm runs. |
| [16 · Scans](phase-16.md) | Library → Scan or import | Check numbers against the original before approving a page. Only approved scans belong in search. |
| [17 · Voice](phase-17.md) | Chats → Voice session | Check recording, interruption and consent for the actual available speech services. |
| [18 · Project memory](phase-18.md) | Chats → History, then open a project | Pick facts, remove a passage from the next reply, check expiry, then try a temporary chat. |
| [19 · Field journal](phase-19.md) | Tools → Maps and waypoints | Try manual coordinates and a local area without GPS. Inspect redaction before exporting a route. |
| [20 · Vault preview](phase-20.md) | Home → Settings → Privacy → Vault and recovery | Disposable copies only. Validate device lock, interrupted I/O and an offline restore on another installation before relying on it. |

## Original nine-phase review map

A merged feature is not a finished phase. The acceptance test remains a cold start on an older ARM64 phone with airplane mode on and Wi-Fi off, followed by a local reply, cross-file search and a checkable answer. Test this with the actual guides and models before travel.

| Phase | Examples merged | Next verification or build |
| --- | --- | --- |
| 1 · Chat & models | [Organize](https://github.com/bth0mp/fieldkit-mobile/pull/19), [text export](https://github.com/bth0mp/fieldkit-mobile/pull/24), [resumable models](https://github.com/bth0mp/fieldkit-mobile/pull/27) | Real interruption on an older phone, exact token preview |
| 2 · Search & evidence | [Multiple sources](https://github.com/bth0mp/fieldkit-mobile/pull/18), [number checks](https://github.com/bth0mp/fieldkit-mobile/pull/20) | Verify original passage links after phone restart, PDFs, larger ZIMs |
| 3 · Preparation | [Guide resources](guides.md), [local imports](https://github.com/bth0mp/fieldkit-mobile/pull/25), [file checks](https://github.com/bth0mp/fieldkit-mobile/pull/21) | Expand sources, verify provider imports and a full disconnected trip |
| 4 · Privacy & power | [Backup exclusions](https://github.com/bth0mp/fieldkit-mobile/pull/28), battery mode | Benchmark battery and memory on older hardware |
| 5 · Projects & speech | [Chat groups](https://github.com/bth0mp/fieldkit-mobile/pull/19), [read aloud](https://github.com/bth0mp/fieldkit-mobile/pull/26), project file picker and scoped search | Phone retrieval checks, playback on several engines, photo accuracy checks |
| 6 · Tools | Unit converter, radio alphabet, SOS timing, magnetic compass, level, air pressure and distance & bearing | Check sensors, map bounds and rotation on hardware |
| 7 · Images | [Local gallery](https://github.com/bth0mp/fieldkit-mobile/pull/21) | Test external saves, editing and cancellation |
| 8 · Private transfer | [Encrypted single-note files](https://github.com/bth0mp/fieldkit-mobile/pull/22) | End-to-end provider and vault recovery tests |
| 9 · Companions | [Reader and selection saver](https://github.com/bth0mp/fieldkit-mobile/pull/23) | Test extension in Chrome and import on Android |

## First priority: everyday on-device work

Phase 1: Home can hold an editable question and guide for a chosen catalog chat download, including retry. Explicit send requires the matching active file. No automatic send or restored queue after process death. Verify interruption, resume and model switching during setup on a phone.

Phases 3/4: save up to 30 distinct reader excerpts (950 UTF-16 units each). Clear Library search and open Saved passages to read, ask, attach or confirm deletion. Only the text is copied, not source names or provider links. Private copies survive source removal and are not an encrypted vault. Deleting a copy does not erase chat attachments. Restart persistence is file-tested, not yet phone-tested.

Phase 2 reader: open a TXT, Markdown or previously saved guide directly and type up to 128 UTF-16 units. Previous and Next cycle through the first 1,000 non-overlapping, case-insensitive literal matches. Ask or attach uses the displayed excerpt. Clear Find to read normally. Shelf previews and ZIM articles keep their passage filter. Paged ZIM articles offer relative HTML links within the archive, with up to three previous positions and filters in memory. Host tests cover WikiCiv navigation and citation identity. Phone scrolling, Back restoration and keyboard behavior still need testing.

Library search: choose specific linked or copied archives and text guides for this session, or narrow a title or passage result to one file. Host tests cover same-name archives, selection loss, cancellation and read failures; Android picker, keyboard and provider changes still need device testing. This filter does not scope Ask library.

| Area | In the review build | Still needed |
| --- | --- | --- |
| Chat | Pin, rename and filter chats by project, local CPU generation, streaming, stop control, more than one saved thread, history search with jumps to matching turns and saved sources, model selection, edit and retry in new chats, copy, bounded history, response style, default instructions, per-file presets with recall and output preview, elapsed time, UTF-8 transcript export, single-answer plain-text preview and Android chooser | Verify chooser on phone, exact token preview and CPU thread controls |
| Models | Text, Voice and Image tabs, five pinned GGUF chat models via llama.cpp with per-file first-text and total timing, Smart and popularity sorts, dated and live Hub statistics, multilingual and device filters, RAM guidance, memory load labels, linked publisher pages, local filtering, public Hugging Face search, owner/repository lookup, file size and SHA-256 check, per-file phone estimates, foreground batch setup with pause, resume and discard, active model file checks and separate local GGUF reply and private-copy search/reopen trials (verify on device), local selection and removal, Android picker import of exact pinned chat GGUF files with cancellation and digest verification | Verify import on device, broader GGUF template support, multi-run device benchmarks and memory profiling, GPU and NPU paths, background downloads, broader multimodal support |
| Reference | Read-only persistent ZIM folders with refresh and legacy file links, copy imports, bulk TXT/MD guide preview and import, setup guide and companion apps. Searchable directory of external guide collections, cross-archive title search, optional on-device article indexing with pause, discard and restart recovery for search and questions, text and Markdown body matches, local notes. Search alternate ZIM titles via local redirects (up to eight hops), page through supported titles in directory order (80 hits, about two seconds of reading or 128 matching redirects per request, including empty ranges), read and search an article, attach one passage. Private PDF shelf with isolated page rendering, zoom and Android 15+ bounded text search by page, reviewed single-page excerpts for chat and return to matching layout and highlighted text. Manually compare two or three linked reader passages across files with adjustable excerpts and a shared chat budget | Large-file performance, split archives, alias-aware evidence ranking, XZ, background indexing and large-edition benchmarks, device verification of PDF rendering, extraction, cross-file comparison and citation return, OCR accuracy and better navigation |
| Evidence | Ask library from Home with optional notes, ranked keyword matches, explicit passage review and a no-match stop. Select up to three ranked passages, share a bounded input, reopen numbered excerpts from history and flag missing or invalid citation numbers. Compare answer parts with saved passages, flag literal numbers missing from some or all cited passages and step through highlighted matches by source (not semantic verification). New attachments can reopen matching notes, TXT/MD and ZIM article text at the highlighted span, or report changed or unavailable originals without replacing the saved text. Check and remember moved TXT/MD and ZIM locations only after exact edition and passage verification. Read passages without a model or reuse them after review | Verify phone restart, revoked storage, relinking and claim support. A source is not proof the answer is correct. |
| Photo questions | One local photo, SmolVLM Q8 with a paired visual encoder, independent questions and transient answers | Real photo accuracy, picker and orientation tests on older phones |
| Images | Optional image model, offline text-to-image with four prompt styles, exact prompt preview, discard before saving, latest image, local gallery, four color effects with before/after preview for kept images or a picked local photo, square crop placement, separate private save and PNG export control | Android picker and orientation tests, video, native early stop, device rendering, save destination testing and benchmarks |
| Field tools | Reversible length, mass, volume, pressure and temperature conversion with alias search, compatible targets and distinct US liquid and Imperial measures, radio spelling, SOS timing, foreground sensors with calibration guidance and stale reading checks, manual great-circle distance and initial true bearing | Sensor accuracy and lifecycle on phones, field-test maps, verified emergency materials |

## Additional features, no paid tier

| Area | Scope to implement and verify |
| --- | --- |
| Projects | Group chats and optionally set, edit or remove a local instruction in Chats → Reply settings. Up to 500 UTF-16 units replace the default for future replies in that exact case-sensitive project; the chat shows when active. Rules persist by name even after the last chat leaves. Unassigned chats use defaults. Project files pins up to 12 text or ZIM versions by project name. Search previews up to three passages before draft attachment; no global fallback on missing or unreadable files. History → select project → Export project previews counts and size before saving a portable text record with optional pinned versions, references, passages and instructions. Not a backup or import format. Still needed: phone checks for picker cancellation, persistence, storage removal and inference |
| Drafts | Home → Settings → Draft recovery: opt in to local text checkpoints for Chat, Library, Image and Note. While it is on, the unsent message in Chats (never a temporary chat) is kept and put back at the next start, and an unsaved note edit is written to the Notes draft when the app is left. Review before restore, discard a copy or turn off and erase. No attachment recovery, no auto-submit. Still needed: phone rotation, process death and low-storage testing; recovery inside Images |
| Writing | Pin notes locally, filter search to pins, edit and restore one previous saved version. Explicitly keep one editor draft across restarts, review and resume it or rescue stale edits as a new note. Offline GGUF writing help on the draft or a selection: correction, shortening, summary, rewrite and tone, preview before applying, one-step draft undo. Preview and share saved text or only an editor selection via Android. Accept Android plain-text selections in a separate local preview; return a suggestion only on request to a writable caller. Still needed: phone editing, chooser, inference, notebook migration, recovery and cross-app return checks |
| Voice | Local Whisper dictation, transcript review, optional hands-free session, offline playback checks and native interruption. Test lock, audio interruptions, headsets and Android speech engines on hardware. |
| Vision | Camera or photo input, reviewed English OCR and PDF page text. Test low contrast, other scripts, charts, camera providers and complex layouts. |
| Media | Short-video creation; review model rights and product scope before distribution |
| Memory | Explicit project facts, expiry, forget, per-turn review and temporary chats. Verify on-device lifecycle, omissions and storage boundaries. No automatic fact extraction. |
| Private storage | Encrypted note transfer and an Android 11+ vault preview with manual lock, selected copies and portable backups. Disposable data only until security and second-device recovery acceptance. |
| Paired devices | Pair by code, authenticated encrypted sync of chats, notes, models, settings and attachments, conflict handling and device removal |
| Clipboard | Explicit local capture, retention and deletion, optional cross-device transfer |
| Model servers | Optional connection to a user-owned inference host; clear local/remote labels, certificates, origin-scoped secrets, no silent fallback |
| Integrations | MCP connections, files, calendar, mail and task systems; preview and approve each external action. Web access off by default. |
| Companion apps | A desktop text reader and Chrome selection saver are in [companions](../companions/README.md). Still needed: desktop model runtime, user-approved browser tasks, meetings and transcripts, dictation, time reporting and optional screen recall. Separate clients, not Android features. |
| Settings and accessibility | Battery limits, reduced fire motion, reply formatting and larger chat text. Verify CPU savings, large type, TalkBack focus order and contrast on real devices. |

For each item: design independently, test the feature and failure path with synthetic data, verify the real UI, and link the review. Do not import third-party application code or assets. Paid infrastructure, promotions and third-party license entitlements are not software capabilities we can grant.
