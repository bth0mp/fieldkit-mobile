<h1 align="center">
  <img src="docs/images/fieldkit.gif" width="1040" alt="Fieldkit AI — Ask your library in airplane mode">
</h1>
<p align="center">
  <strong><a href="https://github.com/bth0mp/fieldkit-mobile/releases/latest/download/Fieldkit-AI-arm64.apk">Download Fieldkit AI for Android (APK)</a></strong><br>
  Android 8.0 or newer · ARM64 · <a href="https://github.com/bth0mp/fieldkit-mobile/releases/latest">Release notes</a> · <a href="https://github.com/bth0mp/fieldkit-mobile/releases/latest/download/Fieldkit-AI-arm64.apk.sha256">SHA-256 checksum</a>
</p>

<p align="center">
  <a href="#see-it-in-action">Videos</a> ·
  <a href="#take-it-offline">Quick start</a> ·
  <a href="docs/guides.md">Guide resources</a> ·
  <a href="docs/coverage.md">What works today</a>
</p>

Fieldkit AI turns a spare Android phone into a searchable offline library. Load your guides on Wi-Fi, then look up a passage without a signal. **No model required for search.** Add a local model if you want to ask follow-up questions.

[![Fieldkit AI on Android: Home with four modes, Library with a saved guide, and Chats showing the exact passage from that guide](docs/images/overview.png)](docs/images/overview.png)

## See it in action

| [App tour · 16 seconds](docs/media/tour.mp4) | [Ask library · 12 seconds](docs/media/library.mp4) |
| :---: | :---: |
| [![Open Models, browse the Library and guide catalog, then visit Tools and return Home](docs/images/tour.gif)](docs/media/tour.mp4) | [![Ask where the cedar lookout is, select Ridgewalk.txt and save its exact words in Chats](docs/images/library.gif)](docs/media/library.mp4) |
| Compare models and find guides to download. | Save a source passage without generating an answer. |

These recordings and screenshots show [Fieldkit AI](https://github.com/bth0mp/fieldkit-mobile/commit/f579f4c85744d8ef2958f3905c4bc68d630dbf85) on an Android 16 emulator with a sample trail guide. The clips have captions and tap markers. Select a preview to open the full-size MP4.

## Take it offline

<img align="right" width="88" src="docs/images/fieldkit.png" alt="Fieldkit launcher icon: a campfire above an open field guide">

**[Download the latest signed APK](https://github.com/bth0mp/fieldkit-mobile/releases/latest/download/Fieldkit-AI-arm64.apk)** on your phone. Open `Fieldkit-AI-arm64.apk` and tap **Install**. If Android asks, allow installs from your browser or file manager, then turn that permission off again. For updates, install the new APK without uninstalling Fieldkit first.

You don’t need a GitHub account. Fieldkit has no subscription or paid features. The APK doesn’t include guides or models, so download the ones you want over Wi-Fi.

1. **Add a guide.** In **Library**, import a text or Markdown file, download a PDF from **Get guides**, or use **Link ZIM folder** for [Kiwix archives](https://library.kiwix.org/). On Android 15+, prepare PDF text before searching inside pages. Index ZIM articles while the phone is plugged in.
2. **Try a question.** In **Home → Chat**, enter a question about your guide and tap **Ask library**. Select a passage and check the excerpt. **Save passages only** keeps the question and the original words together in Chats.
3. **For local replies**, open **Models → Offline setup** on Wi-Fi. Choose a model that fits your phone. On an older phone, check **Which model?** and try the **Low RAM** filter first.
4. **Test before you go.** Check **Home → Offline readiness**. Switch to airplane mode, turn Wi-Fi off and reopen Fieldkit. Look up a passage you know. If you installed a model, compare its reply with the source.

**Will it feel fast enough?** On an installed GGUF chat model, tap **Test on this phone → Run once** to time a short reply without using your chat history.

**Prefer to speak?** Download Whisper Tiny in **Models → Voice**. Tap the microphone in **Chats** to dictate up to 30 seconds. Edit the draft before sending. [See the offline voice and chat guide](docs/android.md#offline-voice-and-gguf-chat).

**What stays on the phone?** Chat and searches of local copies work offline. A linked storage provider may need a connection. Online model searches and downloads contact Hugging Face. Downloading a guide contacts the source listed for it. Guide links open external sites. If you use **Read aloud**, the installed Android voice engine receives the answer.

## Explore further

- [Android handbook](docs/android.md) — model choices, battery mode, [offline photo questions](docs/android.md#ask-about-a-photo), local image generation and private notes.
- [Desktop reader and browser extension](companions/README.md) — save a selection or search text files on a computer.
- [Progress and limitations](docs/coverage.md) · [Merged changes](https://github.com/bth0mp/fieldkit-mobile/pulls?q=is%3Apr+is%3Amerged)

<details>
<summary>Earlier illustrations</summary>

These examples show an earlier layout, not recordings of the current app: [choose a model](docs/images/models.gif), [find guide resources](docs/images/resources.gif), [open a source](docs/images/sources.gif).

</details>

## Credits

[LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) and [llama.cpp](https://github.com/ggml-org/llama.cpp) run local chat. SmolVLM uses llama.cpp’s vision support. [whisper.cpp](https://github.com/ggml-org/whisper.cpp) handles dictation. [Hugging Face](https://huggingface.co/) hosts the models. [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) and [ggml](https://github.com/ggml-org/ggml) power optional image generation. See the [full list of libraries and licenses](docs/android.md#build-inputs).

<p align="center">
  <strong>Built by PowerWaifuTechSolutions</strong><br><br>
  <img src="docs/images/studio.png" width="290" alt="PowerWaifuTechSolutions studio emblem">
</p>
