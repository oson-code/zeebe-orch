// The usual web functions that libraries expect. The engine has none of them, and each reaches the outside only through `call`.
(function (call) {
  'use strict';

  class HostError extends Error {
    constructor(problem) {
      super(problem.message);
      this.name = problem.type;
      this.outcomeUnknown = problem.outcomeUnknown === true;
      if (problem.status != null) this.status = problem.status;
    }
  }

  const READS = ['GET', 'HEAD', 'OPTIONS'];
  const changesSomething = (operation, args) => ['http', 'camunda'].includes(operation) && args.search !== true && !READS.includes(String(args.method ?? 'GET').toUpperCase());

  const ask = (operation, args = {}) => {
    const answer = JSON.parse(call(operation, JSON.stringify(args)));
    if (changesSomething(operation, args) && (answer.ok || answer.outcomeUnknown)) ask.changes++;
    if (answer.ok) return answer.value;
    if (answer.outcomeUnknown) ask.inDoubt = answer.message;
    throw new HostError(answer);
  };
  ask.inDoubt = null;
  ask.changes = 0;
  ask.HostError = HostError;

  // ---- timers. The host asks for the next one when nothing else is left to do.
  const timers = new Map();
  let lastTimer = 0;
  let now = 0;
  const addTimer = (run, delay, args, every) => {
    const wait = Math.max(0, Number(delay) || 0);
    timers.set(++lastTimer, { due: now + wait, wait, every, run: () => run(...args) });
    return lastTimer;
  };
  const clear = (id) => { timers.delete(id); };
  ask.nextTimer = () => {
    let next = null;
    for (const [id, timer] of timers) if (next === null || timer.due < timers.get(next).due) next = id;
    if (next === null) return false;
    const timer = timers.get(next);
    if (timer.due > now) {
      ask('sleep', { ms: timer.due - now });
      now = timer.due;
    }
    if (timer.every) timer.due = now + Math.max(1, timer.wait);
    else timers.delete(next);
    timer.run();
    return true;
  };

  // ---- text and bytes
  const ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  const VALUES = new Uint8Array(128).fill(255);
  for (let i = 0; i < 64; i++) VALUES[ALPHABET.charCodeAt(i)] = i;
  const toBase64 = (bytes) => {
    const parts = [];
    for (let i = 0; i < bytes.length; i += 3) {
      const three = (bytes[i] << 16) | ((bytes[i + 1] ?? 0) << 8) | (bytes[i + 2] ?? 0);
      parts.push(ALPHABET[three >> 18] + ALPHABET[(three >> 12) & 63] + (i + 1 < bytes.length ? ALPHABET[(three >> 6) & 63] : '=') + (i + 2 < bytes.length ? ALPHABET[three & 63] : '='));
    }
    return parts.join('');
  };
  const fromBase64 = (text) => {
    const clean = String(text).replace(/[\s=]/g, '');
    const bytes = new Uint8Array(Math.floor(clean.length * 3 / 4));
    let bits = 0, held = 0, at = 0;
    for (const letter of clean) {
      const value = VALUES[letter.charCodeAt(0)] ?? 255;
      if (value === 255) throw new TypeError('this is not valid Base64');
      held = (held << 6) | value;
      bits += 6;
      if (bits >= 8) bytes[at++] = (held >> (bits -= 8)) & 255;
    }
    return bytes;
  };
  const bytesOf = (value) => {
    if (value instanceof ArrayBuffer) return new Uint8Array(value);
    if (ArrayBuffer.isView(value)) return new Uint8Array(value.buffer, value.byteOffset, value.byteLength);
    throw new TypeError('bytes are needed here, such as a Uint8Array');
  };

  class TextEncoder {
    get encoding() { return 'utf-8'; }
    encode(text = '') {
      const bytes = [];
      for (const letter of String(text)) {
        let code = letter.codePointAt(0);
        if (code >= 0xd800 && code <= 0xdfff) code = 0xfffd;
        if (code < 0x80) bytes.push(code);
        else if (code < 0x800) bytes.push(0xc0 | (code >> 6), 0x80 | (code & 63));
        else if (code < 0x10000) bytes.push(0xe0 | (code >> 12), 0x80 | ((code >> 6) & 63), 0x80 | (code & 63));
        else bytes.push(0xf0 | (code >> 18), 0x80 | ((code >> 12) & 63), 0x80 | ((code >> 6) & 63), 0x80 | (code & 63));
      }
      return Uint8Array.from(bytes);
    }
  }

  class TextDecoder {
    #fatal;
    #ignoreBom;
    constructor(label = 'utf-8', options = {}) {
      if (!/^utf-?8$/i.test(String(label).trim())) throw new RangeError(`only UTF-8 can be read, not ${label}`);
      this.#fatal = options.fatal === true;
      this.#ignoreBom = options.ignoreBOM === true;
    }
    get encoding() { return 'utf-8'; }
    decode(value = new Uint8Array(0)) {
      const bytes = bytesOf(value);
      const parts = [];
      let at = !this.#ignoreBom && bytes[0] === 0xef && bytes[1] === 0xbb && bytes[2] === 0xbf ? 3 : 0;
      while (at < bytes.length) {
        const first = bytes[at++];
        if (first < 0x80) { parts.push(String.fromCharCode(first)); continue; }
        const more = first >= 0xc2 && first < 0xe0 ? 1 : first >= 0xe0 && first < 0xf0 ? 2 : first >= 0xf0 && first < 0xf5 ? 3 : 0;
        let code = first & (0x3f >> more);
        let read = 0;
        while (read < more) {
          const next = bytes[at + read];
          const low = read === 0 && first === 0xe0 ? 0xa0 : read === 0 && first === 0xf0 ? 0x90 : 0x80;
          const high = read === 0 && first === 0xed ? 0x9f : read === 0 && first === 0xf4 ? 0x8f : 0xbf;
          if (!(next >= low && next <= high)) break;
          code = (code << 6) | (next & 63);
          read++;
        }
        at += read;
        if (more > 0 && read === more) parts.push(String.fromCodePoint(code));
        else if (this.#fatal) throw new TypeError('this is not valid UTF-8');
        else parts.push('\ufffd');
      }
      return parts.join('');
    }
  }

  // ---- cancelling
  class AbortSignal {
    aborted = false;
    reason = undefined;
    onabort = null;
    #listeners = new Set();
    addEventListener(type, listener) { if (type === 'abort') this.#listeners.add(listener); }
    removeEventListener(type, listener) { this.#listeners.delete(listener); }
    throwIfAborted() { if (this.aborted) throw this.reason; }
    static #abort(signal, reason) {
      if (signal.aborted) return;
      signal.aborted = true;
      signal.reason = reason ?? Object.assign(new Error('This operation was aborted'), { name: 'AbortError' });
      const event = { type: 'abort', target: signal };
      signal.onabort?.(event);
      for (const listener of signal.#listeners) (listener.handleEvent ?? listener).call(signal, event);
    }
    static { AbortController.prototype.abort = function (reason) { AbortSignal.#abort(this.signal, reason); }; }
    static abort(reason) { const signal = new AbortSignal(); AbortSignal.#abort(signal, reason); return signal; }
    static timeout(ms) {
      const signal = new AbortSignal();
      signal.timeoutMs = ms;
      addTimer(() => AbortSignal.#abort(signal, Object.assign(new Error('The operation timed out'), { name: 'TimeoutError' })), ms, [], false);
      return signal;
    }
  }
  function AbortController() { this.signal = new AbortSignal(); }

  // ---- fetch
  class Headers {
    #values = new Map();
    constructor(from = {}) {
      const pairs = from instanceof Headers || Array.isArray(from) || typeof from?.[Symbol.iterator] === 'function' ? from : Object.entries(from ?? {});
      for (const [name, value] of pairs) this.append(name, value);
    }
    append(name, value) { this.#values.set(String(name).toLowerCase(), this.has(name) ? `${this.get(name)}, ${value}` : String(value)); }
    set(name, value) { this.#values.set(String(name).toLowerCase(), String(value)); }
    get(name) { return this.#values.get(String(name).toLowerCase()) ?? null; }
    has(name) { return this.#values.has(String(name).toLowerCase()); }
    delete(name) { this.#values.delete(String(name).toLowerCase()); }
    forEach(run) { for (const [name, value] of this.#values) run(value, name, this); }
    keys() { return this.#values.keys(); }
    values() { return this.#values.values(); }
    entries() { return this.#values.entries(); }
    [Symbol.iterator]() { return this.#values.entries(); }
  }

  class Body {
    #bytes;
    bodyUsed = false;
    constructor(body) { this.#bytes = body == null ? new Uint8Array(0) : typeof body === 'string' ? new TextEncoder().encode(body) : bytesOf(body); }
    async bytes() {
      if (this.bodyUsed) throw new TypeError('the body was already read');
      this.bodyUsed = true;
      return this.#bytes;
    }
    async arrayBuffer() { const bytes = await this.bytes(); return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength); }
    async text() { return new TextDecoder().decode(await this.bytes()); }
    async json() { return JSON.parse(await this.text()); }
    copy() { return this.#bytes.slice(); }
  }

  class Response extends Body {
    constructor(body, { status = 200, statusText = '', headers = {}, url = '' } = {}) {
      super(body);
      Object.assign(this, { status, statusText, url, headers: new Headers(headers), ok: status >= 200 && status < 300, redirected: false, type: 'default' });
    }
    clone() { return new Response(this.copy(), this); }
  }

  class Request extends Body {
    constructor(input, options = {}) {
      const from = input instanceof Request ? input : {};
      const body = options.body ?? (input instanceof Request ? input.copy() : null);
      super(typeof body === 'string' || body == null ? body : body instanceof ArrayBuffer || ArrayBuffer.isView(body) ? body : String(body));
      this.url = input instanceof Request ? input.url : String(input);
      this.method = String(options.method ?? from.method ?? 'GET').toUpperCase();
      this.headers = new Headers(options.headers ?? from.headers);
      this.signal = options.signal ?? from.signal ?? null;
      if (!this.headers.has('content-type')) {
        if (typeof options.body === 'string') this.headers.set('content-type', 'text/plain;charset=UTF-8');
        else if (options.body?.constructor?.name?.endsWith('URLSearchParams')) this.headers.set('content-type', 'application/x-www-form-urlencoded;charset=UTF-8');
      }
    }
    clone() { return new Request(this); }
  }

  const fetch = async (input, options) => {
    const request = new Request(input, options);
    request.signal?.throwIfAborted();
    const content = request.copy();
    let answer;
    try {
      answer = ask('http', {
        method: request.method, url: request.url, headers: Object.fromEntries(request.headers), bodyBase64: content.length ? toBase64(content) : null, timeoutMs: request.signal?.timeoutMs, base64: true,
      });
    } catch (error) {
      throw Object.assign(new TypeError(`fetch failed: ${error.message}`, { cause: error }), { outcomeUnknown: error.outcomeUnknown === true });
    }
    return new Response(fromBase64(answer.body), { status: answer.status, headers: answer.headers, url: request.url });
  };

  // ---- the rest
  const randomBytes = (count) => fromBase64(ask('random', { bytes: count }));
  const crypto = {
    getRandomValues(array) {
      const target = bytesOf(array);
      target.set(randomBytes(target.length).subarray(0, target.length));
      return array;
    },
    randomUUID() {
      const bytes = randomBytes(16);
      bytes[6] = (bytes[6] & 15) | 64;
      bytes[8] = (bytes[8] & 63) | 128;
      const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
      return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
    },
  };

  const structuredClone = (value, seen = new Map()) => {
    if (typeof value === 'function' || typeof value === 'symbol') throw Object.assign(new Error('this value cannot be cloned'), { name: 'DataCloneError' });
    if (value === null || typeof value !== 'object') return value;
    if (seen.has(value)) return seen.get(value);
    const keep = (copy) => { seen.set(value, copy); return copy; };
    if (value instanceof Date) return keep(new Date(value));
    if (value instanceof RegExp) return keep(new RegExp(value.source, value.flags));
    if (value instanceof ArrayBuffer) return keep(value.slice());
    if (value instanceof DataView) return keep(new DataView(value.buffer.slice(), value.byteOffset, value.byteLength));
    if (ArrayBuffer.isView(value)) return keep(value.slice());
    if (value instanceof Map) { const copy = keep(new Map()); value.forEach((item, key) => copy.set(structuredClone(key, seen), structuredClone(item, seen))); return copy; }
    if (value instanceof Set) { const copy = keep(new Set()); value.forEach((item) => copy.add(structuredClone(item, seen))); return copy; }
    if (value instanceof Error) return keep(Object.assign(new Error(value.message), { name: value.name, stack: value.stack }));
    const copy = keep(Array.isArray(value) ? new Array(value.length) : {});
    for (const key of Object.keys(value)) copy[key] = structuredClone(value[key], seen);
    return copy;
  };

  const describe = (value) => {
    if (typeof value === 'string') return value;
    if (value instanceof Error) return value.stack ?? String(value);
    try { return JSON.stringify(value) ?? String(value); } catch { return String(value); }
  };
  const logAt = (level) => (...values) => { ask('log', { level, message: values.map(describe).join(' ') }); };
  const started = Date.now();

  const globals = {
    setTimeout: (run, delay, ...args) => addTimer(run, delay, args, false),
    setInterval: (run, delay, ...args) => addTimer(run, delay, args, true),
    setImmediate: (run, ...args) => addTimer(run, 0, args, false),
    clearTimeout: clear, clearInterval: clear, clearImmediate: clear,
    queueMicrotask: (run) => { Promise.resolve().then(run); },
    TextEncoder, TextDecoder, AbortController, AbortSignal, Headers, Request, Response, fetch, crypto, structuredClone,
    atob: (text) => Array.from(fromBase64(text), (byte) => String.fromCharCode(byte)).join(''),
    btoa: (text) => toBase64(Uint8Array.from(String(text), (letter) => {
      if (letter.charCodeAt(0) > 255) throw new TypeError('btoa takes only letters up to code 255');
      return letter.charCodeAt(0);
    })),
    performance: { now: () => Date.now() - started, timeOrigin: started },
    console: { log: logAt('INFO'), info: logAt('INFO'), debug: logAt('DEBUG'), trace: logAt('DEBUG'), warn: logAt('WARN'), error: logAt('ERROR') },
  };
  for (const [name, value] of Object.entries(globals)) Object.defineProperty(globalThis, name, { value, writable: true, configurable: true });
  return ask;
})
