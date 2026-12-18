# Fieldkit offline companions

## Desktop reader

Keep `reader/` together and open `reader/index.html` directly in a modern desktop browser. No server, account or installation. Choose **Open files** and select multiple local guides at once. Opening another batch replaces the current one. Pick a file from the list to browse it and reset search. **Clear** drops the open files and query from the reader without changing originals.

Search matches literal, case-insensitive text in file contents, not names. The first match is highlighted in context. In the search field, use Enter and Shift+Enter to move forward and back across files, wrapping at either end, or use the arrow buttons. Matches do not overlap. Markdown, HTML and URLs appear as source text, never active content.

- First 20 selections; UTF-8 `.txt`, `.md` or `.markdown`; 1,000,000 bytes each and 4,000,000 bytes total. Files that don't fit, can't be read, contain NUL, are blank or fail decoding are skipped and counted.
- Search accepts up to 128 UTF-16 units. Only the first 200 matches are navigable; narrow the query if the limit appears.

## Chrome selection saver

In `chrome://extensions`, enable Developer mode, choose **Load unpacked** and select `companions/extension/` (the directory containing `manifest.json`). Highlight ordinary page text in the main frame, open the Fieldkit toolbar popup, then click **Save selection as .txt**. Opening the popup alone does not read the page. Restricted pages, embedded frames and form fields may not work.

The popup requests a local `fieldkit-<timestamp>.txt` download containing only the UTF-8 selection. No title, address or markup is added. Blank, NUL-containing or oversized selections are rejected, not truncated. The 100,000 UTF-16 unit limit stays below Android's 1,000,000-byte guide limit. Transfer the file yourself (for example, by USB), then use **Library → +** on Android to import the `.txt` as a local copy.

Both tools use local assets only. The extension has only `activeTab` and `scripting`, no host permissions or background process. Neither companion sends data or maintains a history or storage database. The downloaded file, browser download history, OS recent files and imported Android copy are separate; clear those yourself if needed.

## Check locally

From the repository root with Node 22: `node --test companions/test/*.test.cjs`. No packages needed. Tests use Node File/Blob and simulated DOM and Chrome APIs; they don't launch Chrome or Android.

For a manual check, open two guides containing the same word and an HTML tag. Verify navigation crosses files, the tag stays literal, and Clear empties the reader. Save selected text from a normal page, reopen the download in the reader, then compare it with the imported Android guide. Try an empty selection and confirm no download is requested.
