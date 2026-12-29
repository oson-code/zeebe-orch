import { create } from 'zustand'
import { createJSONStorage, persist } from 'zustand/middleware'

const prefersDark = () => typeof window !== 'undefined' && window.matchMedia?.('(prefers-color-scheme: dark)').matches

export const useThemeStore = create(
  persist(
    (set) => ({
      themeMode: prefersDark() ? 'dark' : 'light',
      setThemeMode: (themeMode) => set({ themeMode }),
    }),
    { name: 'theme-store', storage: createJSONStorage(() => localStorage) },
  ),
)
