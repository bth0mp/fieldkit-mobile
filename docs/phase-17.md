# Phase 17 · Foreground voice

Chats → microphone → Start dictates up to 30 seconds with Whisper Tiny. The speech model is told the phone’s language. **Detect the spoken language** (off at first, saved on this phone) lets it find the language itself, which runs its encoder twice: 951 ms against 557 ms for an 11-second clip on a Windows PC, **not a phone**. The model file is read and checked the first time it is used after the app starts, and again only when its size or time stamp changes. Finish releases the mic and processes the clip. Stop discards recording or processing without changing the draft. Native cancellation is cooperative at Whisper abort checkpoints, not during model loading.

Chats → microphone → Voice session uses the current local chat. Start with an empty composer, no attachment and a selected text model. Review the transcript, then Send locally, or End to edit in Chats. Read replies aloud is optional. Hands-free additionally opts into automatic sending after a pause or the clip limit and listening again only after successful playback. Noise can be mistaken for speech; use review when in doubt. Speech is chat text, never a command. Completed turns use normal chat history. Audio and the hands-free setting are not saved.

Interrupt, mute, focus loss and leaving the dialog stop the active turn. Unmute and permission grants do not start recording. A transcript already under review stays in the composer.

Models → Voice → Test offline voice shows the Android engine package and sample before playback. Read aloud also identifies the engine before sharing answer text. Fieldkit relies on Android engine metadata for installed offline voices; it cannot audit a third-party engine. Missing or network-required voices leave text available. No cloud speech fallback.

Android may substitute another installed engine. The public speech API does not identify the bound package. Before playing a sample, answer or hands-free turn, review **every** listed package, including possible fallbacks. Playback checks the engine set and preferred package before sending each chunk. If either changes or cannot be verified, continue with text. Voice metadata cannot guarantee how a third-party service handles data.

Device checks pending: stop during capture and decoding, measure mic and CPU release, switch apps and lock, deny permission, repeat turns, interrupt playback and disconnect a headset. Test disconnected with and without a local voice. EngineSmoke exercises cancellation inside Whisper and then a fresh normal decode.
