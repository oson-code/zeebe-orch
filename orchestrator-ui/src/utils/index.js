import dayjs from 'dayjs'

const COVERS = { ADMIN: ['ADMIN', 'OPERATOR', 'VIEWER'], OPERATOR: ['OPERATOR', 'VIEWER'], VIEWER: ['VIEWER'] }

/** Whether someone has a role anywhere. The server checks each call again, with environment, tenant and job type. */
export const hasRole = (user, role) => (user?.grants ?? []).some((grant) => (COVERS[grant.role] ?? []).includes(role))

/** Whether someone has a role without any limits. */
export const hasRoleEverywhere = (user, role) =>
  (user?.grants ?? []).some((grant) => (COVERS[grant.role] ?? []).includes(role) && !grant.environment && !grant.tenantId && !grant.jobTypePattern)

export const FULL_WEIGHT = 10_000
export const toPercent = (basisPoints) => basisPoints / 100
export const toBasisPoints = (percent) => Math.round(percent * 100)

export const formatTime = (value) => (value ? dayjs(value).format('YYYY-MM-DD HH:mm:ss') : '')

/** [{name, value}] from an object, for forms, and back. */
export const toPairs = (object) => Object.entries(object ?? {}).map(([name, value]) => ({ name, value }))
export const fromPairs = (pairs) => Object.fromEntries((pairs ?? []).filter((pair) => pair?.name).map(({ name, value }) => [name.trim(), value]))

/** An address with the ids of a job filled in, such as https://grafana/trace/{traceId}. */
export const fillAddress = (template, values) => template.replace(/\{(\w+)\}/g, (whole, name) => (name in values ? encodeURIComponent(values[name] ?? '') : whole))
