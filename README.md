<p align="center">
  <img src="docs/images/fieldkit.gif" width="720" alt="Fieldkit AI campfire at dusk">
</p>

<h1 align="center">Fieldkit AI</h1>
<p align="center"><strong>Ask your library, even in airplane mode.</strong></p>
<p align="center">
  <a href="#take-it-offline">Quick start</a> ·
  <a href="docs/guides.md">Guide resources</a> ·
  <a href="docs/android.md#android-review-build">Build for Android</a> ·
  <a href="docs/coverage.md">What works today</a>
</p>

Turn a spare Android phone into a local assistant and a searchable library. Pick a model that fits your phone, add your own guides or Kiwix archives, then ask questions without a signal. Tap the source on a reply to read the passage you attached.

| Choose a model | Find a guide | Check an answer |
| :---: | :---: | :---: |
| [![Search for Qwen and compare model downloads and RAM](docs/images/models.gif)](docs/android.md#choosing-a-model) | [![Find radio manuals in the guide directory](docs/images/resources.gif)](docs/guides.md) | [![Open the source of an answer about the abacus](docs/images/sources.gif)](docs/android.md#using-your-library) |

<sub>Illustrated walkthroughs with example data, not phone recordings. Select a demo for details.</sub>

## Take it offline

<img align="right" width="88" src="docs/images/fieldkit.png" alt="Campfire and open book app icon">

**Android 8+ · ARM64 · Development build**

[Build the review APK](docs/android.md#android-review-build) to try it. No subscription or paid features.

1. **On Wi-Fi, open Models → Offline setup.** Start with one recommended chat model. On an older phone, check **Which model?** and try the **Low RAM** filter first.
2. **Add something you want to read.** In **Library**, import text or Markdown guides, or use **Link ZIM folder** for [Kiwix archives](https://library.kiwix.org/). Index article text while the phone is plugged in.
3. **Test before you go.** Run **Home → Offline readiness**. Turn on airplane mode, switch Wi-Fi off and reopen Fieldkit. Find a passage, tap **Ask about this passage**, then compare the reply with the source.

**Will it feel fast enough?** On an installed GGUF chat model, tap **Test speed** to time a short reply without using your chat history.

**Prefer to speak?** Download Whisper Tiny in **Models → Voice**. Tap the microphone in **Chats** to dictate up to 30 seconds. Edit the draft before sending. [See the offline voice and chat guide](docs/android.md#offline-voice-and-gguf-chat).

**What stays on the phone?** Chat runs locally, and searching your saved files needs no connection. Online model searches and downloads contact Hugging Face. A guide download contacts only the site named on that guide (a government site, the Internet Archive or another site that keeps a copy), and only after you tap Download. Guide links open external sites. If you use **Read aloud**, the installed Android voice engine receives the answer.

## Explore further

- [Android handbook](docs/android.md) — model choices, battery mode, [offline photo questions](docs/android.md#ask-about-a-photo), local image generation and private notes.
- [Desktop reader and browser extension](companions/README.md) — save a selection or search text files on a computer.
- [Progress and limitations](docs/coverage.md) · [Merged changes](https://github.com/bth0mp/fieldkit-mobile/pulls?q=is%3Apr+is%3Amerged)

## Credits

[LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) and [llama.cpp](https://github.com/ggml-org/llama.cpp) run local chat. SmolVLM uses llama.cpp’s vision support. [whisper.cpp](https://github.com/ggml-org/whisper.cpp) handles dictation. [Hugging Face](https://huggingface.co/) hosts the models. [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) and [ggml](https://github.com/ggml-org/ggml) power optional image generation. See [libraries and licenses](docs/android.md#build-inputs) for the full build list.

<p align="center">
  <strong>Built by PowerWaifuTechSolutions</strong><br><br>
  <img src="docs/images/studio.png" width="290" alt="PowerWaifuTechSolutions studio emblem">
</p>
