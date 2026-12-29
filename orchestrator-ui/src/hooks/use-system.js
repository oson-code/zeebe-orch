import { ENDPOINTS, KEYS } from '@/config.js'
import { useGetQuery } from '~hooks/api'

const NOTHING = { environments: [], transports: [], traceUrl: null, logsUrl: null }

/** The environments, the brokers and the addresses of traces and logs. */
export function useSystem(queryProps = {}) {
  const { data } = useGetQuery({ url: ENDPOINTS.system, queryProps: { queryKey: [KEYS.system], staleTime: 30_000, ...queryProps } })
  return data ?? NOTHING
}
