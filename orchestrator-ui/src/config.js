/** Every address of the API and every key of the query cache. */
export const BASE_URL = import.meta.env.VITE_BASE_URL ?? ''

export const ENDPOINTS = {
  signInMethods: '/v1/auth/methods',
  login: '/v1/auth/login',
  logout: '/v1/auth/logout',
  getMe: '/v1/auth/me',
  languages: '/v1/translations/languages',
  system: '/v1/system',
  dispatches: '/v1/dispatches',
  dispatch: (id) => `/v1/dispatches/${id}`,
  decision: (id) => `/v1/dispatches/${id}/decision`,
  workers: '/v1/workers',
  drainWorker: (id) => `/v1/workers/${encodeURIComponent(id)}/drain`,
  evictWorker: (id) => `/v1/workers/${encodeURIComponent(id)}/evict`,
  routes: '/v1/routes',
  route: (id) => `/v1/routes/${id}`,
  guardrail: (id) => `/v1/routes/${id}/guardrail`,
  overrides: '/v1/route-overrides',
  override: (id) => `/v1/route-overrides/${id}`,
  pools: '/v1/pools',
  drainPool: (id) => `/v1/pools/${id}/drain`,
  resumePool: (id) => `/v1/pools/${id}/resume`,
  managedWorkers: '/v1/managed-workers',
  versions: (id) => `/v1/managed-workers/${id}/versions`,
  version: (id) => `/v1/managed-workers/versions/${id}`,
  deploy: (id) => `/v1/managed-workers/versions/${id}/deploy`,
  rebuild: (id) => `/v1/managed-workers/versions/${id}/rebuild`,
  secrets: '/v1/secrets',
  secret: (id) => `/v1/secrets/${id}`,
  reencrypt: '/v1/secrets/reencrypt',
  users: '/v1/users',
  user: (id) => `/v1/users/${id}`,
  grants: '/v1/grants',
  grant: (id) => `/v1/grants/${id}`,
  tokens: '/v1/tokens',
  token: (id) => `/v1/tokens/${id}`,
  audit: '/v1/audit',
}

export const KEYS = {
  signInMethods: 'signInMethods',
  getMe: 'getMe',
  languages: 'languages',
  system: 'system',
  dispatches: 'dispatches',
  workers: 'workers',
  routes: 'routes',
  overrides: 'overrides',
  pools: 'pools',
  managedWorkers: 'managedWorkers',
  versions: 'versions',
  secrets: 'secrets',
  users: 'users',
  grants: 'grants',
  tokens: 'tokens',
}

export const ROLES = { admin: 'ADMIN', operator: 'OPERATOR', viewer: 'VIEWER', worker: 'WORKER', runtime: 'RUNTIME' }

/** How often lists that change by themselves are read again. */
export const LIVE_MS = 5_000
