// What a worker gets as `ctx`, and how its result becomes an answer.
(function (ask) {
  'use strict';

  class BpmnError extends Error {
    constructor(code, message, variables) {
      super(message ?? code);
      this.name = 'BpmnError';
      this.code = code;
      this.variables = variables;
    }
  }

  /** Throw this inside `ctx.once` when the step certainly did not happen, so that a later run may try again. */
  class StepNotDone extends Error {
    constructor(message, options) { super(message, options); this.name = 'StepNotDone'; }
  }

  /** Throw this when nobody can tell what happened. The job is then held for a person. */
  class OutcomeUnknown extends Error {
    constructor(message, options) { super(message, options); this.name = 'OutcomeUnknown'; this.outcomeUnknown = true; }
  }

  class Answer {
    constructor(body) { this.body = body; }
  }

  const plain = (value) => (value === undefined ? null : JSON.parse(JSON.stringify(value)));

  const http = async (url, { json, query, headers = {}, ...options } = {}) => {
    const given = Object.fromEntries(Object.entries(headers).map(([name, value]) => [name.toLowerCase(), String(value)]));
    const parts = Object.entries(query ?? {}).filter(([, value]) => value != null).map(([name, value]) => `${encodeURIComponent(name)}=${encodeURIComponent(value)}`);
    const address = parts.length ? `${url}${String(url).includes('?') ? '&' : '?'}${parts.join('&')}` : String(url);
    const request = { ...options, url: address, headers: json === undefined ? given : { 'content-type': 'application/json', ...given } };
    if (json !== undefined) request.body = JSON.stringify(json);
    const answer = ask('http', request);
    return { ...answer, ok: answer.status >= 200 && answer.status < 300, json: () => JSON.parse(answer.body) };
  };
  for (const method of ['get', 'post', 'put', 'patch', 'delete']) http[method] = (url, options) => http(url, { ...options, method: method.toUpperCase() });

  const command = async (method, path, body, options = {}) => ask('camunda', { method, path, body, idempotencyKey: options.idempotencyKey });
  const camunda = {
    get: async (path) => ask('camunda', { method: 'GET', path }),
    search: async (path, body = {}) => ask('camunda', { method: 'POST', path, body, search: true }),
    post: (path, body = {}, options) => command('POST', path, body, options),
    put: (path, body = {}, options) => command('PUT', path, body, options),
    patch: (path, body = {}, options) => command('PATCH', path, body, options),
    delete: (path, options) => command('DELETE', path, undefined, options),
  };

  const once = async (name, step) => {
    const start = ask('once.begin', { name });
    if (start.alreadyDone) return start.result;
    const changesBefore = ask.changes;
    let result;
    try {
      result = await step();
    } catch (error) {
      const certainlyNotDone = error instanceof StepNotDone || (error instanceof ask.HostError && !error.outcomeUnknown && ask.changes === changesBefore);
      if (certainlyNotDone) {
        ask('once.release', { name });
        throw error;
      }
      throw new OutcomeUnknown(`the step "${name}" was started, but nobody knows whether it happened: ${error?.message ?? error}`, { cause: error });
    }
    // the same form now as in a later run, which gets the stored result
    const stored = plain(result);
    ask('once.finish', { name, result: stored });
    return stored;
  };

  const log = (level) => (message, data) => { ask('log', { level, message: String(message), data }); };

  const context = (secrets) => Object.freeze({
    secrets: Object.freeze(secrets),
    http, camunda, once,
    log: Object.freeze({ debug: log('DEBUG'), info: log('INFO'), warn: log('WARN'), error: log('ERROR') }),
    sleep: (ms) => new Promise((resolve) => { setTimeout(resolve, ms); }),
    cancelled: () => ask('cancelled'),
    change: async ({ retries, priority }) => { ask('change', { retries, priority }); },
    complete: (variables = {}, { businessId } = {}) => new Answer({ type: 'complete', completion: { variables, businessId } }),
    fail: (errorMessage, { retries, backoffMs, variables } = {}) => new Answer({ type: 'fail', failure: { errorMessage, retries, retryBackoffMs: backoffMs, variables } }),
    error: (errorCode, errorMessage, variables) => new Answer({ type: 'error', error: { errorCode, errorMessage, variables } }),
    deny: (deniedReason) => new Answer({ type: 'complete', completion: { taskResult: { denied: true, deniedReason } } }),
    correct: (corrections) => new Answer({ type: 'complete', completion: { taskResult: { corrections } } }),
    activate: (activateElements, { completionConditionFulfilled, cancelRemainingInstances } = {}) =>
      new Answer({ type: 'complete', completion: { adHocResult: { activateElements, completionConditionFulfilled, cancelRemainingInstances } } }),
  });

  // when the code already changed something outside, running it again would do that twice
  const unusable = (reason) =>
    ask.changes > 0 ? { type: 'unknown', message: `the code did its calls, but ${reason}` } : { type: 'fail', failure: { errorMessage: reason } };

  const answerOf = (result) => {
    if (result instanceof Answer) return result.body;
    if (result == null) return { type: 'complete', completion: { variables: {} } };
    if (typeof result === 'object' && !Array.isArray(result)) return { type: 'complete', completion: { variables: result } };
    return unusable(`the worker returned ${Array.isArray(result) ? 'a list' : `a ${typeof result}`}; return an object with variables, or nothing`);
  };

  const written = (answer) => {
    try { return JSON.stringify(answer); } catch (error) { return JSON.stringify(unusable(`its result cannot be turned into JSON: ${error.message}`)); }
  };

  const answerTo = (error) => {
    if (error instanceof BpmnError) return { type: 'error', error: { errorCode: error.code, errorMessage: error.message, variables: error.variables } };
    const message = error instanceof Error ? error.stack || String(error) : `the worker threw ${String(error)}`;
    // code that did not deal with a call that may have happened must not simply run again
    if (error?.outcomeUnknown) return { type: 'unknown', message: error.message };
    if (ask.inDoubt) return { type: 'unknown', message: `${ask.inDoubt}. Then the code failed: ${error?.message ?? error}` };
    return { type: 'fail', failure: { errorMessage: message.slice(0, 4000) } };
  };

  Object.assign(globalThis, { BpmnError, StepNotDone, OutcomeUnknown });

  return (exports, jobJson, secretsJson) => {
    let answer = null;
    (async () => exports.default(JSON.parse(jobJson), context(JSON.parse(secretsJson))))()
      .then(answerOf).catch(answerTo).then(written)
      .then((text) => { answer = text; });
    // called again and again until it returns an answer
    return () => {
      if (answer !== null) return answer;
      try {
        if (ask.nextTimer()) return null;
      } catch (error) {
        return written(answerTo(error));
      }
      return written(unusable('the worker waits for something that never happens; is there a promise that nobody resolves?'));
    };
  };
})
