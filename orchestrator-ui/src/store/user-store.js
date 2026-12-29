import { create } from 'zustand'

/** Who is signed in: undefined while nobody has asked yet, null for nobody. The session itself is a cookie that scripts can't read. */
export const useUserStore = create((set) => ({
  user: undefined,
  setUser: (user) => set({ user }),
  clearUser: () => set({ user: null }),
}))
