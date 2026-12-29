import { hasRole, hasRoleEverywhere } from '~utils'
import { useUserStore } from '~store'

export const useRole = (role) => hasRole(
  useUserStore((state) => state.user),
  role,
)

export const useRoleEverywhere = (role) => hasRoleEverywhere(
  useUserStore((state) => state.user),
  role,
)
