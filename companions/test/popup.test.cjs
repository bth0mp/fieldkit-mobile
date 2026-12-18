const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const popup = fs.readFileSync(`${__dirname}/../extension/popup.js`, 'utf8');

test('MV3 popup only, no persistent access', () => {
  const manifest = require('../extension/manifest.json');
  assert.equal(manifest.manifest_version, 3);
  assert.deepEqual(manifest.permissions.sort(), ['activeTab', 'scripting']);
  assert.equal(manifest.action.default_popup, 'popup.html');
  for (const key of ['background', 'content_scripts', 'host_permissions', 'optional_permissions', 'optional_host_permissions']) {
    assert.equal(key in manifest, false);
  }
});

function harness(text) {
  const state = { queries: 0, downloads: 0 };
  const button = { addEventListener(type, fn) { assert.equal(type, 'click'); state.click = fn; } };
  const link = { click() { state.downloads++; state.filename = this.download; } };
  vm.runInNewContext(popup, {
    document: { getElementById: id => id === 'save' ? button : state, createElement: () => link },
    chrome: {
      tabs: { query: async options => { state.queries++; assert.ok(options.active && options.currentWindow); return [{ id: 4 }]; } },
      scripting: { executeScript: async ({ target, func }) => {
        if (text === null) throw Error('restricted');
        state.tab = target.tabId;
        const result = vm.runInNewContext(`(${func})()`, { window: { getSelection: () => text } });
        return [{ result }];
      } }
    },
    URL: { createObjectURL(blob) { state.blob = blob; return 'blob:test'; }, revokeObjectURL() {} },
    Blob, setTimeout: fn => fn()
  });
  return state;
}

test('only a click exports the literal selection as a UTF-8 text file', async () => {
  const text = '  <img src=x> 🪻\n# heading';
  const state = harness(text);
  assert.equal(state.queries, 0);
  await state.click();
  assert.equal(state.tab, 4);
  assert.equal(state.downloads, 1);
  assert.match(state.filename, /^fieldkit-[0-9]+\.txt$/);
  assert.equal(await state.blob.text(), text);
  assert.match(state.blob.type, /^text\/plain/);
});

test('restricted, blank, binary and excessive selections never download', async () => {
  for (const text of [null, '  ', 'a\0b', 'x'.repeat(100001)]) {
    const state = harness(text);
    await state.click();
    assert.equal(state.downloads, 0);
    assert.ok(state.textContent);
  }
});
