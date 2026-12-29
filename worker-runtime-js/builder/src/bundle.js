import { execFile } from 'node:child_process';
import { mkdtemp, readFile, realpath, rm, writeFile } from 'node:fs/promises';
import { isBuiltin } from 'node:module';
import { tmpdir } from 'node:os';
import { dirname, join, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';
import { build, formatMessages } from 'esbuild';
import { BuildFailedError } from './errors.js';

const run = promisify(execFile);
const HOME = dirname(dirname(fileURLToPath(import.meta.url)));
const ENTRY = 'worker.js';
const MAX_BUNDLE_BYTES = 10 * 1024 * 1024;
const INSTALL_TIMEOUT_MS = 180_000;

/** Parts of Node.js that exist as plain JavaScript. */
const REPLACED = { buffer: 'buffer/', events: 'events/', path: 'path-browserify', util: 'util/' };

/** Nothing of a package may run here, and packages may come from the registry only. */
const INSTALL = [
  'install', '--ignore-scripts', '--allow-git=none', '--allow-remote=none', '--allow-file=none', '--allow-directory=none',
  '--omit=dev', '--omit=optional', '--no-bin-links', '--no-audit', '--no-fund', '--no-update-notifier', '--loglevel=error',
];

/**
 * Turns the code of a worker and its libraries into one module.
 *
 * @param {{ sourceCode: string, libraries: Record<string, string> }} task
 * @returns {Promise<{ code: Uint8Array, log: string }>}
 * @throws {BuildFailedError} when the author of the worker has to change something.
 */
export const bundle = async ({ sourceCode, libraries = {} }) => {
  // the real path, because a link in it would make every file look like one from outside
  const folder = await realpath(await mkdtemp(join(tmpdir(), 'worker-')));
  try {
    await writeFile(join(folder, ENTRY), sourceCode);
    const installed = await install(folder, libraries);
    const { code, warnings } = await compile(folder, libraries);
    return { code, log: [`${code.length} bytes`, ...installed, ...warnings].join('\n') };
  } finally {
    await rm(folder, { recursive: true, force: true });
  }
};

const install = async (folder, libraries) => {
  await writeFile(join(folder, 'package.json'), JSON.stringify({ name: 'worker', private: true, type: 'module', dependencies: libraries }));
  if (Object.keys(libraries).length === 0) return [];
  try {
    await run('npm', INSTALL, { cwd: folder, env: environmentForNpm(folder), timeout: INSTALL_TIMEOUT_MS });
  } catch (error) {
    throw new BuildFailedError(`The libraries could not be installed.\n${error.killed ? 'npm took too long.' : (error.stderr || error.message).replace(/^npm (error|ERR!) ?/gm, '').trim()}`);
  }
  const lock = JSON.parse(await readFile(join(folder, 'package-lock.json'), 'utf8'));
  return Object.entries(lock.packages).filter(([path]) => path !== '')
    .map(([path, found]) => `${path.slice(path.lastIndexOf('node_modules/') + 'node_modules/'.length)}@${found.version} ${found.integrity ?? ''}`.trimEnd());
};

/** Leaves out everything else, above all the token of this builder. */
const environmentForNpm = (folder) => ({
  ...Object.fromEntries(Object.entries(process.env).filter(([name]) => /^(PATH|NODE_EXTRA_CA_CERTS|(HTTPS?|NO)_PROXY|NPM_CONFIG_.*)$/i.test(name))),
  HOME: folder,
});

const compile = async (folder, libraries) => {
  try {
    const result = await build({
      absWorkingDir: folder, entryPoints: [ENTRY], outfile: 'bundle.mjs', write: false, metafile: true, logLevel: 'silent',
      bundle: true, format: 'esm', platform: 'neutral', target: 'es2023', charset: 'utf8', legalComments: 'inline', treeShaking: true,
      mainFields: ['browser', 'module', 'main'], conditions: ['worker', 'browser', 'module'],
      define: { global: 'globalThis', 'process.env.NODE_ENV': '"production"' },
      inject: ['buffer', 'url', 'process'].map((name) => join(HOME, 'shims', `${name}.js`)),
      plugins: [withinReach(folder, libraries)],
    });
    const [output] = result.outputFiles;
    if (!Object.values(result.metafile.outputs)[0].exports.includes('default')) throw new BuildFailedError('The code has no default function. Start it with: export default async function (job, ctx) { ... }');
    if (output.contents.length > MAX_BUNDLE_BYTES) throw new BuildFailedError(`The code and its libraries are ${output.contents.length} bytes together; ${MAX_BUNDLE_BYTES} are allowed.`);
    return { code: output.contents, warnings: await formatMessages(result.warnings, { kind: 'warning' }) };
  } catch (error) {
    if (!Array.isArray(error.errors)) throw error;
    throw new BuildFailedError((await formatMessages(error.errors, { kind: 'error' })).join('\n').trim());
  }
};

/** Keeps the code away from the files of this builder, and explains what cannot be imported. */
const withinReach = (folder, libraries) => ({
  name: 'within-reach',
  setup(builder) {
    const allowed = [folder, join(HOME, 'node_modules'), join(HOME, 'shims')].map((path) => path + sep);
    const isAllowed = (path) => allowed.some((start) => path.startsWith(start));

    // a shim is only wanted when something uses it
    builder.onResolve({ filter: /./ }, async ({ path, importer, resolveDir, kind, pluginData }) => {
      if (pluginData === 'checked' || !importer.startsWith(join(HOME, 'shims') + sep)) return undefined;
      return { ...await builder.resolve(path, { importer, resolveDir, kind, pluginData: 'checked' }), sideEffects: false };
    });

    builder.onResolve({ filter: /^(node:)?[a-z_]+(\/[a-z_]+)*$/ }, async ({ path, importer, resolveDir, kind, pluginData }) => {
      const name = path.replace(/^node:/, '');
      if (pluginData === 'checked' || !isBuiltin(path)) return undefined;
      const own = name in libraries && !path.startsWith('node:') ? await builder.resolve(path, { importer, resolveDir, kind, pluginData: 'checked' }) : null;
      if (own && own.errors.length === 0) return own;
      if (name in REPLACED) return builder.resolve(REPLACED[name], { resolveDir: HOME, kind, pluginData: 'checked' });
      return { errors: [{ text: `"${path}" is a part of Node.js that workers do not have. ${importer === join(folder, ENTRY) ? 'Use ctx instead' : 'This library only runs in Node.js; look for one that also runs in browsers'}.` }] };
    });
    builder.onLoad({ filter: /.*/ }, async ({ path }) => {
      if (isAllowed(await realpath(path))) return undefined;
      return { errors: [{ text: 'Only libraries can be imported, not files.' }] };
    });
    builder.onEnd(({ errors }) => {
      for (const error of errors) {
        const missing = /^Could not resolve "([^"./][^"]*)"/.exec(error.text);
        if (missing) error.notes = [{ text: `Add ${missing[1].split('/').slice(0, missing[1].startsWith('@') ? 2 : 1).join('/')} to the libraries of this version.` }];
      }
    });
  },
});
