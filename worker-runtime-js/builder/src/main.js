import { randomUUID } from 'node:crypto';
import { hostname } from 'node:os';
import { setTimeout as sleep } from 'node:timers/promises';
import { bundle } from './bundle.js';
import { BuildFailedError } from './errors.js';
import { Orchestrator } from './orchestrator.js';

const POLL_MS = 1_000;
const AFTER_A_FAILURE_MS = 5_000;

const required = (name) => {
  const value = process.env[name];
  if (!value) {
    console.error(`${name} is not set`);
    process.exit(1);
  }
  return value;
};

const log = (level, message, more = {}) => console.log(JSON.stringify({ '@timestamp': new Date().toISOString(), level, message, ...more }));

const stopping = new AbortController();
for (const signal of ['SIGTERM', 'SIGINT']) process.on(signal, () => stopping.abort());
const pause = (ms) => sleep(ms, undefined, { signal: stopping.signal }).catch(() => {});

const attempt = async (task) => {
  try {
    return await bundle(task);
  } catch (error) {
    if (error instanceof BuildFailedError) return { log: error.message };
    log('ERROR', 'a build failed inside the builder', { versionId: task.versionId, error: error.stack });
    return { log: 'The builder itself failed. Its own log says why.' };
  }
};

const orchestrator = new Orchestrator({ url: required('ORCHESTRATOR_URL'), token: required('ORCHESTRATOR_TOKEN'), builderId: `${hostname()}-${randomUUID().slice(0, 8)}` });
log('INFO', 'waiting for builds');
while (!stopping.signal.aborted) {
  try {
    const task = await orchestrator.claim();
    if (task === null) {
      await pause(POLL_MS);
      continue;
    }
    const started = Date.now();
    const result = await attempt(task);
    await orchestrator.finish(task.versionId, result);
    log('INFO', 'build finished', { versionId: task.versionId, result: result.code ? 'READY' : 'FAILED', bytes: result.code?.length, ms: Date.now() - started });
  } catch (error) {
    log('WARN', 'the orchestrator cannot be reached', { error: error.message });
    await pause(AFTER_A_FAILURE_MS);
  }
}
