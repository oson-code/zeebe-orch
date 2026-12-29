import { useUserStore } from '~store'

export function IsAuth({ children }) {
  return useUserStore((state) => state.user) ? children : null
}

export function IsGuest({ children }) {
  return useUserStore((state) => state.user) === null ? children : null
}
