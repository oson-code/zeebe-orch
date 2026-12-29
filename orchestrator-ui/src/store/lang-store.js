import { create } from 'zustand'
import { createJSONStorage, persist } from 'zustand/middleware'

const browser = (navigator.language || 'en').split('-')[0]

export const useLanguageStore = create(
  persist(
    (set) => ({
      language: ['uz', 'ru'].includes(browser) ? browser : 'en',
      setLanguage: (language) => set({ language }),
    }),
    { name: 'lang-store', storage: createJSONStorage(() => localStorage) },
  ),
)
