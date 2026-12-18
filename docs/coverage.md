# Feature coverage

This is an engineering backlog, not a release announcement. The Android review build has no subscription, entitlement key, advertising or paid feature gate. Keep each capability usable without a paid tier. Separate downloads and user-selected providers can have their own terms and costs. Never enable a paid service automatically.

## First priority: everyday on-device work

| Area | In the review build | Still needed |
| --- | --- | --- |
| Chat | Pin, rename and filter chats by project, local CPU generation, streaming, stop control, more than one saved thread, history search with jumps to matching turns and saved sources, model selection, edit and retry in new chats, copy, bounded history, response style, default instructions, reply limit, elapsed time | Share/export, exact token budgeting and per-model presets |
| Models | Dedicated tab, public Hugging Face search, owner/repository lookup, file size and SHA-256 check, per-file phone estimates, foreground batch setup, local selection and removal | Local model import, GGUF chat models, runtime benchmarks, GPU and NPU paths, pause/resume, background downloads, model cards, multimodal models |
| Reference | Read-only persistent ZIM links, copy imports, setup guide and companion apps. Included planning guides and keyword suggestions, cross-archive title search, optional on-device article indexing with pause, discard and restart recovery for search and questions, text and Markdown body matches, local notes. Browse titles, read and search an article, attach one passage | Large-file performance, split archives, aliases, XZ, background indexing and large-edition benchmarks, PDF pages, OCR, manual multi-file attachment and better navigation |
| Evidence | Ask library from Home with optional notes, ranked keyword matches, explicit passage review and a no-match stop. Select up to three ranked passages, share a bounded input, reopen numbered excerpts from history | Check claim support, link back to the live original and distinguish missing or changed files. A source is not proof the answer is correct. |
| Images | Optional image model, offline text-to-image, latest image and PNG export control | Galleries, editing, styles, save destination testing, cancellation and benchmarks |
| Field tools | Unit conversion, radio spelling and SOS timing | General calculator, offline maps, compass, trip lists, verified emergency materials |

## Additional features, no paid tier

| Area | Scope to implement and verify |
| --- | --- |
| Projects | Chat grouping is available. Still needed: project sources, instructions and retrieval boundaries; portable exports |
| Writing | Editable notes with version recovery, local rewriting, tone controls, Android text selection/share actions |
| Voice | Local dictation, speech playback, interruption and hands-free conversation with explicit microphone controls |
| Vision | User-selected photos, camera, text recognition, charts and document questions |
| Media | Short-video creation; review model rights and product scope before distribution |
| Memory | Optional local history search and recall, inspectable retained facts and deletion, opt-in activity timeline |
| Private storage | Keystore-backed encrypted vault for notes, credentials and files, manual lock, backups and recovery tests |
| Paired devices | Pair by code, authenticated encrypted sync of chats, notes, models, settings and attachments, conflict handling and device removal |
| Clipboard | Explicit local capture, retention and deletion, optional cross-device transfer |
| Model servers | Optional connection to a user-owned inference host; clear local/remote labels, certificates, origin-scoped secrets, no silent fallback |
| Integrations | MCP connections, files, calendar, mail and task systems; preview and approve each external action. Web access off by default. |
| Companion apps | Desktop runtime, browser extension, user-approved browser tasks, meetings and transcripts, dictation, time reporting and optional screen recall. Separate clients, not Android features. |
| Settings and accessibility | Battery mode limits chat and pauses the fire. Still needed: battery benchmarks, storage and privacy controls, diagnostics, adjustable text, light and dark themes, broader reduced motion and TalkBack checks |

For each item: design independently, test the feature and failure path with synthetic data, verify the real UI, and link the review. Do not import third-party application code or assets. Paid infrastructure, promotions and third-party license entitlements are not software capabilities we can grant.
