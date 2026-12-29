// libraries only look at these to find out where they run
export const process = { env: {}, argv: [], version: '', versions: {}, platform: 'browser', browser: true, nextTick: (run, ...args) => queueMicrotask(() => run(...args)), cwd: () => '/' };
