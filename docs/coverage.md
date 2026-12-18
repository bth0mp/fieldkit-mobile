# Feature coverage

This is an engineering backlog, not a release announcement. The Android review build has no subscription, entitlement key, advertising or paid feature gate. Keep each capability usable without a paid tier. Separate downloads and user-selected providers can have their own terms and costs. Never enable a paid service automatically.

## Nine-phase review map

A merged feature is not a finished phase. The acceptance test remains a cold start on an older ARM64 phone with airplane mode on and Wi-Fi off, followed by a local reply, cross-file search and a checkable answer. Test this with the actual guides and models before travel.

| Phase | Examples merged | Next verification or build |
| --- | --- | --- |
| 1 · Chat & models | [Organize](https://github.com/bth0mp/fieldkit-mobile/pull/19), [text export](https://github.com/bth0mp/fieldkit-mobile/pull/24), [resumable models](https://github.com/bth0mp/fieldkit-mobile/pull/27) | Real interruption on an older phone, exact token preview |
| 2 · Search & evidence | [Multiple sources](https://github.com/bth0mp/fieldkit-mobile/pull/18), [number checks](https://github.com/bth0mp/fieldkit-mobile/pull/20) | Verify original passage links after phone restart, PDFs, larger ZIMs |
| 3 · Preparation | [Guide resources](guides.md), [local imports](https://github.com/bth0mp/fieldkit-mobile/pull/25), [file checks](https://github.com/bth0mp/fieldkit-mobile/pull/21) | Expand sources, verify provider imports and a full disconnected trip |
| 4 · Privacy & power | [Backup exclusions](https://github.com/bth0mp/fieldkit-mobile/pull/28), battery mode | Benchmark battery and memory on older hardware |
| 5 · Projects & speech | [Chat groups](https://github.com/bth0mp/fieldkit-mobile/pull/19), [read aloud](https://github.com/bth0mp/fieldkit-mobile/pull/26), project file picker and scoped search | Phone retrieval checks, playback on several engines, photo accuracy checks |
| 6 · Tools | Unit converter, radio alphabet, SOS timing | Compass and offline navigation |
| 7 · Images | [Local gallery](https://github.com/bth0mp/fieldkit-mobile/pull/21) | Test external saves, editing and cancellation |
| 8 · Private transfer | [Encrypted single-note files](https://github.com/bth0mp/fieldkit-mobile/pull/22) | End-to-end provider tests, vault, pairing and sync |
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
| Reference | Read-only persistent ZIM folders with refresh and legacy file links, copy imports, bulk TXT/MD guide preview and import, setup guide and companion apps. Searchable directory of external guide collections, cross-archive title search, optional on-device article indexing with pause, discard and restart recovery for search and questions, text and Markdown body matches, local notes. Search alternate ZIM titles via local redirects (up to eight hops), page through supported titles in directory order (80 hits, 50,000 entries or 128 matching redirects per request, including empty ranges), read and search an article, attach one passage. Private PDF shelf with isolated page rendering, zoom and Android 15+ bounded text search by page, reviewed single-page excerpts for chat and return to matching layout and highlighted text | Large-file performance, split archives, alias-aware evidence ranking, XZ, background indexing and large-edition benchmarks, device verification of PDF rendering, extraction and citation return, OCR, manual multi-file attachment and better navigation |
| Evidence | Ask library from Home with optional notes, ranked keyword matches, explicit passage review and a no-match stop. Select up to three ranked passages, share a bounded input, reopen numbered excerpts from history and flag missing or invalid citation numbers. Compare answer parts with individual saved passages and flag literal numbers absent from cited text (not semantic verification). New attachments can reopen matching notes, TXT/MD and ZIM article text at the highlighted span, or report changed or unavailable originals without replacing the saved text | Verify phone restart and revoked storage, relink moved files and check claim support. A source is not proof the answer is correct. |
| Photo questions | One local photo, SmolVLM Q8 with a paired visual encoder, independent questions and transient answers | Real photo accuracy, picker and orientation tests on older phones |
| Images | Optional image model, offline text-to-image, latest image, local gallery and PNG export control | editing, styles, save destination testing, cancellation and benchmarks |
| Field tools | Unit conversion, radio spelling and SOS timing | Offline maps, compass, verified emergency materials |

## Additional features, no paid tier

| Area | Scope to implement and verify |
| --- | --- |
| Projects | Group chats and optionally set, edit or remove a local instruction in Chats → Reply settings. Up to 500 UTF-16 units replace the default for future replies in that exact case-sensitive project; the chat shows when active. Rules persist by name even after the last chat leaves. Unassigned chats use defaults. Project files pins up to 12 text or ZIM versions by project name. Search previews up to three passages before draft attachment; no global fallback on missing or unreadable files. History → select project → Export project previews counts and size before saving a portable text record with optional pinned versions, references, passages and instructions. Not a backup or import format. Still needed: phone checks for picker cancellation, persistence, storage removal and inference |
| Drafts | Home → Draft recovery: opt in to local text checkpoints for Chat, Library, Image and Note. Review before restore, discard a copy or turn off and erase. No attachment recovery, no auto-submit. Still needed: phone rotation, process death and low-storage testing; recovery inside Chats and Images |
| Writing | Pin notes locally, filter search to pins, edit and restore one previous saved version. Explicitly keep one editor draft across restarts, review and resume it or rescue stale edits as a new note. Offline GGUF writing help on the draft or a selection: correction, shortening, summary, rewrite and tone, preview before applying, one-step draft undo. Preview and share saved text or only an editor selection via Android. Accept Android plain-text selections in a separate local preview; return a suggestion only on request to a writable caller. Still needed: phone editing, chooser, inference, notebook migration, recovery and cross-app return checks |
| Voice | Local Whisper Tiny dictation to an editable draft (up to 30 seconds), opt-in system speech playback and Stop controls. Still needed: on-device capture and engine testing, interruption and hands-free conversation with explicit microphone controls |
| Vision | Camera capture, text recognition, charts and document questions |
| Media | Short-video creation; review model rights and product scope before distribution |
| Memory | Optional local history search and recall, inspectable retained facts and deletion, opt-in activity timeline |
| Private storage | Single-note encrypted file transfer is implemented. Still needed: Keystore-backed encrypted vault for notes, credentials and files, manual lock, backups and recovery tests |
| Paired devices | Pair by code, authenticated encrypted sync of chats, notes, models, settings and attachments, conflict handling and device removal |
| Clipboard | Explicit local capture, retention and deletion, optional cross-device transfer |
| Model servers | Optional connection to a user-owned inference host; clear local/remote labels, certificates, origin-scoped secrets, no silent fallback |
| Integrations | MCP connections, files, calendar, mail and task systems; preview and approve each external action. Web access off by default. |
| Companion apps | A desktop text reader and Chrome selection saver are in [companions](../companions/README.md). Still needed: desktop model runtime, user-approved browser tasks, meetings and transcripts, dictation, time reporting and optional screen recall. Separate clients, not Android features. |
| Settings and accessibility | Battery mode limits chat and pauses the fire. Still needed: battery benchmarks, storage and privacy controls, diagnostics, adjustable text, light and dark themes, broader reduced motion and TalkBack checks |

For each item: design independently, test the feature and failure path with synthetic data, verify the real UI, and link the review. Do not import third-party application code or assets. Paid infrastructure, promotions and third-party license entitlements are not software capabilities we can grant.
