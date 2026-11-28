import assert from 'node:assert/strict';
import test from 'node:test';
import { extractAiGeneratedFiles, sanitizeAiFilePath } from './aiCodeParser';

test('extracts explicit <<<FILE:path>>> blocks accurately', () => {
  const output = `
Here is your app:
<<<FILE:index.html>>>
<!doctype html>
<html><head><title>Real App</title></head><body><h1>Hello</h1></body></html>
<<<END_FILE>>>
<<<FILE:style.css>>>
body { font-family: sans-serif; }
<<<END_FILE>>>
`;
  const files = extractAiGeneratedFiles(output);
  assert.equal(files.length, 2);
  assert.equal(files[0].path, 'index.html');
  assert.equal(files[1].path, 'style.css');
  assert.match(files[0].content, /<link rel="stylesheet" href="style\.css" \/>/);
});

test('extracts fenced HTML, CSS, and JS blocks and auto-links sibling assets', () => {
  const output = [
    '```html',
    '<!doctype html><html><head></head><body><div id="app"></div></body></html>',
    '```',
    '```js',
    'document.getElementById("app").textContent = "Loaded";',
    '```',
  ].join('\n');

  const files = extractAiGeneratedFiles(output);
  assert.equal(files.length, 2);
  assert.equal(files[0].path, 'index.html');
  assert.equal(files[1].path, 'script.js');
  assert.match(files[0].content, /<script src="script\.js"><\/script>/);
});

test('extracts raw HTML and repairs truncated streams cleanly', () => {
  const partial = 'Sure!\n<!doctype html><html><head><title>Calc</title></head><body><main><button>1</button>';
  const files = extractAiGeneratedFiles(partial);
  assert.equal(files.length, 1);
  assert.equal(files[0].path, 'index.html');
  assert.ok(files[0].content.endsWith('</html>'));
});

test('returns empty array on plain text responses (never fabricates fake HTML)', () => {
  const files = extractAiGeneratedFiles('I can help you build a calculator. Which buttons do you want?');
  assert.equal(files.length, 0);
});

test('sanitizes path traversal attempts cleanly', () => {
  assert.equal(sanitizeAiFilePath('../../etc/passwd'), 'etc/passwd');
  assert.equal(sanitizeAiFilePath('./preview\\index.html'), 'preview/index.html');
});
