'use strict';

const byId = id => document.getElementById(id);
const files = byId('files');
const book = byId('book');
const query = byId('query');
const page = byId('page');
const position = byId('position');
let books = [];
let results = { hits: [] };
let current = -1;

function display() {
  const hit = results.hits[current];
  const count = results.hits.length;
  byId('prev').disabled = byId('next').disabled = count < 2;
  position.textContent = query.value.trim() ? 'No matches in open files' : '';
  if (!hit) {
    page.replaceChildren();
    if (books.length) page.textContent = books[book.selectedIndex].text;
    page.scrollTop = 0;
    return;
  }
  book.selectedIndex = hit.book;
  const { text } = books[hit.book];
  const mark = document.createElement('mark');
  mark.textContent = text.slice(hit.start, hit.end);
  page.replaceChildren(text.slice(0, hit.start), mark, text.slice(hit.end));
  mark.scrollIntoView({ block: 'center' });
  position.textContent = `${current + 1} of ${count}${results.limited ? ' · first 200 only, narrow search' : ''}`;
}

function search() {
  results = library.search(books, query.value);
  current = results.hits.length ? 0 : -1;
  display();
}

function move(direction) {
  current = library.step(current, direction, results.hits.length);
  display();
}

function reset({ books: opened, skipped }) {
  books = opened;
  files.value = query.value = '';
  book.replaceChildren(...books.map(({ name }, index) => {
    const option = document.createElement('option');
    option.textContent = `${index + 1} · ${name}`;
    return option;
  }));
  book.selectedIndex = books.length ? 0 : -1;
  book.disabled = query.disabled = page.hidden = !books.length;
  byId('welcome').hidden = !!books.length;
  byId('clear').disabled = !books.length && !skipped;
  byId('summary').textContent = (books.length ? `${books.length} open` : '') +
    (skipped ? ` ${skipped} skipped (limit, format, blank or unreadable)` : '');
  search();
}

byId('open').addEventListener('click', () => files.click());
files.addEventListener('change', async () => {
  if (!files.files.length) return;
  byId('open').disabled = byId('clear').disabled = true;
  byId('summary').textContent = 'Reading local files…';
  reset(await library.load(files.files));
  byId('open').disabled = false;
});
byId('clear').addEventListener('click', () => reset({ books: [], skipped: 0 }));
book.addEventListener('change', () => {
  query.value = '';
  search();
});
query.addEventListener('input', search);
query.addEventListener('keydown', event => {
  if (event.key !== 'Enter' || event.isComposing) return;
  event.preventDefault();
  move(event.shiftKey ? -1 : 1);
});
byId('prev').addEventListener('click', () => move(-1));
byId('next').addEventListener('click', () => move(1));
