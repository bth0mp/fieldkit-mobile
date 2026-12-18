'use strict';

const save = document.getElementById('save');
const statusLine = document.getElementById('status');

// Chrome serializes this function into the active tab's isolated world.
function readSelection() {
  const text = String(window.getSelection() ?? '');
  if (text.length > 100000) return { error: 'Select a shorter passage (100,000 characters max).' };
  if (!text.trim() || text.includes('\0')) return { error: 'Select ordinary page text first, then try again.' };
  return { text };
}

save.addEventListener('click', async () => {
  save.disabled = true;
  statusLine.textContent = 'Checking selection…';
  try {
    const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
    const [{ result }] = await chrome.scripting.executeScript({
      target: { tabId: tab.id }, func: readSelection
    });
    if (result.error) {
      statusLine.textContent = result.error;
      return;
    }
    const link = document.createElement('a');
    const blob = new Blob([result.text], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    try {
      link.href = url;
      link.download = `fieldkit-${Date.now()}.txt`;
      link.click();
      statusLine.textContent = 'Download requested. Check your browser’s downloads.';
    } finally {
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
  } catch {
    statusLine.textContent = 'Cannot save here. Try selecting text on a regular web page.';
  } finally {
    save.disabled = false;
  }
});
