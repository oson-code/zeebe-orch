import { Spin } from 'antd'
import { useEffect } from 'react'
import { ENDPOINTS, KEYS } from '@/config.js'
import { useGetQuery } from '~hooks/api'
import { useUserStore } from '~store'

/** Asks once who the session cookie belongs to. Nothing else shows until that is settled. */
export default function GetMeProvider({ children }) {
  const { user, setUser, clearUser } = useUserStore()
  const { data, isError } = useGetQuery({ url: ENDPOINTS.getMe, queryProps: { queryKey: [KEYS.getMe], retry: false, staleTime: Infinity, enabled: user === undefined } })
  useEffect(() => {
    if (data) {
      setUser(data)
    }
  }, [data, setUser])
  useEffect(() => {
    if (isError) {
      clearUser()
    }
  }, [isError, clearUser])
  return user === undefined ? <Spin fullscreen /> : children
}
