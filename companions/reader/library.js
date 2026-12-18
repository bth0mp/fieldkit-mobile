'use strict';

// Classic script: opening index.html directly doesn't require a module server.
const library = (() => {
  async function load(files) {
    const books = [];
    let remaining = 4000000;
    for (let i = 0; i < Math.min(20, files.length); i++) {
      const file = files[i];
      if (!/\.(txt|md|markdown)$/i.test(file.name) || !file.size ||
          file.size > Math.min(1000000, remaining)) continue;
      try {
        const bytes = await file.arrayBuffer();
        const text = new TextDecoder('utf-8', { fatal: true }).decode(bytes);
        if (!text.trim() || text.includes('\0')) continue;
        books.push({ name: file.name, text });
        remaining -= file.size;
      } catch {
        // One unreadable or malformed file should not hide the rest.
      }
    }
    return { books, skipped: files.length - books.length };
  }

  function search(books, query) {
    const hits = [];
    if (!query.trim() || query.length > 128) return { hits, limited: false };
    // Match against the original string: case conversion can change offsets.
    const pattern = new RegExp(query.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'giu');
    for (const [book, { text }] of books.entries()) {
      for (const match of text.matchAll(pattern)) {
        if (hits.length === 200) return { hits, limited: true };
        hits.push({ book, start: match.index, end: match.index + match[0].length });
      }
    }
    return { hits, limited: false };
  }

  function step(index, direction, count) {
    return count ? (index + direction + count) % count : -1;
  }

  return { load, search, step };
})();

if (typeof module !== 'undefined') module.exports = library;
