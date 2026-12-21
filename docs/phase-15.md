# Phase 15 — local replies and writing

Chats → Reply settings previews the current prompt, instructions, source and recalled turns. Tokens are estimated at three UTF-8 bytes each; the GGUF preview includes ChatML. Sending checks the actual GGUF tokenizer against 4,096 tokens including the reserved reply. Short is 128, Medium 384. Default is 384 on GGUF; LiteRT uses its model default and its text stream does not identify why it ended.

GGUF chat repetition control is saved on this phone and starts at Mild. A value saved by a build that started at Off counts as not chosen until the reply settings are saved again. Off preserves the original sampler. Mild and Strong penalize recent output (1.05 and 1.12). Both also stop a reply that repeats itself and keep the text before the repeats. One copy of what was repeated stays, except under the fourth rule below:

- one word of 2–32 letters 12 times in a row (kept up to its first copy);
- the same sentence or line three times in a row, six for a single word;
- a group of up to six sentences or lines three times in a row;
- a sentence of three or more words for the fourth time, when at least two in five sentences so far are repeats (only the fourth copy is left out; the first three stay, because the sentences between them can differ and are kept);
- the last 72 characters for the third time (kept up to the last whole sentence or line before their second copy; a phrase shorter than 72 characters keeps one copy).

List numbers and bullets are ignored. Rows without letters are not counted. Inside a code block only six identical lines in a row and the 72-character rule apply. What the message to the model itself repeats (a list to tidy, a quoted passage, a chant) may come back as often as the message has it; everything else in that reply is still checked. Choose Off for intended repeats such as a song. Field kit rehearsal and writing help use Mild; the speed test stays greedy with repetition control off. LiteRT replies are not checked. Chat details distinguish an end token, length cutoff and repetition. Stop before any text restores the draft; once text appears, keep a labeled partial or discard it to restore the draft and source.

Battery Off ignores Android Saver, Auto follows it, On always limits. Notes and selected-text writing show the effective cap before running: 128 when limited, 384 otherwise. A cutoff never produces an applicable edit. A model can still omit facts before an end token; review the suggestion.

A chat, photo or dictation model is read in full and compared with its pinned SHA-256 the first time it is used after the app starts. After that the check is repeated only when the file’s size or time stamp changes. Reading the file before every reply took 68 ms (105 MB) to 689 ms (1,117 MB) on the Windows host.

Chats → Reply settings → **Keep the model loaded** is off at first and saved on this phone. With it on, after a GGUF chat reply the model and its context stay loaded when the phone has room: Android does not report low memory, and free memory was at least the model’s estimate when the reply began (or this same model file was already loaded; after a switch to another model the check applies again). The next reply in that chat decodes only what is new in its input, the end of the last answer and the new question. Everything is released after two minutes without a reply, when Android asks for memory (which includes the app leaving the screen), when another chat model is chosen or a model is removed, and before a speed test, a photo question, an image, a LiteRT reply, writing help or a field kit rehearsal. A speed test or photo question that is refused for memory has already released it, because the fit is judged with that memory free; one that cannot start for another reason (other work is running, or a file is missing) leaves it loaded. Dictation does not release it, so a spoken follow-up still starts sooner. A reply that is running finishes first. A temporary chat keeps nothing. Stop keeps what was already decoded. This is process memory only. Still loaded from the file every time: a LiteRT reply (a new engine), the speech model for each dictation clip, and the photo model for each photo question.

A prompt that may not fit in the 4,096-token window, by the three-bytes-per-token estimate shown under **Next reply**, is measured against the file’s word list first and refused before the weights are loaded (about 0.1 to 0.5 s on the host, by model). Other prompts skip that check, because reading the word list twice took about a third of the wait for a short reply from a Qwen file. A dense prompt that the estimate passes is still refused, after the load.

First text of each reply in a five-question chat with 96-token replies, the same input fresh and kept. One Windows PC with other work running, **not phone speeds**. The token counts do not depend on the machine:

| Pinned GGUF Q4_K_M, Standard memory | Reply 2 | Reply 3 | Reply 4 | Reply 5 |
|---|---|---|---|---|
| SmolLM2 360M, first text ms, fresh → kept | 917 → 117 | 1485 → 115 | 2362 → 103 | 2515 → 100 |
| Qwen 2.5 0.5B | 1190 → 314 | 1925 → 305 | 2369 → 314 | 2559 → 196 |
| Qwen 2.5 1.5B | 5165 → 200 | 8943 → 189 | 8600 → 204 | 7394 → 167 |
| Prompt tokens decoded (360M) | 150 → 22 | 264 → 19 | 348 → 17 | 441 → 16 |

Two limits. When chat memory is full, the oldest turn drops out with each new reply, the input no longer starts the same, and all of it is decoded again; only the model load is saved (Brief memory, replies 4 and 5: 228 → 214 and 194 → 180 tokens). And a follow-up is not always word for word what a fresh context would say for the same input: 21 of 24 follow-ups in this run differed in wording, 6 of 6 first replies were identical. The engine’s arithmetic rounds differently for blocks of different sizes, and earlier output stays in memory as it was computed, one token at a time. Decoding one unchanged prompt in smaller blocks changed the wording in 4 of 6 trials with no kept output involved. The speed test, writing help and field kit rehearsal load their own copy and are computed as before.

Models → Test on this phone → Compare 3 runs uses the same fixed question, greedy decoding and 48-token cap. The single run and each run of the comparison read the whole file, verify the pinned SHA-256 and create a fresh context and sampler, also when the file was already checked since the app started. Apart from **Keep the model loaded**, only the comparison keeps weights across calls. Stop, pause, memory pressure or leaving the dialog cancels work; a tight fit offers a single cold run instead. Cold means loading weights, not flushing the OS cache. Timings include verification; comparison totals exclude final weight release. RAM is the largest whole-process resident sample during output, not a continuous peak. Battery labels show policy, not energy consumption.

RuntimeFixturesTest uses FIELDKIT_GGUF_FIXTURES and the matching host JNI library. RuntimePolicyTest covers both Saver states in every mode. One Windows CPU run, **not phone speeds** (cold/warm/warm; repeats = duplicate four-word windows on the blue prompt):

| Pinned GGUF Q4_K_M | First text, ms | Sampled process MiB | Repeats Off/Mild/Strong |
|---|---|---|---|
| SmolLM2 135M | 548/336/318 | 356/357/357 | 44/8/2 |
| SmolLM2 360M | 1163/889/825 | 601/603/599 | 2/2/1 |
| Qwen 2.5 0.5B | 1917/1142/1148 | 655/656/656 | 1/1/1 |
| Qwen 2.5 Coder 0.5B | 1802/1097/1286 | 656/656/656 | 44/8/8 |
| Qwen 2.5 1.5B | 1885/976/1060 | 1850/1850/1851 | 1/1/1 |

The repeats column is from a later run than the timings: Mild used to give 44 on the two models that now give 8, because only Strong stopped on a repeated word. All settings retained the five numbered items and answered Paris.

ReplyLoopFixtureTest asks each pinned model eight everyday questions at the settings of a new installation. A reply counts as looping when at least 40% of its sentences are duplicates or 72 characters occur three times. Same Windows host, **not a phone**:

| Settings | Looping replies | Stopped for repetition and trimmed | Cut at the 384-token limit |
|---|---|---|---|
| Default style, repetition Off, no check on lines and sentences (before) | 18 of 40 | 0 | not counted |
| Default style, Mild with the check (now) | 0 of 40 | 6 | 6 |

On 135M, both writing budgets offered a preview for 27 characters and rejected incomplete output for 1,120. Keeping the weights alone gained little on the host (cold against warm in the first table). Keeping the context is what shortens a follow-up, and it stays an option that is off until it has been checked on a phone. Device checks still needed: controlled Saver states, short and long edits, lock and memory pressure, and with Keep the model loaded on, the time to first text of a follow-up and the memory held between replies on a phone with little RAM.
