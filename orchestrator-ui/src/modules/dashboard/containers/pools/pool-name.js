/** A pool in words: the version of a worker written here, or where its workers take their jobs from. */
export const poolName = (pool) => pool && (pool.versionNumber ? `v${pool.versionNumber} · ${pool.transport}` : `${pool.transport} · ${pool.destination}`)
