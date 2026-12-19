# Phase 15 — local replies and writing

Chats → Reply settings previews the current prompt, instructions, source and recalled turns. Tokens are estimated at three UTF-8 bytes each; the GGUF preview includes ChatML. Sending checks the actual GGUF tokenizer against 4,096 tokens including the reserved reply. Short is 128, Medium 384. Default is 384 on GGUF; LiteRT uses its model default and its text stream does not identify why it ended.

GGUF chat repetition control is saved on this phone. Off preserves the original sampler. Mild and Strong penalize recent output (1.05 and 1.12); Strong also stops on 12 consecutive identical space-separated words of 2–32 letters. Leave it off for intentional repeats. Chat details distinguish an end token, length cutoff and repetition. Stop before any text restores the draft; once text appears, keep a labeled partial or discard it to restore the draft and source.

Battery Off ignores Android Saver, Auto follows it, On always limits. Notes and selected-text writing show the effective cap before running: 128 when limited, 384 otherwise. A cutoff never produces an applicable edit. A model can still omit facts before an end token; review the suggestion.

Models → Test on this phone → Compare 3 runs uses the same fixed question, greedy decoding and 48-token cap. Each run verifies the pinned SHA-256 and creates fresh context and sampler. Only this test keeps weights across calls. Stop, pause, memory pressure or leaving the dialog cancels work; a tight fit offers a single cold run instead. Cold means loading weights, not flushing the OS cache. Timings include verification; comparison totals exclude final weight release. RAM is the largest whole-process resident sample during output, not a continuous peak. Battery labels show policy, not energy consumption.

RuntimeFixturesTest uses FIELDKIT_GGUF_FIXTURES and the matching host JNI library. RuntimePolicyTest covers both Saver states in every mode. One Windows CPU run, **not phone speeds** (cold/warm/warm; repeats = duplicate four-word windows on the blue prompt):

| Pinned GGUF Q4_K_M | First text, ms | Sampled process MiB | Repeats Off/Mild/Strong |
|---|---|---|---|
| SmolLM2 135M | 548/336/318 | 356/357/357 | 44/44/2 |
| SmolLM2 360M | 1163/889/825 | 601/603/599 | 2/2/1 |
| Qwen 2.5 0.5B | 1917/1142/1148 | 655/656/656 | 1/1/1 |
| Qwen 2.5 Coder 0.5B | 1802/1097/1286 | 656/656/656 | 44/44/8 |
| Qwen 2.5 1.5B | 1885/976/1060 | 1850/1850/1851 | 1/1/1 |

All settings retained the five numbered items and answered Paris. On 135M, both writing budgets offered a preview for 27 characters and rejected incomplete output for 1,120. Host results do not justify keeping weights in normal use. Device checks still needed: controlled Saver states, short and long edits, lock and memory pressure.
