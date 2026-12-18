const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = path => fs.readFileSync(`${__dirname}/../${path}`, 'utf8');

test('both entry points reference only bundled adjacent assets', () => {
  for (const [folder, page] of [['reader', 'index.html'], ['extension', 'popup.html']]) {
    const html = source(`${folder}/${page}`);
    const refs = [...html.matchAll(/(?:src|href)="([^"]+)"/g)];
    assert.ok(refs.length >= 2);
    for (const [, asset] of refs) {
      assert.match(asset, /^[a-z]+\.(css|js)$/);
      assert.ok(source(`${folder}/${asset}`).length);
    }
  }
});

test('reader opens, navigates by keyboard, shows literal context and clears', async () => {
  const element = () => ({
    value: '',
    addEventListener(event, fn) { this[event] = fn; },
    replaceChildren(...nodes) { this.nodes = nodes; },
    scrollIntoView() { this.visible = true; }
  });
  const ui = Object.fromEntries(Array.from(source('reader/index.html').matchAll(/id="([^"]+)"/g), m => [m[1], element()]));
  const document = { getElementById: id => ui[id], createElement: element };
  vm.runInNewContext(source('reader/reader.js'), { document, library: require('../reader/library.js') });
  ui.files.files = [new File(['# Red'], 'a.md'), new File(['<img>red!'], 'b.txt')];
  await ui.files.change();
  ui.query.value = 'red';
  ui.query.input();
  const enter = shiftKey => ui.query.keydown({ key: 'Enter', shiftKey, preventDefault() {} });
  enter(false);
  assert.equal(ui.page.nodes[0], '<img>');
  assert.equal(ui.page.nodes[1].textContent, 'red');
  assert.equal(ui.page.nodes[1].visible, true);
  enter(true);
  assert.equal(ui.page.nodes[0], '# ');
  ui.clear.click();
  assert.equal(ui.page.nodes.length, 0);
  assert.equal(ui.query.value, '');
  assert.equal(ui.book.nodes.length, 0);
});

test('no network, HTML sinks or persistence in companion scripts', () => {
  for (const file of ['reader/library.js', 'reader/reader.js', 'extension/popup.js']) {
    assert.doesNotMatch(source(file), /innerHTML|outerHTML|insertAdjacentHTML|document\.write|fetch\(|XMLHttpRequest|WebSocket|sendBeacon|localStorage|sessionStorage|indexedDB|chrome\.storage/);
  }
  for (const file of ['reader/index.html', 'extension/manifest.json']) {
    assert.match(source(file), /connect-src 'none'/);
  }
});
