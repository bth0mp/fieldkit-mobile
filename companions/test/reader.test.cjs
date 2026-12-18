const { test } = require('node:test');
const assert = require('node:assert/strict');
const { load, search, step } = require('../reader/library.js');

const file = (text, name = 'notes.txt') => new File([text], name);

test('literal matches span files, keep Unicode offsets and wrap both ways', async () => {
  const { books } = await load([file('İ [a]+ <script>'), file('# [A]+ [a]+', 'notes.MD')]);
  const { hits } = search(books, '[a]+');
  assert.deepEqual(hits.map(h => [h.book, h.start, h.end]), [[0, 2, 6], [1, 2, 6], [1, 7, 11]]);
  assert.equal(books[0].text, 'İ [a]+ <script>');
  assert.equal(step(0, -1, hits.length), 2);
  assert.equal(step(2, 1, hits.length), 0);
  assert.equal(step(0, 1, 0), -1);
});

test('rejects invalid guides without losing good files; checks budgets before reading', async () => {
  const big = { name: 'big.txt', size: 1000001, arrayBuffer: () => assert.fail('over budget') };
  const result = await load([big, file('no', 'web.html'), file(new Uint8Array([255])), file(' '), file('a\0b'), file('ok')]);
  assert.deepEqual(result.books.map(b => b.text), ['ok']);
  assert.equal(result.skipped, 5);
  const full = file('a'.repeat(1000000));
  assert.equal((await load([full, full, full, full, file('extra')])).skipped, 1);
  assert.equal((await load(Array(22).fill(file('a')))).skipped, 2);
});

test('reports overflow only when another hit exists', () => {
  const books = [{ text: 'x'.repeat(200) }];
  assert.equal(search(books, 'x').limited, false);
  books.push({ text: 'x' });
  const result = search(books, 'x');
  assert.equal(result.limited, true);
  assert.equal(result.hits.length, 200);
  assert.equal(search(books, ' ').hits.length, 0);
});
