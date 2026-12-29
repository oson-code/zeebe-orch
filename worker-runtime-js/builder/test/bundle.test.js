import assert from 'node:assert/strict';
import { test } from 'node:test';
import { bundle } from '../src/bundle.js';
import { BuildFailedError } from '../src/errors.js';

const text = async (sourceCode, libraries) => new TextDecoder().decode((await bundle({ sourceCode, libraries })).code);
const refuses = (sourceCode, libraries, message) => assert.rejects(bundle({ sourceCode, libraries }), (error) => {
  assert.ok(error instanceof BuildFailedError, error.stack);
  assert.match(error.message, message);
  return true;
});
/** Runs a bundle here. It has no imports left, so a data address is enough. */
const load = async (sourceCode, libraries) => (await import(`data:text/javascript;base64,${Buffer.from((await bundle({ sourceCode, libraries })).code).toString('base64')}`)).default;

test('keeps code without libraries small', async () => {
  const code = await text('export default async (job, ctx) => ({ sum: job.variables.a + 1 })');
  assert.ok(code.length < 1000, `${code.length} bytes: ${code.slice(0, 500)}`);
});

test('bundles a library with everything it needs, and says what went in', async () => {
  const source = "import { addDays, formatISO } from 'date-fns'; export default () => formatISO(addDays(new Date(2026, 0, 1), 1), { representation: 'date' })";
  const { code, log } = await bundle({ sourceCode: source, libraries: { 'date-fns': '4.1.0' } });
  assert.doesNotMatch(new TextDecoder().decode(code), /^\s*import /m);
  assert.match(log, /date-fns@4\.1\.0 sha512-/);
  assert.equal((await load(source, { 'date-fns': '4.1.0' }))(), '2026-01-02');
});

test('bundles older libraries written for Node.js, as far as they need no files or sockets', async () => {
  const worker = await load("import ms from 'ms'; import { Buffer } from 'node:buffer'; import EventEmitter from 'events'; export default () => { const e = new EventEmitter(); let got; e.on('x', (v) => { got = v; }); e.emit('x', ms('2 days')); return [got, Buffer.from('a').toString('hex')]; }", { ms: '2.1.3' });
  assert.deepEqual(worker(), [172_800_000, '61']);
});

test('gives libraries the globals they expect, only when they use them', async () => {
  const code = await text("export default () => [new URL('https://a.b/c?d=e').searchParams.get('d'), Buffer.from('é').length, process.env.X]");
  assert.match(code, /URLSearchParams/);
  assert.doesNotMatch(await text("export default () => new URL('https://a.b/').host"), /readUInt32LE/);
});

test('explains syntax errors with their place', () => refuses('export default async (job) => {\n  return {\n}', {}, /worker\.js:3:/));
test('asks for the default function', () => refuses('export const x = 1', {}, /export default async function/));
test('says which library is missing', () => refuses("import x from 'lodash-es/add'; export default x", {}, /Add lodash-es to the libraries/));
test('says that a version does not exist', () => refuses('export default 1', { ms: '99.99.99' }, /could not be installed[\s\S]*99\.99\.99/));
test('explains parts of Node.js that are missing', () => refuses("import fs from 'fs'; export default fs", {}, /"fs" is a part of Node\.js/));

for (const path of ['/etc/passwd', '/proc/self/environ', '../../../../../../etc/passwd', '/builder/package.json', 'file:///etc/passwd']) {
  for (const kind of ['', " with { type: 'text' }", " with { type: 'json' }", " with { type: 'bytes' }"]) {
    test(`does not read ${path}${kind}`, async () => {
      await assert.rejects(bundle({ sourceCode: `import x from ${JSON.stringify(path)}${kind}; export default () => x` }), (error) => {
        assert.ok(error instanceof BuildFailedError, error.stack);
        assert.doesNotMatch(error.message, /root:|TOKEN|zeebe-orch-js-builder/);
        return true;
      });
    });
  }
}

for (const place of ['https://registry.npmjs.org/is-odd/-/is-odd-3.0.1.tgz', 'git+https://github.com/jonschlinkert/is-odd.git', 'file:/etc', 'file:/etc/passwd']) {
  // npm only warns about options it doesn't know, so this also shows that the image has a version that knows them
  test(`installs nothing from ${place}`, () => refuses('export default 1', { 'is-odd': place }, /disabled/));
}

test('keeps the token of the builder away from npm', async () => {
  process.env.ORCHESTRATOR_TOKEN = 'top-secret-TOKEN';
  await refuses('export default 1', { ms: '${ORCHESTRATOR_TOKEN}' }, /^(?![\s\S]*top-secret)/);
});
